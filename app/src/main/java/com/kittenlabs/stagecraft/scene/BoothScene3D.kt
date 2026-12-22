package com.kittenlabs.stagecraft.scene

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Log
import com.kittenlabs.stagecraft.core.BoothConfig
import com.kittenlabs.stagecraft.core.FixtureKind
import com.kittenlabs.stagecraft.core.FixturePlacement
import com.kittenlabs.stagecraft.core.GridCell
import com.kittenlabs.stagecraft.state.StageCraftUiState
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.Resource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Museum-grade miniature Kyoto Hinoki Specialty Coffee Pop-Up Booth ("KISSA CRAFT")
// aligned parallel (yaw = 0) with the living room coffee table, cohesive pale-hinoki PBR .glb assets,
// soft ambient contact shadow decals, warm indirect cove lighting, and translucent emerald AR path.
class BoothScene3D(val config: BoothConfig = BoothConfig()) {

    companion object {
        private const val TAG = "BoothScene3D"
        const val DIORAMA_SCALE = 0.21f
        private const val MAX_PATH_TILES = 110
        val DIORAMA_POSITION = Vector3(-0.32f, 0.96f, -1.76f)
        val DIORAMA_ROTATION = EulerAngles(0f, 0f, 0f)
    }

    private data class FixtureVisual(
        val root: Entity,
        val kind: FixtureKind,
        val frameGroup: Entity,
        val frameBars: List<ModelEntity>,
        val ownedIds: MutableList<Long>,
        var loadJob: Job? = null,
    )

    val rootEntity: Entity = Entity().apply {
        setName("BoothDioramaRoot")
    }

    private val shellLayer = Entity().apply { setName("BoothShell") }
    private val indicatorLayer = Entity().apply { setName("FloorIndicators") }
    private val fixtureLayer = Entity().apply { setName("FixtureLayer") }

    private val fixtureVisuals = mutableMapOf<String, FixtureVisual>()
    private val entityToFixtureId = mutableMapOf<Long, String>()
    private val pathTilePool = mutableListOf<ModelEntity>()
    private val globalResources = mutableListOf<Resource>()

    // Tracked global materials (cohesive pale Japanese hinoki / cream lime-plaster / champagne brass)
    private val matHinokiTrim = pbr(0.82f, 0.71f, 0.55f, roughness = 0.56f)
    private val matHinokiSlat = pbr(0.76f, 0.63f, 0.46f, roughness = 0.54f)
    private val matBrass = pbr(0.84f, 0.72f, 0.48f, roughness = 0.30f, metallic = 0.72f)
    private val matEntrySlate = pbr(0.28f, 0.30f, 0.32f, roughness = 0.78f)
    private val matCreamFallback = pbr(0.95f, 0.92f, 0.87f, roughness = 0.78f)

    // Translucent unlit AR spatial indicator materials (bound strictly to GeometryEngine output)
    private val matPassRibbon = unlitTranslucent(0.26f, 0.90f, 0.58f, 0.38f)
    private val matFailStrip = unlitTranslucent(0.96f, 0.34f, 0.30f, 0.40f)
    private val matFailFrame = unlitTranslucent(0.96f, 0.34f, 0.30f, 0.72f)
    private val matGoldSelect = unlitTranslucent(0.98f, 0.82f, 0.38f, 0.74f)
    private val matWarmLedGlow = unlit(1.00f, 0.95f, 0.82f)

    // Thin unit slab meshes (run-length merged for zero-seam, zero-zebra translucent AR ribbons)
    private val pathTileMesh = MeshResource.createBox(Vector3(1f, 0.004f, 1f), 0.001f).track()
    private val blockedTileMesh = MeshResource.createBox(Vector3(0.198f, 0.004f, 0.198f), 0.001f).track()
    private val unitBarMesh = MeshResource.createBox(Vector3(1f, 1f, 1f), 0.02f).track()

    private var shadowMat: UnlitMaterial? = null

    private var built = false
    private var staticAssetJob: Job? = null
    private var destroyed = false
    private var lastScope: CoroutineScope? = null

