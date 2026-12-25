package com.kittenlabs.stagecraft.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.kittenlabs.stagecraft.core.LlmProvider
import com.kittenlabs.stagecraft.core.ReplayFixtures
import com.kittenlabs.stagecraft.core.RunMode
import com.kittenlabs.stagecraft.state.StageCraftUiState
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.platform.Material

// Frozen v6b glass SpatialUI panel (460dp scaled 1.75x in Mixed Stage) with inline BYOK Settings view.
// Zero bodySmall, zero Material/Material3 imports, zero silent fallback from LIVE · BYOK to REPLAY.
@Composable
fun BoothControlPanel(
    uiState: StageCraftUiState,
    onSelectChip: (String) -> Unit,
    onRunRescue: () -> Unit,
    onReset: () -> Unit,
    onApplyTradeoff: (String) -> Unit,
    onNextFixture: () -> Unit,
    onRotateLeft: () -> Unit = {},
    onRotateRight: () -> Unit = {},
    onRelocateSelected: () -> Unit = {},
    onToggleMute: () -> Unit = {},
    onToggleSettings: (Boolean) -> Unit = {},
    onSelectMode: (RunMode) -> Unit = {},
    onSelectProvider: (LlmProvider) -> Unit = {},
    onUpdateApiKey: (String) -> Unit = {},
    onUpdateModel: (String) -> Unit = {},
    onUpdateCustomPrompt: (String) -> Unit = {},
) {
    val panelShape = RoundedCornerShape(28.dp)
    val panelBg = Color(0x6E12161E)
    val glassBorder = Color(0x66FFFFFF)
    val textPrimary = Color(0xFFFAF6F0)
    val textMuted = Color(0xFFD6DCE8)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(panelShape)
            .backgroundMaterial(enable = true, style = Material.Thin)
            .background(panelBg)
            .border(1.2.dp, glassBorder, panelShape)
            .padding(horizontal = 22.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (uiState.showSettings) {
            ByokSettingsContent(
                uiState = uiState,
                textPrimary = textPrimary,
                textMuted = textMuted,
                onClose = { onToggleSettings(false) },
                onSelectMode = onSelectMode,
                onSelectProvider = onSelectProvider,
                onUpdateApiKey = onUpdateApiKey,
                onUpdateModel = onUpdateModel,
                onUpdateCustomPrompt = onUpdateCustomPrompt,
            )
        } else {
            MainPanelContent(
                uiState = uiState,
                textPrimary = textPrimary,
                textMuted = textMuted,
                onSelectChip = onSelectChip,
                onRunRescue = onRunRescue,
                onReset = onReset,
                onApplyTradeoff = onApplyTradeoff,
                onRotateLeft = onRotateLeft,
                onRotateRight = onRotateRight,
                onRelocateSelected = onRelocateSelected,
                onToggleMute = onToggleMute,
                onOpenSettings = { onToggleSettings(true) },
                onSwitchToReplay = { onSelectMode(RunMode.REPLAY) },
            )
        }
    }
}

