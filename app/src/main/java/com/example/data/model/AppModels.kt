package com.example.data.model

import android.net.Uri

enum class ProjectType(
    val displayNameAr: String,
    val badge: String,
    val techHint: String
) {
    ANDROID_KOTLIN(
        displayNameAr = "Android (Kotlin / Gradle)",
        badge = "KT",
        techHint = "Gradle + JDK 17 + apksigner"
    ),
    ANDROID_JAVA(
        displayNameAr = "Android (Java / Gradle)",
        badge = "JV",
        techHint = "Gradle + JDK 17 + apksigner"
    ),
    FLUTTER(
        displayNameAr = "Flutter (Dart)",
        badge = "FL",
        techHint = "Flutter Stable + Android SDK + apksigner"
    ),
    CPP_NATIVE(
        displayNameAr = "C++ / Android NDK",
        badge = "C++",
        techHint = "CMake + NDK + Gradle Universal ABI"
    ),
    PYTHON_BUILDOZER(
        displayNameAr = "Python (Buildozer / Kivy)",
        badge = "PY",
        techHint = "Python 3.11 + Buildozer + apksigner"
    ),
    WEB_WRAPPER(
        displayNameAr = "تطبيق ويب (HTML / CSS / JS)",
        badge = "WEB",
        techHint = "غلاف Android WebView تلقائي + apksigner"
    ),
    UNKNOWN(
        displayNameAr = "مشروع عام (اختر القالب)",
        badge = "?",
        techHint = "حدد نوع البناء المناسب يدويًا"
    )
}

enum class SigningMode {
    AUTO_EPHEMERAL_KEYSTORE,
    GITHUB_SECRETS
}

enum class BuildVariant(val label: String) {
    DEBUG("debug"),
    RELEASE("release")
}

data class ScannedFile(
    val relativePath: String,
    val uri: Uri,
    val sizeBytes: Long,
    val mimeType: String?
)

data class ScannedProject(
    val folderName: String,
    val treeUri: Uri,
    val detectedType: ProjectType,
    val selectedType: ProjectType,
    val files: List<ScannedFile>,
    val totalSizeBytes: Long,
    val skippedCount: Int,
    val warnings: List<String>,
    val hasGradleWrapper: Boolean,
    val hasBuildozerSpec: Boolean,
    val hasAndroidManifest: Boolean,
    val keyFilesFound: List<String>
)

data class GitHubAccount(
    val login: String,
    val displayName: String,
    val avatarUrl: String?,
    val scopes: List<String>
)

data class BuildStepInfo(
    val number: Int,
    val name: String,
    val status: String,
    val conclusion: String?
)

data class ArtifactInfo(
    val id: Long,
    val name: String,
    val sizeInBytes: Long,
    val expired: Boolean
)

data class RunLiveDetails(
    val runId: Long,
    val status: String,
    val conclusion: String?,
    val htmlUrl: String?,
    val jobId: Long?,
    val steps: List<BuildStepInfo>,
    val artifacts: List<ArtifactInfo>,
    val updatedAt: String?
)

data class UploadProgress(
    val phaseLabel: String,
    val current: Int,
    val total: Int
)

fun formatByteSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format("%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format("%.2f MB", mb)
}