    fun buildOnce(context: Context, scope: CoroutineScope) {
        if (built) return
        built = true
        lastScope = scope

        rootEntity.components[TransformComponent::class.java]?.apply {
            setPosition(DIORAMA_POSITION)
            setEulerAngles(DIORAMA_ROTATION)
            setScaleVector(Vector3(DIORAMA_SCALE, DIORAMA_SCALE, DIORAMA_SCALE))
        }

        // Match daylight streaming from the left living-room window with richer shadow contrast
        val keyLight = Entity().apply {
            setName("BoothKeyLight")
            components.set(DirectionalLightComponent(Color4(1.0f, 0.95f, 0.87f, 1.0f), 1.55f))
            components[TransformComponent::class.java]?.setEulerAngles(EulerAngles(40f, 52f, 0f))
        }
        val fillLight = Entity().apply {
            setName("BoothFillLight")
            components.set(DirectionalLightComponent(Color4(0.90f, 0.94f, 1.0f, 1.0f), 0.48f))
            components[TransformComponent::class.java]?.setEulerAngles(EulerAngles(28f, -125f, 0f))
        }
        rootEntity.addChild(keyLight)
        rootEntity.addChild(fillLight)

        rootEntity.addChild(shellLayer)
        rootEntity.addChild(indicatorLayer)
        rootEntity.addChild(fixtureLayer)

        val floorMat = createTexturedPbr(context, "textures/floor_oak.jpg", roughness = 0.60f) ?: matHinokiTrim
        val plasterMat = createTexturedPbr(context, "textures/wall_plaster.jpg", roughness = 0.86f) ?: matCreamFallback
        val signageMat = createTexturedUnlit(context, "textures/booth_signage.jpg") ?: matCreamFallback
        shadowMat = createTexturedTranslucentUnlit(context, "textures/shadow_soft.png", alpha = 0.88f)

        buildArchitecturalShell(floorMat, plasterMat, signageMat)
        buildPathTilePool()

        // Async load cohesive Kyoto hinoki espresso bar GLB onto fixed back tasting bar zone
        staticAssetJob = scope.launch {
            loadHeroCoffeeCart()
        }
    }

