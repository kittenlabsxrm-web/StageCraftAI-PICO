package com.kittenlabs.stagecraft.core

import java.util.ArrayDeque

// Pure Kotlin deterministic spatial validator.
// Checks:
// 1. Exact AABB booth bounds & reserved back-bar clearance.
// 2. Strict interior pairwise AABB overlap (flush edges touching are allowed).
// 3. Entrance apron clearance.
// 4. Conservative inflated 2D grid (cellSize = 0.10m) + 4-neighbor BFS path
//    (no diagonal corner cutting) from entrance apron to hero tasting-bar apron.
// NOTE: Conservative grid search checks this project's configured threshold only;
// it is NOT formal accessibility or fire-code certification.
class GeometryEngine(val config: BoothConfig = BoothConfig()) {

    companion object {
        private const val EPS = 1e-4
        private val DIRS = arrayOf(
            intArrayOf(0, -1),
            intArrayOf(0, 1),
            intArrayOf(-1, 0),
            intArrayOf(1, 0),
        )
    }

    fun validate(state: LayoutState): ValidationResult {
        val minCorridor = state.constraint.minCorridorWidthM
        val radius = minCorridor * 0.5
        val fixtures = state.fixtures

        // 1. Exact bounds and back-bar collision
        val outOfBounds = mutableListOf<String>()
        val entranceBlockers = mutableListOf<String>()
        for (fixture in fixtures) {
            val box = fixture.footprint()
            val insideBooth = box.minX >= -EPS &&
                box.maxX <= config.widthM + EPS &&
                box.minZ >= -EPS &&
                box.maxZ <= config.depthM + EPS
            if (!insideBooth || box.overlapsStrict(config.backBar, EPS)) {
                outOfBounds.add(fixture.id)
            }
            if (box.overlapsStrict(config.entranceApron, EPS)) {
                entranceBlockers.add(fixture.id)
            }
        }

        // 2. Strict interior pairwise overlap
        val overlappingPairs = mutableListOf<Pair<String, String>>()
        for (i in fixtures.indices) {
            val boxA = fixtures[i].footprint()
            for (j in i + 1 until fixtures.size) {
                val boxB = fixtures[j].footprint()
                if (boxA.overlapsStrict(boxB, EPS)) {
                    overlappingPairs.add(fixtures[i].id to fixtures[j].id)
                }
            }
        }

        // 3. Conservative inflated 2D occupancy grid + 4-neighbor BFS
        val blocked = buildBlockedGrid(fixtures, radius)
        val path = findShortestPath(blocked)
        val pathFound = path.isNotEmpty()
        val entranceBlocked = entranceBlockers.isNotEmpty()

        val summaryCode = when {
            outOfBounds.isNotEmpty() -> ValidationSummaryCode.OUT_OF_BOUNDS
            overlappingPairs.isNotEmpty() -> ValidationSummaryCode.OVERLAP
            entranceBlocked -> ValidationSummaryCode.ENTRANCE_BLOCKED
            !pathFound -> ValidationSummaryCode.CORRIDOR_BLOCKED
            else -> ValidationSummaryCode.PASS
        }

        val blockingIds = linkedSetOf<String>()
        if (summaryCode != ValidationSummaryCode.PASS) {
            blockingIds.addAll(outOfBounds)
            blockingIds.addAll(entranceBlockers)
            for ((a, b) in overlappingPairs) {
                blockingIds.add(a)
                blockingIds.add(b)
            }
            if (!pathFound) {
                blockingIds.addAll(identifyPathBlockers(fixtures, radius))
            }
        }

        val blockedSpine = if (pathFound) {
            emptyList()
        } else {
            collectBlockedSpineCells(blocked)
        }

        return ValidationResult(
            layoutVersion = state.version,
            passed = summaryCode == ValidationSummaryCode.PASS,
            summaryCode = summaryCode,
            outOfBoundsIds = outOfBounds,
            overlappingPairs = overlappingPairs,
            entranceBlocked = entranceBlocked,
            pathFound = pathFound,
            pathCells = path,
            blockingFixtureIds = blockingIds.toList(),
            blockedSpineCells = blockedSpine,
            minCorridorWidthM = minCorridor,
            fixturesPlaced = fixtures.size,
        )
    }

