package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.BuildVariant
import com.example.data.model.ProjectType
import com.example.data.model.SigningMode
import com.example.data.workflow.WorkflowGenerator
import com.example.ui.components.ProjectBadge
import com.example.ui.components.TerminalCodeCard
import com.example.ui.components.copyToClipboard

@Composable
fun WorkflowsScreen(
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var selectedType by remember { mutableStateOf(ProjectType.ANDROID_KOTLIN) }
    var signingMode by remember { mutableStateOf(SigningMode.AUTO_EPHEMERAL_KEYSTORE) }
    var variant by remember { mutableStateOf(BuildVariant.RELEASE) }

    val yaml = remember(selectedType, signingMode, variant) {
        WorkflowGenerator.generateWorkflow(
            type = selectedType,
            signingMode = signingMode,
            variant = variant,
            hasGradleWrapper = true,
            universalAbi = true
        )
    }

    val copiedMsg = stringResource(R.string.action_copied)

    Box(
        contentAlignment = Alignment.TopCenter,
        modifier = modifier.fillMaxSize()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.workflows_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = stringResource(R.string.workflows_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Language selector
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                listOf(
                    ProjectType.ANDROID_KOTLIN,
                    ProjectType.ANDROID_JAVA,
                    ProjectType.FLUTTER,
                    ProjectType.CPP_NATIVE,
                    ProjectType.PYTHON_BUILDOZER,
                    ProjectType.WEB_WRAPPER
                ).forEach { type ->
                    FilterChip(
                        selected = selectedType == type,
                        onClick = { selectedType = type },
                        label = { Text(type.badge) }
                    )
                }
            }

            // Selected template metadata
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(14.dp)
                ) {
                    ProjectBadge(badge = selectedType.badge)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = selectedType.displayNameAr,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = selectedType.techHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Signing + variant toggles
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                FilterChip(
                    selected = signingMode == SigningMode.AUTO_EPHEMERAL_KEYSTORE,
                    onClick = { signingMode = SigningMode.AUTO_EPHEMERAL_KEYSTORE },
                    label = { Text(stringResource(R.string.studio_signing_auto)) }
                )
                FilterChip(
                    selected = signingMode == SigningMode.GITHUB_SECRETS,
                    onClick = { signingMode = SigningMode.GITHUB_SECRETS },
                    label = { Text(stringResource(R.string.studio_signing_secrets)) }
                )
                FilterChip(
                    selected = variant == BuildVariant.RELEASE,
                    onClick = {
                        variant = if (variant == BuildVariant.RELEASE) BuildVariant.DEBUG else BuildVariant.RELEASE
                    },
                    label = { Text(variant.label.uppercase()) }
                )
            }

            TerminalCodeCard(
                title = WorkflowGenerator.WORKFLOW_PATH,
                content = yaml,
                onCopy = {
                    copyToClipboard(context, "build-apk.yml", yaml)
                    onMessage(copiedMsg)
                }
            )

            Spacer(Modifier.height(12.dp))
        }
    }
}
