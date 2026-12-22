package com.kittenlabs.stagecraft.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kittenlabs.stagecraft.core.ReplayFixtures
import com.kittenlabs.stagecraft.state.StageCraftUiState
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.platform.Material

// Decluttered, razor-sharp 460dp SpatialUI panel scaled 1.85x in Mixed Stage so every word
// renders supersampled in 1080p YouTube capture. Zero bodySmall, zero Material/Material3 imports.
@Composable
fun BoothControlPanel(
    uiState: StageCraftUiState,
    onSelectChip: (String) -> Unit,
    onRunRescue: () -> Unit,
    onReset: () -> Unit,
    onApplyTradeoff: (String) -> Unit,
    onNextFixture: () -> Unit,
) {
    val validation = uiState.currentValidation
    val panelShape = RoundedCornerShape(28.dp)
    val panelBg = Color(0x8A1A1E24)
    val glassBorder = Color(0x55FFFFFF)
    val cardBg = Color(0x5A191F2B)
    val textPrimary = Color(0xFFFAF6F0)
    val textMuted = Color(0xFFD6DCE8)

    val (bannerTitle, bannerAccent, bannerBg) = when {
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

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(panelShape)
            .backgroundMaterial(enable = true, style = Material.Regular)
            .background(panelBg)
            .border(1.dp, glassBorder, panelShape)
            .padding(horizontal = 24.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Header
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
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0x4D3D2E18))
                    .border(1.dp, Color(0x99DFC08E), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                Text(
                    text = if (uiState.mode.name == "REPLAY") "REPLAY" else "LIVE · BYOK",
                    style = PicoTheme.typography.labelLarge,
                    color = Color(0xFFF5D4A0),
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
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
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

        // 4 concise 2x2 scenario chips
        val chips = ReplayFixtures.allChips
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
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
                horizontalArrangement = Arrangement.spacedBy(10.dp),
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
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = onRunRescue,
                modifier = Modifier.weight(1.6f),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xCC1E7A56),
                    contentColor = Color(0xFFFFFFFF),
                ),
            ) {
                Text(
                    text = "Run Agent Rescue",
                    style = PicoTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
            Button(
                onClick = onReset,
                modifier = Modifier.weight(0.9f),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0x28FFFFFF),
                    contentColor = Color(0xFFFAF6F0),
                ),
            ) {
                Text(text = "Reset", style = PicoTheme.typography.labelLarge)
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
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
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
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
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
                    text = "Conservative 10cm grid check",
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
            containerColor = if (selected) Color(0x88C9A26B) else Color(0x28FFFFFF),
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
