package net.kernelpanicsoft.astronautics.content.warp

import dev.ryanhcode.sable.sublevel.ServerSubLevel
import kotlinx.serialization.Serializable
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.content.flight.Flight
import net.kernelpanicsoft.astronautics.content.flight.ImpulseDrive
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlChannels
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlPanelBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.panel.ShipPanels
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.WarpPower
import net.kernelpanicsoft.astronautics.physics.WarpScale
import net.kernelpanicsoft.astronautics.physics.galaxy.Conic
import net.kernelpanicsoft.astronautics.space.Grid
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import org.joml.Vector3d
import java.util.UUID
import kotlin.math.sqrt

/**
 * Warp out in space (docs/space.md: warp drives by size). A ship's bubble takes along the space it's in, its frame, so nothing in it moves or feels
 * anything: the frame goes the way the drive faces at its warp, however many times light's speed that is, and once out of it goes as it did before
 * ([Going.rest]). Between the stars, where nothing curves space, a warp takes it hundreds of times as far as by a star ([WarpPower.medium]), so it slows
 * by itself on its way into a system. Before a world or a star it's stopped, and left in orbit round it (ImpulseDrive.guard).
 */
object WarpFlight {
	/** How a frame's going at warp: the way ([way], unit, the level's axes), at what [factor], how many times as far for where it is ([medium]), and what it'd be going at without ([rest], its map's blocks a second). */
	@Serializable
	data class Going(val way: List<Double>, val factor: Double, val medium: Double, val rest: List<Double>) {
		/** How fast (of light's speed). */
		val speed: Double get() = WarpScale.speed(factor) * medium
	}

	/** How long a tick is (seconds), and how much a warp climbs or falls in one (warp factors): warp 9 in nine seconds. */
	private const val TICK = 0.05
	private const val CLIMBS = 1.0 * TICK

	/** How long what an autopilot's said holds (ticks). */
	private const val HOLDS = 2L

	/** What an autopilot has a ship going at warp: just that [way], and no faster than [fastest] (blocks a second), past what goes [with] (its map's blocks a second), as of game time [tick]. */
	private class Held(val way: Vector3d, val fastest: Double, val with: DoubleArray?, val tick: Long)

	private val held = HashMap<UUID, Held>()

	/**
	 * [ship] at warp goes just [way] (unit, the level's axes) for now, near enough the way its drive faces, and no faster than [fastest] (blocks a second): its autopilot's hand. That's past
	 * where it's going, if that's going [past] what the ship does now (blocks a second): else, near it, it'd only keep up with it, as far off as it goes in the time it'd take to be there.
	 */
	fun hold(ship: ServerSubLevel, level: ServerLevel, way: Vector3d, fastest: Double, past: Vector3d? = null) {
		val with = past?.let { LocalFrames.frame(level.server, level.dimension()) }?.let { frame ->
			val k = 1.0 / Grid.scale(GalaxyWorld.of(level.server), frame.parent)
			val v = DoubleArray(3).also { frame.at(LocalFrames.now(level.server), DoubleArray(3), it) }
			doubleArrayOf(v[0] + past!!.x * k, v[1] + past.y * k, v[2] + past.z * k)
		}
		held[ship.uniqueId] = Held(Vector3d(way), fastest, with, level.gameTime)
	}

	private class Order(val ship: ServerSubLevel, val level: ServerLevel, val way: Vector3d, val factor: Double)

	private val orders = HashMap<UUID, Order>()

	/** Ships stopped before something, till their drives have been let down. */
	private val stopped = HashSet<UUID>()

	/** [ship] at warp [factor] along [way] (the level's axes, unit) this tick (each physics step; the last is what's done). */
	fun order(ship: ServerSubLevel, level: ServerLevel, way: Vector3d, factor: Double) {
		orders[ship.uniqueId] = Order(ship, level, Vector3d(way), factor)
	}

