package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Summarize
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.NoteSource
import com.example.data.ToolKind
import com.example.data.ToolOutput
import com.example.ui.components.CodeBlockCard
import com.example.viewmodel.ToolRunState

private val REWRITE_TONES = listOf("Concise", "Professional", "Friendly", "Direct", "Persuasive")
private val REWRITE_FORMATS = listOf("Email", "Message", "Bullets", "Executive Brief")

@Composable
fun ToolsScreen(
    selectedTool: ToolKind,
    input: String,
    rewriteTone: String,
    rewriteFormat: String,
    runState: ToolRunState,
    onSelectTool: (ToolKind) -> Unit,
    onInputChange: (String) -> Unit,
    onSelectTone: (String) -> Unit,
    onSelectFormat: (String) -> Unit,
    onRunTool: () -> Unit,
    onSaveToVault: (title: String, content: String, source: NoteSource) -> Unit,
    onNotify: (String) -> Unit,
) {
    val clipboard = LocalClipboardManager.current

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 760.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Structured Studio",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Pick a focused tool to turn raw text into crisp, ready-to-use output.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Horizontal Tool Selector Cards
        item {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(ToolKind.entries) { tool ->
                    val selected = tool == selectedTool
                    Surface(
                        onClick = { onSelectTool(tool) },
                        shape = MaterialTheme.shapes.large,
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerLowest,
                        modifier = Modifier
                            .width(148.dp)
                            .border(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant,
                                shape = MaterialTheme.shapes.large,
                            )
                            .testTag("tool_card_${tool.name.lowercase()}"),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .background(
                                        color = if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                                        shape = RoundedCornerShape(10.dp)
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = toolIcon(tool),
                                    contentDescription = null,
                                    tint = if (selected) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                            Text(
                                text = tool.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = tool.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                            )
                        }
                    }
                }
            }
        }

        // Input card
        item {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                        shape = MaterialTheme.shapes.large,
                    ),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = selectedTool.title,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (input.isNotEmpty()) {
                            OutlinedButton(
                                onClick = { onInputChange("") },
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            ) {
                                Text("Clear", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }

                    OutlinedTextField(
                        value = input,
                        onValueChange = onInputChange,
                        placeholder = { Text(selectedTool.placeholder) },
                        minLines = 4,
                        maxLines = 9,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tool_input_field"),
                    )

                    AnimatedVisibility(visible = selectedTool == ToolKind.REWRITE) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "TONE",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(REWRITE_TONES) { tone ->
                                    FilterChip(
                                        selected = tone == rewriteTone,
                                        onClick = { onSelectTone(tone) },
                                        label = { Text(tone) },
                                    )
                                }
                            }
                            Text(
                                text = "FORMAT",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(REWRITE_FORMATS) { format ->
                                    FilterChip(
                                        selected = format == rewriteFormat,
                                        onClick = { onSelectFormat(format) },
                                        label = { Text(format) },
                                    )
                                }
                            }
                        }
                    }

                    val isRunning = runState is ToolRunState.Running
                    Button(
                        onClick = onRunTool,
                        enabled = !isRunning,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("run_tool_button"),
                    ) {
                        if (isRunning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp,
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("Working…")
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.run_tool))
                        }
                    }
                }
            }
        }

        // Result rendering
        when (runState) {
            is ToolRunState.Error -> {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = runState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            }

            is ToolRunState.Success -> {
                item {
                    ToolOutputCard(
                        kind = runState.kind,
                        output = runState.output,
                        onCopy = {
                            clipboard.setText(AnnotatedString(runState.output.toMarkdown()))
                            onNotify("Copied output")
                        },
                        onSave = {
                            onSaveToVault(
                                runState.output.suggestedTitle,
                                runState.output.toMarkdown(),
                                runState.kind.source,
                            )
                        },
                        onCodeCopied = { onNotify("Code copied") },
                    )
                }
            }

            else -> Unit
        }
    }
}

@Composable
private fun ToolOutputCard(
    kind: ToolKind,
    output: ToolOutput,
    onCopy: () -> Unit,
    onSave: () -> Unit,
    onCodeCopied: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                shape = MaterialTheme.shapes.large,
            )
            .testTag("tool_output_card"),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                ) {
                    Text(
                        text = "${kind.title.uppercase()} OUTPUT",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onCopy) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = stringResource(R.string.copy),
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    IconButton(onClick = onSave) {
                        Icon(
                            imageVector = Icons.Outlined.BookmarkAdd,
                            contentDescription = stringResource(R.string.save_to_vault),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            when (output) {
                is ToolOutput.Summary -> {
                    Text(output.headline, style = MaterialTheme.typography.headlineSmall)
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = output.tldr,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                    if (output.keyPoints.isNotEmpty()) {
                        SectionHeading("Key Takeaways")
                        output.keyPoints.forEach { BulletLine(it) }
                    }
                    if (output.actionItems.isNotEmpty()) {
                        SectionHeading("Action Items")
                        output.actionItems.forEach { BulletLine(it) }
                    }
                }

                is ToolOutput.Rewrite -> {
                    if (output.subject.isNotBlank()) {
                        Text(
                            text = output.subject,
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Text(
                        text = output.body,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    if (output.editsMade.isNotEmpty()) {
                        SectionHeading("Edits Applied")
                        output.editsMade.forEach { BulletLine(it) }
                    }
                }

                is ToolOutput.TaskPlan -> {
                    Text(output.goal, style = MaterialTheme.typography.headlineSmall)
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = "FIRST 10-MINUTE MOVE",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                            Text(
                                text = output.firstMove,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                    }
                    output.steps.forEachIndexed { idx, step ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${idx + 1}. ${step.title}",
                                        style = MaterialTheme.typography.titleSmall,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = "${step.priority} · ${step.effort}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                Text(
                                    text = step.detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                is ToolOutput.IdeaSet -> {
                    Text(output.theme, style = MaterialTheme.typography.headlineSmall)
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("FASTEST TEST", style = MaterialTheme.typography.labelSmall)
                            Text(output.recommendedExperiment, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    output.ideas.forEach { idea ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(idea.name, style = MaterialTheme.typography.titleSmall)
                                Text(idea.angle, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = "Upside: ${idea.upside}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = "First step: ${idea.firstStep}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                is ToolOutput.CodeReview -> {
                    Text(output.summary, style = MaterialTheme.typography.bodyLarge)
                    if (output.code.isNotBlank()) {
                        CodeBlockCard(
                            language = output.language,
                            code = output.code,
                            onCopy = onCodeCopied,
                        )
                    }
                    if (output.highlights.isNotEmpty()) {
                        SectionHeading("Highlights")
                        output.highlights.forEach { BulletLine(it) }
                    }
                    if (output.watchOuts.isNotEmpty()) {
                        SectionHeading("Watch Out For")
                        output.watchOuts.forEach { BulletLine(it) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeading(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun BulletLine(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .padding(top = 8.dp)
                .size(6.dp)
                .background(MaterialTheme.colorScheme.tertiary, RoundedCornerShape(50))
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun toolIcon(kind: ToolKind): ImageVector = when (kind) {
    ToolKind.SUMMARIZE -> Icons.Rounded.Summarize
    ToolKind.REWRITE -> Icons.Rounded.EditNote
    ToolKind.TASKS -> Icons.Rounded.Checklist
    ToolKind.IDEAS -> Icons.Rounded.Lightbulb
    ToolKind.CODE -> Icons.Rounded.Code
}