    private fun buildArchitecturalShell(
        floorMat: Material,
        plasterMat: Material,
        signageMat: Material,
    ) {
        val w = config.widthM.toFloat()
        val d = config.depthM.toFloat()

        // Soft contact shadow grounding the booth plinth naturally onto the living-room coffee table
        shadowMat?.let { sm ->
            shellLayer.addChild(
                box("PlinthTableShadow", Vector3(w + 0.58f, 0.002f, d + 0.58f), 0.001f, sm, Vector3(0.06f, -0.055f, 0.04f))
            )
        }

        // Clean chamfered pale-hinoki architectural scale-model plinth with delicate brass reveal
        shellLayer.addChild(box("PlinthBase", Vector3(w + 0.24f, 0.050f, d + 0.24f), 0.020f, matHinokiTrim, Vector3(0f, -0.026f, 0f)))
        shellLayer.addChild(box("BrassTrimFront", Vector3(w + 0.245f, 0.010f, 0.014f), 0.003f, matBrass, Vector3(0f, -0.016f, (d + 0.24f) * 0.5f)))
        shellLayer.addChild(box("BrassTrimLeft", Vector3(0.014f, 0.010f, d + 0.245f), 0.003f, matBrass, Vector3(-(w + 0.24f) * 0.5f, -0.016f, 0f)))
        shellLayer.addChild(box("BrassTrimRight", Vector3(0.014f, 0.010f, d + 0.245f), 0.003f, matBrass, Vector3((w + 0.24f) * 0.5f, -0.016f, 0f)))

        // Pale blonde hinoki oak floor deck (top flush at y = 0.0f)
        shellLayer.addChild(box("OakFloorDeck", Vector3(w, 0.03f, d), 0.008f, floorMat, Vector3(0f, -0.015f, 0f)))

        // Warm cream lime-plaster architectural pavilion wall with fine vertical hinoki slat wings
        val wallH = 1.80f
        val backZ = -d * 0.5f - 0.04f
        shellLayer.addChild(box("BackWallPlaster", Vector3(w + 0.20f, wallH, 0.08f), 0.015f, plasterMat, Vector3(0f, wallH * 0.5f, backZ)))
        shellLayer.addChild(box("BackWallCap", Vector3(w + 0.22f, 0.026f, 0.10f), 0.008f, matHinokiTrim, Vector3(0f, wallH + 0.012f, backZ)))
        // Recessed warm indirect LED cove strip across top edge of pavilion wall
        shellLayer.addChild(box("TopCoveLed", Vector3(w + 0.14f, 0.020f, 0.020f), 0.006f, matWarmLedGlow, Vector3(0f, wallH - 0.012f, backZ + 0.045f)))

        // Dense fine pale-hinoki fluted louver wings flanking a serene central plaster bay
        val slatCount = 9
        val wingStart = 0.14f
        val slatStep = 0.088f
        for (i in 0 until slatCount) {
            val offsetFromEdge = wingStart + i * slatStep
            shellLayer.addChild(box("SlatL_$i", Vector3(0.044f, wallH - 0.05f, 0.032f), 0.005f, matHinokiSlat, Vector3(-w * 0.5f + offsetFromEdge, wallH * 0.5f, backZ + 0.048f)))
            shellLayer.addChild(box("SlatR_$i", Vector3(0.044f, wallH - 0.05f, 0.032f), 0.005f, matHinokiSlat, Vector3(w * 0.5f - offsetFromEdge, wallH * 0.5f, backZ + 0.048f)))
        }
        // Subtle vertical warm LED accent tubes at inner edges of slat wings
        val innerWingX = w * 0.5f - (wingStart + (slatCount - 1) * slatStep + 0.06f)
        shellLayer.addChild(box("VerticalLedL", Vector3(0.018f, wallH - 0.08f, 0.018f), 0.005f, matWarmLedGlow, Vector3(-innerWingX, wallH * 0.5f, backZ + 0.045f)))
        shellLayer.addChild(box("VerticalLedR", Vector3(0.018f, wallH - 0.08f, 0.018f), 0.005f, matWarmLedGlow, Vector3(innerWingX, wallH * 0.5f, backZ + 0.045f)))

        // Refined 16:9 "KISSA CRAFT" brand signage plaque cleanly clearing the 1.18m espresso bar
        val signW = 1.18f
        val signH = 0.66f
        val signY = 1.38f
        val signZ = backZ + 0.050f
        shellLayer.addChild(box("SignBacking", Vector3(signW + 0.048f, signH + 0.048f, 0.018f), 0.007f, matBrass, Vector3(0f, signY, signZ - 0.009f)))
        shellLayer.addChild(box("SignGraphic", Vector3(signW, signH, 0.012f), 0.004f, signageMat, Vector3(0f, signY, signZ)))

        // Warm indirect baseboard wash behind espresso bar
        shellLayer.addChild(box("WarmCoveGlow", Vector3(1.66f, 0.018f, 0.018f), 0.006f, matWarmLedGlow, Vector3(0f, 0.08f, backZ + 0.045f)))

        // Soft contact shadow under fixed Hero Espresso Bar
        val bar = config.backBar
        val barPos = toLocal(bar.centerX, bar.centerZ)
        shadowMat?.let { sm ->
            shellLayer.addChild(
                box("HeroBarShadow", Vector3(1.72f, 0.002f, 0.90f), 0.001f, sm, Vector3(barPos.x, 0.002f, barPos.z + 0.02f))
            )
        }

        // Refined entrance welcome threshold flush on floor
        val entry = config.entranceApron
        val entryPos = toLocal(entry.centerX, entry.centerZ)
        shellLayer.addChild(
            box("EntryZone", Vector3(entry.width.toFloat(), 0.006f, entry.depth.toFloat()), 0.003f, matEntrySlate, Vector3(entryPos.x, 0.003f, entryPos.z))
        )
        shellLayer.addChild(
            box("EntryBrassLine", Vector3(entry.width.toFloat(), 0.008f, 0.045f), 0.003f, matBrass, Vector3(entryPos.x, 0.004f, d * 0.5f - 0.025f))
        )
    }

