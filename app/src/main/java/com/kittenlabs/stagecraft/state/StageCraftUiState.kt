package com.kittenlabs.stagecraft.state

import com.kittenlabs.stagecraft.core.AgentTraceStep
import com.kittenlabs.stagecraft.core.FixturePlacement
import com.kittenlabs.stagecraft.core.LayoutState
import com.kittenlabs.stagecraft.core.LiveAgentConfig
import com.kittenlabs.stagecraft.core.RunMode
import com.kittenlabs.stagecraft.core.TradeoffOption
import com.kittenlabs.stagecraft.core.ValidationResult

data class StageCraftUiState(
    val mode: RunMode = RunMode.REPLAY,
    val liveConfig: LiveAgentConfig = LiveAgentConfig(),
    val showSettings: Boolean = false,
    val isThinking: Boolean = false,
    val errorMessage: String? = null,
    val modelLabel: String,
    val selectedChipId: String,
    val currentState: LayoutState,
    val currentValidation: ValidationResult,
    val isAnimating: Boolean = false,
    val animatedFixtures: List<FixturePlacement>,
    val traceSteps: List<AgentTraceStep> = emptyList(),
    val notFoundUnderConservativeSearch: Boolean = false,
    val tradeoffs: List<TradeoffOption> = emptyList(),
    val selectedFixtureId: String? = null,
    val notice: String? = null,
    val turntableYawDeg: Float = 0f,
    val soundMuted: Boolean = false,
)
