package net.kernelpanicsoft.relativity.client

import com.simibubi.create.content.trains.bogey.BogeyBlockEntityRenderer
import com.simibubi.create.content.trains.bogey.BogeyBlockEntityVisual
import dev.engine_room.flywheel.lib.visualization.SimpleBlockEntityVisualizer
import dev.nyon.klf.MOD_BUS
import net.createmod.ponder.foundation.PonderIndex
import net.kernelpanicsoft.relativity.client.flight.FlightClient
import net.kernelpanicsoft.relativity.client.flight.CockpitRenderer
import net.kernelpanicsoft.relativity.CreateRelativity
import net.kernelpanicsoft.relativity.client.space.SpaceSky
import net.kernelpanicsoft.relativity.client.flight.ThrusterLook
import net.kernelpanicsoft.relativity.client.flight.GyroscopeLook
import net.kernelpanicsoft.relativity.client.flight.FlightPartVisual
import net.kernelpanicsoft.relativity.client.flight.CockpitLook
import net.kernelpanicsoft.relativity.client.flight.GyroscopeRenderer
import net.kernelpanicsoft.relativity.client.flight.ThrusterRenderer
import net.kernelpanicsoft.relativity.client.deform.NoodleRenderer
import net.kernelpanicsoft.relativity.client.light.LightDelay
import net.kernelpanicsoft.relativity.client.maglev.MaglevBogeyRender
import net.kernelpanicsoft.relativity.client.maglev.MaglevTrackModel
import net.kernelpanicsoft.relativity.client.ponder.RelativityPonderPlugin
import net.kernelpanicsoft.relativity.content.RelativityBlocks
import net.kernelpanicsoft.relativity.entity.RelativityEntities
import net.kernelpanicsoft.relativity.portal.WormholePortal
import net.minecraft.client.renderer.entity.EntityRenderer
import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.minecraft.client.renderer.entity.NoopRenderer
import net.neoforged.neoforge.client.event.EntityRenderersEvent
import net.neoforged.neoforge.client.event.InputEvent
import net.neoforged.neoforge.client.event.ModelEvent
import net.neoforged.neoforge.client.event.RegisterDimensionSpecialEffectsEvent
import qouteall.imm_ptl.core.IPGlobal
import net.neoforged.neoforge.client.event.RegisterPresetEditorsEvent
import net.neoforged.neoforge.client.event.ViewportEvent
import net.neoforged.neoforge.client.event.RenderLevelStageEvent
import net.neoforged.neoforge.client.event.RenderLivingEvent
import net.neoforged.neoforge.common.NeoForge
import qouteall.imm_ptl.core.render.PortalEntityRenderer
import net.kernelpanicsoft.relativity.client.ponder.PonderflatScreen
import net.kernelpanicsoft.relativity.content.maglev.Maglev
import net.kernelpanicsoft.relativity.client.debug.DebugCommands
import net.kernelpanicsoft.relativity.client.debug.ReferenceShot
import net.kernelpanicsoft.relativity.client.grid.GridFrame
import net.kernelpanicsoft.relativity.client.grid.SpacetimeDebugRenderer
import net.kernelpanicsoft.relativity.client.grid.SpacetimeGrid
import net.kernelpanicsoft.relativity.client.lens.look.Lens

