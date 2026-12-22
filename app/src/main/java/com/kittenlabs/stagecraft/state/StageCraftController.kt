package com.kittenlabs.stagecraft.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.kittenlabs.stagecraft.core.BoothTools
import com.kittenlabs.stagecraft.core.FixturePlacement
import com.kittenlabs.stagecraft.core.LayoutState
import com.kittenlabs.stagecraft.core.ReplayFixtures
import com.kittenlabs.stagecraft.core.RunMode
import com.kittenlabs.stagecraft.core.SlotCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class StageCraftController(
    private val scope: CoroutineScope,
    private val tools: BoothTools = BoothTools(),
) {
    private var animationJob: Job? = null

    var uiState by mutableStateOf(buildInitialUiState(ReplayFixtures.chipRescueEntry.id))
        private set

    private fun buildInitialUiState(chipId: String): StageCraftUiState {
        val state = ReplayFixtures.initialStateFor(chipId)
        val validation = tools.validateLayout(state)
        return StageCraftUiState(
            mode = RunMode.REPLAY,
            modelLabel = "slotCatalog=${SlotCatalog.VERSION}",
            selectedChipId = chipId,
            currentState = state,
            currentValidation = validation,
            animatedFixtures = state.fixtures,
            selectedFixtureId = validation.blockingFixtureIds.firstOrNull()
                ?: state.fixtures.firstOrNull()?.id,
        )
    }

    fun selectChip(chipId: String) {
        animationJob?.cancel()
        uiState = buildInitialUiState(chipId)
    }

    fun resetCurrentChip() {
        selectChip(uiState.selectedChipId)
    }

    fun runAgentRescue() {
        animationJob?.cancel()
        val chipId = uiState.selectedChipId
        val run = ReplayFixtures.runReplay(chipId, tools)
        val startFixtures = uiState.currentState.fixtures
        val endFixtures = run.finalState.fixtures

        // Keep initial state while animating fixture transitions; reveal verified final state on arrival.
        uiState = uiState.copy(
            mode = run.mode,
            modelLabel = "slotCatalog=${SlotCatalog.VERSION}",
            isAnimating = true,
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
                    animatedFixtures = interpolateFixtures(startFixtures, targetState.fixtures, t)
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
