package com.kittenlabs.stagecraft.core

// Pure Kotlin JVM domain models for StageCraft AI - Booth Rescue.
// Zero Android dependencies. Zero third-party geometry libraries.

data class BoothConfig(
    val widthM: Double = 4.0,
    val depthM: Double = 3.2,
    val cellSizeM: Double = 0.10,
    val backBar: Aabb2D = Aabb2D(minX = 1.20, maxX = 2.80, minZ = 0.00, maxZ = 0.80),
    val entranceApron: Aabb2D = Aabb2D(minX = 1.40, maxX = 2.60, minZ = 2.70, maxZ = 3.20),
    // Positioned in front of the tasting bar so a visitor's body center (clearance r up to 0.60m)
    // can reach the hero bar cleanly when the central corridor is open.
    val heroApron: Aabb2D = Aabb2D(minX = 1.40, maxX = 2.60, minZ = 1.15, maxZ = 1.60),
) {
    val gridCols: Int = kotlin.math.round(widthM / cellSizeM).toInt()
    val gridRows: Int = kotlin.math.round(depthM / cellSizeM).toInt()
}

data class Aabb2D(
    val minX: Double,
    val maxX: Double,
    val minZ: Double,
    val maxZ: Double,
) {
    val centerX: Double get() = (minX + maxX) * 0.5
    val centerZ: Double get() = (minZ + maxZ) * 0.5
    val width: Double get() = maxX - minX
    val depth: Double get() = maxZ - minZ

    fun inflated(margin: Double): Aabb2D = Aabb2D(
        minX = minX - margin,
        maxX = maxX + margin,
        minZ = minZ - margin,
        maxZ = maxZ + margin,
    )

    fun overlapsStrict(other: Aabb2D, eps: Double = 1e-4): Boolean {
        val overlapX = minOf(maxX, other.maxX) - maxOf(minX, other.minX)
        val overlapZ = minOf(maxZ, other.maxZ) - maxOf(minZ, other.minZ)
        return overlapX > eps && overlapZ > eps
    }
}

data class GridCell(val gx: Int, val gz: Int)

enum class FixtureKind(
    val displayName: String,
    val widthM: Double,
    val depthM: Double,
    val heightM: Double,
) {
    DISPLAY_COUNTER("Display Counter", widthM = 1.20, depthM = 0.60, heightM = 0.95),
    TALL_PLINTH("Tall Plinth", widthM = 0.60, depthM = 0.60, heightM = 1.25),
    SEATING_PLANTER("Seating Planter", widthM = 1.00, depthM = 0.60, heightM = 0.75),
}

enum class SlotZone {
    LEFT_WALL,
    RIGHT_WALL,
    BACK_FLANK,
    FRONT_FLANK,
    INNER_WING,
    CENTER_SPINE,
}

data class SlotSpec(
    val slotId: String,
    val label: String,
    val zone: SlotZone,
    val centerX: Double,
    val centerZ: Double,
    val yawDeg: Int,
    val allowedKinds: Set<FixtureKind>,
)

// FORBIDDEN: LLM writes final coordinates.
// Coordinates (centerX, centerZ, yawDeg) are resolved strictly from SlotCatalog by slotId.
data class FixturePlacement(
    val id: String,
    val label: String,
    val kind: FixtureKind,
    val slotId: String,
    val centerX: Double,
    val centerZ: Double,
    val yawDeg: Int,
) {
    fun footprint(): Aabb2D {
        val normalizedYaw = ((yawDeg % 180) + 180) % 180
        val effectiveW = if (normalizedYaw == 90) kind.depthM else kind.widthM
        val effectiveD = if (normalizedYaw == 90) kind.widthM else kind.depthM
        return Aabb2D(
            minX = centerX - effectiveW * 0.5,
            maxX = centerX + effectiveW * 0.5,
            minZ = centerZ - effectiveD * 0.5,
            maxZ = centerZ + effectiveD * 0.5,
        )
    }
}

data class ConstraintSpec(
    val id: String,
    val chipLabel: String,
    val targetFixtureCount: Int,
    val minCorridorWidthM: Double,
    val description: String,
)

data class LayoutState(
    val version: Int,
    val slotCatalogVersion: String,
    val fixtures: List<FixturePlacement>,
    val constraint: ConstraintSpec,
)

enum class ValidationSummaryCode {
    PASS,
    OUT_OF_BOUNDS,
    OVERLAP,
    ENTRANCE_BLOCKED,
    CORRIDOR_BLOCKED,
}

data class ValidationResult(
    val layoutVersion: Int,
    val passed: Boolean,
    val summaryCode: ValidationSummaryCode,
    val outOfBoundsIds: List<String>,
    val overlappingPairs: List<Pair<String, String>>,
    val entranceBlocked: Boolean,
    val pathFound: Boolean,
    val pathCells: List<GridCell>,
    val blockingFixtureIds: List<String>,
    val blockedSpineCells: List<GridCell>,
    val minCorridorWidthM: Double,
    val fixturesPlaced: Int,
)

data class AgentTraceStep(
    val stepIndex: Int,
    val toolName: String,
    val argsSummary: String,
    val resultSummary: String,
    val movedFixtureId: String? = null,
    val fromSlotId: String? = null,
    val toSlotId: String? = null,
    val resultingLayoutVersion: Int,
    val validationPassed: Boolean,
)

data class TradeoffOption(
    val id: String,
    val label: String,
    val rationale: String,
    val resultingState: LayoutState,
    val verifiedResult: ValidationResult,
)

enum class RunMode(val badgeText: String) {
    REPLAY("REPLAY (no API key)"),
    LIVE_BYOK("LIVE · BYOK"),
}

data class AgentRunResult(
    val mode: RunMode,
    val modelLabel: String,
    val chipId: String,
    val initialState: LayoutState,
    val initialValidation: ValidationResult,
    val traceSteps: List<AgentTraceStep>,
    val finalState: LayoutState,
    val finalValidation: ValidationResult,
    val notFoundUnderConservativeSearch: Boolean,
    val tradeoffs: List<TradeoffOption>,
    val notice: String? = null,
)
