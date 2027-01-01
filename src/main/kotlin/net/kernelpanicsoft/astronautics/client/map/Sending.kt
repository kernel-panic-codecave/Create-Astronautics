package net.kernelpanicsoft.astronautics.client.map

import dev.ryanhcode.sable.Sable
import net.kernelpanicsoft.astronautics.content.flight.Flight
import net.kernelpanicsoft.astronautics.content.flight.PilotInput
import net.kernelpanicsoft.astronautics.content.flight.plan.Errands
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputerBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputers
import net.kernelpanicsoft.astronautics.content.flight.plan.Voyages
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.GlobeMaps
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent
import net.neoforged.neoforge.common.NeoForge
import java.util.UUID

/** The ship the player's aboard, or beside, sent somewhere from the map by its flight computer (docs/space.md: GPS, the autopilot). */
object Sending {
	/** How far off its computer may be (blocks), and how often it's looked for (ms). */
	private const val REACH = 64.0
	private const val LOOKS = 500L

	/** How long what the game says over the hotbar, which the map's over, is told on the map too (ms). */
	private const val TOLD = 5000L

	private var near: FlightComputerBlockEntity? = null
	private var looked = 0L
	private var said: Component? = null
	private var since = 0L

	fun init() { NeoForge.EVENT_BUS.addListener<ClientChatReceivedEvent.System> { if (it.isOverlay) { said = it.message; since = Util.getMillis() } } }

	/** The nearest computer on a ship, by the latest of that ship's; null if there's none about. */
	fun computer(): FlightComputerBlockEntity? {
		if (Util.getMillis() - looked < LOOKS && near?.isRemoved != true) return near
		looked = Util.getMillis()
		val game = Minecraft.getInstance()
		val level = game.level
		val at = game.player?.position()
		near = if (level == null || at == null) null else Flight.loaded(level).mapNotNull { level.getBlockEntity(it) as? FlightComputerBlockEntity }.filter { PilotInput.shipAt(level, it.blockPos) != null }
			.map { it to Sable.HELPER.distanceSquaredWithSubLevels(level, at, Vec3.atCenterOf(it.blockPos)) }.filter { it.second < REACH * REACH }.minByOrNull { it.second }?.first
			?.let { FlightComputers.guiding(level, it.blockPos) }
		return near
	}

	/** Whether there's one that can land. */
	val lands get() = (computer()?.programs ?: 0) >= Voyages.ARRIVALS

	/** Whether it's been sent somewhere already. */
	val sent get() = computer()?.plan?.goal != null

	/** Which way out of its planet's middle ([PlayBody]: of which star's) the ground of level [dimension] at ([x], [z]) is, turning with it. */
	fun way(dimension: ResourceKey<Level>, x: Double, z: Double): Triple<Long, PlayBody, DoubleArray>? {
		val galaxy = GalaxyWorld.client ?: return null
		val (star, found) = PlanetSurfaces.bodyOf(galaxy, dimension) ?: return null
		val body = SystemDimensions.play(galaxy.system(galaxy.star(star) ?: return null)).body(found.path) ?: return null
		val shape = GlobeMaps.shapeOf(body)
		return Triple(star, body, GlobeChart(shape.globe).also { it.startAt((x + shape.half) / shape.side, (z + shape.halfZ) / shape.sideZ) }.s.copyOf())
	}

	/** It's to land at ([x], [z]) in level [dimension]; or go to [who]. */
	fun to(dimension: ResourceKey<Level>, x: Double, z: Double) {
		val (star, body, way) = way(dimension, x, z) ?: return
		to(star, body, way)
	}

	fun to(star: Long, body: PlayBody, way: DoubleArray) { computer()?.let { AstronauticsNetwork.toServer(FlightComputers.Go(it.blockPos.asLong(), star, body.path, Voyages.low(body), land = way.toList())) } }
	fun to(who: UUID) { computer()?.let { AstronauticsNetwork.toServer(Errands.Send(it.blockPos.asLong(), who)) } }

	/** It's to come to [ship], or to a place for one, in [star]'s system. */
	fun meet(star: Long, ship: UUID) { computer()?.let { AstronauticsNetwork.toServer(FlightComputers.Go(it.blockPos.asLong(), star, null, 0.0, ship)) } }

	/** It's to go nowhere any more. */
	fun stop() { computer()?.let { AstronauticsNetwork.toServer(FlightComputers.Go(it.blockPos.asLong(), it.plan.star, null, 0.0)) } }

	/** Where the guide's to, it's sent; or, on its way somewhere, no more. */
	fun guided() {
		if (sent) return stop()
		val here = MapClient.here ?: return
		Guide.waypoint?.let { to(here.dimension, it.x + 0.5, it.z + 0.5) } ?: Guide.other?.let(::to)
	}

	/** What's just been said of it, on the map. */
	fun told(graphics: GuiGraphics, x: Int, y: Int) { said?.takeIf { Util.getMillis() - since < TOLD }?.let { MapLook.strip(graphics, x, y, it, 0xFFD8A0) } }
}
