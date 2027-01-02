package net.kernelpanicsoft.astronautics.client

import net.minecraft.core.Direction
import com.simibubi.create.AllPartialModels
import com.simibubi.create.content.kinetics.base.OrientedRotatingVisual
import dev.engine_room.flywheel.lib.model.Models
import net.neoforged.neoforge.client.event.ClientTickEvent
import com.simibubi.create.CreateClient
import com.simibubi.create.content.trains.bogey.BogeyBlockEntityRenderer
import com.simibubi.create.content.trains.bogey.BogeyBlockEntityVisual
import com.simibubi.create.foundation.block.connected.AllCTTypes
import com.simibubi.create.foundation.block.connected.CTModel
import com.simibubi.create.foundation.block.connected.CTSpriteShifter
import com.simibubi.create.foundation.block.connected.SimpleCTBehaviour
import dev.engine_room.flywheel.lib.visualization.SimpleBlockEntityVisualizer
import dev.nyon.klf.MOD_BUS
import net.createmod.ponder.foundation.PonderIndex
import net.kernelpanicsoft.astronautics.client.flight.AntigravityLook
import net.kernelpanicsoft.astronautics.client.flight.AntigravityRenderer
import net.kernelpanicsoft.astronautics.client.flight.FlightClient
import net.kernelpanicsoft.astronautics.client.galaxy.GalaxyGas
import net.kernelpanicsoft.astronautics.client.galaxy.Novas
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.space.CloudShade
import net.kernelpanicsoft.astronautics.client.space.CloudShell
import net.kernelpanicsoft.astronautics.client.space.DebrisView
import net.kernelpanicsoft.astronautics.client.space.FarShipView
import net.kernelpanicsoft.astronautics.client.space.ShipLods
import net.kernelpanicsoft.astronautics.client.space.BeltView
import net.kernelpanicsoft.astronautics.client.space.Clouds
import net.kernelpanicsoft.astronautics.client.space.CutGround
import net.kernelpanicsoft.astronautics.client.space.FrameShifts
import net.kernelpanicsoft.astronautics.client.space.Giants
import net.kernelpanicsoft.astronautics.client.space.RingView
import net.kernelpanicsoft.astronautics.client.space.Globes
import net.kernelpanicsoft.astronautics.client.space.LodTerrain
import net.kernelpanicsoft.astronautics.client.space.SpaceAir
import net.kernelpanicsoft.astronautics.client.space.SpaceSky
import net.kernelpanicsoft.astronautics.client.space.SwiftSky
import net.kernelpanicsoft.astronautics.client.space.WarpWake
import net.kernelpanicsoft.astronautics.client.flight.ThrusterLook
import net.kernelpanicsoft.astronautics.client.flight.GyroscopeLook
import net.kernelpanicsoft.astronautics.client.flight.JoinedStyle
import net.kernelpanicsoft.astronautics.client.flight.FlightPartVisual
import net.kernelpanicsoft.astronautics.client.flight.ControlPanelRenderer
import net.kernelpanicsoft.astronautics.client.flight.PanelLook
import net.kernelpanicsoft.astronautics.client.flight.GyroscopeRenderer
import net.kernelpanicsoft.astronautics.client.flight.ThrusterRenderer
import net.kernelpanicsoft.astronautics.client.flight.SynchrotronCavityRenderer
import net.kernelpanicsoft.astronautics.client.flight.RingLaying
import net.kernelpanicsoft.astronautics.client.flight.GravityFieldShown
import net.kernelpanicsoft.astronautics.client.flight.GravityLook
import net.kernelpanicsoft.astronautics.client.flight.GravityRenderer
import net.kernelpanicsoft.astronautics.client.flight.AcceleratorLook
import net.kernelpanicsoft.astronautics.client.flight.AcceleratorRenderer
import net.kernelpanicsoft.astronautics.client.flight.SynchrotronLook
import net.kernelpanicsoft.astronautics.client.flight.SynchrotronRenderer
import net.kernelpanicsoft.astronautics.client.flight.WarpLook
import net.kernelpanicsoft.astronautics.client.flight.WarpRenderer
import net.kernelpanicsoft.astronautics.client.deform.NoodleRenderer
import net.kernelpanicsoft.astronautics.client.light.LightDelay
import net.kernelpanicsoft.astronautics.client.map.MapClient
import net.kernelpanicsoft.astronautics.client.map.Surveyed
import net.kernelpanicsoft.astronautics.client.maglev.MaglevCurves
import net.kernelpanicsoft.astronautics.client.maglev.MaglevTrackModel
import net.kernelpanicsoft.astronautics.client.ponder.AstronauticsPonderPlugin
import net.kernelpanicsoft.astronautics.client.space.StarView
import net.kernelpanicsoft.astronautics.client.space.SurfaceSky
import net.kernelpanicsoft.astronautics.client.space.VoxelLod
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.entity.AstronauticsEntities
import net.kernelpanicsoft.astronautics.portal.WormholePortal
import net.kernelpanicsoft.astronautics.space.GlobeMaps
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.LocalTime
import net.kernelpanicsoft.astronautics.map.Satellites
import net.kernelpanicsoft.astronautics.map.Structures
import net.kernelpanicsoft.astronautics.space.LodTiles
import net.kernelpanicsoft.astronautics.space.SurfaceCrossing
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.entity.EntityRenderer
import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.minecraft.client.renderer.entity.NoopRenderer
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent
import net.neoforged.neoforge.client.event.EntityRenderersEvent
import net.neoforged.neoforge.client.event.InputEvent
import net.neoforged.neoforge.client.event.ModelEvent
import net.neoforged.neoforge.client.event.RegisterDimensionSpecialEffectsEvent
import net.neoforged.neoforge.client.event.RegisterPresetEditorsEvent
import net.neoforged.neoforge.client.event.RegisterShadersEvent
import net.neoforged.neoforge.client.event.ViewportEvent
import net.neoforged.neoforge.client.event.RenderLevelStageEvent
import net.neoforged.neoforge.client.event.RenderLivingEvent
import net.neoforged.neoforge.common.NeoForge
import qouteall.imm_ptl.core.render.PortalEntityRenderer
import net.kernelpanicsoft.astronautics.client.ponder.PonderflatScreen
import net.kernelpanicsoft.astronautics.content.maglev.Maglev
import net.kernelpanicsoft.astronautics.client.debug.DebugCommands
import net.kernelpanicsoft.astronautics.client.debug.ReferenceShot
import net.kernelpanicsoft.astronautics.client.grid.GridFrame
import net.kernelpanicsoft.astronautics.client.grid.SpacetimeDebugRenderer
import net.kernelpanicsoft.astronautics.client.grid.SpacetimeGrid
import net.kernelpanicsoft.astronautics.client.lens.look.Lens