    private suspend fun loadHeroCoffeeCart() {
        try {
            val cart = withContext(Dispatchers.Main) {
                Entity.loadSuspend("asset://models/hero_coffee_cart.glb")
            }
            if (destroyed) {
                cart.destroy(true)
                return
            }
            val bar = config.backBar
            val barPos = toLocal(bar.centerX, bar.centerZ)
            cart.setName("HeroCoffeeCart")
            cart.components[TransformComponent::class.java]?.setPosition(Vector3(barPos.x, 0f, barPos.z))
            shellLayer.addChild(cart)
            Log.i(TAG, "Loaded hero_coffee_cart.glb successfully")
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to load hero_coffee_cart.glb", t)
            // Keep graceful visible fallback if asset ever fails
            val bar = config.backBar
            val barPos = toLocal(bar.centerX, bar.centerZ)
            shellLayer.addChild(box("HeroBarFallback", Vector3(1.50f, 0.88f, 0.70f), 0.03f, matHinokiTrim, Vector3(barPos.x, 0.44f, barPos.z)))
        }
    }

    private fun buildPathTilePool() {
        for (i in 0 until MAX_PATH_TILES) {
            val tile = ModelEntity(pathTileMesh, matPassRibbon).apply {
                setName("PathRibbon_$i")
                enabled = false
            }
            indicatorLayer.addChild(tile)
            pathTilePool.add(tile)
        }
    }

    fun update(state: StageCraftUiState, scope: CoroutineScope? = lastScope) {
        val activeIds = state.animatedFixtures.map { it.id }.toSet()
        val toRemove = fixtureVisuals.keys.filterNot { it in activeIds }
        for (id in toRemove) {
            fixtureVisuals.remove(id)?.let { visual ->
                visual.loadJob?.cancel()
                visual.ownedIds.forEach { entityToFixtureId.remove(it) }
                visual.root.destroy(true)
            }
        }

        val blockerSet = state.currentValidation.blockingFixtureIds.toSet()
        for (placement in state.animatedFixtures) {
            val existing = fixtureVisuals[placement.id]
            val visual = if (existing == null || existing.kind != placement.kind) {
                existing?.let {
                    it.loadJob?.cancel()
                    it.ownedIds.forEach { oid -> entityToFixtureId.remove(oid) }
                    it.root.destroy(true)
                }
                createFixtureVisual(placement, scope).also { created ->
                    fixtureVisuals[placement.id] = created
                    fixtureLayer.addChild(created.root)
                }
            } else {
                existing
            }

            val pos = toLocal(placement.centerX, placement.centerZ)
            val visualYaw = if (placement.yawDeg == 90 && placement.centerX > config.widthM * 0.65) {
                -90f
            } else {
                placement.yawDeg.toFloat()
            }
            visual.root.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(pos.x, 0f, pos.z))
                setEulerAngles(EulerAngles(0f, visualYaw, 0f))
            }

