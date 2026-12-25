package com.kittenlabs.stagecraft.content

import android.app.Activity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kittenlabs.stagecraft.audio.SpatialSoundPlayer
import com.kittenlabs.stagecraft.scene.BoothScene3D
import com.kittenlabs.stagecraft.state.StageCraftController
import com.kittenlabs.stagecraft.ui.BoothControlPanel
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.panelSize
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture

@Composable
fun HomeStage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controller = remember(scope) { StageCraftController(scope) }
    val soundPlayer = remember(context) { SpatialSoundPlayer(context) }
    val scene3D = remember { BoothScene3D() }
    // Official native-kotlin.md recommendation: narrower dp + scale ~1.75x so panel renders razor-sharp!
    val panelSizePx = panelSize(460.dp, Dp.Unspecified)
    val uiState = controller.uiState

    soundPlayer.muted = uiState.soundMuted
    LaunchedEffect(controller, soundPlayer) {
        controller.onSfxEvent = { event ->
            soundPlayer.playEvent(event)
        }
    }

    // Optional runtime BYOK launch extras for hands-free emulator demos (in-memory only; never persisted).
    LaunchedEffect(Unit) {
        val intent = (context as? Activity)?.intent
        if (intent != null) {
            controller.applyRuntimeByokIntent(
                providerName = intent.getStringExtra("byok_provider"),
                apiKey = intent.getStringExtra("byok_api_key"),
                model = intent.getStringExtra("byok_model"),
                endpointUrl = intent.getStringExtra("byok_endpoint"),
                customPrompt = intent.getStringExtra("byok_prompt"),
            )
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            controller.onSfxEvent = null
            controller.dispose()
            soundPlayer.release()
            scene3D.destroy()
        }
    }

    SpatialView(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(context, scene3D) {
                detectSpatialTapGesture(
                    context = context,
                    targetedToEntity = TargetEntity.any { hit ->
                        scene3D.resolveFixtureIdFromHit(hit) != null
                    },
                ) { event ->
                    val hitFixtureId = scene3D.resolveFixtureIdFromHit(event.targetEntity)
                    if (hitFixtureId != null) {
                        controller.selectFixture(hitFixtureId)
                    }
                }
            },
        attachments = {
            AttachmentPanel(
                id = "booth-panel",
                size = panelSizePx,
                alignment = AttachmentPanelComponent.Alignment.CENTER,
            ) {
                BoothControlPanel(
                    uiState = uiState,
                    onSelectChip = { controller.selectChip(it) },
                    onRunRescue = { controller.runAgentRescue() },
                    onReset = { controller.resetCurrentChip() },
                    onApplyTradeoff = { controller.applyTradeoff(it) },
                    onNextFixture = { controller.cycleSelectedFixture() },
                    onRotateLeft = { controller.rotateBoothBy(-15f) },
                    onRotateRight = { controller.rotateBoothBy(15f) },
                    onRelocateSelected = { controller.relocateSelectedFixture() },
                    onToggleMute = { controller.toggleMute() },
                    onToggleSettings = { controller.toggleSettings(it) },
                    onSelectMode = { controller.setRunMode(it) },
                    onSelectProvider = { controller.updateLiveConfig(provider = it) },
                    onUpdateApiKey = { controller.updateLiveConfig(apiKey = it) },
                    onUpdateModel = { controller.updateLiveConfig(model = it) },
                    onUpdateCustomPrompt = { controller.updateLiveConfig(customPrompt = it) },
                )
            }
        },
        initial = { content, attachments ->
            scene3D.buildOnce(context, scope)
            scene3D.update(uiState, scope)
            content.addEntity(scene3D.rootEntity)

            attachments.entity("booth-panel")?.let { panel ->
                panel.components[TransformComponent::class.java]?.apply {
                    setPosition(Vector3(0.59f, 1.21f, -1.68f))
                    setEulerAngles(EulerAngles(0f, -14f, 0f))
                    setScaleVector(Vector3(1.75f, 1.75f, 1.75f))
                }
                content.addEntity(panel)
            }
        },
        update = { _, _ ->
            scene3D.update(uiState, scope)
        },
    )
}
