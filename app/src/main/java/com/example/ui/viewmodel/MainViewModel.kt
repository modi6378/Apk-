package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.local.BuildRecordEntity
import com.example.data.model.BuildVariant
import com.example.data.model.GitHubAccount
import com.example.data.model.ProjectType
import com.example.data.model.RunLiveDetails
import com.example.data.model.ScannedProject
import com.example.data.model.SigningMode
import com.example.data.model.UploadProgress
import com.example.data.remote.GitHubClient
import com.example.data.repository.ApkForgeRepository
import com.example.data.scanner.ProjectScanner
import com.example.data.security.SecureTokenStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AppTab {
    STUDIO, RUNS, WORKFLOWS, ACCOUNT
}

data class MainUiState(
    val activeTab: AppTab = AppTab.STUDIO,
    val account: GitHubAccount? = null,
    val isConnectingAccount: Boolean = false,
    val accountError: String? = null,

    val isScanningFolder: Boolean = false,
    val scannedProject: ScannedProject? = null,
    val repoNameInput: String = "",
    val signingMode: SigningMode = SigningMode.AUTO_EPHEMERAL_KEYSTORE,
    val buildVariant: BuildVariant = BuildVariant.RELEASE,
    val universalAbi: Boolean = true,

    val isUploading: Boolean = false,
    val uploadProgress: UploadProgress? = null,

    val buildHistory: List<BuildRecordEntity> = emptyList(),
    val selectedRecordId: Long? = null,
    val liveDetailsMap: Map<Long, RunLiveDetails> = emptyMap(),
    val isRefreshingRun: Boolean = false,

    val activeLogsRecordId: Long? = null,
    val activeLogsText: String? = null,
    val isLoadingLogs: Boolean = false,

    val downloadingRecordId: Long? = null,
    val snackbarMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val tokenStore = SecureTokenStore(application)
    private val db = AppDatabase.getInstance(application)
    private val repository = ApkForgeRepository(application, tokenStore, db.buildRecordDao())
    private val scanner = ProjectScanner(application)

    private val _uiState = MutableStateFlow(
        MainUiState(account = repository.getCachedAccount())
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var pollingJob: Job? = null

    init {
        viewModelScope.launch {
            repository.buildHistory.collect { records ->
                _uiState.update { state ->
                    val selected = state.selectedRecordId
                        ?.takeIf { id -> records.any { it.id == id } }
                        ?: records.firstOrNull()?.id
                    state.copy(buildHistory = records, selectedRecordId = selected)
                }
                ensurePollingIfNeeded(records)
            }
        }
    }

    fun selectTab(tab: AppTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun showMessage(msg: String) {
        _uiState.update { it.copy(snackbarMessage = msg) }
    }

    fun connectGitHub(token: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isConnectingAccount = true, accountError = null) }
            val result = repository.connectGitHubToken(token)
            result.onSuccess { account ->
                _uiState.update {
                    it.copy(
                        account = account,
                        isConnectingAccount = false,
                        accountError = null,
                        snackbarMessage = "تم ربط حساب GitHub: @${account.login}"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isConnectingAccount = false,
                        accountError = err.message ?: "تعذر التحقق من الرمز"
                    )
                }
            }
        }
    }

    fun disconnectGitHub() {
        repository.disconnectAccount()
        _uiState.update {
            it.copy(
                account = null,
                accountError = null,
                snackbarMessage = "تم فصل الحساب وحذف الرمز المشفّر."
            )
        }
    }

    fun scanFolderUri(treeUri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanningFolder = true) }
            runCatching { scanner.scanFolder(treeUri) }
                .onSuccess { project ->
                    _uiState.update {
                        it.copy(
                            isScanningFolder = false,
                            scannedProject = project,
                            repoNameInput = GitHubClient.sanitizeRepoName(project.folderName),
                            snackbarMessage = "تم فحص ${project.files.size} ملفًا — ${project.detectedType.displayNameAr}"
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isScanningFolder = false,
                            snackbarMessage = "تعذر فحص المجلد: ${err.message ?: "خطأ غير معروف"}"
                        )
                    }
                }
        }
    }

    fun updateProjectType(type: ProjectType) {
        _uiState.update { state ->
            val updated = state.scannedProject?.copy(selectedType = type)
            state.copy(scannedProject = updated)
        }
    }

    fun updateRepoName(name: String) {
        _uiState.update { it.copy(repoNameInput = name) }
    }

    fun updateSigningMode(mode: SigningMode) {
        _uiState.update { it.copy(signingMode = mode) }
    }

    fun updateBuildVariant(variant: BuildVariant) {
        _uiState.update { it.copy(buildVariant = variant) }
    }

    fun updateUniversalAbi(enabled: Boolean) {
        _uiState.update { it.copy(universalAbi = enabled) }
    }

    fun startCloudBuild() {
        val state = _uiState.value
        val project = state.scannedProject ?: run {
            showMessage("اختر مجلد المشروع أولاً.")
            return
        }
        if (state.account == null) {
            _uiState.update {
                it.copy(
                    activeTab = AppTab.ACCOUNT,
                    snackbarMessage = "يرجى ربط حساب GitHub أولاً لبدء البناء."
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isUploading = true,
                    uploadProgress = UploadProgress("بدء التجهيز…", 0, 1)
                )
            }
            val result = repository.uploadAndTriggerBuild(
                project = project,
                repoNameRaw = state.repoNameInput.ifBlank { project.folderName },
                signingMode = state.signingMode,
                variant = state.buildVariant,
                universalAbi = state.universalAbi
            ) { progress ->
                _uiState.update { it.copy(uploadProgress = progress) }
            }

            result.onSuccess { record ->
                _uiState.update {
                    it.copy(
                        isUploading = false,
                        uploadProgress = null,
                        selectedRecordId = record.id,
                        activeTab = AppTab.RUNS,
                        snackbarMessage = "تم رفع المشروع وتشغيل البناء على GitHub Actions!"
                    )
                }
                refreshRecord(record)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isUploading = false,
                        uploadProgress = null,
                        snackbarMessage = err.message ?: "تعذر رفع المشروع"
                    )
                }
            }
        }
    }

    fun selectBuildRecord(record: BuildRecordEntity) {
        _uiState.update {
            it.copy(
                selectedRecordId = record.id,
                activeLogsRecordId = if (it.activeLogsRecordId == record.id) it.activeLogsRecordId else null,
                activeLogsText = if (it.activeLogsRecordId == record.id) it.activeLogsText else null
            )
        }
        refreshRecord(record)
    }

    fun refreshRecord(record: BuildRecordEntity) {
        if (_uiState.value.account == null) {
            showMessage("يرجى ربط حساب GitHub لتحديث الحالة.")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshingRun = true) }
            val result = repository.refreshBuildRecord(record)
            result.onSuccess { details ->
                _uiState.update { state ->
                    state.copy(
                        isRefreshingRun = false,
                        liveDetailsMap = state.liveDetailsMap + (record.id to details)
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isRefreshingRun = false,
                        snackbarMessage = err.message ?: "تعذر تحديث حالة البناء"
                    )
                }
            }
        }
    }

    fun loadLogs(record: BuildRecordEntity) {
        val jobId = _uiState.value.liveDetailsMap[record.id]?.jobId
        if (jobId == null) {
            showMessage("حدّث حالة البناء أولاً لجلب معرف المهمة.")
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoadingLogs = true,
                    activeLogsRecordId = record.id,
                    activeLogsText = null
                )
            }
            val result = repository.fetchJobLogs(record, jobId)
            result.onSuccess { text ->
                _uiState.update {
                    it.copy(isLoadingLogs = false, activeLogsText = text)
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingLogs = false,
                        activeLogsText = "Error: ${err.message ?: "Logs unavailable"}"
                    )
                }
            }
        }
    }

    fun downloadArtifact(record: BuildRecordEntity) {
        val artifactId = record.artifactId
            ?: _uiState.value.liveDetailsMap[record.id]?.artifacts?.firstOrNull { !it.expired }?.id
        if (artifactId == null) {
            showMessage("لا توجد حزمة APK جاهزة للتنزيل بعد.")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(downloadingRecordId = record.id) }
            val result = repository.downloadAndVerifyArtifact(record, artifactId)
            result.onSuccess { file ->
                _uiState.update {
                    it.copy(
                        downloadingRecordId = null,
                        snackbarMessage = "تم تنزيل APK وفحصه بنجاح: ${file.name}"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        downloadingRecordId = null,
                        snackbarMessage = err.message ?: "فشل تنزيل الحزمة"
                    )
                }
            }
        }
    }

    fun saveToDownloads(record: BuildRecordEntity) {
        val path = record.localApkPath ?: return
        viewModelScope.launch {
            val result = repository.saveApkToDownloads(java.io.File(path))
            result.onSuccess { location ->
                showMessage("تم حفظ الملف في: $location")
            }.onFailure { err ->
                showMessage(err.message ?: "تعذر الحفظ في التنزيلات")
            }
        }
    }

    fun deleteBuildRecord(record: BuildRecordEntity) {
        viewModelScope.launch {
            repository.deleteRecord(record)
            showMessage("تم حذف السجل المحلي.")
        }
    }

    private fun ensurePollingIfNeeded(records: List<BuildRecordEntity>) {
        val active = records.filter {
            it.status == "queued" || it.status == "in_progress" || it.status == "waiting"
        }
        if (active.isEmpty() || _uiState.value.account == null) {
            pollingJob?.cancel()
            pollingJob = null
            return
        }
        if (pollingJob?.isActive == true) return

        pollingJob = viewModelScope.launch {
            while (true) {
                delay(12_000)
                val currentActive = _uiState.value.buildHistory.filter {
                    it.status == "queued" || it.status == "in_progress" || it.status == "waiting"
                }
                if (currentActive.isEmpty() || _uiState.value.account == null) break
                currentActive.take(2).forEach { rec ->
                    val res = repository.refreshBuildRecord(rec)
                    res.onSuccess { details ->
                        _uiState.update { state ->
                            state.copy(liveDetailsMap = state.liveDetailsMap + (rec.id to details))
                        }
                    }
                }
            }
        }
    }
}
