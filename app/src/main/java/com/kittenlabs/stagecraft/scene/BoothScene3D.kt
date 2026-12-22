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

// Museum-grade miniature Specialty Coffee Pop-Up Booth powered by CC0 Poly Haven .glb assets,
// bespoke Nano Banana "KISSA CRAFT" wall signage, PBR oak flooring, and sleek flush floor indicators.
class BoothScene3D(val config: BoothConfig = BoothConfig()) {

    companion object {
        private const val TAG = "BoothScene3D"
        const val DIORAMA_SCALE = 0.27f
        private const val MAX_PATH_TILES = 72
        val DIORAMA_POSITION = Vector3(-0.44f, 1.15f, -1.66f)
        val DIORAMA_ROTATION = EulerAngles(15f, 8f, 0f)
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

    // Tracked global materials (warm Kyoto oak/walnut values tuned for linear PBR lighting)
    private val matCharcoalPlinth = pbr(0.16f, 0.16f, 0.18f, roughness = 0.45f, metallic = 0.12f)
    private val matWalnut = pbr(0.46f, 0.30f, 0.18f, roughness = 0.56f)
    private val matBrass = pbr(0.84f, 0.67f, 0.36f, roughness = 0.26f, metallic = 0.80f)
    private val matEntrySlate = pbr(0.24f, 0.26f, 0.29f, roughness = 0.70f)
    private val matCreamFallback = pbr(0.93f, 0.89f, 0.82f, roughness = 0.68f)

    // Sleek unlit spatial indicator materials (bound strictly to GeometryEngine output)
    private val matPassRibbon = unlit(0.12f, 0.88f, 0.52f)
    private val matFailStrip = unlit(0.96f, 0.28f, 0.26f)
    private val matGoldSelect = unlit(0.98f, 0.78f, 0.26f)
    private val matSoftBackGlow = unlit(1.00f, 0.94f, 0.84f)

    // Seamless overlapping tile mesh (0.21m on 0.20m stride) forms a continuous glowing walkway ribbon
    private val pathTileMesh = MeshResource.createBox(Vector3(0.215f, 0.009f, 0.215f), 0.003f).track()
    private val unitBarMesh = MeshResource.createBox(Vector3(1f, 1f, 1f), 0.02f).track()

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

        // Key warm studio light + gentle front fill for crisp PBR highlights on wood, brass, and foliage
        val keyLight = Entity().apply {
            setName("BoothKeyLight")
            components.set(DirectionalLightComponent(Color4(1.0f, 0.95f, 0.88f, 1.0f), 1.85f))
            components[TransformComponent::class.java]?.setEulerAngles(EulerAngles(44f, -30f, 0f))
        }
        val fillLight = Entity().apply {
            setName("BoothFillLight")
            components.set(DirectionalLightComponent(Color4(0.86f, 0.92f, 1.0f, 1.0f), 0.65f))
            components[TransformComponent::class.java]?.setEulerAngles(EulerAngles(25f, 145f, 0f))
        }
        rootEntity.addChild(keyLight)
        rootEntity.addChild(fillLight)

        rootEntity.addChild(shellLayer)
        rootEntity.addChild(indicatorLayer)
        rootEntity.addChild(fixtureLayer)

        val floorMat = createTexturedPbr(context, "textures/floor_oak.jpg", roughness = 0.58f) ?: matWalnut
        val plasterMat = createTexturedPbr(context, "textures/wall_plaster.jpg", roughness = 0.84f) ?: matCreamFallback
        val signageMat = createTexturedUnlit(context, "textures/booth_signage.jpg") ?: matCreamFallback

        buildArchitecturalShell(floorMat, plasterMat, signageMat)
        buildPathTilePool()

        // Async load hero CoffeeCart_01 GLB onto fixed back tasting bar zone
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

        // Sleek chamfered dark charcoal museum plinth with brushed brass perimeter inlay
        shellLayer.addChild(box("PlinthBase", Vector3(w + 0.24f, 0.09f, d + 0.24f), 0.03f, matCharcoalPlinth, Vector3(0f, -0.065f, 0f)))
        shellLayer.addChild(box("BrassTrimFront", Vector3(w + 0.25f, 0.016f, 0.025f), 0.005f, matBrass, Vector3(0f, -0.022f, (d + 0.24f) * 0.5f)))
        shellLayer.addChild(box("BrassTrimLeft", Vector3(0.025f, 0.016f, d + 0.25f), 0.005f, matBrass, Vector3(-(w + 0.24f) * 0.5f, -0.022f, 0f)))
        shellLayer.addChild(box("BrassTrimRight", Vector3(0.025f, 0.016f, d + 0.25f), 0.005f, matBrass, Vector3((w + 0.24f) * 0.5f, -0.022f, 0f)))

        // Textured oak floor deck (top flush at y = 0.0f)
        shellLayer.addChild(box("OakFloorDeck", Vector3(w, 0.03f, d), 0.008f, floorMat, Vector3(0f, -0.015f, 0f)))

        // Venetian plaster architectural back wall (tall enough that KISSA CRAFT clears the espresso machine)
        val wallH = 2.18f
        val backZ = -d * 0.5f - 0.04f
        shellLayer.addChild(box("BackWallPlaster", Vector3(w + 0.14f, wallH, 0.08f), 0.015f, plasterMat, Vector3(0f, wallH * 0.5f, backZ)))
        // Warm brass top coping cap on back wall
        shellLayer.addChild(box("BackWallCap", Vector3(w + 0.16f, 0.035f, 0.10f), 0.008f, matBrass, Vector3(0f, wallH + 0.015f, backZ)))

        // Vertical warm oak architectural wood slats flanking both sides of the signage panel
        val slatCount = 6
        for (i in 0 until slatCount) {
            val offsetFromEdge = 0.18f + i * 0.14f
            shellLayer.addChild(box("SlatL_$i", Vector3(0.06f, wallH - 0.08f, 0.045f), 0.008f, matWalnut, Vector3(-w * 0.5f + offsetFromEdge, wallH * 0.5f, backZ + 0.055f)))
            shellLayer.addChild(box("SlatR_$i", Vector3(0.06f, wallH - 0.08f, 0.045f), 0.008f, matWalnut, Vector3(w * 0.5f - offsetFromEdge, wallH * 0.5f, backZ + 0.055f)))
        }

        // Bespoke Nano Banana "KISSA CRAFT · SPECIALTY COFFEE · TOKYO" brand signage plaque raised above cart
        val signW = 2.02f
        val signH = 1.04f
        val signY = 1.56f
        val signZ = backZ + 0.056f
        shellLayer.addChild(box("SignBacking", Vector3(signW + 0.07f, signH + 0.07f, 0.025f), 0.01f, matBrass, Vector3(0f, signY, signZ - 0.012f)))
        shellLayer.addChild(box("SignGraphic", Vector3(signW, signH, 0.014f), 0.004f, signageMat, Vector3(0f, signY, signZ)))

        // Subtle warm light strip grazing behind hero counter
        shellLayer.addChild(box("WarmCoveGlow", Vector3(1.65f, 0.025f, 0.025f), 0.008f, matSoftBackGlow, Vector3(0f, 0.10f, backZ + 0.05f)))

        // Low sleek walnut curbs on left & right perimeter (preserves wide unobstructed sightlines)
        shellLayer.addChild(box("LeftCurb", Vector3(0.06f, 0.14f, d + 0.02f), 0.01f, matWalnut, Vector3(-w * 0.5f - 0.03f, 0.07f, 0f)))
        shellLayer.addChild(box("RightCurb", Vector3(0.06f, 0.14f, d + 0.02f), 0.01f, matWalnut, Vector3(w * 0.5f + 0.03f, 0.07f, 0f)))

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
            shellLayer.addChild(box("HeroBarFallback", Vector3(1.50f, 0.90f, 0.72f), 0.03f, matWalnut, Vector3(barPos.x, 0.45f, barPos.z)))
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
            visual.root.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(pos.x, 0f, pos.z))
                setEulerAngles(EulerAngles(0f, placement.yawDeg.toFloat(), 0f))
            }

            // Sleek flush floor perimeter frame (coral red when blocking, champagne gold when selected)
            val isBlocked = placement.id in blockerSet && !state.isAnimating
            val isSelected = placement.id == state.selectedFixtureId
            when {
                isBlocked -> {
                    visual.frameGroup.enabled = true
                    visual.frameBars.forEach { it.components.set(ModelComponent(unitBarMesh, matFailStrip)) }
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

        // Ultra-thin flush floor walkway ribbon (emerald green PASS) or warning strips (coral FAIL)
        val cells: List<GridCell> = if (state.currentValidation.passed) {
            sampleCells(state.currentValidation.pathCells, MAX_PATH_TILES)
        } else {
            sampleCells(state.currentValidation.blockedSpineCells, MAX_PATH_TILES)
        }
        val tileMat = if (state.currentValidation.passed) matPassRibbon else matFailStrip

        for (i in 0 until MAX_PATH_TILES) {
            val tile = pathTilePool[i]
            if (i < cells.size && !state.isAnimating) {
                val cell = cells[i]
                val wx = (cell.gx + 0.5) * config.cellSizeM
                val wz = (cell.gz + 0.5) * config.cellSizeM
                val local = toLocal(wx, wz)
                tile.enabled = true
                tile.components.set(ModelComponent(pathTileMesh, tileMat))
                tile.components[TransformComponent::class.java]?.setPosition(Vector3(local.x, 0.009f, local.z))
            } else {
                tile.enabled = false
            }
        }
    }

    private fun createFixtureVisual(placement: FixturePlacement, scope: CoroutineScope?): FixtureVisual {
        val root = Entity().apply { setName("Fixture_${placement.id}") }
        val w = placement.kind.widthM.toFloat()
        val d = placement.kind.depthM.toFloat()
        val ownedIds = mutableListOf(root.id)
        entityToFixtureId[root.id] = placement.id

        // Sleek 4-bar glowing floor outline frame (replaces ugly floating red roof bricks)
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
                        attachLoadedModel(visual, bench, Vector3(-0.14f, 0f, 0f))
                        val plant = Entity.loadSuspend("asset://models/fixture_plant.glb")
                        attachLoadedModel(visual, plant, Vector3(0.26f, 0f, 0f))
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
        ModelEntity(unitBarMesh, matFailStrip).apply {
            setName(name)
            components[TransformComponent::class.java]?.apply {
                setPosition(pos)
                setScaleVector(scale)
            }
        }

    private fun sampleCells(cells: List<GridCell>, maxCount: Int): List<GridCell> {
        if (cells.isEmpty()) return emptyList()
        val evenCells = cells.filter { it.gx % 2 == 0 && it.gz % 2 == 0 }
        val source = if (evenCells.isNotEmpty()) evenCells else cells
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

    private fun <T : Resource> T.track(): T {
        toGlobal()
        globalResources.add(this)
        return this
    }
}
