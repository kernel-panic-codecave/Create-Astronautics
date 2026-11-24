package net.kernelpanicsoft.relativity.client

import com.simibubi.create.content.trains.bogey.BogeyBlockEntityRenderer
import com.simibubi.create.content.trains.bogey.BogeyBlockEntityVisual
import dev.engine_room.flywheel.lib.visualization.SimpleBlockEntityVisualizer
import dev.nyon.klf.MOD_BUS
import net.kernelpanicsoft.relativity.client.deform.NoodleRenderer
import net.kernelpanicsoft.relativity.client.light.LightDelay
import net.kernelpanicsoft.relativity.client.lens.BlackHoleLens
import net.kernelpanicsoft.relativity.entity.RelativityEntities
import net.minecraft.client.renderer.entity.NoopRenderer
import net.neoforged.neoforge.client.event.EntityRenderersEvent
import net.neoforged.neoforge.client.event.RenderLevelStageEvent
import net.neoforged.neoforge.client.event.RenderLivingEvent
import net.neoforged.neoforge.common.NeoForge

/** Client-only setup; never touched on a dedicated server. */
object RelativityClient {
	/** The v1 lens (VertexLens, BlackHoleLens): off; its shaders were deleted for the v2 rewrite. */
	private const val LENS_V1 = false

	fun init() {
		NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent::class.java, SpacetimeDebugRenderer::render)
		NeoForge.EVENT_BUS.addListener(SpacetimeGrid::onClientTick)
		NeoForge.EVENT_BUS.addListener(net.kernelpanicsoft.relativity.client.lens.SceneCapture::onRenderFrame)
		NeoForge.EVENT_BUS.addListener(net.kernelpanicsoft.relativity.client.lens.WormholeCapture::onRenderFrame)
		// (The v1 lens is off while v2 is built: its shaders are gone, archive/lens-v1.)
		if (LENS_V1) BlackHoleLens.init()
		// (Its scenes: the black hole's Ponder entries. Datagen runs on the client too, and reads their text from here.)
		net.createmod.ponder.foundation.PonderIndex.addPlugin(net.kernelpanicsoft.relativity.client.ponder.RelativityPonderPlugin)
		if (LENS_V1) {
			net.kernelpanicsoft.relativity.client.lens.VertexLens.init()
			net.kernelpanicsoft.relativity.client.lens.LensTwins.register()
			net.kernelpanicsoft.relativity.client.lens.LensStageProcessor.register()
		}
		MOD_BUS.addListener(net.neoforged.neoforge.client.event.RegisterShadersEvent::class.java) { net.kernelpanicsoft.relativity.client.lens.LensTwins.clear() }
		NeoForge.EVENT_BUS.addListener(RenderLivingEvent.Pre::class.java, NoodleRenderer::onRenderLiving)
		NeoForge.EVENT_BUS.addListener(ClientClocks::onClientTick)
		NeoForge.EVENT_BUS.addListener(LightDelay::onClientTick)
		NeoForge.EVENT_BUS.addListener(LightDelay::onLoggingOut)
		NeoForge.EVENT_BUS.addListener(ProperTimeHud::onDebugText)
		// (F3 + Z's grid: a left click on a source puts the grid in its frame, GridFrame.)
		NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.InputEvent.InteractionKeyMappingTriggered::class.java) { event ->
			if (event.isAttack && SpacetimeGrid.shown && GridFrame.click()) {
				event.isCanceled = true
				event.setSwingHand(false)
			}
		}
		ReferenceShot.init()
		DebugCommands.init()
		// (Wormhole crossings are judged by the player's centre: Immersive Portals' client check gives its eye.)
		net.kernelpanicsoft.relativity.portal.WormholeCrossing.localPlayerEyeOffset = java.util.function.DoubleSupplier {
			net.minecraft.client.Minecraft.getInstance().player?.let { net.kernelpanicsoft.relativity.portal.WormholeCrossing.eyeOffset(it) } ?: 0.0
		}
		MOD_BUS.addListener(net.neoforged.neoforge.client.event.RegisterPresetEditorsEvent::class.java, PonderflatScreen::onRegisterEditors)
		MOD_BUS.addListener(net.neoforged.neoforge.client.event.ModelEvent.ModifyBakingResult::class.java, net.kernelpanicsoft.relativity.client.maglev.MaglevTrackModel::onModifyBakingResult)
		MOD_BUS.addListener(net.neoforged.neoforge.client.event.ModelEvent.ModifyBakingResult::class.java, net.kernelpanicsoft.relativity.client.maglev.MaglevBogeyRender::onModifyBakingResult)
		MOD_BUS.addListener(EntityRenderersEvent.RegisterRenderers::class.java) {
			// Holes draw nothing themselves: the lens and disk passes show them.
			it.registerEntityRenderer(RelativityEntities.BLACK_HOLE.get(), ::NoopRenderer)
			it.registerEntityRenderer(RelativityEntities.WORMHOLE_PORTAL.get(), ::PortalEntityRendererFor)
			// Maglev bogeys as Create's: its renderer, or its Flywheel visual where that's on.
			val bogey = net.kernelpanicsoft.relativity.content.RelativityBlocks.MAGLEV_BOGEY_ENTITY.get()
			it.registerBlockEntityRenderer(bogey) { context -> BogeyBlockEntityRenderer<net.kernelpanicsoft.relativity.content.MaglevBogeyBlockEntity>(context) }
			SimpleBlockEntityVisualizer.builder(bogey).factory { context, entity, partialTick -> BogeyBlockEntityVisual(context, entity, partialTick) }.skipVanillaRender { false }.apply()
		}
	}
}

/** (Immersive Portals' portal renderer, for our portal types.) */
@Suppress("UNCHECKED_CAST", "FunctionName")
private fun PortalEntityRendererFor(context: net.minecraft.client.renderer.entity.EntityRendererProvider.Context): net.minecraft.client.renderer.entity.EntityRenderer<net.kernelpanicsoft.relativity.portal.WormholePortal> =
	qouteall.imm_ptl.core.render.PortalEntityRenderer(context) as net.minecraft.client.renderer.entity.EntityRenderer<net.kernelpanicsoft.relativity.portal.WormholePortal>
