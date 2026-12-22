package com.kittenlabs.stagecraft.core

// 4 Preset Constraint Chips with explicit geometry parameters (no keyboard required in Emulator).
// Offline REPLAY executes recorded tool actions LIVE through BoothTools + GeometryEngine
// so Trace, metrics, and 3D stage share 100% single-source-of-truth layout versions.
object ReplayFixtures {

    val chipRescueEntry = ConstraintSpec(
        id = "rescue_entry",
        chipLabel = "Rescue Entry (4 · >=0.90m)",
        targetFixtureCount = 4,
        minCorridorWidthM = 0.90,
        description = "Move the counter blocking the main entrance path while keeping all 4 fixtures.",
    )

    val chipAddCounters = ConstraintSpec(
        id = "add_counters",
        chipLabel = "Add 2 Counters (6 · >=0.90m)",
        targetFixtureCount = 6,
        minCorridorWidthM = 0.90,
        description = "Pack 2 new display counters without overlapping or blocking the tasting bar.",
    )

    val chipTightenAisle = ConstraintSpec(
        id = "tighten_aisle",
        chipLabel = "Widen Aisle (5 · >=1.20m)",
        targetFixtureCount = 5,
        minCorridorWidthM = 1.20,
        description = "A layout passing 0.90m fails the tighter 1.20m corridor check until wings relocate.",
    )

    val chipOverloadTradeoff = ConstraintSpec(
        id = "overload_tradeoff",
        chipLabel = "Overload Test (8 · >=1.10m)",
        targetFixtureCount = 8,
        minCorridorWidthM = 1.10,
        description = "Exceeds perimeter capacity under conservative grid search and surfaces verified tradeoffs.",
    )

    val allChips: List<ConstraintSpec> = listOf(
        chipRescueEntry,
        chipAddCounters,
        chipTightenAisle,
        chipOverloadTradeoff,
    )

    fun initialStateFor(chipId: String): LayoutState = when (chipId) {
        chipRescueEntry.id -> LayoutState(
            version = 1,
            slotCatalogVersion = SlotCatalog.VERSION,
            constraint = chipRescueEntry,
            fixtures = listOf(
                SlotCatalog.resolvePlacement("c1", "Espresso Shelf", FixtureKind.DISPLAY_COUNTER, "LEFT_BACK"),
                SlotCatalog.resolvePlacement("c2", "Pastry Bar", FixtureKind.DISPLAY_COUNTER, "CENTER_SPINE_FRONT"),
                SlotCatalog.resolvePlacement("p1", "Roast Plinth", FixtureKind.TALL_PLINTH, "RIGHT_BACK"),
                SlotCatalog.resolvePlacement("s1", "Lounge Planter", FixtureKind.SEATING_PLANTER, "RIGHT_FRONT"),
            ),
        )

        chipAddCounters.id -> LayoutState(
            version = 1,
            slotCatalogVersion = SlotCatalog.VERSION,
            constraint = chipAddCounters,
            fixtures = listOf(
                SlotCatalog.resolvePlacement("c1", "Espresso Shelf", FixtureKind.DISPLAY_COUNTER, "LEFT_BACK"),
                SlotCatalog.resolvePlacement("c2", "Pastry Bar", FixtureKind.DISPLAY_COUNTER, "LEFT_FRONT"),
                SlotCatalog.resolvePlacement("c3", "Merch Rack", FixtureKind.DISPLAY_COUNTER, "RIGHT_BACK"),
                SlotCatalog.resolvePlacement("c4", "Brew Counter", FixtureKind.DISPLAY_COUNTER, "RIGHT_FRONT"),
                SlotCatalog.resolvePlacement("c5", "Seasonal Drop", FixtureKind.DISPLAY_COUNTER, "CENTER_SPINE_MID"),
                SlotCatalog.resolvePlacement("c6", "Tasting Cart", FixtureKind.DISPLAY_COUNTER, "CENTER_SPINE_FRONT"),
            ),
        )

        chipTightenAisle.id -> LayoutState(
            version = 1,
            slotCatalogVersion = SlotCatalog.VERSION,
            constraint = chipTightenAisle,
            fixtures = listOf(
                SlotCatalog.resolvePlacement("c1", "Espresso Shelf", FixtureKind.DISPLAY_COUNTER, "LEFT_BACK"),
                SlotCatalog.resolvePlacement("c2", "Merch Rack", FixtureKind.DISPLAY_COUNTER, "RIGHT_BACK"),
                SlotCatalog.resolvePlacement("p1", "Bean Plinth L", FixtureKind.TALL_PLINTH, "INNER_LEFT"),
                SlotCatalog.resolvePlacement("p2", "Bean Plinth R", FixtureKind.TALL_PLINTH, "INNER_RIGHT"),
                SlotCatalog.resolvePlacement("s1", "Plant Bench", FixtureKind.SEATING_PLANTER, "FRONT_LEFT"),
            ),
        )

        chipOverloadTradeoff.id -> LayoutState(
            version = 1,
            slotCatalogVersion = SlotCatalog.VERSION,
            constraint = chipOverloadTradeoff,
            fixtures = listOf(
                SlotCatalog.resolvePlacement("c1", "Counter 1", FixtureKind.DISPLAY_COUNTER, "LEFT_BACK"),
                SlotCatalog.resolvePlacement("c2", "Counter 2", FixtureKind.DISPLAY_COUNTER, "LEFT_FRONT"),
                SlotCatalog.resolvePlacement("c3", "Counter 3", FixtureKind.DISPLAY_COUNTER, "RIGHT_BACK"),
                SlotCatalog.resolvePlacement("c4", "Counter 4", FixtureKind.DISPLAY_COUNTER, "RIGHT_FRONT"),
                SlotCatalog.resolvePlacement("c5", "Counter 5", FixtureKind.DISPLAY_COUNTER, "FRONT_LEFT"),
                SlotCatalog.resolvePlacement("c6", "Counter 6", FixtureKind.DISPLAY_COUNTER, "FRONT_RIGHT"),
                SlotCatalog.resolvePlacement("c7", "Counter 7", FixtureKind.DISPLAY_COUNTER, "CENTER_SPINE_MID"),
                SlotCatalog.resolvePlacement("c8", "Counter 8", FixtureKind.DISPLAY_COUNTER, "CENTER_SPINE_FRONT"),
            ),
        )

        else -> initialStateFor(chipRescueEntry.id)
    }

    fun runReplay(chipId: String, tools: BoothTools = BoothTools()): AgentRunResult {
        val initial = initialStateFor(chipId)
        val initialCheck = tools.validateLayout(initial)
        val outcome = tools.boundedRepairSearch(initial)
        return AgentRunResult(
            mode = RunMode.REPLAY,
            modelLabel = "Recorded tool trace · slotCatalog=${SlotCatalog.VERSION}",
            chipId = chipId,
            initialState = initial,
            initialValidation = initialCheck,
            traceSteps = outcome.traceSteps,
            finalState = outcome.finalState,
            finalValidation = outcome.finalValidation,
            notFoundUnderConservativeSearch = outcome.notFoundUnderConservativeSearch,
            tradeoffs = outcome.tradeoffs,
            notice = if (outcome.notFoundUnderConservativeSearch) {
                "Not found under conservative grid search. Choose a verified tradeoff below."
            } else {
                null
            },
        )
    }
}
