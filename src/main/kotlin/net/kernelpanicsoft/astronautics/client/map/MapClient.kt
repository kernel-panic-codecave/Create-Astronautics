package net.kernelpanicsoft.astronautics.client.map

import com.mojang.blaze3d.platform.InputConstants
import dev.nyon.klf.MOD_BUS
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.space.NovaFlash
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputerBlock
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputerBlockEntity
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.map.Constellations
import net.kernelpanicsoft.astronautics.map.TrainLines
import net.kernelpanicsoft.astronautics.map.Gps
import net.kernelpanicsoft.astronautics.physics.toRadians
import net.kernelpanicsoft.astronautics.space.NaturalWormholes
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.space.ShipOrbits
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import net.kernelpanicsoft.astronautics.world.PlanetNoise
import net.minecraft.Util
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.Level
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent
import net.neoforged.neoforge.client.event.RenderLevelStageEvent
import net.neoforged.neoforge.common.NeoForge
import org.lwjgl.glfw.GLFW

/**
 * The player's own map of the ground (docs/space.md: The ground's map): the level they're in, its map open and filled as they go, their
 * waypoints in it, and the keys that show it.
 */
object MapClient {
	private const val CATEGORY = "key.categories.astronautics.map"
	val MAP = KeyMapping("key.astronautics.map", GLFW.GLFW_KEY_G, CATEGORY)
	val WAYPOINT = KeyMapping("key.astronautics.waypoint", GLFW.GLFW_KEY_B, CATEGORY)
	val MINIMAP = KeyMapping("key.astronautics.minimap", InputConstants.UNKNOWN.value, CATEGORY)
	val ZOOM_IN = KeyMapping("key.astronautics.minimap_in", GLFW.GLFW_KEY_EQUAL, CATEGORY)
	val ZOOM_OUT = KeyMapping("key.astronautics.minimap_out", GLFW.GLFW_KEY_MINUS, CATEGORY)

	/** A level's map while the player's there. */
	class Here(val dimension: ResourceKey<Level>, val map: GroundMap) {
		val textures = MapTextures(map)
		val waypoints = Waypoints(map.dir)
	}

	/** The map of the level the player's in (null: there's no ground there to map). */
	var here: Here? = null
		private set

	fun init() {
		MOD_BUS.addListener<RegisterKeyMappingsEvent> { event -> for (key in listOf(MAP, WAYPOINT, MINIMAP, ZOOM_IN, ZOOM_OUT, WarpBar.FASTER, WarpBar.SLOWER, WarpBar.NONE)) event.register(key) }
		MOD_BUS.addListener<RegisterGuiLayersEvent> { event ->
			event.registerBelowAll(CreateAstronautics.id("nova_flash"), NovaFlash::render)
			event.registerBelowAll(CreateAstronautics.id("waypoints"), WaypointMarks::render)
			event.registerAboveAll(CreateAstronautics.id("minimap"), Minimap::render)
			event.registerAboveAll(CreateAstronautics.id("time_warp"), WarpBar::render)
		}
		NovaFlash.init()
		MapSurvey.init()
		FlightComputerBlock.onOpen = { open() }
		FlightComputerBlock.onSignals = { pos -> (Minecraft.getInstance().level?.getBlockEntity(pos) as? FlightComputerBlockEntity)?.let { Minecraft.getInstance().setScreen(SignalsScreen(it)) } }
		MapSharing.init()
		Sending.init()
		Gps.onTold = Guide::told
		TrainLines.onTold = Lines::told
		TrainLines.onRunning = Lines::running
		TrainLines.onCalls = StationLine::told
		StationLine.init()
		Constellations.onTold = { told -> (Minecraft.getInstance().screen as? MapScreen)?.system?.satellites?.told(told) }
		ShipOrbits.onTold = { told -> (Minecraft.getInstance().screen as? MapScreen)?.system?.told(told) }
		NeoForge.EVENT_BUS.addListener<ClientTickEvent.Post> { tick() }
		NeoForge.EVENT_BUS.addListener<ClientPlayerNetworkEvent.LoggingOut> { leave(true) }
		NeoForge.EVENT_BUS.addListener<RenderLevelStageEvent>(WaypointMarks::seen)
	}