@Composable
private fun MainPanelContent(
    uiState: StageCraftUiState,
    textPrimary: Color,
    textMuted: Color,
    onSelectChip: (String) -> Unit,
    onRunRescue: () -> Unit,
    onReset: () -> Unit,
    onApplyTradeoff: (String) -> Unit,
    onRotateLeft: () -> Unit,
    onRotateRight: () -> Unit,
    onRelocateSelected: () -> Unit,
    onToggleMute: () -> Unit,
    onOpenSettings: () -> Unit,
    onSwitchToReplay: () -> Unit,
) {
    val validation = uiState.currentValidation
    val cardBg = Color(0x52151B26)

    val (bannerTitle, bannerAccent, bannerBg) = when {
        uiState.isThinking -> Triple(
            "AGENT THINKING...",
            Color(0xFF7DD3FC),
            Color(0x7316324A),
        )
        uiState.isAnimating -> Triple(
            "ADJUSTING LAYOUT...",
            Color(0xFF7DD3FC),
            Color(0x7316324A),
        )
        uiState.notFoundUnderConservativeSearch -> Triple(
            "OVERLOAD · TRADEOFF",
            Color(0xFFFCD34D),
            Color(0x73422E12),
        )
        validation.passed -> Triple(
            "PATH VERIFIED  v${validation.layoutVersion}",
            Color(0xFF4ADE80),
            Color(0x73103623),
        )
        else -> Triple(
            "CORRIDOR BLOCKED  v${validation.layoutVersion}",
            Color(0xFFF87171),
            Color(0x73451A1E),
        )
    }

    // Header (clickable mode badge opens BYOK Settings)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "StageCraft AI",
            style = PicoTheme.typography.headlineSmall,
            color = textPrimary,
            fontWeight = FontWeight.Bold,
        )
        val isLive = uiState.mode == RunMode.LIVE_BYOK
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(if (isLive) Color(0x66164E3A) else Color(0x4D3D2E18))
                .border(
                    1.dp,
                    if (isLive) Color(0xCC4ADE80) else Color(0x99DFC08E),
                    RoundedCornerShape(10.dp),
                )
                .clickable { onOpenSettings() }
                .padding(horizontal = 12.dp, vertical = 5.dp),
        ) {
            Text(
                text = if (isLive) "LIVE · BYOK" else "REPLAY",
                style = PicoTheme.typography.labelLarge,
                color = if (isLive) Color(0xFF86EFAC) else Color(0xFFF5D4A0),
                fontWeight = FontWeight.Bold,
            )
        }
    }

    // Bold Status Banner + 3 clear KPIs
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(bannerBg)
            .border(1.dp, bannerAccent.copy(alpha = 0.65f), RoundedCornerShape(18.dp))
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = bannerTitle,
            style = PicoTheme.typography.titleLarge,
            color = bannerAccent,
            fontWeight = FontWeight.Bold,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            KpiItem("Fixtures", "${validation.fixturesPlaced}", textPrimary, textMuted)
            KpiItem("Corridor", ">= ${"%.2f".format(validation.minCorridorWidthM)}m", textPrimary, textMuted)
            KpiItem("Tools", "${uiState.traceSteps.size}", textPrimary, textMuted)
        }
    }

    // Explicit LIVE · BYOK error banner (ZERO silent fallback to REPLAY)
    if (uiState.errorMessage != null) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0x88451A1E))
                .border(1.dp, Color(0xCCF87171), RoundedCornerShape(16.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = uiState.errorMessage,
                style = PicoTheme.typography.bodyMedium,
                color = Color(0xFFFECACA),
                fontWeight = FontWeight.SemiBold,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onOpenSettings,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0x40FFFFFF),
                        contentColor = Color(0xFFFFFFFF),
                    ),
                ) {
                    Text(text = "Settings", style = PicoTheme.typography.labelLarge)
                }
                Button(
                    onClick = onSwitchToReplay,
                    modifier = Modifier.weight(1.3f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0x88C9A26B),
                        contentColor = Color(0xFFFFFFFF),
                    ),
                ) {
                    Text(text = "Switch to REPLAY", style = PicoTheme.typography.labelLarge)
                }
            }
        }
    }

    // 4 concise 2x2 scenario chips
    val chips = ReplayFixtures.allChips
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChipBtn(chips[0].chipLabel, uiState.selectedChipId == chips[0].id, Modifier.weight(1f)) {
                onSelectChip(chips[0].id)
            }
            ChipBtn(chips[1].chipLabel, uiState.selectedChipId == chips[1].id, Modifier.weight(1f)) {
                onSelectChip(chips[1].id)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChipBtn(chips[2].chipLabel, uiState.selectedChipId == chips[2].id, Modifier.weight(1f)) {
                onSelectChip(chips[2].id)
            }
            ChipBtn(chips[3].chipLabel, uiState.selectedChipId == chips[3].id, Modifier.weight(1f)) {
                onSelectChip(chips[3].id)
            }
        }
    }

    // Primary action buttons
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(
            onClick = onRunRescue,
            enabled = !uiState.isThinking,
            modifier = Modifier.weight(1.6f),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xCC1E7A56),
                contentColor = Color(0xFFFFFFFF),
            ),
        ) {
            Text(
                text = if (uiState.isThinking) "Running..." else "Run Agent Rescue",
                style = PicoTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
        }
        Button(
            onClick = onReset,
            modifier = Modifier.weight(0.9f),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0x30FFFFFF),
                contentColor = Color(0xFFFAF6F0),
            ),
        ) {
            Text(text = "Reset", style = PicoTheme.typography.labelLarge)
        }
    }

    // Compact 3D Spatial Controls row (turntable yaw, quick fixture move, spatial SFX toggle)
    val moveLabel = uiState.selectedFixtureId?.let { "Move $it" } ?: "Move"
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(
            onClick = onRotateLeft,
            modifier = Modifier.weight(0.62f),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0x30FFFFFF),
                contentColor = Color(0xFFFAF6F0),
            ),
        ) {
            Text(text = "<", style = PicoTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
        Button(
            onClick = onRelocateSelected,
            enabled = !uiState.isThinking && !uiState.isAnimating,
            modifier = Modifier.weight(1.28f),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0x52C9A26B),
                contentColor = Color(0xFFFFFFFF),
            ),
        ) {
            Text(text = moveLabel, style = PicoTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
        Button(
            onClick = onRotateRight,
            modifier = Modifier.weight(0.62f),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0x30FFFFFF),
                contentColor = Color(0xFFFAF6F0),
            ),
        ) {
            Text(text = ">", style = PicoTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
        Button(
            onClick = onToggleMute,
            modifier = Modifier.weight(0.98f),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (uiState.soundMuted) Color(0x55451A1E) else Color(0x30FFFFFF),
                contentColor = if (uiState.soundMuted) Color(0xFFFCA5A5) else Color(0xFFFAF6F0),
            ),
        ) {
            Text(
                text = if (uiState.soundMuted) "Muted" else "SFX",
                style = PicoTheme.typography.labelLarge,
            )
        }
    }

    // Verified Tradeoff buttons (shown only on overload)
    if (uiState.tradeoffs.isNotEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0x553B2B12))
                .border(1.dp, Color(0x99FBBF24), RoundedCornerShape(16.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Verified Tradeoffs",
                style = PicoTheme.typography.titleMedium,
                color = Color(0xFFFCD34D),
                fontWeight = FontWeight.Bold,
            )
            uiState.tradeoffs.forEach { option ->
                Button(
                    onClick = { onApplyTradeoff(option.id) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0x73C88A1E),
                        contentColor = Color(0xFFFFFFFF),
                    ),
                ) {
                    Text(text = option.label, style = PicoTheme.typography.labelLarge)
                }
            }
        }
    }

    // Compact 3-line readable Agent Trace
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(cardBg)
            .border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (uiState.traceSteps.isEmpty()) {
            val blockers = validation.blockingFixtureIds.joinToString(", ").ifEmpty { "none" }
            Text(
                text = "Blockers: $blockers",
                style = PicoTheme.typography.bodyMedium,
                color = if (validation.passed) Color(0xFF4ADE80) else Color(0xFFFCA5A5),
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Tap 3D unit, Move, or Run Rescue",
                style = PicoTheme.typography.bodyMedium,
                color = textMuted,
            )
        } else {
            uiState.traceSteps.takeLast(3).forEach { step ->
                val line = when {
                    step.movedFixtureId != null ->
                        "#${step.stepIndex} move ${step.movedFixtureId} -> ${step.toSlotId}"
                    step.validationPassed ->
                        "#${step.stepIndex} ${step.toolName} -> PASS"
                    else ->
                        "#${step.stepIndex} ${step.toolName} -> ${step.resultSummary.substringBefore(" (")}"
                }
                Text(
                    text = line,
                    style = PicoTheme.typography.bodyMedium,
                    color = if (step.validationPassed) Color(0xFF4ADE80) else Color(0xFFFCA5A5),
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun ByokSettingsContent(
    uiState: StageCraftUiState,
    textPrimary: Color,
    textMuted: Color,
    onClose: () -> Unit,
    onSelectMode: (RunMode) -> Unit,
    onSelectProvider: (LlmProvider) -> Unit,
    onUpdateApiKey: (String) -> Unit,
    onUpdateModel: (String) -> Unit,
    onUpdateCustomPrompt: (String) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "AI Engine Settings",
            style = PicoTheme.typography.headlineSmall,
            color = textPrimary,
            fontWeight = FontWeight.Bold,
        )
        Button(
            onClick = onClose,
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xCC1E7A56),
                contentColor = Color(0xFFFFFFFF),
            ),
        ) {
            Text(text = "Done", style = PicoTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
    }

    Text(text = "Run Mode", style = PicoTheme.typography.bodyMedium, color = textMuted)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ChipBtn("REPLAY", uiState.mode == RunMode.REPLAY, Modifier.weight(1f)) {
            onSelectMode(RunMode.REPLAY)
        }
        ChipBtn("LIVE · BYOK", uiState.mode == RunMode.LIVE_BYOK, Modifier.weight(1f)) {
            onSelectMode(RunMode.LIVE_BYOK)
        }
    }

    if (uiState.mode == RunMode.LIVE_BYOK) {
        Text(text = "Provider", style = PicoTheme.typography.bodyMedium, color = textMuted)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ChipBtn("Anthropic", uiState.liveConfig.provider == LlmProvider.ANTHROPIC, Modifier.weight(1f)) {
                onSelectProvider(LlmProvider.ANTHROPIC)
            }
            ChipBtn("OpenAI", uiState.liveConfig.provider == LlmProvider.OPENAI, Modifier.weight(1f)) {
                onSelectProvider(LlmProvider.OPENAI)
            }
        }

        GlassTextInput(
            label = "Model",
            value = uiState.liveConfig.model,
            placeholder = uiState.liveConfig.provider.defaultModel,
            onValueChange = onUpdateModel,
            textPrimary = textPrimary,
            textMuted = textMuted,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Box(modifier = Modifier.weight(1f)) {
                GlassTextInput(
                    label = "API Key (in-memory only)",
                    value = uiState.liveConfig.apiKey,
                    placeholder = "Paste key...",
                    onValueChange = onUpdateApiKey,
                    isPassword = true,
                    textPrimary = textPrimary,
                    textMuted = textMuted,
                )
            }
            Button(
                onClick = { onUpdateApiKey("") },
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0x30FFFFFF),
                    contentColor = textPrimary,
                ),
            ) {
                Text(text = "Clear", style = PicoTheme.typography.labelLarge)
            }
        }

        GlassTextInput(
            label = "Custom Goal (optional)",
            value = uiState.liveConfig.customPrompt,
            placeholder = "e.g. Keep 1.20m VIP aisle",
            onValueChange = onUpdateCustomPrompt,
            textPrimary = textPrimary,
            textMuted = textMuted,
        )

        Text(
            text = "Key stays in memory only. Never logged or saved.",
            style = PicoTheme.typography.bodyMedium,
            color = Color(0xFFF5D4A0),
        )
    } else {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0x52151B26))
                .border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Offline REPLAY Active",
                style = PicoTheme.typography.titleMedium,
                color = Color(0xFFF5D4A0),
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Runs deterministic tool traces locally with zero API key required. Switch to LIVE · BYOK above to connect Anthropic Claude or OpenAI.",
                style = PicoTheme.typography.bodyMedium,
                color = textMuted,
            )
        }
    }
}

