package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.ui.screens.AccountScreen
import com.example.ui.screens.RunsScreen
import com.example.ui.screens.StudioScreen
import com.example.ui.screens.WorkflowsScreen
import com.example.ui.viewmodel.AppTab
import com.example.ui.viewmodel.MainViewModel

private data class NavDestination(
    val tab: AppTab,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val Destinations = listOf(
    NavDestination(AppTab.STUDIO, R.string.nav_studio, Icons.Filled.Build, Icons.Outlined.Build, "nav_studio"),
    NavDestination(AppTab.RUNS, R.string.nav_runs, Icons.Filled.PlayCircle, Icons.Outlined.PlayCircle, "nav_runs"),
    NavDestination(AppTab.WORKFLOWS, R.string.nav_workflows, Icons.Filled.Code, Icons.Outlined.Code, "nav_workflows"),
    NavDestination(AppTab.ACCOUNT, R.string.nav_account, Icons.Filled.AccountCircle, Icons.Outlined.AccountCircle, "nav_account")
)

@Composable
fun ApkForgeApp(viewModel: MainViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.snackbarMessage) {
        val message = state.snackbarMessage
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(message)
            viewModel.clearSnackbar()
        }
    }

    // Return to primary Studio tab when pressing Back from secondary tabs
    BackHandler(enabled = state.activeTab != AppTab.STUDIO) {
        viewModel.selectTab(AppTab.STUDIO)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 700.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar {
                        Destinations.forEach { dest ->
                            val selected = state.activeTab == dest.tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(dest.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail {
                        Spacer(Modifier.height(12.dp))
                        Destinations.forEach { dest ->
                            val selected = state.activeTab == dest.tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(dest.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }

                when (state.activeTab) {
                    AppTab.STUDIO -> StudioScreen(
                        state = state,
                        onFolderPicked = viewModel::scanFolderUri,
                        onTypeSelected = viewModel::updateProjectType,
                        onRepoNameChanged = viewModel::updateRepoName,
                        onSigningModeChanged = viewModel::updateSigningMode,
                        onVariantChanged = viewModel::updateBuildVariant,
                        onUniversalAbiChanged = viewModel::updateUniversalAbi,
                        onStartBuild = viewModel::startCloudBuild,
                        onGoToAccount = { viewModel.selectTab(AppTab.ACCOUNT) },
                        onOpenBuildRecord = { rec ->
                            viewModel.selectBuildRecord(rec)
                            viewModel.selectTab(AppTab.RUNS)
                        },
                        modifier = Modifier.weight(1f)
                    )
                    AppTab.RUNS -> RunsScreen(
                        state = state,
                        onSelectRecord = viewModel::selectBuildRecord,
                        onRefreshRecord = viewModel::refreshRecord,
                        onLoadLogs = viewModel::loadLogs,
                        onDownloadArtifact = viewModel::downloadArtifact,
                        onSaveToDownloads = viewModel::saveToDownloads,
                        onDeleteRecord = viewModel::deleteBuildRecord,
                        onGoToStudio = { viewModel.selectTab(AppTab.STUDIO) },
                        onMessage = viewModel::showMessage,
                        modifier = Modifier.weight(1f)
                    )
                    AppTab.WORKFLOWS -> WorkflowsScreen(
                        onMessage = viewModel::showMessage,
                        modifier = Modifier.weight(1f)
                    )
                    AppTab.ACCOUNT -> AccountScreen(
                        state = state,
                        onConnectToken = viewModel::connectGitHub,
                        onDisconnect = viewModel::disconnectGitHub,
                        onMessage = viewModel::showMessage,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}