	/** Whether [level] has ground to map: not space, nor a wormhole's throat. */
	private fun hasGround(level: ClientLevel): Boolean = !SpaceDimensions.isSpace(level) && !NaturalWormholes.inThroat(level)

	private fun leave(wait: Boolean) {
		here?.let { it.textures.close(); it.map.close(wait) }
		here = null
		if (wait) { MapSurvey.forget(); Guide.forget(); Lines.forget() }
	}

	private fun tick() {
		val game = Minecraft.getInstance()
		val level = game.level ?: return
		if (game.player == null) return
		if (here?.dimension != level.dimension()) {
			leave(false)
			if (hasGround(level)) {
				here = Here(level.dimension(), GroundMap.open(level))
				MapSurvey.around()
			}
		}
		here?.let {
			it.map.relief(AstronauticsConfig.Client.Map.relief)
			MapSurvey.tick(level, it.map)
			MapSharing.tick(it)
		}
		while (MAP.consumeClick()) open()
		WarpBar.tick()
		Guide.tick()
		while (WAYPOINT.consumeClick()) here?.let { game.setScreen(WaypointScreen(null, it.waypoints, null, newWaypoint())) }
		while (MINIMAP.consumeClick()) {
			AstronauticsConfig.Client.Map.minimap = !AstronauticsConfig.Client.Map.minimap
			AstronauticsConfig.Client.save()
		}
		while (ZOOM_IN.consumeClick()) Minimap.zoom(0.5)
		while (ZOOM_OUT.consumeClick()) Minimap.zoom(2.0)
	}

	/** A waypoint where the player stands, yet to be named. */
	private fun newWaypoint(): Waypoint {
		val player = Minecraft.getInstance().player!!
		return Waypoint("", player.blockX, player.blockY, player.blockZ, nextColour())
	}

	/** The colour the next waypoint's given: each in turn. */
	fun nextColour(): Int = Waypoints.COLOURS[(here?.waypoints?.all?.size ?: 0) % Waypoints.COLOURS.size]

	/** The map for where the player is: the ground's on a planet, the galaxy's in space. */
	private fun open() {
		val game = Minecraft.getInstance()
		if (here == null && GalaxyWorld.client == null) game.gui.setOverlayMessage(Component.translatable("screen.astronautics.galaxy_map.none"), false)
		else game.setScreen(MapScreen(here))
	}

	/** The level's planet's ground as it folds (null: it's flat for ever). */
	fun shape(): PlanetNoise.Shape? = Minecraft.getInstance().level?.let { PlanetGravity.of(it)?.shape }

	/** Which way true north is at ([x], [z]): radians clockwise from the blocks' north. */
	fun north(x: Double, z: Double): Double = shape()?.let { PlanetNoise.north(it, x, z) } ?: 0.0

	/** Which way [yaw] (the game's degrees) is: radians clockwise from the blocks' north. */
	fun facing(yaw: Float): Double = toRadians(yaw + 180.0)

	/** Where [waypoint] is nearest ([x], [z]): the short way round the planet. */
	fun nearest(waypoint: Waypoint, x: Double, z: Double): Pair<Double, Double> {
		val wx = waypoint.x + 0.5; val wz = waypoint.z + 0.5
		val move = shape()?.near(wx, wz, x, z) ?: return wx to wz
		return move.x(wx) to move.z(wz)
	}

	fun biomeName(id: String): Component = ResourceLocation.tryParse(id)?.let { Component.translatable(Util.makeDescriptionId("biome", it)) } ?: Component.literal(id)
}