/** Client-only setup; never touched on a dedicated server. */
object RelativityClient {
	fun init() {
		PlayerOrientationClient.init()
		NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent::class.java, SpacetimeDebugRenderer::render)
		NeoForge.EVENT_BUS.addListener(SpacetimeGrid::onClientTick)
		// (Its scenes: the black hole's Ponder entries. Datagen runs on the client too, and reads their text from here.)
		PonderIndex.addPlugin(RelativityPonderPlugin)
		NeoForge.EVENT_BUS.addListener(RenderLivingEvent.Pre::class.java, NoodleRenderer::onRenderLiving)
		NeoForge.EVENT_BUS.addListener(ClientClocks::onClientTick)
		NeoForge.EVENT_BUS.addListener(LightDelay::onClientTick)
		NeoForge.EVENT_BUS.addListener(LightDelay::onLoggingOut)
		NeoForge.EVENT_BUS.addListener(ProperTimeHud::onDebugText)
		NeoForge.EVENT_BUS.addListener(OrbitTracker::onDebugText)
		NeoForge.EVENT_BUS.addListener(OrbitTracker::onTick)
		NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent::class.java, OrbitTracker::render)
		// (F3 + Z's grid: a left click on a source puts the grid in its frame, GridFrame.)
		NeoForge.EVENT_BUS.addListener(InputEvent.InteractionKeyMappingTriggered::class.java) { event ->
			if (event.isAttack && SpacetimeGrid.shown && GridFrame.click()) {
				event.isCanceled = true
				event.setSwingHand(false)
			}
		}
		ReferenceShot.init()
		DebugCommands.init()
		FlightClient.init()
		Lens.init()
		// (Immersive Portals: Aeronautics (the version bundled) hands out pooled GL buffer names from glGenBuffers: only
		// names, not buffers, so Veil's direct-state-access calls on them fail ("non-existent buffer object"). Its pool's
		// switch is hard-wired on (IPGlobal's initialiser; only a debug command flips it): off before anything's loaded,
		// buffers are made as vanilla makes them, which Veil turns into real ones.)
		IPGlobal.cacheGlBuffer = false
		MOD_BUS.addListener(RegisterPresetEditorsEvent::class.java, PonderflatScreen::onRegisterEditors)
		// (Space's sky: SpaceSky, the space dimension type's effects.)
		// (A throat's: ThroatSky, none, the lens draws what's past it.)
		MOD_BUS.addListener(RegisterDimensionSpecialEffectsEvent::class.java) {
			it.register(CreateRelativity.id("space"), SpaceSky)
			it.register(CreateRelativity.id("throat"), ThroatSky)
		}
		NeoForge.EVENT_BUS.addListener(ViewportEvent.ComputeFogColor::class.java, SpaceSky::fogColour)
		NeoForge.EVENT_BUS.addListener(ViewportEvent.ComputeFogColor::class.java, ThroatSky::fogColour)
		MOD_BUS.addListener(ModelEvent.ModifyBakingResult::class.java, MaglevTrackModel::onModifyBakingResult)
		MOD_BUS.addListener(ModelEvent.ModifyBakingResult::class.java, MaglevBogeyRender::onModifyBakingResult)
		MOD_BUS.addListener(EntityRenderersEvent.RegisterRenderers::class.java) {
			// Holes draw nothing themselves: the lens shows them (Lens).
			it.registerEntityRenderer(RelativityEntities.BLACK_HOLE.get(), ::NoopRenderer)
			it.registerEntityRenderer(RelativityEntities.WORMHOLE_PORTAL.get(), ::PortalEntityRendererFor)
			it.registerEntityRenderer(RelativityEntities.CELL_FACE_PORTAL.get(), ::PortalEntityRenderer)
			// Maglev bogeys as Create's: its renderer, or its Flywheel visual where that's on.
			val bogey = RelativityBlocks.MAGLEV_BOGEY_ENTITY.get()
			it.registerBlockEntityRenderer(bogey) { context -> BogeyBlockEntityRenderer(context) }
			// Thrusters as their Flare effects.
			it.registerBlockEntityRenderer(RelativityBlocks.THRUSTER_ENTITY.get(), ::ThrusterRenderer)
			it.registerBlockEntityRenderer(RelativityBlocks.COCKPIT_ENTITY.get(), ::CockpitRenderer)
			it.registerBlockEntityRenderer(RelativityBlocks.GYROSCOPE_ENTITY.get(), ::GyroscopeRenderer)
			// (Their solid parts on Flywheel where it's on; their renderers draw their effects, and the parts where it's not.)
			SimpleBlockEntityVisualizer.builder(RelativityBlocks.THRUSTER_ENTITY.get()).factory { context, entity, partialTick ->
				FlightPartVisual(context, entity, partialTick, ThrusterLook) }.skipVanillaRender { false }.apply()
			SimpleBlockEntityVisualizer.builder(RelativityBlocks.COCKPIT_ENTITY.get()).factory { context, entity, partialTick ->
				FlightPartVisual(context, entity, partialTick, CockpitLook) }.skipVanillaRender { false }.apply()
			SimpleBlockEntityVisualizer.builder(RelativityBlocks.GYROSCOPE_ENTITY.get()).factory { context, entity, partialTick ->
				FlightPartVisual(context, entity, partialTick, GyroscopeLook) }.skipVanillaRender { false }.apply()
			SimpleBlockEntityVisualizer.builder(bogey).factory { context, entity, partialTick -> BogeyBlockEntityVisual(context, entity, partialTick) }.skipVanillaRender { false }.apply()
		}
	}
}

/** (Immersive Portals' portal renderer, for our portal types.) */
@Suppress("UNCHECKED_CAST", "FunctionName")
private fun PortalEntityRendererFor(context: EntityRendererProvider.Context): EntityRenderer<WormholePortal> =
	PortalEntityRenderer(context) as EntityRenderer<WormholePortal>