            // Sleek flush floor perimeter frame (coral red when blocking, champagne gold when selected)
            val isBlocked = placement.id in blockerSet && !state.isAnimating
            val isSelected = placement.id == state.selectedFixtureId
            when {
                isBlocked -> {
                    visual.frameGroup.enabled = true
                    visual.frameBars.forEach { it.components.set(ModelComponent(unitBarMesh, matFailFrame)) }
                }
                isSelected -> {
                    visual.frameGroup.enabled = true
                    visual.frameBars.forEach { it.components.set(ModelComponent(unitBarMesh, matGoldSelect)) }
                }
                else -> {
                    visual.frameGroup.enabled = false
                }
            }
        }

        // Translucent flush AR floor overlay: seamless run-length emerald ribbon (PASS) or soft coral blocked zone (FAIL)
        val isPass = state.currentValidation.passed
        if (isPass) {
            val runs = mergePathRuns(state.currentValidation.pathCells)
            for (i in 0 until MAX_PATH_TILES) {
                val tile = pathTilePool[i]
                if (i < runs.size && !state.isAnimating) {
                    val run = runs[i]
                    val local = toLocal(run.centerX, run.centerZ)
                    tile.enabled = true
                    tile.components.set(ModelComponent(pathTileMesh, matPassRibbon))
                    tile.components[TransformComponent::class.java]?.apply {
                        setPosition(Vector3(local.x, 0.005f, local.z))
                        setScaleVector(Vector3(run.width.toFloat(), 1f, run.depth.toFloat()))
                    }
                } else {
                    tile.enabled = false
                }
            }
        } else {
            val cells = sampleBlockedZone(state.currentValidation.blockedSpineCells, MAX_PATH_TILES)
            for (i in 0 until MAX_PATH_TILES) {
                val tile = pathTilePool[i]
                if (i < cells.size && !state.isAnimating) {
                    val cell = cells[i]
                    val wx = (cell.gx + 0.5) * config.cellSizeM
                    val wz = (cell.gz + 0.5) * config.cellSizeM
                    val local = toLocal(wx, wz)
                    tile.enabled = true
                    tile.components.set(ModelComponent(blockedTileMesh, matFailStrip))
                    tile.components[TransformComponent::class.java]?.apply {
                        setPosition(Vector3(local.x, 0.005f, local.z))
                        setScaleVector(Vector3(1f, 1f, 1f))
                    }
                } else {
                    tile.enabled = false
                }
            }
        }
    }

    private fun createFixtureVisual(placement: FixturePlacement, scope: CoroutineScope?): FixtureVisual {
        val root = Entity().apply { setName("Fixture_${placement.id}") }
        val w = placement.kind.widthM.toFloat()
        val d = placement.kind.depthM.toFloat()
        val ownedIds = mutableListOf(root.id)
        entityToFixtureId[root.id] = placement.id

        // Soft ambient contact shadow grounding every fixture onto the pale-hinoki floor deck
        shadowMat?.let { sm ->
            root.addChild(
                box("Shadow_${placement.id}", Vector3(w + 0.16f, 0.002f, d + 0.16f), 0.001f, sm, Vector3(0f, 0.002f, 0.02f))
            )
        }

        // Sleek flush floor outline frame (coral red when blocking, champagne gold when selected)
        val pad = 0.055f
        val barT = 0.042f
        val barH = 0.016f
        val frameGroup = Entity().apply {
            setName("FloorFrame_${placement.id}")
            enabled = false
        }
        val halfW = w * 0.5f + pad
        val halfD = d * 0.5f + pad
        val frameBars = listOf(
            scaledBar("N", Vector3(w + pad * 2 + barT, barH, barT), Vector3(0f, barH * 0.5f, -halfD)),
            scaledBar("S", Vector3(w + pad * 2 + barT, barH, barT), Vector3(0f, barH * 0.5f, halfD)),
            scaledBar("W", Vector3(barT, barH, d + pad * 2 + barT), Vector3(-halfW, barH * 0.5f, 0f)),
            scaledBar("E", Vector3(barT, barH, d + pad * 2 + barT), Vector3(halfW, barH * 0.5f, 0f)),
        )
        frameBars.forEach { frameGroup.addChild(it) }
        root.addChild(frameGroup)

        val visual = FixtureVisual(root, placement.kind, frameGroup, frameBars, ownedIds)

        // Async load real CC0 Poly Haven GLB asset(s)
        visual.loadJob = scope?.launch {
            try {
                when (placement.kind) {
                    FixtureKind.DISPLAY_COUNTER -> {
                        val model = Entity.loadSuspend("asset://models/fixture_display_counter.glb")
                        attachLoadedModel(visual, model, Vector3(0f, 0f, 0f))
                    }
                    FixtureKind.TALL_PLINTH -> {
                        val model = Entity.loadSuspend("asset://models/fixture_tall_plinth.glb")
                        attachLoadedModel(visual, model, Vector3(0f, 0f, 0f))
                    }
                    FixtureKind.SEATING_PLANTER -> {
                        val bench = Entity.loadSuspend("asset://models/fixture_bench.glb")
                        attachLoadedModel(visual, bench, Vector3(-0.20f, 0f, 0f))
                        val plant = Entity.loadSuspend("asset://models/fixture_plant.glb")
                        attachLoadedModel(visual, plant, Vector3(0.22f, 0f, 0f))
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Failed loading GLB for ${placement.id} (${placement.kind})", t)
            }
        }

        return visual
    }

    private fun attachLoadedModel(visual: FixtureVisual, model: Entity, localPos: Vector3) {
        if (destroyed) {
            model.destroy(true)
            return
        }
        model.components[TransformComponent::class.java]?.setPosition(localPos)
        model.createCollisionShapes(true)
        model.components.set(InteractableComponent())
        visual.root.addChild(model)
        visual.ownedIds.add(model.id)
        entityToFixtureId[model.id] = entityToFixtureId[visual.root.id] ?: return
    }

    fun resolveFixtureIdFromHit(hit: Entity?): String? {
        var cur = hit
        while (cur != null) {
            val match = entityToFixtureId[cur.id]
            if (match != null) return match
            cur = cur.getParent()
        }
        return null
    }

    fun destroy() {
        destroyed = true
        staticAssetJob?.cancel()
        fixtureVisuals.values.forEach { it.loadJob?.cancel() }
        fixtureVisuals.clear()
        entityToFixtureId.clear()
        pathTilePool.clear()
        rootEntity.destroy(true)
        globalResources.forEach { runCatching { it.close() } }
        globalResources.clear()
    }

    private fun scaledBar(name: String, scale: Vector3, pos: Vector3): ModelEntity =
        ModelEntity(unitBarMesh, matFailFrame).apply {
            setName(name)
            components[TransformComponent::class.java]?.apply {
                setPosition(pos)
                setScaleVector(scale)
            }
        }

    private data class RibbonRun(val centerX: Double, val centerZ: Double, val width: Double, val depth: Double)

    // Merges consecutive collinear path cells into wide, silky translucent walkway strips
    // and connects visually right up to the front edge of the hero espresso bar.
    private fun mergePathRuns(cells: List<GridCell>): List<RibbonRun> {
        if (cells.isEmpty()) return emptyList()
        val s = config.cellSizeM
        val stripWidth = 0.72
        val runs = mutableListOf<RibbonRun>()
        var i = 0
        while (i < cells.size) {
            val start = cells[i]
            var end = start
            var j = i + 1
            if (j < cells.size) {
                val sameCol = cells[j].gx == start.gx
                val sameRow = cells[j].gz == start.gz
                if (sameCol) {
                    while (j < cells.size && cells[j].gx == start.gx) {
                        end = cells[j]
                        j++
                    }
                } else if (sameRow) {
                    while (j < cells.size && cells[j].gz == start.gz) {
                        end = cells[j]
                        j++
                    }
                }
            }
            val minGx = minOf(start.gx, end.gx)
            val maxGx = maxOf(start.gx, end.gx)
            val minGz = minOf(start.gz, end.gz)
            val maxGz = maxOf(start.gz, end.gz)
            val runW = (maxGx - minGx + 1) * s
            val runD = (maxGz - minGz + 1) * s
            runs.add(
                RibbonRun(
                    centerX = (minGx + maxGx + 1) * 0.5 * s,
                    centerZ = (minGz + maxGz + 1) * 0.5 * s,
                    width = maxOf(runW, stripWidth),
                    depth = maxOf(runD, stripWidth),
                ),
            )
            i = j
        }
        // Subtle visual bridge from the customer standing apron edge right up to the espresso bar front
        val last = cells.last()
        val lastX = (last.gx + 0.5) * s
        val lastZ = (last.gz + 0.5) * s
        val barFrontZ = config.backBar.maxZ + 0.06
        if (lastZ > barFrontZ + 0.05) {
            runs.add(
                RibbonRun(
                    centerX = (lastX + config.backBar.centerX) * 0.5,
                    centerZ = (lastZ + barFrontZ) * 0.5,
                    width = maxOf(kotlin.math.abs(lastX - config.backBar.centerX) + stripWidth * 0.6, stripWidth),
                    depth = lastZ - barFrontZ,
                ),
            )
        }
        return runs
    }

    private fun sampleBlockedZone(cells: List<GridCell>, maxCount: Int): List<GridCell> {
        if (cells.isEmpty()) return emptyList()
        val strided = cells.filter { it.gx % 2 == 0 && it.gz % 2 == 0 }
        val source = if (strided.isNotEmpty()) strided else cells
        if (source.size <= maxCount) return source
        val step = kotlin.math.ceil(source.size.toDouble() / maxCount.toDouble()).toInt().coerceAtLeast(1)
        return source.filterIndexed { index, _ -> index % step == 0 }.take(maxCount)
    }

    private fun toLocal(worldX: Double, worldZ: Double): Vector3 = Vector3(
        x = (worldX - config.widthM * 0.5).toFloat(),
        y = 0f,
        z = (worldZ - config.depthM * 0.5).toFloat(),
    )

    private fun box(
        name: String,
        size: Vector3,
        cornerRadius: Float,
        material: Material,
        localPos: Vector3,
    ): ModelEntity = ModelEntity(MeshResource.createBox(size, cornerRadius), material).apply {
        setName(name)
        components[TransformComponent::class.java]?.setPosition(localPos)
    }

    private fun createTexturedPbr(context: Context, assetPath: String, roughness: Float): PhysicallyBasedMaterial? =
        runCatching {
            val bmp = context.assets.open(assetPath).use { BitmapFactory.decodeStream(it) }
                ?: return null
            val tex = TextureResource.create(bmp).track()
            PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4(1f, 1f, 1f, 1f))
                setBaseColorTexture(tex)
                setRoughness(roughness)
                setMetallic(0f)
                toGlobal()
            }.also { globalResources.add(it) }
        }.onFailure {
            Log.e(TAG, "Failed to load texture $assetPath", it)
        }.getOrNull()

    private fun createTexturedUnlit(context: Context, assetPath: String): UnlitMaterial? =
        runCatching {
            val bmp = context.assets.open(assetPath).use { BitmapFactory.decodeStream(it) }
                ?: return null
            val tex = TextureResource.create(bmp).track()
            UnlitMaterial.create().apply {
                setBaseColor(Color4(1f, 1f, 1f, 1f))
                setBaseColorTexture(tex)
                toGlobal()
            }.also { globalResources.add(it) }
        }.onFailure {
            Log.e(TAG, "Failed to load unlit texture $assetPath", it)
        }.getOrNull()

    private fun createTexturedTranslucentUnlit(context: Context, assetPath: String, alpha: Float): UnlitMaterial? =
        runCatching {
            val bmp = context.assets.open(assetPath).use { BitmapFactory.decodeStream(it) }
                ?: return null
            val tex = TextureResource.create(bmp).track()
            UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setBaseColor(Color4(1f, 1f, 1f, alpha))
                setBaseColorTexture(tex)
                toGlobal()
            }.also { globalResources.add(it) }
        }.onFailure {
            Log.e(TAG, "Failed to load translucent texture $assetPath", it)
        }.getOrNull()

    private fun pbr(
        r: Float,
        g: Float,
        b: Float,
        roughness: Float,
        metallic: Float = 0f,
    ): PhysicallyBasedMaterial = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
        setBaseColor(Color4(r, g, b, 1f))
        setRoughness(roughness)
        setMetallic(metallic)
        toGlobal()
    }.also { globalResources.add(it) }

    private fun unlit(r: Float, g: Float, b: Float): UnlitMaterial = UnlitMaterial.create().apply {
        setBaseColor(Color4(r, g, b, 1f))
        toGlobal()
    }.also { globalResources.add(it) }

    private fun unlitTranslucent(r: Float, g: Float, b: Float, a: Float): UnlitMaterial =
        UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(r, g, b, a))
            toGlobal()
        }.also { globalResources.add(it) }

    private fun <T : Resource> T.track(): T {
        toGlobal()
        globalResources.add(this)
        return this
    }
}
