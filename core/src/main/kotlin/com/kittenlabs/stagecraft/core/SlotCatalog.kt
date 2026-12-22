package com.kittenlabs.stagecraft.core

// Fixed, deterministically ordered candidate slot catalog for the 4.0m x 3.2m
// Specialty Coffee Pop-Up Booth.
// FORBIDDEN: Changing ordering without bumping VERSION (breaks replay determinism).
object SlotCatalog {
    const val VERSION = "v1"

    private val allKinds = setOf(
        FixtureKind.DISPLAY_COUNTER,
        FixtureKind.TALL_PLINTH,
        FixtureKind.SEATING_PLANTER,
    )
    private val plinthOnly = setOf(FixtureKind.TALL_PLINTH)
    private val compactKinds = setOf(FixtureKind.TALL_PLINTH, FixtureKind.SEATING_PLANTER)

    val orderedSlots: List<SlotSpec> = listOf(
        // Perimeter left wall (yaw 90 -> depth 0.60 along X in [0.00, 0.60])
        SlotSpec(
            slotId = "LEFT_BACK",
            label = "Left Wall Back",
            zone = SlotZone.LEFT_WALL,
            centerX = 0.30,
            centerZ = 0.60,
            yawDeg = 90,
            allowedKinds = allKinds,
        ),
        SlotSpec(
            slotId = "LEFT_MID",
            label = "Left Wall Mid",
            zone = SlotZone.LEFT_WALL,
            centerX = 0.30,
            centerZ = 1.60,
            yawDeg = 90,
            allowedKinds = compactKinds,
        ),
        SlotSpec(
            slotId = "LEFT_FRONT",
            label = "Left Wall Front",
            zone = SlotZone.LEFT_WALL,
            centerX = 0.30,
            centerZ = 1.90,
            yawDeg = 90,
            allowedKinds = allKinds,
        ),
        // Perimeter right wall (yaw 90 -> depth 0.60 along X in [3.40, 4.00])
        SlotSpec(
            slotId = "RIGHT_BACK",
            label = "Right Wall Back",
            zone = SlotZone.RIGHT_WALL,
            centerX = 3.70,
            centerZ = 0.60,
            yawDeg = 90,
            allowedKinds = allKinds,
        ),
        SlotSpec(
            slotId = "RIGHT_MID",
            label = "Right Wall Mid",
            zone = SlotZone.RIGHT_WALL,
            centerX = 3.70,
            centerZ = 1.60,
            yawDeg = 90,
            allowedKinds = compactKinds,
        ),
        SlotSpec(
            slotId = "RIGHT_FRONT",
            label = "Right Wall Front",
            zone = SlotZone.RIGHT_WALL,
            centerX = 3.70,
            centerZ = 1.90,
            yawDeg = 90,
            allowedKinds = allKinds,
        ),
        // Back wall flanks next to fixed tasting bar [1.20..2.80, 0.00..0.80]
        SlotSpec(
            slotId = "BACK_LEFT",
            label = "Back Left Flank",
            zone = SlotZone.BACK_FLANK,
            centerX = 0.90,
            centerZ = 0.30,
            yawDeg = 0,
            allowedKinds = plinthOnly,
        ),
        SlotSpec(
            slotId = "BACK_RIGHT",
            label = "Back Right Flank",
            zone = SlotZone.BACK_FLANK,
            centerX = 3.10,
            centerZ = 0.30,
            yawDeg = 0,
            allowedKinds = plinthOnly,
        ),
        // Front flanks outside entrance apron [1.40..2.60, 2.70..3.20]
        SlotSpec(
            slotId = "FRONT_LEFT",
            label = "Front Left Anchor",
            zone = SlotZone.FRONT_FLANK,
            centerX = 0.70,
            centerZ = 2.90,
            yawDeg = 0,
            allowedKinds = allKinds,
        ),
        SlotSpec(
            slotId = "FRONT_RIGHT",
            label = "Front Right Anchor",
            zone = SlotZone.FRONT_FLANK,
            centerX = 3.30,
            centerZ = 2.90,
            yawDeg = 0,
            allowedKinds = allKinds,
        ),
        // Inner wings (1.10m raw gap between INNER_LEFT maxX=1.45 and INNER_RIGHT minX=2.55)
        SlotSpec(
            slotId = "INNER_LEFT",
            label = "Inner Left Wing",
            zone = SlotZone.INNER_WING,
            centerX = 1.15,
            centerZ = 1.85,
            yawDeg = 0,
            allowedKinds = plinthOnly,
        ),
        SlotSpec(
            slotId = "INNER_RIGHT",
            label = "Inner Right Wing",
            zone = SlotZone.INNER_WING,
            centerX = 2.85,
            centerZ = 1.85,
            yawDeg = 0,
            allowedKinds = plinthOnly,
        ),
        // Center spine conflict slots (used for blocked initial scenes)
        SlotSpec(
            slotId = "CENTER_SPINE_MID",
            label = "Center Spine Mid",
            zone = SlotZone.CENTER_SPINE,
            centerX = 2.00,
            centerZ = 1.55,
            yawDeg = 0,
            allowedKinds = allKinds,
        ),
        SlotSpec(
            slotId = "CENTER_SPINE_FRONT",
            label = "Center Spine Front",
            zone = SlotZone.CENTER_SPINE,
            centerX = 2.00,
            centerZ = 2.25,
            yawDeg = 0,
            allowedKinds = allKinds,
        ),
    )

    private val byId: Map<String, SlotSpec> = orderedSlots.associateBy { it.slotId }

    fun getSlot(slotId: String): SlotSpec =
        byId[slotId] ?: throw IllegalArgumentException("Unknown slotId '$slotId' in catalog $VERSION")

    fun resolvePlacement(
        id: String,
        label: String,
        kind: FixtureKind,
        slotId: String,
    ): FixturePlacement {
        val spec = getSlot(slotId)
        require(kind in spec.allowedKinds) {
            "Fixture kind $kind is not allowed in slot ${spec.slotId}"
        }
        return FixturePlacement(
            id = id,
            label = label,
            kind = kind,
            slotId = spec.slotId,
            centerX = spec.centerX,
            centerZ = spec.centerZ,
            yawDeg = spec.yawDeg,
        )
    }

    fun slotsFor(kind: FixtureKind, includeCenterSpine: Boolean = false): List<SlotSpec> =
        orderedSlots.filter { slot ->
            kind in slot.allowedKinds && (includeCenterSpine || slot.zone != SlotZone.CENTER_SPINE)
        }
}
