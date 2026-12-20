package com.example.data.scanner

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.example.data.model.ProjectType
import com.example.data.model.ScannedFile
import com.example.data.model.ScannedProject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Scans a user-selected directory via Storage Access Framework (DocumentsContract)
 * without requiring broad storage permissions.
 */
class ProjectScanner(private val context: Context) {

    suspend fun scanFolder(treeUri: Uri): ScannedProject = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val folderName = queryDisplayName(resolver, DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId))
            ?: "project"

        val collectedFiles = mutableListOf<ScannedFile>()
        var skipped = 0
        var totalBytes = 0L

        fun traverse(parentDocId: String, prefix: String) {
            if (collectedFiles.size >= MAX_FILES) return
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE
            )

            resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)

                while (cursor.moveToNext() && collectedFiles.size < MAX_FILES) {
                    val docId = cursor.getString(idCol) ?: continue
                    val name = cursor.getString(nameCol) ?: continue
                    val mime = if (mimeCol >= 0) cursor.getString(mimeCol) else null
                    val size = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else 0L

                    // Reject unsafe relative names
                    if (name == "." || name == ".." || name.contains("/") || name.contains("\\")) {
                        skipped++
                        continue
                    }

                    val relPath = if (prefix.isEmpty()) name else "$prefix/$name"
                    val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR

                    if (isDir) {
                        if (name.lowercase() in IGNORED_DIRS) {
                            skipped++
                            continue
                        }
                        traverse(docId, relPath)
                    } else {
                        if (size > MAX_SINGLE_FILE_BYTES || totalBytes + size > MAX_TOTAL_BYTES) {
                            skipped++
                            continue
                        }
                        val lower = name.lowercase()
                        if (lower.endsWith(".apk") || lower.endsWith(".aab") || lower == ".ds_store" || lower == "local.properties") {
                            skipped++
                            continue
                        }
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        collectedFiles.add(
                            ScannedFile(
                                relativePath = relPath,
                                uri = docUri,
                                sizeBytes = size,
                                mimeType = mime
                            )
                        )
                        totalBytes += size
                    }
                }
            }
        }

        traverse(rootDocId, "")

        val pathsLower = collectedFiles.map { it.relativePath.lowercase() }.toSet()
        val hasPubspec = pathsLower.any { it == "pubspec.yaml" || it.endsWith("/pubspec.yaml") }
        val hasGradleKts = pathsLower.any { it.endsWith("build.gradle.kts") }
        val hasGradleGroovy = pathsLower.any { it.endsWith("build.gradle") }
        val hasManifest = pathsLower.any { it.endsWith("androidmanifest.xml") }
        val hasGradleWrapper = pathsLower.any { it == "gradlew" || it.endsWith("/gradlew") }
        val hasBuildozerSpec = pathsLower.any { it == "buildozer.spec" || it.endsWith("/buildozer.spec") }
        val hasCmake = pathsLower.any { it.endsWith("cmakelists.txt") }
        val hasCpp = pathsLower.any { it.endsWith(".cpp") || it.endsWith(".cc") || it.endsWith(".cxx") || it.endsWith(".c") }
        val hasPy = pathsLower.any { it.endsWith(".py") }
        val hasKt = pathsLower.any { it.endsWith(".kt") || it.endsWith(".kts") }
        val hasJava = pathsLower.any { it.endsWith(".java") }
        val hasIndexHtml = pathsLower.any { it == "index.html" || it.endsWith("/index.html") }

        val detectedType = when {
            hasPubspec -> ProjectType.FLUTTER
            (hasGradleKts || hasGradleGroovy) && hasCmake && hasCpp -> ProjectType.CPP_NATIVE
            hasGradleKts && (hasKt || hasManifest) -> ProjectType.ANDROID_KOTLIN
            hasGradleGroovy && (hasJava || hasManifest) -> ProjectType.ANDROID_JAVA
            hasGradleKts -> ProjectType.ANDROID_KOTLIN
            hasGradleGroovy -> ProjectType.ANDROID_JAVA
            hasBuildozerSpec || (hasPy && !hasIndexHtml) -> ProjectType.PYTHON_BUILDOZER
            hasIndexHtml -> ProjectType.WEB_WRAPPER
            hasCmake || hasCpp -> ProjectType.CPP_NATIVE
            else -> ProjectType.UNKNOWN
        }

        val warnings = mutableListOf<String>()
        if (collectedFiles.isEmpty()) {
            warnings.add("لم يتم العثور على ملفات قابلة للرفع داخل هذا المجلد.")
        }
        if (collectedFiles.size >= MAX_FILES) {
            warnings.add("تم تحديد حد أقصى قدره $MAX_FILES ملفًا للرفع السريع.")
        }
        if (skipped > 0) {
            warnings.add("تم تجاهل $skipped عنصرًا غير لازم (مثل build/.git/ملفات كبيرة).")
        }
        if ((detectedType == ProjectType.ANDROID_KOTLIN || detectedType == ProjectType.ANDROID_JAVA) && !hasManifest) {
            warnings.add("لم يُعثر على AndroidManifest.xml — تأكد أن المجلد هو جذر مشروع Android.")
        }
        if ((detectedType == ProjectType.ANDROID_KOTLIN || detectedType == ProjectType.ANDROID_JAVA) && !hasGradleWrapper) {
            warnings.add("ملف gradlew غير موجود؛ سيستخدم البناء Gradle المثبّت على الخادم تلقائيًا.")
        }
        if (detectedType == ProjectType.PYTHON_BUILDOZER && !hasBuildozerSpec) {
            warnings.add("ملف buildozer.spec غير موجود؛ سيتم إنشاء ملف إعداد مبدئي تلقائيًا.")
        }

        val keyFiles = collectedFiles
            .map { it.relativePath }
            .filter { path ->
                val l = path.lowercase()
                l.endsWith("build.gradle.kts") ||
                    l.endsWith("build.gradle") ||
                    l.endsWith("settings.gradle.kts") ||
                    l.endsWith("settings.gradle") ||
                    l.endsWith("androidmanifest.xml") ||
                    l.endsWith("pubspec.yaml") ||
                    l.endsWith("buildozer.spec") ||
                    l.endsWith("cmakelists.txt") ||
                    l.endsWith("index.html") ||
                    l.endsWith("main.py") ||
                    l.endsWith("main.dart") ||
                    l.endsWith("mainactivity.kt") ||
                    l.endsWith("mainactivity.java")
            }
            .take(8)

        ScannedProject(
            folderName = folderName,
            treeUri = treeUri,
            detectedType = detectedType,
            selectedType = detectedType,
            files = collectedFiles,
            totalSizeBytes = totalBytes,
            skippedCount = skipped,
            warnings = warnings,
            hasGradleWrapper = hasGradleWrapper,
            hasBuildozerSpec = hasBuildozerSpec,
            hasAndroidManifest = hasManifest,
            keyFilesFound = keyFiles
        )
    }

    private fun queryDisplayName(resolver: ContentResolver, uri: Uri): String? {
        return runCatching {
            resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    companion object {
        const val MAX_FILES = 180
        const val MAX_SINGLE_FILE_BYTES = 8L * 1024L * 1024L // 8 MB
        const val MAX_TOTAL_BYTES = 35L * 1024L * 1024L // 35 MB

        private val IGNORED_DIRS = setOf(
            ".git",
            ".gradle",
            ".idea",
            ".dart_tool",
            "build",
            "node_modules",
            "__pycache__",
            ".venv",
            "venv",
            ".kotlin",
            "captures"
        )
    }
}
