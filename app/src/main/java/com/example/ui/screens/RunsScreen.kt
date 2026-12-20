package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.BuildRecordEntity
import com.example.data.model.ProjectType
import com.example.data.model.RunLiveDetails
import com.example.data.model.formatByteSize
import com.example.ui.components.BuildStatusPill
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.ProjectBadge
import com.example.ui.components.StepTimelineRow
import com.example.ui.components.TerminalCodeCard
import com.example.ui.components.copyToClipboard
import com.example.ui.components.openHttpsUrl
import com.example.ui.components.shareApkFile
import com.example.ui.theme.CodeTextStyle
import com.example.ui.viewmodel.MainUiState
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun RunsScreen(
    state: MainUiState,
    onSelectRecord: (BuildRecordEntity) -> Unit,
    onRefreshRecord: (BuildRecordEntity) -> Unit,
    onLoadLogs: (BuildRecordEntity) -> Unit,
    onDownloadArtifact: (BuildRecordEntity) -> Unit,
    onSaveToDownloads: (BuildRecordEntity) -> Unit,
    onDeleteRecord: (BuildRecordEntity) -> Unit,
    onGoToStudio: () -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (state.buildHistory.isEmpty()) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier
                .fillMaxSize()
                .padding(20.dp)
        ) {
            EmptyStateCard(
                icon = Icons.Outlined.Build,
                title = stringResource(R.string.runs_empty_title),
                subtitle = stringResource(R.string.runs_empty_subtitle),
                action = {
                    Button(
                        onClick = onGoToStudio,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.testTag("runs_empty_go_studio")
                    ) {
                        Icon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.studio_pick_folder))
                    }
                }
            )
        }
        return
    }

    val selected = state.buildHistory.firstOrNull { it.id == state.selectedRecordId }
        ?: state.buildHistory.first()

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isWide = maxWidth >= 760.dp

        if (isWide) {
            // Canonical List-Detail layout on tablets / expanded displays
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .weight(0.42f)
                        .fillMaxHeight()
                ) {
                    item {
                        Text(
                            text = stringResource(R.string.runs_title),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                    }
                    items(state.buildHistory, key = { it.id }) { record ->
                        RunListItemCard(
                            record = record,
                            selected = record.id == selected.id,
                            onClick = { onSelectRecord(record) }
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(0.58f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                ) {
                    RunDetailPanel(
                        record = selected,
                        liveDetails = state.liveDetailsMap[selected.id],
                        isRefreshing = state.isRefreshingRun,
                        isDownloading = state.downloadingRecordId == selected.id,
                        logsText = if (state.activeLogsRecordId == selected.id) state.activeLogsText else null,
                        isLoadingLogs = state.isLoadingLogs && state.activeLogsRecordId == selected.id,
                        onRefresh = { onRefreshRecord(selected) },
                        onLoadLogs = { onLoadLogs(selected) },
                        onDownload = { onDownloadArtifact(selected) },
                        onSaveToDownloads = { onSaveToDownloads(selected) },
                        onDelete = { onDeleteRecord(selected) },
                        onMessage = onMessage
                    )
                }
            }
        } else {
            // Single-column handheld layout
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                item {
                    Text(
                        text = stringResource(R.string.runs_title),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                }

                items(state.buildHistory, key = { it.id }) { record ->
                    RunListItemCard(
                        record = record,
                        selected = record.id == selected.id,
                        onClick = { onSelectRecord(record) }
                    )
                }

                item {
                    Spacer(Modifier.height(4.dp))
                    RunDetailPanel(
                        record = selected,
                        liveDetails = state.liveDetailsMap[selected.id],
                        isRefreshing = state.isRefreshingRun,
                        isDownloading = state.downloadingRecordId == selected.id,
                        logsText = if (state.activeLogsRecordId == selected.id) state.activeLogsText else null,
                        isLoadingLogs = state.isLoadingLogs && state.activeLogsRecordId == selected.id,
                        onRefresh = { onRefreshRecord(selected) },
                        onLoadLogs = { onLoadLogs(selected) },
                        onDownload = { onDownloadArtifact(selected) },
                        onSaveToDownloads = { onSaveToDownloads(selected) },
                        onDelete = { onDeleteRecord(selected) },
                        onMessage = onMessage
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun RunListItemCard(
    record: BuildRecordEntity,
    selected: Boolean,
    onClick: () -> Unit
) {
    val typeBadge = runCatching { ProjectType.valueOf(record.projectType).badge }.getOrDefault("APK")
    val formattedTime = formatTimestamp(record.createdAt)

    Surface(
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
        else MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("build_run_card_${record.id}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            ProjectBadge(badge = typeBadge)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = record.projectName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = record.repoFullName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "$formattedTime · ${record.fileCount} ملف",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            BuildStatusPill(status = record.status, conclusion = record.conclusion)
        }
    }
}

@Composable
private fun RunDetailPanel(
    record: BuildRecordEntity,
    liveDetails: RunLiveDetails?,
    isRefreshing: Boolean,
    isDownloading: Boolean,
    logsText: String?,
    isLoadingLogs: Boolean,
    onRefresh: () -> Unit,
    onLoadLogs: () -> Unit,
    onDownload: () -> Unit,
    onSaveToDownloads: () -> Unit,
    onDelete: () -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val copiedMsg = stringResource(R.string.action_copied)

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.padding(18.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = record.projectName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = "${record.repoFullName} · ${record.buildVariant.lowercase()}",
                            style = CodeTextStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = onRefresh,
                    enabled = !isRefreshing,
                    modifier = Modifier.testTag("refresh_run_button")
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.action_refresh),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BuildStatusPill(status = record.status, conclusion = record.conclusion)
                record.htmlUrl?.let { url ->
                    OutlinedButton(
                        onClick = { openHttpsUrl(context, url) },
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_open_github), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            if (!record.errorMessage.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = record.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // Artifact & Download / Verify Card
            val hasArtifact = record.artifactId != null ||
                (liveDetails?.artifacts?.any { !it.expired } == true)
            val localFile = record.localApkPath?.let { File(it) }?.takeIf { it.exists() }

            if (hasArtifact || localFile != null) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.VerifiedUser,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = stringResource(R.string.runs_artifact_ready),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        if (localFile != null) {
                            Text(
                                text = "${localFile.name} · ${formatByteSize(record.apkSizeBytes ?: localFile.length())}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (!record.apkSha256.isNullOrBlank()) {
                                TerminalCodeCard(
                                    title = "SHA-256",
                                    content = record.apkSha256,
                                    onCopy = {
                                        copyToClipboard(context, "SHA-256", record.apkSha256)
                                        onMessage(copiedMsg)
                                    }
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Button(
                                    onClick = { shareApkFile(context, localFile) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("share_apk_button")
                                ) {
                                    Icon(Icons.Outlined.Share, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.action_share_apk))
                                }
                                OutlinedButton(
                                    onClick = onSaveToDownloads,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Outlined.SaveAlt, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.action_save_downloads))
                                }
                            }
                        } else {
                            Button(
                                onClick = onDownload,
                                enabled = !isDownloading,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("download_apk_button")
                            ) {
                                if (isDownloading) {
                                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.runs_downloading))
                                } else {
                                    Icon(Icons.Outlined.Download, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.action_download_apk))
                                }
                            }
                        }
                    }
                }
            }

            // Live Steps Timeline
            val steps = liveDetails?.steps.orEmpty()
            if (steps.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = stringResource(R.string.runs_steps_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Column {
                    steps.forEach { step ->
                        StepTimelineRow(step = step)
                    }
                }
            }

            // Actions row: View Logs & Delete
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = onLoadLogs,
                    enabled = liveDetails?.jobId != null && !isLoadingLogs,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("view_logs_button")
                ) {
                    Icon(Icons.Outlined.Terminal, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_view_logs))
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_build_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = stringResource(R.string.action_delete),
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            AnimatedVisibility(visible = isLoadingLogs || logsText != null) {
                if (isLoadingLogs) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        Text(stringResource(R.string.runs_logs_loading), style = MaterialTheme.typography.bodySmall)
                    }
                } else if (logsText != null) {
                    TerminalCodeCard(
                        title = "github-actions.log",
                        content = logsText,
                        onCopy = {
                            copyToClipboard(context, "build-log", logsText)
                            onMessage(copiedMsg)
                        }
                    )
                }
            }
        }
    }
}

private fun formatTimestamp(millis: Long): String {
    return SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(Date(millis))
}
