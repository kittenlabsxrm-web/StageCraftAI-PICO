package com.kittenlabs.stagecraft.core

// Unified deterministic tool surface called by BOTH Offline Replay and Live BYOK agents.
// FORBIDDEN: Accepting raw (x, z) coordinates from LLM calls.
class BoothTools(val engine: GeometryEngine = GeometryEngine()) {

    fun listCandidateSlots(state: LayoutState, fixtureId: String): List<SlotSpec> {
        val fixture = state.fixtures.find { it.id == fixtureId }
            ?: return emptyList()
        val others = state.fixtures.filterNot { it.id == fixtureId }
        return SlotCatalog.slotsFor(fixture.kind, includeCenterSpine = false).filter { slot ->
            val candidate = SlotCatalog.resolvePlacement(
                id = fixture.id,
                label = fixture.label,
                kind = fixture.kind,
                slotId = slot.slotId,
            )
            val box = candidate.footprint()
            !box.overlapsStrict(engine.config.backBar) &&
                !box.overlapsStrict(engine.config.entranceApron) &&
                others.none { box.overlapsStrict(it.footprint()) }
        }
    }

    fun validateLayout(state: LayoutState): ValidationResult = engine.validate(state)

    fun applySlotAssignment(state: LayoutState, fixtureId: String, slotId: String): LayoutState {
        val updated = state.fixtures.map { f ->
            if (f.id == fixtureId) {
                SlotCatalog.resolvePlacement(f.id, f.label, f.kind, slotId)
            } else {
                f
            }
        }
        return state.copy(version = state.version + 1, fixtures = updated)
    }

    fun addFixtureAtSlot(
        state: LayoutState,
        id: String,
        label: String,
        kind: FixtureKind,
        slotId: String,
    ): LayoutState {
        val placement = SlotCatalog.resolvePlacement(id, label, kind, slotId)
        return state.copy(version = state.version + 1, fixtures = state.fixtures + placement)
    }

    fun removeFixture(state: LayoutState, fixtureId: String): LayoutState =
        state.copy(
            version = state.version + 1,
            fixtures = state.fixtures.filterNot { it.id == fixtureId },
        )

    fun relocateFixtureToNextOpenSlot(
        state: LayoutState,
        fixtureId: String,
    ): Pair<LayoutState, String>? {
        val fixture = state.fixtures.find { it.id == fixtureId } ?: return null
        val orderIndex = SlotCatalog.orderedSlots
            .withIndex()
            .associate { (index, slot) -> slot.slotId to index }
        val candidates = listCandidateSlots(state, fixtureId)
            .filter { it.slotId != fixture.slotId }
            .sortedBy { orderIndex[it.slotId] ?: Int.MAX_VALUE }
        if (candidates.isEmpty()) return null

        val currentIndex = orderIndex[fixture.slotId] ?: -1
        val nextSlot = if (currentIndex >= 0) {
            candidates.firstOrNull { (orderIndex[it.slotId] ?: -1) > currentIndex }
                ?: candidates.first()
        } else {
            candidates.first()
        }
        return applySlotAssignment(state, fixtureId, nextSlot.slotId) to nextSlot.slotId
    }

    data class RepairOutcome(
        val finalState: LayoutState,
        val finalValidation: ValidationResult,
        val traceSteps: List<AgentTraceStep>,
        val notFoundUnderConservativeSearch: Boolean,
        val tradeoffs: List<TradeoffOption>,
    )

    // Bounded deterministic repair search used by Replay and Live fallback verification.
    fun boundedRepairSearch(initialState: LayoutState, maxIterations: Int = 8): RepairOutcome {
        var current = initialState
        val trace = mutableListOf<AgentTraceStep>()
        var validation = engine.validate(current)
        var step = 1

        trace.add(
            AgentTraceStep(
                stepIndex = step++,
                toolName = "validate_layout",
                argsSummary = "v${current.version}, minCorridor=${fmt(current.constraint.minCorridorWidthM)}m",
                resultSummary = formatValidation(validation),
                resultingLayoutVersion = current.version,
                validationPassed = validation.passed,
            )
        )

        var iter = 0
        while (!validation.passed && iter < maxIterations) {
            iter++
            val blockers = validation.blockingFixtureIds.ifEmpty {
                current.fixtures.map { it.id }
            }
            var moved = false
            for (blockerId in blockers) {
                val fixture = current.fixtures.find { it.id == blockerId } ?: continue
                val candidates = listCandidateSlots(current, blockerId)
                    .filter { it.slotId != fixture.slotId }
                if (candidates.isEmpty()) continue

                // First prefer a slot that immediately yields a PASS; otherwise take the first valid open slot.
                var chosen = candidates.first()
                for (cand in candidates) {
                    val trial = applySlotAssignment(current, blockerId, cand.slotId)
                    if (engine.validate(trial).passed) {
                        chosen = cand
                        break
                    }
                }

                trace.add(
                    AgentTraceStep(
                        stepIndex = step++,
                        toolName = "list_candidate_slots",
                        argsSummary = "fixture=$blockerId",
                        resultSummary = "${candidates.size} open slots -> choose ${chosen.slotId}",
                        resultingLayoutVersion = current.version,
                        validationPassed = validation.passed,
                    )
                )

                val fromSlot = fixture.slotId
                current = applySlotAssignment(current, blockerId, chosen.slotId)
                validation = engine.validate(current)

                trace.add(
                    AgentTraceStep(
                        stepIndex = step++,
                        toolName = "apply_slot_assignment",
                        argsSummary = "fixture=$blockerId, slot=${chosen.slotId}",
                        resultSummary = formatValidation(validation),
                        movedFixtureId = blockerId,
                        fromSlotId = fromSlot,
                        toSlotId = chosen.slotId,
                        resultingLayoutVersion = current.version,
                        validationPassed = validation.passed,
                    )
                )
                moved = true
                break
            }
            if (!moved) break
        }

        if (validation.passed) {
            return RepairOutcome(
                finalState = current,
                finalValidation = validation,
                traceSteps = trace,
                notFoundUnderConservativeSearch = false,
                tradeoffs = emptyList(),
            )
        }

        val tradeoffs = buildVerifiedTradeoffs(current)
        return RepairOutcome(
            finalState = current,
            finalValidation = validation,
            traceSteps = trace,
            notFoundUnderConservativeSearch = true,
            tradeoffs = tradeoffs,
        )
    }