	/** On the client: how the frame looked from is going, if it's at warp. */
	fun told(): Component? = LocalFrames.looked()?.warp?.let { Component.translatable("panel.astronautics.warp", "%.1f".format(it.factor)) }

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { tick(it.server) }
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> { orders.clear(); stopped.clear(); held.clear() }
	}

	private fun tick(server: MinecraftServer) {
		var moved = false
		held.values.removeIf { server.overworld().gameTime - it.tick > HOLDS }
		stopped.retainAll(orders.keys)
		val carried = HashSet<Long>()
		for (order in orders.values) {
			if (order.ship.isRemoved || order.ship.uniqueId in stopped) continue
			val from = LocalFrames.frame(server, order.level.dimension())?.takeIf { it.pace == 1.0 } ?: continue
			// (Only it goes: what's by it is left.)
			val frame = LocalFrames.alone(server, from, order.level, order.ship) ?: continue
			carry(server, frame, order)
			carried += frame.id
			moved = true
			ImpulseDrive.guard(server, frame)?.let { body ->
				CreateAstronautics.LOGGER.info("Warp: frame {} stopped short of {}", frame.id, body.name)
				stopped += order.ship.uniqueId
				drop(server, frame, false)
				let(server, frame, Component.translatable("message.astronautics.warp.stopped", body.name))
			}
		}
		orders.clear()
		for (frame in LocalFrames.frames(server).toList()) if (frame.warp != null && frame.id !in carried) {
			drop(server, frame, true)
			moved = true
		}
		if (moved) LocalFrames.changed(server)
	}

	/** [frame] on for a tick by [order]. */
	private fun carry(server: MinecraftServer, frame: LocalFrames.Frame, order: Order) {
		val now = LocalFrames.now(server)
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		frame.at(now, r, v)
		val was = frame.warp
		val medium = medium(server, frame, r)
		val hand = held[order.ship.uniqueId]
		val most = hand?.let { WarpScale.factor(it.fastest / (SystemDimensions.LIGHT * medium)) } ?: Double.POSITIVE_INFINITY
		val factor = minOf(most, (was?.factor ?: 0.0).let { if (it < order.factor) minOf(it + CLIMBS, order.factor) else maxOf(it - CLIMBS, order.factor) })
		val way = (hand?.way ?: order.way).let { doubleArrayOf(it.x, it.y, it.z) }
		val going = Going(way.toList(), factor, medium, was?.rest ?: v.toList())
		val fast = going.speed * SystemDimensions.LIGHT / Grid.scale(GalaxyWorld.of(server), frame.parent)
		frame.warp = going
		// (Nothing pulls on it: its bubble's space is flat, and goes along.)
		frame.fall = Conic(r, DoubleArray(3) { (hand?.with?.get(it) ?: going.rest[it]) + way[it] * fast }, 0.0, now)
	}

	/** How many times as far a warp takes [frame] at [r] in its map: between the stars, by how far it is past the nearest's system. */
	private fun medium(server: MinecraftServer, frame: LocalFrames.Frame, r: DoubleArray): Double {
		val cell = SpaceDimensions.cellOf(frame.parent) ?: return 1.0
		val most = AstronauticsConfig.Server.Flight.interstellarWarp
		val galaxy = GalaxyWorld.of(server)
		// (Its cell's star's the nearest; one with none's far from any.)
		val star = galaxy.star(cell) ?: return most.coerceAtLeast(1.0)
		val edge = SystemDimensions.boundary(galaxy.system(star)) * Grid.scale(galaxy, SystemDimensions.key(cell))
		return WarpPower.medium((sqrt(r.sumOf { it * it }) * Grid.scale(galaxy, frame.parent) - edge) / Grid.AU, most)
	}

	/** [frame] out of warp: going as it did before ([still]), or as it's been left. */
	private fun drop(server: MinecraftServer, frame: LocalFrames.Frame, still: Boolean) {
		val now = LocalFrames.now(server)
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		frame.at(now, r, v)
		if (still) frame.warp?.rest?.forEachIndexed { k, each -> v[k] = each }
		frame.warp = null
		frame.fall = Conic(r, v, LocalFrames.pull(server, frame.parent), now)
	}

	/** [ship] come out of warp where it was going: [by] from where it is (blocks, the level's axes), and going [past] what it does now (blocks a second). */
	fun leave(level: ServerLevel, ship: ServerSubLevel, by: Vector3d, past: Vector3d) {
		val server = level.server
		// (Whatever its drive's still told, till it's been let down.)
		stopped += ship.uniqueId
		held.remove(ship.uniqueId)
		val frame = LocalFrames.alone(server, LocalFrames.frame(server, level.dimension())?.takeIf { it.pace == 1.0 } ?: return, level, ship) ?: return
		val now = LocalFrames.now(server)
		val k = 1.0 / Grid.scale(GalaxyWorld.of(server), frame.parent)
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		frame.at(now, r, v)
		frame.warp = null
		frame.fall = Conic(doubleArrayOf(r[0] + by.x * k, r[1] + by.y * k, r[2] + by.z * k), doubleArrayOf(v[0] + past.x * k, v[1] + past.y * k, v[2] + past.z * k), LocalFrames.pull(server, frame.parent), now)
		LocalFrames.changed(server)
	}

	/** Those aboard [told], and the panels' switch let off. */
	private fun let(server: MinecraftServer, frame: LocalFrames.Frame, told: Component) {
		val level = server.getLevel(frame.key) ?: return
		for (player in level.players()) player.displayClientMessage(told, true)
		for (pos in Flight.loaded(level)) if (level.getBlockEntity(pos) is ControlPanelBlockEntity) ShipPanels.set(level, pos, ControlChannels.WARP.get(), 0f)
	}
}