@Composable
private fun GlassTextInput(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    textPrimary: Color,
    textMuted: Color,
    isPassword: Boolean = false,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = label, style = PicoTheme.typography.bodyMedium, color = textMuted)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0x7010141C))
                .border(1.dp, Color(0x44FFFFFF), RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    style = PicoTheme.typography.bodyMedium,
                    color = Color(0x88D6DCE8),
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = PicoTheme.typography.bodyMedium.copy(color = textPrimary),
                cursorBrush = SolidColor(Color(0xFFF5D4A0)),
                visualTransformation = if (isPassword) {
                    PasswordVisualTransformation()
                } else {
                    VisualTransformation.None
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun KpiItem(
    label: String,
    value: String,
    valueColor: Color,
    labelColor: Color,
) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(text = label, style = PicoTheme.typography.bodyMedium, color = labelColor)
        Text(
            text = value,
            style = PicoTheme.typography.titleMedium,
            color = valueColor,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun ChipBtn(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val display = if (selected) "● $label" else label
    Button(
        onClick = onClick,
        modifier = modifier,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) Color(0x88C9A26B) else Color(0x30FFFFFF),
            contentColor = if (selected) Color(0xFFFFFFFF) else Color(0xFFFAF6F0),
        ),
    ) {
        Text(
            text = display,
            style = PicoTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        )
    }
}