    fun buildVerifiedTradeoffs(state: LayoutState): List<TradeoffOption> {
        val options = mutableListOf<TradeoffOption>()
        val targetCorridor = state.constraint.minCorridorWidthM

        // Option 1: Keep corridor threshold, pack maximum valid fixtures in perimeter slots.
        val perimeterState = buildPerimeterPackState(
            baseVersion = state.version + 1,
            constraint = state.constraint,
            fixtures = state.fixtures,
        )
        val perimeterCheck = engine.validate(perimeterState)
        if (perimeterCheck.passed) {
            options.add(
                TradeoffOption(
                    id = "tradeoff_reduce_count",
                    label = "Keep >=${fmt(targetCorridor)}m corridor · Place ${perimeterState.fixtures.size} fixtures",
                    rationale = "Removed conflicting overflow fixtures so every placed unit clears the conservative grid check.",
                    resultingState = perimeterState,
                    verifiedResult = perimeterCheck,
                )
            )
        }

        // Option 2: Try a relaxed 0.90m threshold with fewer/compact units (still strictly verified).
        val relaxedCorridor = 0.90
        val relaxedConstraint = state.constraint.copy(
            minCorridorWidthM = relaxedCorridor,
            targetFixtureCount = minOf(6, state.fixtures.size),
        )
        val compactFixtures = state.fixtures.take(6).mapIndexed { idx, f ->
            if (idx >= 4) f.copy(kind = FixtureKind.TALL_PLINTH) else f
        }
        val compactState = buildPerimeterPackState(
            baseVersion = state.version + 2,
            constraint = relaxedConstraint,
            fixtures = compactFixtures,
        )
        val compactCheck = engine.validate(compactState)
        if (compactCheck.passed) {
            options.add(
                TradeoffOption(
                    id = "tradeoff_compact_mix",
                    label = "Relax to >=${fmt(relaxedCorridor)}m · ${compactState.fixtures.size} mixed fixtures",
                    rationale = "Swaps overflow counters to compact plinths on perimeter slots while keeping the entrance-to-bar path open.",
                    resultingState = compactState,
                    verifiedResult = compactCheck,
                )
            )
        }

        return options
    }

    private fun buildPerimeterPackState(
        baseVersion: Int,
        constraint: ConstraintSpec,
        fixtures: List<FixturePlacement>,
    ): LayoutState {
        val placed = mutableListOf<FixturePlacement>()
        for (fixture in fixtures) {
            val openSlot = SlotCatalog.slotsFor(fixture.kind, includeCenterSpine = false).firstOrNull { slot ->
                val trial = SlotCatalog.resolvePlacement(fixture.id, fixture.label, fixture.kind, slot.slotId)
                val box = trial.footprint()
                !box.overlapsStrict(engine.config.backBar) &&
                    !box.overlapsStrict(engine.config.entranceApron) &&
                    placed.none { box.overlapsStrict(it.footprint()) }
            } ?: continue
            val resolved = SlotCatalog.resolvePlacement(fixture.id, fixture.label, fixture.kind, openSlot.slotId)
            val trialState = LayoutState(baseVersion, SlotCatalog.VERSION, placed + resolved, constraint)
            if (engine.validate(trialState).passed) {
                placed.add(resolved)
            }
        }
        return LayoutState(
            version = baseVersion,
            slotCatalogVersion = SlotCatalog.VERSION,
            fixtures = placed,
            constraint = constraint.copy(targetFixtureCount = placed.size),
        )
    }

    private fun formatValidation(result: ValidationResult): String =
        if (result.passed) {
            "PASS (v${result.layoutVersion}, ${result.fixturesPlaced} fixtures, path=${result.pathCells.size} cells)"
        } else {
            "FAIL:${result.summaryCode} (v${result.layoutVersion}, blockers=${result.blockingFixtureIds.joinToString(",")})"
        }

    private fun fmt(v: Double): String = "%.2f".format(v)
}
