package com.example.data.remote

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class GitHubUserDto(
    val login: String,
    val name: String? = null,
    @Json(name = "avatar_url") val avatarUrl: String? = null
)

@JsonClass(generateAdapter = true)
data class CreateRepoRequest(
    val name: String,
    val description: String = "Cloud APK build managed by ApkForge",
    val private: Boolean = true,
    @Json(name = "auto_init") val autoInit: Boolean = true
)

@JsonClass(generateAdapter = true)
data class RepoDto(
    val id: Long,
    val name: String,
    @Json(name = "full_name") val fullName: String,
    @Json(name = "default_branch") val defaultBranch: String = "main",
    @Json(name = "html_url") val htmlUrl: String? = null,
    val private: Boolean = true
)

@JsonClass(generateAdapter = true)
data class GitRefDto(
    val ref: String,
    @Json(name = "object") val refObject: GitObjectDto
)

@JsonClass(generateAdapter = true)
data class GitObjectDto(
    val sha: String
)

@JsonClass(generateAdapter = true)
data class GitCommitDetailDto(
    val sha: String,
    val tree: GitObjectDto
)

@JsonClass(generateAdapter = true)
data class CreateBlobRequest(
    val content: String,
    val encoding: String = "base64"
)

@JsonClass(generateAdapter = true)
data class CreateBlobResponse(
    val sha: String
)

@JsonClass(generateAdapter = true)
data class TreeEntryRequest(
    val path: String,
    val mode: String = "100644",
    val type: String = "blob",
    val sha: String
)

@JsonClass(generateAdapter = true)
data class CreateTreeRequest(
    @Json(name = "base_tree") val baseTree: String? = null,
    val tree: List<TreeEntryRequest>
)

@JsonClass(generateAdapter = true)
data class CreateTreeResponse(
    val sha: String
)

@JsonClass(generateAdapter = true)
data class CreateCommitRequest(
    val message: String,
    val tree: String,
    val parents: List<String>
)

@JsonClass(generateAdapter = true)
data class CreateCommitResponse(
    val sha: String
)

@JsonClass(generateAdapter = true)
data class UpdateRefRequest(
    val sha: String,
    val force: Boolean = false
)

@JsonClass(generateAdapter = true)
data class DispatchWorkflowRequest(
    val ref: String
)

@JsonClass(generateAdapter = true)
data class WorkflowRunsResponse(
    @Json(name = "total_count") val totalCount: Int,
    @Json(name = "workflow_runs") val workflowRuns: List<WorkflowRunDto>
)

@JsonClass(generateAdapter = true)
data class WorkflowRunDto(
    val id: Long,
    val name: String? = null,
    val status: String,
    val conclusion: String? = null,
    @Json(name = "html_url") val htmlUrl: String? = null,
    @Json(name = "head_branch") val headBranch: String? = null,
    @Json(name = "updated_at") val updatedAt: String? = null,
    @Json(name = "created_at") val createdAt: String? = null
)

@JsonClass(generateAdapter = true)
data class WorkflowJobsResponse(
    @Json(name = "total_count") val totalCount: Int,
    val jobs: List<WorkflowJobDto>
)

@JsonClass(generateAdapter = true)
data class WorkflowJobDto(
    val id: Long,
    val name: String,
    val status: String,
    val conclusion: String? = null,
    val steps: List<WorkflowStepDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class WorkflowStepDto(
    val name: String,
    val status: String,
    val conclusion: String? = null,
    val number: Int
)

@JsonClass(generateAdapter = true)
data class ArtifactsResponse(
    @Json(name = "total_count") val totalCount: Int,
    val artifacts: List<ArtifactDto>
)

@JsonClass(generateAdapter = true)
data class ArtifactDto(
    val id: Long,
    val name: String,
    @Json(name = "size_in_bytes") val sizeInBytes: Long,
    val expired: Boolean = false
)
