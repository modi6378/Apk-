package com.example.data.repository

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import com.example.data.local.BuildRecordDao
import com.example.data.local.BuildRecordEntity
import com.example.data.model.ArtifactInfo
import com.example.data.model.BuildStepInfo
import com.example.data.model.BuildVariant
import com.example.data.model.GitHubAccount
import com.example.data.model.ProjectType
import com.example.data.model.RunLiveDetails
import com.example.data.model.ScannedProject
import com.example.data.model.SigningMode
import com.example.data.model.UploadProgress
import com.example.data.remote.CreateBlobRequest
import com.example.data.remote.CreateCommitRequest
import com.example.data.remote.CreateRepoRequest
import com.example.data.remote.CreateTreeRequest
import com.example.data.remote.DispatchWorkflowRequest
import com.example.data.remote.GitHubClient
import com.example.data.remote.TreeEntryRequest
import com.example.data.remote.UpdateRefRequest
import com.example.data.security.SecureTokenStore
import com.example.data.workflow.WorkflowGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

class ApkForgeRepository(
    private val context: Context,
    private val tokenStore: SecureTokenStore,
    private val buildDao: BuildRecordDao
) {
    private val api = GitHubClient.create { tokenStore.getToken() }

    val buildHistory: Flow<List<BuildRecordEntity>> = buildDao.observeAll()

    fun getCachedAccount(): GitHubAccount? = tokenStore.getCachedAccount()

    suspend fun connectGitHubToken(rawToken: String): Result<GitHubAccount> = withContext(Dispatchers.IO) {
        val cleanToken = rawToken.trim()
        if (cleanToken.length < 10) {
            return@withContext Result.failure(IllegalArgumentException("أدخل رمز GitHub صالح."))
        }

        val probeApi = GitHubClient.create { cleanToken }
        runCatching {
            val response = probeApi.getAuthenticatedUser()
            if (!response.isSuccessful) {
                val msg = when (response.code()) {
                    401 -> "رمز غير صالح أو منتهي الصلاحية (401)."
                    403 -> "تم رفض الوصول أو تجاوز حد الطلبات (403)."
                    else -> "تعذر الاتصال بـ GitHub (رمز ${response.code()})."
                }
                throw IllegalStateException(msg)
            }
            val body = response.body() ?: throw IllegalStateException("استجابة فارغة من GitHub.")
            val scopesHeader = response.headers()["X-OAuth-Scopes"].orEmpty()
            val scopes = scopesHeader.split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }

            val account = GitHubAccount(
                login = body.login,
                displayName = body.name?.takeIf { it.isNotBlank() } ?: body.login,
                avatarUrl = body.avatarUrl,
                scopes = scopes
            )
            tokenStore.saveSession(cleanToken, account)
            account
        }
    }

    fun disconnectAccount() {
        tokenStore.clearSession()
    }

    suspend fun uploadAndTriggerBuild(
        project: ScannedProject,
        repoNameRaw: String,
        signingMode: SigningMode,
        variant: BuildVariant,
        universalAbi: Boolean,
        onProgress: (UploadProgress) -> Unit
    ): Result<BuildRecordEntity> = withContext(Dispatchers.IO) {
        val account = tokenStore.getCachedAccount()
            ?: return@withContext Result.failure(IllegalStateException("يرجى ربط حساب GitHub أولاً."))

        val repoName = GitHubClient.sanitizeRepoName(repoNameRaw)
        if (!GitHubClient.isValidRepoName(repoName)) {
            return@withContext Result.failure(IllegalArgumentException("اسم المستودع غير صالح."))
        }

        if (project.files.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("المجلد المحدد لا يحتوي على ملفات."))
        }

        val now = System.currentTimeMillis()
        val initialId = buildDao.insert(
            BuildRecordEntity(
                projectName = project.folderName,
                repoFullName = "${account.login}/$repoName",
                branch = "main",
                projectType = project.selectedType.name,
                signingMode = signingMode.name,
                buildVariant = variant.name,
                fileCount = project.files.size,
                runId = null,
                status = "uploading",
                conclusion = null,
                htmlUrl = "https://github.com/${account.login}/$repoName",
                artifactId = null,
                artifactName = null,
                localApkPath = null,
                apkSizeBytes = null,
                apkSha256 = null,
                errorMessage = null,
                createdAt = now,
                updatedAt = now
            )
        )

        runCatching {
            onProgress(UploadProgress("تجهيز مستودع GitHub الخاص…", 0, project.files.size + 3))
            val existingRepo = api.getRepo(account.login, repoName)
            val repo = if (existingRepo.isSuccessful && existingRepo.body() != null) {
                existingRepo.body()!!
            } else {
                val created = api.createRepo(CreateRepoRequest(name = repoName, private = true, autoInit = true))
                if (!created.isSuccessful || created.body() == null) {
                    throw IllegalStateException("تعذر إنشاء المستودع (رمز ${created.code()}). تأكد من تفعيل صلاحية repo و workflow.")
                }
                // Brief pause so GitHub initializes the default branch commit
                delay(1800)
                created.body()!!
            }

            val branch = repo.defaultBranch.ifBlank { "main" }
            val refResponse = api.getBranchRef(account.login, repo.name, branch)
            if (!refResponse.isSuccessful || refResponse.body() == null) {
                throw IllegalStateException("تعذر قراءة الفرع $branch (رمز ${refResponse.code()}).")
            }
            val latestCommitSha = refResponse.body()!!.refObject.sha
            val baseCommitRes = api.getCommit(account.login, repo.name, latestCommitSha)
            val baseTreeSha = baseCommitRes.body()?.tree?.sha

            // Collect all virtual text files to include in the atomic commit
            val generatedFiles = mutableMapOf<String, String>()
            val workflowYaml = WorkflowGenerator.generateWorkflow(
                type = project.selectedType,
                signingMode = signingMode,
                variant = variant,
                hasGradleWrapper = project.hasGradleWrapper,
                universalAbi = universalAbi
            )
            generatedFiles[WorkflowGenerator.WORKFLOW_PATH] = workflowYaml

            if (project.selectedType == ProjectType.WEB_WRAPPER) {
                generatedFiles.putAll(WorkflowGenerator.generateWebWrapperFiles(project.folderName, repo.name))
            } else if (project.selectedType == ProjectType.PYTHON_BUILDOZER && !project.hasBuildozerSpec) {
                generatedFiles["buildozer.spec"] = WorkflowGenerator.generateStarterBuildozerSpec(project.folderName, repo.name)
            }

            val totalEntries = project.files.size + generatedFiles.size + 2
            val treeEntries = mutableListOf<TreeEntryRequest>()
            var uploadedCount = 0

            // 1. Upload user project files as Git blobs
            for (file in project.files) {
                val targetPath = if (project.selectedType == ProjectType.WEB_WRAPPER) {
                    "app/src/main/assets/www/${file.relativePath}"
                } else {
                    file.relativePath
                }

                uploadedCount++
                onProgress(UploadProgress("رفع ${file.relativePath}", uploadedCount, totalEntries))

                val bytes = readBytesSafely(file.uri)
                    ?: throw IllegalStateException("تعذر قراءة الملف: ${file.relativePath}")
                val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                val blobRes = api.createBlob(account.login, repo.name, CreateBlobRequest(base64, "base64"))
                if (!blobRes.isSuccessful || blobRes.body() == null) {
                    throw IllegalStateException("فشل رفع الملف ${file.relativePath} (رمز ${blobRes.code()}).")
                }
                treeEntries.add(TreeEntryRequest(path = targetPath, sha = blobRes.body()!!.sha))
            }

            // 2. Upload generated workflow and wrapper files
            for ((path, text) in generatedFiles) {
                uploadedCount++
                onProgress(UploadProgress("تجهيز $path", uploadedCount, totalEntries))
                val base64 = Base64.encodeToString(text.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                val blobRes = api.createBlob(account.login, repo.name, CreateBlobRequest(base64, "base64"))
                if (!blobRes.isSuccessful || blobRes.body() == null) {
                    throw IllegalStateException("فشل إنشاء الملف $path (رمز ${blobRes.code()}).")
                }
                treeEntries.add(TreeEntryRequest(path = path, sha = blobRes.body()!!.sha))
            }

            // 3. Create single atomic tree + commit + update branch ref
            onProgress(UploadProgress("إنشاء Commit موحّد…", totalEntries - 1, totalEntries))
            val treeRes = api.createTree(
                account.login,
                repo.name,
                CreateTreeRequest(baseTree = baseTreeSha, tree = treeEntries)
            )
            if (!treeRes.isSuccessful || treeRes.body() == null) {
                throw IllegalStateException("فشل إنشاء شجرة الملفات (رمز ${treeRes.code()}).")
            }

            val commitRes = api.createCommit(
                account.login,
                repo.name,
                CreateCommitRequest(
                    message = "ApkForge: upload ${project.folderName} and build workflow",
                    tree = treeRes.body()!!.sha,
                    parents = listOf(latestCommitSha)
                )
            )
            if (!commitRes.isSuccessful || commitRes.body() == null) {
                throw IllegalStateException("فشل إنشاء Commit (رمز ${commitRes.code()}).")
            }

            val patchRefRes = api.updateBranchRef(
                account.login,
                repo.name,
                branch,
                UpdateRefRequest(sha = commitRes.body()!!.sha, force = false)
            )
            if (!patchRefRes.isSuccessful) {
                throw IllegalStateException("فشل تحديث الفرع $branch (رمز ${patchRefRes.code()}).")
            }

            // 4. Trigger workflow_dispatch explicitly if push hasn't queued it yet
            onProgress(UploadProgress("تشغيل GitHub Actions…", totalEntries, totalEntries))
            delay(1500)
            runCatching {
                api.dispatchWorkflow(
                    account.login,
                    repo.name,
                    WorkflowGenerator.WORKFLOW_FILE,
                    DispatchWorkflowRequest(ref = branch)
                )
            }

            delay(1500)
            val latestRun = api.getWorkflowRuns(account.login, repo.name, perPage = 5)
                .body()?.workflowRuns?.firstOrNull()

            buildDao.updateStatus(
                id = initialId,
                runId = latestRun?.id,
                status = latestRun?.status ?: "queued",
                conclusion = latestRun?.conclusion,
                htmlUrl = latestRun?.htmlUrl ?: repo.htmlUrl,
                artifactId = null,
                artifactName = null,
                errorMessage = null,
                updatedAt = System.currentTimeMillis()
            )

            buildDao.getById(initialId)!!
        }.onFailure { err ->
            buildDao.updateStatus(
                id = initialId,
                runId = null,
                status = "failure",
                conclusion = "failure",
                htmlUrl = "https://github.com/${account.login}/$repoName",
                artifactId = null,
                artifactName = null,
                errorMessage = err.message ?: "خطأ غير متوقع أثناء الرفع",
                updatedAt = System.currentTimeMillis()
            )
        }
    }

    suspend fun refreshBuildRecord(record: BuildRecordEntity): Result<RunLiveDetails> = withContext(Dispatchers.IO) {
        val parts = record.repoFullName.split("/")
        if (parts.size != 2) return@withContext Result.failure(IllegalArgumentException("اسم مستودع غير صالح."))
        val owner = parts[0]
        val repo = parts[1]

        runCatching {
            val runsRes = api.getWorkflowRuns(owner, repo, perPage = 5)
            if (!runsRes.isSuccessful) {
                throw IllegalStateException("تعذر جلب حالة البناء (رمز ${runsRes.code()}).")
            }
            val runs = runsRes.body()?.workflowRuns.orEmpty()
            val run = if (record.runId != null) {
                runs.firstOrNull { it.id == record.runId } ?: runs.firstOrNull()
            } else {
                runs.firstOrNull()
            } ?: throw IllegalStateException("لم يظهر تشغيل GitHub Actions بعد، حاول التحديث خلال لحظات.")

            val jobsRes = api.getRunJobs(owner, repo, run.id)
            val firstJob = jobsRes.body()?.jobs?.firstOrNull()
            val steps = firstJob?.steps?.map {
                BuildStepInfo(
                    number = it.number,
                    name = it.name,
                    status = it.status,
                    conclusion = it.conclusion
                )
            }.orEmpty()

            val artifactsRes = api.getRunArtifacts(owner, repo, run.id)
            val artifacts = artifactsRes.body()?.artifacts?.map {
                ArtifactInfo(
                    id = it.id,
                    name = it.name,
                    sizeInBytes = it.sizeInBytes,
                    expired = it.expired
                )
            }.orEmpty()
            val bestArtifact = artifacts.firstOrNull { !it.expired }

            buildDao.updateStatus(
                id = record.id,
                runId = run.id,
                status = run.status,
                conclusion = run.conclusion,
                htmlUrl = run.htmlUrl ?: record.htmlUrl,
                artifactId = bestArtifact?.id,
                artifactName = bestArtifact?.name,
                errorMessage = if (run.conclusion == "failure") "فشل البناء — راجع السجل المباشر لمعرفة السبب." else null,
                updatedAt = System.currentTimeMillis()
            )

            RunLiveDetails(
                runId = run.id,
                status = run.status,
                conclusion = run.conclusion,
                htmlUrl = run.htmlUrl,
                jobId = firstJob?.id,
                steps = steps,
                artifacts = artifacts,
                updatedAt = run.updatedAt
            )
        }
    }

    suspend fun fetchJobLogs(record: BuildRecordEntity, jobId: Long): Result<String> = withContext(Dispatchers.IO) {
        val parts = record.repoFullName.split("/")
        if (parts.size != 2) return@withContext Result.failure(IllegalArgumentException("اسم مستودع غير صالح."))

        runCatching {
            val res = api.downloadJobLogs(parts[0], parts[1], jobId)
            if (!res.isSuccessful || res.body() == null) {
                throw IllegalStateException("تعذر تحميل السجلات (رمز ${res.code()}). قد تكون غير متاحة أثناء البناء.")
            }
            val text = res.body()!!.byteStream().bufferedReader(Charsets.UTF_8).use { reader ->
                val sb = StringBuilder()
                val buf = CharArray(4096)
                var total = 0
                while (total < MAX_LOG_CHARS) {
                    val read = reader.read(buf)
                    if (read <= 0) break
                    sb.append(buf, 0, read)
                    total += read
                }
                sb.toString()
            }
            if (text.length > MAX_LOG_DISPLAY_CHARS) {
                "… (تم عرض آخر $MAX_LOG_DISPLAY_CHARS حرفًا) …\n" + text.takeLast(MAX_LOG_DISPLAY_CHARS)
            } else {
                text
            }
        }
    }

    /**
     * Downloads the signed APK artifact ZIP, extracts the APK safely (Zip Slip + size cap),
     * verifies it is non-empty, computes real SHA-256 checksum, and persists metadata.
     */
    suspend fun downloadAndVerifyArtifact(
        record: BuildRecordEntity,
        artifactId: Long
    ): Result<File> = withContext(Dispatchers.IO) {
        val parts = record.repoFullName.split("/")
        if (parts.size != 2) return@withContext Result.failure(IllegalArgumentException("اسم مستودع غير صالح."))

        runCatching {
            val res = api.downloadArtifactZip(parts[0], parts[1], artifactId)
            if (!res.isSuccessful || res.body() == null) {
                throw IllegalStateException("فشل تنزيل الحزمة (رمز ${res.code()}).")
            }

            val apksDir = File(context.filesDir, "apks").apply { mkdirs() }
            val extractDir = File(apksDir, "run_${record.id}").apply {
                if (exists()) deleteRecursively()
                mkdirs()
            }

            val extractedApk = res.body()!!.byteStream().use { input ->
                extractApkSafely(input, extractDir)
            } ?: throw IllegalStateException("لم يُعثر على ملف .apk داخل الحزمة المنزلة.")

            val safeName = "${GitHubClient.sanitizeRepoName(record.projectName)}-${record.id}.apk"
            val finalApk = File(apksDir, safeName)
            if (finalApk.exists()) finalApk.delete()
            extractedApk.copyTo(finalApk, overwrite = true)
            extractDir.deleteRecursively()

            val sha256 = computeSha256(finalApk)
            buildDao.updateDownloadedApk(
                id = record.id,
                localApkPath = finalApk.absolutePath,
                apkSizeBytes = finalApk.length(),
                apkSha256 = sha256,
                updatedAt = System.currentTimeMillis()
            )
            finalApk
        }
    }

    suspend fun saveApkToDownloads(apkFile: File): Result<String> = withContext(Dispatchers.IO) {
        if (!apkFile.exists()) return@withContext Result.failure(IllegalStateException("ملف APK غير موجود محليًا."))
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, apkFile.name)
                    put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/ApkForge")
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("تعذر إنشاء ملف في التنزيلات.")
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    apkFile.inputStream().use { it.copyTo(out) }
                } ?: throw IllegalStateException("تعذر الكتابة إلى مجلد التنزيلات.")
                "Downloads/ApkForge/${apkFile.name}"
            } else {
                apkFile.absolutePath
            }
        }
    }

    suspend fun deleteRecord(record: BuildRecordEntity) = withContext(Dispatchers.IO) {
        record.localApkPath?.let { path ->
            runCatching { File(path).delete() }
        }
        buildDao.deleteById(record.id)
    }

    private fun readBytesSafely(uri: android.net.Uri): ByteArray? {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                input.readBytes()
            }
        }.getOrNull()
    }

    /**
     * Hardened Zip extractor that blocks Zip Slip path traversal and enforces a max extracted byte limit.
     */
    private fun extractApkSafely(input: InputStream, targetDir: File): File? {
        val canonicalBase = targetDir.canonicalFile.path + File.separator
        var totalExtracted = 0L
        var entriesCount = 0
        var firstApk: File? = null

        ZipInputStream(BufferedInputStream(input)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                entriesCount++
                if (entriesCount > MAX_ZIP_ENTRIES) {
                    throw IllegalStateException("تجاوز عدد الملفات داخل الحزمة الحد المسموح.")
                }
                if (entry.isDirectory) {
                    zis.closeEntry()
                    continue
                }
                val destFile = File(targetDir, entry.name)
                val canonicalDest = destFile.canonicalFile.path
                if (!canonicalDest.startsWith(canonicalBase)) {
                    throw SecurityException("تم رفض مسار ملف غير آمن داخل الأرشيف.")
                }

                if (destFile.extension.equals("apk", ignoreCase = true)) {
                    destFile.parentFile?.mkdirs()
                    FileOutputStream(destFile).use { fos ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val read = zis.read(buffer)
                            if (read <= 0) break
                            totalExtracted += read
                            if (totalExtracted > MAX_EXTRACTED_BYTES) {
                                throw IllegalStateException("حجم ملف APK يتجاوز الحد الآمن.")
                            }
                            fos.write(buffer, 0, read)
                        }
                    }
                    if (firstApk == null) firstApk = destFile
                }
                zis.closeEntry()
            }
        }
        return firstApk
    }

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { fis ->
            val buf = ByteArray(8192)
            while (true) {
                val read = fis.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val MAX_LOG_CHARS = 120_000
        private const val MAX_LOG_DISPLAY_CHARS = 18_000
        private const val MAX_ZIP_ENTRIES = 64
        private const val MAX_EXTRACTED_BYTES = 300L * 1024L * 1024L // 300 MB
    }
}
