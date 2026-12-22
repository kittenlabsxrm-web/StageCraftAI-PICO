package com.kittenlabs.stagecraft.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.kittenlabs.stagecraft.core.AgentRunResult
import com.kittenlabs.stagecraft.core.BoothTools
import com.kittenlabs.stagecraft.core.FixturePlacement
import com.kittenlabs.stagecraft.core.LayoutState
import com.kittenlabs.stagecraft.core.LiveAgentConfig
import com.kittenlabs.stagecraft.core.LiveAgentException
import com.kittenlabs.stagecraft.core.LiveBoothAgent
import com.kittenlabs.stagecraft.core.LlmProvider
import com.kittenlabs.stagecraft.core.ReplayFixtures
import com.kittenlabs.stagecraft.core.RunMode
import com.kittenlabs.stagecraft.core.SlotCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class StageCraftController(
    private val scope: CoroutineScope,
    private val tools: BoothTools = BoothTools(),
    private val liveAgent: LiveBoothAgent = LiveBoothAgent(tools),
) {
    private var animationJob: Job? = null
    private var liveJob: Job? = null

    var uiState by mutableStateOf(buildInitialUiState(ReplayFixtures.chipRescueEntry.id))
        private set

    private fun buildInitialUiState(
        chipId: String,
        mode: RunMode = RunMode.REPLAY,
        liveConfig: LiveAgentConfig = LiveAgentConfig(),
    ): StageCraftUiState {
        val state = ReplayFixtures.initialStateFor(chipId)
        val validation = tools.validateLayout(state)
        return StageCraftUiState(
            mode = mode,
            liveConfig = liveConfig,
            modelLabel = if (mode == RunMode.REPLAY) {
                "slotCatalog=${SlotCatalog.VERSION}"
            } else {
                "${liveConfig.provider.shortName} · ${liveConfig.model}"
            },
            selectedChipId = chipId,
            currentState = state,
            currentValidation = validation,
            animatedFixtures = state.fixtures,
            selectedFixtureId = validation.blockingFixtureIds.firstOrNull()
                ?: state.fixtures.firstOrNull()?.id,
        )
    }

    fun toggleSettings(open: Boolean) {
        uiState = uiState.copy(showSettings = open, errorMessage = null)
    }

    fun setRunMode(mode: RunMode) {
        liveJob?.cancel()
        val cfg = uiState.liveConfig
        uiState = uiState.copy(
            mode = mode,
            isThinking = false,
            errorMessage = null,
            modelLabel = if (mode == RunMode.REPLAY) {
                "slotCatalog=${SlotCatalog.VERSION}"
            } else {
                "${cfg.provider.shortName} · ${cfg.model}"
            },
        )
    }

    fun updateLiveConfig(
        provider: LlmProvider = uiState.liveConfig.provider,
        apiKey: String = uiState.liveConfig.apiKey,
        model: String = uiState.liveConfig.model,
        endpointUrl: String = uiState.liveConfig.endpointUrl,
        customPrompt: String = uiState.liveConfig.customPrompt,
    ) {
        val providerChanged = provider != uiState.liveConfig.provider
        val resolvedModel = if (providerChanged && model == uiState.liveConfig.provider.defaultModel) {
            provider.defaultModel
        } else {
            model
        }
        val resolvedEndpoint = if (providerChanged && endpointUrl == uiState.liveConfig.provider.defaultEndpoint) {
            provider.defaultEndpoint
        } else {
            endpointUrl
        }
        val updated = uiState.liveConfig.copy(
            provider = provider,
            apiKey = apiKey,
            model = resolvedModel,
            endpointUrl = resolvedEndpoint,
            customPrompt = customPrompt,
        )
        uiState = uiState.copy(
            liveConfig = updated,
            errorMessage = null,
            modelLabel = if (uiState.mode == RunMode.LIVE_BYOK) {
                "${updated.provider.shortName} · ${updated.model}"
            } else {
                uiState.modelLabel
            },
        )
    }

    // Optional runtime demo hook for launching the emulator with BYOK extras (in-memory only; never logged).
    fun applyRuntimeByokIntent(
        providerName: String?,
        apiKey: String?,
        model: String?,
        endpointUrl: String?,
        customPrompt: String?,
    ) {
        if (apiKey.isNullOrBlank()) return
        val provider = LlmProvider.entries.firstOrNull {
            it.name.equals(providerName, ignoreCase = true)
        } ?: LlmProvider.ANTHROPIC
        val cfg = LiveAgentConfig(
            provider = provider,
            apiKey = apiKey,
            model = model?.takeIf { it.isNotBlank() } ?: provider.defaultModel,
            endpointUrl = endpointUrl?.takeIf { it.isNotBlank() } ?: provider.defaultEndpoint,
            customPrompt = customPrompt.orEmpty(),
        )
        uiState = uiState.copy(
            mode = RunMode.LIVE_BYOK,
            liveConfig = cfg,
            modelLabel = "${cfg.provider.shortName} · ${cfg.model}",
            errorMessage = null,
        )
    }

    fun selectChip(chipId: String) {
        animationJob?.cancel()
        liveJob?.cancel()
        uiState = buildInitialUiState(chipId, mode = uiState.mode, liveConfig = uiState.liveConfig)
    }

    fun resetCurrentChip() {
        selectChip(uiState.selectedChipId)
    }

    fun runAgentRescue() {
        animationJob?.cancel()
        liveJob?.cancel()
        if (uiState.mode == RunMode.LIVE_BYOK) {
            runLiveAgentRescue()
            return
        }
        val run = ReplayFixtures.runReplay(uiState.selectedChipId, tools)
        animateAndApplyResult(run)
    }

    private fun runLiveAgentRescue() {
        val startState = uiState.currentState
        val configSnapshot = uiState.liveConfig
        uiState = uiState.copy(
            isThinking = true,
            isAnimating = false,
            errorMessage = null,
            traceSteps = emptyList(),
            notFoundUnderConservativeSearch = false,
            tradeoffs = emptyList(),
            notice = null,
            modelLabel = "${configSnapshot.provider.shortName} · ${configSnapshot.model}",
        )

        liveJob = scope.launch {
            try {
                val liveResult = withContext(Dispatchers.IO) {
                    liveAgent.runLiveRescue(startState, configSnapshot) { step, _ ->
                        scope.launch(Dispatchers.Main) {
                            uiState = uiState.copy(traceSteps = uiState.traceSteps + step)
                        }
                    }
                }
                uiState = uiState.copy(isThinking = false)
                animateAndApplyResult(liveResult)
            } catch (ex: LiveAgentException) {
                // Explicit honest failure: never silently fall back to REPLAY.
                uiState = uiState.copy(
                    isThinking = false,
                    isAnimating = false,
                    errorMessage = ex.message ?: "Live agent call failed (${ex.code}).",
                )
            } catch (t: Throwable) {
                uiState = uiState.copy(
                    isThinking = false,
                    isAnimating = false,
                    errorMessage = t.message ?: "Unexpected live agent error.",
                )
            }
        }
    }

    private fun animateAndApplyResult(run: AgentRunResult) {
        val startFixtures = uiState.currentState.fixtures
        val endFixtures = run.finalState.fixtures

        uiState = uiState.copy(
            mode = run.mode,
            modelLabel = run.modelLabel,
            isAnimating = true,
            errorMessage = null,
            traceSteps = run.traceSteps,
            notFoundUnderConservativeSearch = false,
            tradeoffs = emptyList(),
            notice = null,
        )

        animationJob = scope.launch {
            val movesOccurred = hasPoseChange(startFixtures, endFixtures)
            if (movesOccurred) {
                val frames = 18
                val stepMs = 24L
                for (frame in 1..frames) {
                    val t = easeInOutCubic(frame.toFloat() / frames.toFloat()).toDouble()
                    val interpolated = interpolateFixtures(startFixtures, endFixtures, t)
                    uiState = uiState.copy(animatedFixtures = interpolated)
                    delay(stepMs)
                }
            }
            val finalValidation = tools.validateLayout(run.finalState)
            uiState = uiState.copy(
                currentState = run.finalState,
                currentValidation = finalValidation,
                animatedFixtures = run.finalState.fixtures,
                isAnimating = false,
                notFoundUnderConservativeSearch = run.notFoundUnderConservativeSearch,
                tradeoffs = run.tradeoffs,
                selectedFixtureId = finalValidation.blockingFixtureIds.firstOrNull()
                    ?: uiState.selectedFixtureId
                    ?: run.finalState.fixtures.firstOrNull()?.id,
                notice = run.notice,
            )
        }
    }

    fun applyTradeoff(optionId: String) {
        val option = uiState.tradeoffs.find { it.id == optionId } ?: return
        animationJob?.cancel()
        val startFixtures = uiState.currentState.fixtures
        val targetState: LayoutState = option.resultingState

        uiState = uiState.copy(isAnimating = true, notice = "Applying verified tradeoff...")

        animationJob = scope.launch {
            val frames = 14
            for (frame in 1..frames) {
                val t = easeInOutCubic(frame.toFloat() / frames.toFloat()).toDouble()
                uiState = uiState.copy(
                    animatedFixtures = interpolateFixtures(startFixtures, targetState.fixtures, t),
                )
                delay(24L)
            }
            val rechecked = tools.validateLayout(targetState)
            uiState = uiState.copy(
                currentState = targetState,
                currentValidation = rechecked,
                animatedFixtures = targetState.fixtures,
                isAnimating = false,
                notFoundUnderConservativeSearch = !rechecked.passed,
                tradeoffs = if (rechecked.passed) emptyList() else uiState.tradeoffs,
                selectedFixtureId = targetState.fixtures.firstOrNull()?.id,
                notice = "Applied: ${option.label}",
            )
        }
    }

    fun selectFixture(fixtureId: String?) {
        uiState = uiState.copy(selectedFixtureId = fixtureId)
    }

    fun cycleSelectedFixture() {
        val fixtures = uiState.currentState.fixtures
        if (fixtures.isEmpty()) return
        val currentIdx = fixtures.indexOfFirst { it.id == uiState.selectedFixtureId }
        val nextIdx = (currentIdx + 1) % fixtures.size
        uiState = uiState.copy(selectedFixtureId = fixtures[nextIdx].id)
    }

    fun dispose() {
        animationJob?.cancel()
        liveJob?.cancel()
    }

    private fun hasPoseChange(a: List<FixturePlacement>, b: List<FixturePlacement>): Boolean {
        if (a.size != b.size) return true
        val byId = b.associateBy { it.id }
        return a.any { f ->
            val target = byId[f.id] ?: return@any true
            kotlin.math.abs(f.centerX - target.centerX) > 1e-3 ||
                kotlin.math.abs(f.centerZ - target.centerZ) > 1e-3 ||
                f.yawDeg != target.yawDeg
        }
    }

    private fun interpolateFixtures(
        start: List<FixturePlacement>,
        end: List<FixturePlacement>,
        t: Double,
    ): List<FixturePlacement> {
        val startById = start.associateBy { it.id }
        return end.map { target ->
            val from = startById[target.id] ?: return@map target
            target.copy(
                centerX = from.centerX + (target.centerX - from.centerX) * t,
                centerZ = from.centerZ + (target.centerZ - from.centerZ) * t,
                yawDeg = if (t < 0.5) from.yawDeg else target.yawDeg,
            )
        }
    }

    private fun easeInOutCubic(x: Float): Float =
        if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).let { it * it * it } / 2f
}
