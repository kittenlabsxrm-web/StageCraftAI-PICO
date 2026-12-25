package com.kittenlabs.stagecraft.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeometryEngineTest {

    private val engine = GeometryEngine()
    private val tools = BoothTools(engine)

    @Test
    fun goldenCase1_cleanPerimeterLayoutPasses() {
        val state = LayoutState(
            version = 1,
            slotCatalogVersion = SlotCatalog.VERSION,
            constraint = ConstraintSpec("clean", "Clean", 4, 0.90, "Clean perimeter layout"),
            fixtures = listOf(
                SlotCatalog.resolvePlacement("c1", "Espresso Shelf", FixtureKind.DISPLAY_COUNTER, "LEFT_BACK"),
                SlotCatalog.resolvePlacement("c2", "Pastry Bar", FixtureKind.DISPLAY_COUNTER, "LEFT_FRONT"),
                SlotCatalog.resolvePlacement("p1", "Roast Plinth", FixtureKind.TALL_PLINTH, "RIGHT_BACK"),
                SlotCatalog.resolvePlacement("s1", "Lounge Planter", FixtureKind.SEATING_PLANTER, "RIGHT_FRONT"),
            ),
        )

        val result = engine.validate(state)
        assertTrue("Expected PASS but got $result", result.passed)
        assertEquals(ValidationSummaryCode.PASS, result.summaryCode)
        assertTrue("Expected non-empty BFS path", result.pathCells.isNotEmpty())
        assertTrue(result.blockingFixtureIds.isEmpty())
    }

    @Test
    fun goldenCase2_rescueBlockedEntryMovesBlockerAndPasses() {
        val run = ReplayFixtures.runReplay(ReplayFixtures.chipRescueEntry.id, tools)

        assertFalse("Initial state should be blocked", run.initialValidation.passed)
        assertTrue(
            "Expected c2 (CENTER_SPINE_FRONT) as blocker, got ${run.initialValidation.blockingFixtureIds}",
            "c2" in run.initialValidation.blockingFixtureIds,
        )
        assertTrue("Expected rescue to PASS, got ${run.finalValidation}", run.finalValidation.passed)
        assertFalse(run.notFoundUnderConservativeSearch)
        assertTrue(run.finalState.version > run.initialState.version)
        assertEquals(4, run.finalValidation.fixturesPlaced)
        assertTrue(run.traceSteps.any { it.toolName == "apply_slot_assignment" && it.movedFixtureId == "c2" })
    }

    @Test
    fun goldenCase3a_flushEdgesAllowedButOneCentimeterOverlapFails() {
        // Flush back-bar left edge (x = 1.20) with TALL_PLINTH (0.60 x 0.60) at BACK_LEFT (cx = 0.90 -> maxX = 1.20)
        val flushState = LayoutState(
            version = 1,
            slotCatalogVersion = SlotCatalog.VERSION,
            constraint = ConstraintSpec("flush", "Flush", 2, 0.90, "Exact flush touching"),
            fixtures = listOf(
                SlotCatalog.resolvePlacement("c1", "Left Back", FixtureKind.DISPLAY_COUNTER, "LEFT_BACK"),
                SlotCatalog.resolvePlacement("p1", "Back Left", FixtureKind.TALL_PLINTH, "BACK_LEFT"),
            ),
        )
        val flushResult = engine.validate(flushState)
        assertTrue("Flush edge touching should NOT be treated as overlap: $flushResult", flushResult.passed)

        // Penetrate by 0.01m along X
        val penetrated = flushState.copy(
            version = 2,
            fixtures = listOf(
                FixturePlacement("a", "A", FixtureKind.TALL_PLINTH, "BACK_LEFT", 1.00, 1.50, 0),
                FixturePlacement("b", "B", FixtureKind.TALL_PLINTH, "BACK_RIGHT", 1.59, 1.50, 0),
            ),
        )
        val overlapResult = engine.validate(penetrated)
        assertFalse(overlapResult.passed)
        assertEquals(ValidationSummaryCode.OVERLAP, overlapResult.summaryCode)
        assertEquals(listOf("a" to "b"), overlapResult.overlappingPairs)
    }

    @Test
    fun goldenCase3b_narrowCorridorPassesAt090ButFailsAt120() {
        val base = ReplayFixtures.initialStateFor(ReplayFixtures.chipTightenAisle.id)
        val at090 = engine.validate(
            base.copy(constraint = base.constraint.copy(minCorridorWidthM = 0.90))
        )
        assertTrue("Expected 1.10m raw gap to PASS at 0.90m threshold: $at090", at090.passed)

        val at120 = engine.validate(base)
        assertFalse("Expected 1.10m raw gap to FAIL at 1.20m threshold: $at120", at120.passed)
        assertEquals(ValidationSummaryCode.CORRIDOR_BLOCKED, at120.summaryCode)
        assertTrue(at120.blockedSpineCells.isNotEmpty())

        // Verify repair chip rescues the 1.20m layout cleanly
        val run = ReplayFixtures.runReplay(ReplayFixtures.chipTightenAisle.id, tools)
        assertTrue("Expected tighten_aisle repair to PASS: ${run.finalValidation}", run.finalValidation.passed)
    }

    @Test
    fun goldenCase3c_diagonalSqueezeCannotSlipThroughFourNeighborBfs() {
        // Place two obstacles touching diagonally near the center so a diagonal step could jump through,
        // while 4-neighbor BFS with inflated radius cannot.
        val diagState = LayoutState(
            version = 1,
            slotCatalogVersion = SlotCatalog.VERSION,
            constraint = ConstraintSpec("diag", "Diag", 2, 0.90, "Diagonal pinch test"),
            fixtures = listOf(
                FixturePlacement("d1", "Wall Left", FixtureKind.DISPLAY_COUNTER, "INNER_LEFT", 0.60, 1.80, 0),
                FixturePlacement("d2", "Center Left", FixtureKind.DISPLAY_COUNTER, "INNER_LEFT", 1.75, 1.80, 0),
                FixturePlacement("d3", "Center Right", FixtureKind.DISPLAY_COUNTER, "INNER_RIGHT", 2.95, 1.80, 0),
                FixturePlacement("d4", "Wall Right", FixtureKind.DISPLAY_COUNTER, "INNER_RIGHT", 3.60, 1.80, 0),
            ),
        )
        val result = engine.validate(diagState)
        assertFalse("Expected 4-neighbor BFS to block pinched barrier", result.pathFound)
    }

    @Test
    fun goldenCase3d_outOfBoundsAndEntranceBlockedDetected() {
        val oobState = LayoutState(
            version = 1,
            slotCatalogVersion = SlotCatalog.VERSION,
            constraint = ConstraintSpec("oob", "OOB", 1, 0.90, "Out of bounds"),
            fixtures = listOf(
                FixturePlacement("x1", "Outside", FixtureKind.TALL_PLINTH, "LEFT_BACK", 0.10, 1.50, 0),
            ),
        )
        val oobResult = engine.validate(oobState)
        assertEquals(ValidationSummaryCode.OUT_OF_BOUNDS, oobResult.summaryCode)
        assertEquals(listOf("x1"), oobResult.outOfBoundsIds)

        val entranceState = LayoutState(
            version = 1,
            slotCatalogVersion = SlotCatalog.VERSION,
            constraint = ConstraintSpec("ent", "Entrance", 1, 0.90, "Entrance blocked"),
            fixtures = listOf(
                FixturePlacement("e1", "Door Block", FixtureKind.DISPLAY_COUNTER, "CENTER_SPINE_FRONT", 2.00, 2.85, 0),
            ),
        )
        val entranceResult = engine.validate(entranceState)
        assertTrue(entranceResult.entranceBlocked)
        assertEquals(ValidationSummaryCode.ENTRANCE_BLOCKED, entranceResult.summaryCode)
    }

    @Test
    fun goldenCase4_overloadReturnsNotFoundAndOnlyVerifiedTradeoffs() {
        val run = ReplayFixtures.runReplay(ReplayFixtures.chipOverloadTradeoff.id, tools)

        assertFalse(run.initialValidation.passed)
        assertFalse(run.finalValidation.passed)
        assertTrue(
            "Expected conservative search to report not found for 8 display counters",
            run.notFoundUnderConservativeSearch,
        )
        assertTrue("Expected at least 1 verified tradeoff option", run.tradeoffs.isNotEmpty())
        for (option in run.tradeoffs) {
            val recheck = engine.validate(option.resultingState)
            assertTrue("Tradeoff ${option.id} must re-verify PASS: $recheck", recheck.passed)
            assertEquals(option.verifiedResult.layoutVersion, recheck.layoutVersion)
        }
    }

    @Test
    fun allFourChipsExecuteDeterministicallyAndSlotCatalogIsStable() {
        assertEquals("v1", SlotCatalog.VERSION)
        assertEquals(14, SlotCatalog.orderedSlots.size)
        val ids = SlotCatalog.orderedSlots.map { it.slotId }
        assertEquals("Slot IDs must be unique", ids.size, ids.toSet().size)

        val addCountersRun = ReplayFixtures.runReplay(ReplayFixtures.chipAddCounters.id, tools)
        assertFalse(addCountersRun.initialValidation.passed)
        assertTrue("Expected 6 counters to pack into perimeter slots and PASS: ${addCountersRun.finalValidation}", addCountersRun.finalValidation.passed)
        assertEquals(6, addCountersRun.finalValidation.fixturesPlaced)

        // Determinism check: identical runs produce identical layout versions & trace steps
        val repeatRun = ReplayFixtures.runReplay(ReplayFixtures.chipRescueEntry.id, tools)
        val firstRun = ReplayFixtures.runReplay(ReplayFixtures.chipRescueEntry.id, tools)
        assertEquals(firstRun.finalState, repeatRun.finalState)
        assertEquals(firstRun.traceSteps, repeatRun.traceSteps)
    }

    @Test
    fun relocateFixtureToNextOpenSlotMovesFixtureAndBumpsVersion() {
        val state = LayoutState(
            version = 3,
            slotCatalogVersion = SlotCatalog.VERSION,
            constraint = ConstraintSpec("reloc", "Relocate", 2, 0.90, "Relocate to next open slot"),
            fixtures = listOf(
                SlotCatalog.resolvePlacement("c1", "Espresso Shelf", FixtureKind.DISPLAY_COUNTER, "LEFT_BACK"),
                SlotCatalog.resolvePlacement("c2", "Pastry Bar", FixtureKind.DISPLAY_COUNTER, "LEFT_FRONT"),
            ),
        )

        val relocated = tools.relocateFixtureToNextOpenSlot(state, "c1")
        assertTrue("Expected open slot relocation for c1", relocated != null)
        val (nextState, nextSlotId) = relocated!!
        assertEquals("RIGHT_BACK", nextSlotId)
        assertEquals(4, nextState.version)
        val moved = nextState.fixtures.first { it.id == "c1" }
        assertEquals("RIGHT_BACK", moved.slotId)
        assertNotEquals("LEFT_BACK", moved.slotId)

        // Wrap-around check: moving from FRONT_RIGHT wraps back to the earliest open catalog slot (LEFT_BACK)
        val wrapState = LayoutState(
            version = 7,
            slotCatalogVersion = SlotCatalog.VERSION,
            constraint = ConstraintSpec("wrap", "Wrap", 1, 0.90, "Wrap around slot catalog"),
            fixtures = listOf(
                SlotCatalog.resolvePlacement("c9", "Corner Bar", FixtureKind.DISPLAY_COUNTER, "FRONT_RIGHT"),
            ),
        )
        val wrapped = tools.relocateFixtureToNextOpenSlot(wrapState, "c9")
        assertTrue("Expected wrap-around slot relocation for c9", wrapped != null)
        val (wrappedState, wrappedSlotId) = wrapped!!
        assertEquals("LEFT_BACK", wrappedSlotId)
        assertEquals(8, wrappedState.version)
        assertEquals("LEFT_BACK", wrappedState.fixtures.first { it.id == "c9" }.slotId)
    }

    @Test
    fun relocateFixtureToNextOpenSlotReturnsNullWhenUnknownOrNoOpenSlots() {
        val allCounterSlots = listOf(
            "LEFT_BACK",
            "LEFT_FRONT",
            "RIGHT_BACK",
            "RIGHT_FRONT",
            "FRONT_LEFT",
            "FRONT_RIGHT",
        )
        val fullState = LayoutState(
            version = 1,
            slotCatalogVersion = SlotCatalog.VERSION,
            constraint = ConstraintSpec("full", "Full", allCounterSlots.size, 0.90, "All counter slots occupied"),
            fixtures = allCounterSlots.mapIndexed { idx, slotId ->
                SlotCatalog.resolvePlacement("c${idx + 1}", "Counter ${idx + 1}", FixtureKind.DISPLAY_COUNTER, slotId)
            },
        )

        assertNull(tools.relocateFixtureToNextOpenSlot(fullState, "missing_fixture"))
        assertNull(tools.relocateFixtureToNextOpenSlot(fullState, "c1"))
    }
}