    fun buildBlockedGrid(fixtures: List<FixturePlacement>, radius: Double): BooleanArray {
        val cols = config.gridCols
        val rows = config.gridRows
        val blocked = BooleanArray(cols * rows)
        val inflatedObstacles = buildList {
            add(config.backBar.inflated(radius))
            for (fixture in fixtures) {
                add(fixture.footprint().inflated(radius))
            }
        }

        for (gz in 0 until rows) {
            val cellMinZ = gz * config.cellSizeM
            val cellMaxZ = (gz + 1) * config.cellSizeM
            for (gx in 0 until cols) {
                val cellMinX = gx * config.cellSizeM
                val cellMaxX = (gx + 1) * config.cellSizeM
                val idx = gz * cols + gx

                // Shrink left, right, and back walls inward by radius; front edge stays open for entry.
                val hitsWall = cellMinX < radius - EPS ||
                    cellMaxX > config.widthM - radius + EPS ||
                    cellMinZ < radius - EPS
                if (hitsWall) {
                    blocked[idx] = true
                    continue
                }

                val cellBox = Aabb2D(cellMinX, cellMaxX, cellMinZ, cellMaxZ)
                for (obs in inflatedObstacles) {
                    if (cellBox.overlapsStrict(obs, EPS)) {
                        blocked[idx] = true
                        break
                    }
                }
            }
        }
        return blocked
    }

    private fun findShortestPath(blocked: BooleanArray): List<GridCell> {
        val cols = config.gridCols
        val rows = config.gridRows
        val total = cols * rows
        val visited = BooleanArray(total)
        val parent = IntArray(total) { -1 }
        val isGoal = BooleanArray(total)
        val queue = ArrayDeque<Int>()

        for (gz in 0 until rows) {
            val cz = (gz + 0.5) * config.cellSizeM
            for (gx in 0 until cols) {
                val cx = (gx + 0.5) * config.cellSizeM
                val idx = gz * cols + gx
                if (inZone(cx, cz, config.heroApron)) {
                    isGoal[idx] = true
                }
                if (!blocked[idx] && inZone(cx, cz, config.entranceApron)) {
                    visited[idx] = true
                    queue.add(idx)
                }
            }
        }

        var goalIdx = -1
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            if (isGoal[cur]) {
                goalIdx = cur
                break
            }
            val cx = cur % cols
            val cz = cur / cols
            for (d in DIRS) {
                val nx = cx + d[0]
                val nz = cz + d[1]
                if (nx !in 0 until cols || nz !in 0 until rows) continue
                val nIdx = nz * cols + nx
                if (visited[nIdx] || blocked[nIdx]) continue
                visited[nIdx] = true
                parent[nIdx] = cur
                queue.add(nIdx)
            }
        }

        if (goalIdx == -1) return emptyList()
        val path = mutableListOf<GridCell>()
        var cur = goalIdx
        while (cur != -1) {
            path.add(GridCell(cur % cols, cur / cols))
            cur = parent[cur]
        }
        path.reverse()
        return path
    }

    private fun identifyPathBlockers(fixtures: List<FixturePlacement>, radius: Double): List<String> {
        val spine = Aabb2D(
            minX = config.entranceApron.minX,
            maxX = config.entranceApron.maxX,
            minZ = config.heroApron.minZ,
            maxZ = config.entranceApron.maxZ,
        )
        // Prefer fixtures whose single removal restores path connectivity, ordered closest to booth centerline.
        val boothCenterX = config.widthM * 0.5
        val decisive = fixtures.filter { candidate ->
            val without = fixtures.filterNot { it.id == candidate.id }
            findShortestPath(buildBlockedGrid(without, radius)).isNotEmpty()
        }.sortedBy { kotlin.math.abs(it.centerX - boothCenterX) }.map { it.id }
        if (decisive.isNotEmpty()) return decisive

        // Fallback: all fixtures whose inflated zone intersects the central spine, closest to centerline first.
        return fixtures.filter { f ->
            f.footprint().inflated(radius).overlapsStrict(spine, EPS)
        }.sortedBy { kotlin.math.abs(it.centerX - boothCenterX) }.map { it.id }
    }

    private fun collectBlockedSpineCells(blocked: BooleanArray): List<GridCell> {
        val cols = config.gridCols
        val rows = config.gridRows
        val cells = mutableListOf<GridCell>()
        for (gz in 0 until rows) {
            val cz = (gz + 0.5) * config.cellSizeM
            if (cz < config.heroApron.minZ || cz > config.entranceApron.maxZ) continue
            for (gx in 0 until cols) {
                val cx = (gx + 0.5) * config.cellSizeM
                if (cx < config.entranceApron.minX || cx > config.entranceApron.maxX) continue
                if (blocked[gz * cols + gx]) {
                    cells.add(GridCell(gx, gz))
                }
            }
        }
        return cells
    }

    private fun inZone(x: Double, z: Double, zone: Aabb2D): Boolean =
        x >= zone.minX - EPS && x <= zone.maxX + EPS &&
            z >= zone.minZ - EPS && z <= zone.maxZ + EPS
}