/** Client-only setup; never touched on a dedicated server. */
object AstronauticsClient {
	fun init() {
		PlayerOrientationClient.init()
		// (The inconel casing's faces joined, as Create joins its own casings'.)
		val casing = AstronauticsBlocks.INCONEL_CASING.id
		val joined = CTSpriteShifter.getCT(AllCTTypes.OMNIDIRECTIONAL, casing.withPrefix("block/"), casing.withPath { "block/${it}_connected" })
		CreateClient.MODEL_SWAPPER.customBlockModels.register(casing) { model -> CTModel(model, SimpleCTBehaviour(joined)) }
		JoinedStyle.init()
		FrameShifts.init()
		SeatedLook.init()
		VentSteam.init()
		LocalTime.camera = { Minecraft.getInstance().gameRenderer.mainCamera.takeIf { it.isInitialized }?.position }
		LodTerrain.init()
		CloudShade.init()
		ShipLods.init()
		FarShipView.init()
		DebrisView.init()
		VoxelLod.init()
		NeoForge.EVENT_BUS.addListener<ClientTickEvent.Post> { Minecraft.getInstance().level?.let(MaglevCurves::relight) }
		NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent::class.java, SpacetimeDebugRenderer::render)
		NeoForge.EVENT_BUS.addListener(SpacetimeGrid::onClientTick)
		// (Its scenes: the black hole's Ponder entries. Datagen runs on the client too, and reads their text from here.)
		PonderIndex.addPlugin(AstronauticsPonderPlugin)
		NeoForge.EVENT_BUS.addListener(RenderLivingEvent.Pre::class.java, NoodleRenderer::onRenderLiving)
		NeoForge.EVENT_BUS.addListener(ClientClocks::onClientTick)
		NeoForge.EVENT_BUS.addListener<ClientPlayerNetworkEvent.LoggingOut> {
			GlobeMaps.forgetClient()
			LodTiles.forgetClient()
			Satellites.forgetClient()
			Structures.forgetClient()
			Surveyed.forget()
		}
		NeoForge.EVENT_BUS.addListener(LightDelay::onClientTick)
		NeoForge.EVENT_BUS.addListener(LightDelay::onLoggingOut)
		NeoForge.EVENT_BUS.addListener(ProperTimeHud::onDebugText)
		NeoForge.EVENT_BUS.addListener(PlaceHud::onDebugText)
		NeoForge.EVENT_BUS.addListener(OrbitTracker::onDebugText)
		NeoForge.EVENT_BUS.addListener(OrbitTracker::onTick)
		LocalFrames.looking = { Minecraft.getInstance().level?.dimension() }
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
		NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post::class.java) { RingLaying.tick(); GravityFieldShown.tick() }
		MapClient.init()
		SpaceMusic.init()
		ShipSounds.init()
		Lens.init()
		MOD_BUS.addListener(RegisterPresetEditorsEvent::class.java, PonderflatScreen::onRegisterEditors)
		MOD_BUS.addListener(RegisterShadersEvent::class.java, LodTerrain::registerShaders)
		MOD_BUS.addListener(RegisterShadersEvent::class.java, SurfaceSky::registerShaders)
		MOD_BUS.addListener(RegisterShadersEvent::class.java, GalaxyGas::registerShaders)
		MOD_BUS.addListener(RegisterShadersEvent::class.java, Novas::registerShaders)
		MOD_BUS.addListener(RegisterShadersEvent::class.java, SpaceAir::registerShaders)
		MOD_BUS.addListener(RegisterShadersEvent::class.java, Globes::registerShaders)
		MOD_BUS.addListener(RegisterShadersEvent::class.java, SwiftSky::registerShaders)
		MOD_BUS.addListener(RegisterShadersEvent::class.java, WarpWake::registerShaders)
		MOD_BUS.addListener(RegisterShadersEvent::class.java, Giants::registerShaders)
		MOD_BUS.addListener(RegisterShadersEvent::class.java, StarView::registerShaders)
		MOD_BUS.addListener(RegisterShadersEvent::class.java, RingView::registerShaders)
		MOD_BUS.addListener(RegisterShadersEvent::class.java, BeltView::registerShaders)
		MOD_BUS.addListener(RegisterShadersEvent::class.java, Clouds::registerShaders)
		MOD_BUS.addListener(RegisterShadersEvent::class.java, CloudShade::registerShaders)
		MOD_BUS.addListener(RegisterShadersEvent::class.java, CloudShell::registerShaders)
		// (Space's sky: SpaceSky, the space dimension type's effects.)
		// (A throat's: ThroatSky, none, the lens draws what's past it.)
		MOD_BUS.addListener(RegisterDimensionSpecialEffectsEvent::class.java) {
			it.register(CreateAstronautics.id("space"), SpaceSky)
			it.register(CreateAstronautics.id("throat"), ThroatSky)
		}
		NeoForge.EVENT_BUS.addListener(ViewportEvent.ComputeFogColor::class.java, SpaceSky::fogColour)
		NeoForge.EVENT_BUS.addListener(ViewportEvent.RenderFog::class.java, Giants::fog)
		NeoForge.EVENT_BUS.addListener(ViewportEvent.ComputeFogColor::class.java, SurfaceSky::fogColour)
		NeoForge.EVENT_BUS.addListener(ViewportEvent.ComputeFogColor::class.java, CutGround::colour)
		NeoForge.EVENT_BUS.addListener(ViewportEvent.ComputeFogColor::class.java, ThroatSky::fogColour)
		MOD_BUS.addListener(ModelEvent.ModifyBakingResult::class.java, MaglevTrackModel::onModifyBakingResult)
		MOD_BUS.addListener(EntityRenderersEvent.RegisterRenderers::class.java) {
			// Holes draw nothing themselves: the lens shows them (Lens).
			it.registerEntityRenderer(AstronauticsEntities.BLACK_HOLE.get(), ::NoopRenderer)
			it.registerEntityRenderer(AstronauticsEntities.WORMHOLE_PORTAL.get(), ::PortalEntityRendererFor)
			it.registerEntityRenderer(AstronauticsEntities.CELL_FACE_PORTAL.get(), ::PortalEntityRenderer)
			// Maglev bogeys as Create's: its renderer, or its Flywheel visual where that's on.
			val bogey = AstronauticsBlocks.MAGLEV_BOGEY_ENTITY.get()
			it.registerBlockEntityRenderer(bogey) { context -> BogeyBlockEntityRenderer(context) }
			// Thrusters as their Flare effects.
			it.registerBlockEntityRenderer(AstronauticsBlocks.THRUSTER_ENTITY.get(), ::ThrusterRenderer)
			it.registerBlockEntityRenderer(AstronauticsBlocks.CONTROL_PANEL_ENTITY.get(), ::ControlPanelRenderer)
			it.registerBlockEntityRenderer(AstronauticsBlocks.GYROSCOPE_ENTITY.get(), ::GyroscopeRenderer)
			it.registerBlockEntityRenderer(AstronauticsBlocks.ANTIGRAVITY_DRIVE_ENTITY.get(), ::AntigravityRenderer)
			it.registerBlockEntityRenderer(AstronauticsBlocks.GRAVITY_GENERATOR_ENTITY.get(), ::GravityRenderer)
			it.registerBlockEntityRenderer(AstronauticsBlocks.WARP_CORE_ENTITY.get(), ::WarpRenderer)
			it.registerBlockEntityRenderer(AstronauticsBlocks.SYNCHROTRON_CHAMBER_ENTITY.get(), ::SynchrotronRenderer)
			it.registerBlockEntityRenderer(AstronauticsBlocks.ACCELERATOR_CHAMBER_ENTITY.get(), ::AcceleratorRenderer)
			it.registerBlockEntityRenderer(AstronauticsBlocks.SYNCHROTRON_CAVITY_ENTITY.get(), ::SynchrotronCavityRenderer)
			// (Their solid parts on Flywheel where it's on; their renderers draw their effects, and the parts where it's not.)
			SimpleBlockEntityVisualizer.builder(AstronauticsBlocks.THRUSTER_ENTITY.get()).factory { context, entity, partialTick ->
				FlightPartVisual(context, entity, partialTick, ThrusterLook) }.skipVanillaRender { false }.apply()
			SimpleBlockEntityVisualizer.builder(AstronauticsBlocks.CONTROL_PANEL_ENTITY.get()).factory { context, entity, partialTick ->
				FlightPartVisual(context, entity, partialTick, PanelLook) }.skipVanillaRender { false }.apply()
			SimpleBlockEntityVisualizer.builder(AstronauticsBlocks.GYROSCOPE_ENTITY.get()).factory { context, entity, partialTick ->
				FlightPartVisual(context, entity, partialTick, GyroscopeLook) }.skipVanillaRender { false }.apply()
			SimpleBlockEntityVisualizer.builder(AstronauticsBlocks.GRAVITY_GENERATOR_ENTITY.get()).factory { context, entity, partialTick ->
				FlightPartVisual(context, entity, partialTick, GravityLook) }.skipVanillaRender { false }.apply()
			SimpleBlockEntityVisualizer.builder(AstronauticsBlocks.ANTIGRAVITY_DRIVE_ENTITY.get()).factory { context, entity, partialTick ->
				FlightPartVisual(context, entity, partialTick, AntigravityLook) }.skipVanillaRender { false }.apply()
			SimpleBlockEntityVisualizer.builder(AstronauticsBlocks.WARP_CORE_ENTITY.get()).factory { context, entity, partialTick ->
				FlightPartVisual(context, entity, partialTick, WarpLook) }.skipVanillaRender { false }.apply()
			SimpleBlockEntityVisualizer.builder(AstronauticsBlocks.SYNCHROTRON_CHAMBER_ENTITY.get()).factory { context, entity, partialTick ->
				FlightPartVisual(context, entity, partialTick, SynchrotronLook) }.skipVanillaRender { false }.apply()
			SimpleBlockEntityVisualizer.builder(AstronauticsBlocks.ACCELERATOR_CHAMBER_ENTITY.get()).factory { context, entity, partialTick ->
				FlightPartVisual(context, entity, partialTick, AcceleratorLook) }.skipVanillaRender { false }.apply()
			SimpleBlockEntityVisualizer.builder(AstronauticsBlocks.SYNCHROTRON_CAVITY_ENTITY.get()).factory { context, entity, partialTick ->
				OrientedRotatingVisual(context, entity, partialTick, Direction.SOUTH, Direction.UP, Models.partial(AllPartialModels.SHAFT_HALF)) }.apply()
			SimpleBlockEntityVisualizer.builder(bogey).factory { context, entity, partialTick -> BogeyBlockEntityVisual(context, entity, partialTick) }.skipVanillaRender { true }.apply()
		}
	}
}

/** (Immersive Portals' portal renderer, for our portal types.) */
@Suppress("UNCHECKED_CAST", "FunctionName")
private fun PortalEntityRendererFor(context: EntityRendererProvider.Context): EntityRenderer<WormholePortal> =
	PortalEntityRenderer(context) as EntityRenderer<WormholePortal>
