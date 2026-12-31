package net.kernelpanicsoft.astronautics.space

import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.archie.networking.ServerboundPacket
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.network.UuidSerializer
import net.kernelpanicsoft.astronautics.physics.galaxy.Conic
import net.kernelpanicsoft.astronautics.physics.galaxy.OrbitState
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.Level
import org.joml.Vector3d
import java.util.UUID
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Every ship in space in a star's system and the orbit it's on, however far off, asked for by the map of that system
 * (client/map/SystemView) while it's looked at. As FarShips last saw each, so one whose place isn't loaded is on its orbit still.
 */
object ShipOrbits {
	/** How long either side of now a ship's speed is taken over (seconds). */
	private const val STEP = 0.5

	/** A ship: round body [round] of its system ("" its star), at [r] from its middle going [v] (the system's blocks, a second). */
	@Serializable
	data class Ship(@Serializable(with = UuidSerializer::class) val id: UUID, val name: String?, val round: String, val r: List<Double>, val v: List<Double>)

	/** To the server: which are in [star]'s system? */
	@Serializable
	data class Ask(val star: Long) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			AstronauticsNetwork.toPlayer(player, of(player.server, star))
		}
	}

	/** To a player: the [ships] in [star]'s system, where they were at play time [t]. */
	@Serializable
	data class Told(val star: Long, val t: Double, val ships: List<Ship>) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) = onTold(this)
	}

	/** On the client: what to do with what's told. */
	@JvmField
	var onTold: (Told) -> Unit = {}

	/** The ships in space in [star]'s system now. */
	fun of(server: MinecraftServer, star: Long): Told {
		val t = LocalFrames.now(server)
		val ships = FarShips.data(server).known.flatMap { (key, there) -> there.by.values.mapNotNull { ship -> find(server, key, there.sea, ship, t)?.takeIf { it.first == star }?.second } }
		return Told(star, t, ships)
	}

	/** Which star's system [ship] (in [level], whose sea's at [sea]) is in, at play time [t], and its orbit there; null if it's not in space, or falling to a star. */
	fun find(server: MinecraftServer, level: ResourceKey<Level>, sea: Int, ship: FarShips.Known, t: Double): Pair<Long, Ship>? {
		if (LocalFrames.frame(server, level) == null) return null
		val galaxy = GalaxyWorld.of(server)
		val frames = { key: ResourceKey<Level> -> LocalFrames.frame(server, key) }
		// (Where it'd be a moment either side, its level going as that does; and how it goes in that.)
		val (star, now) = Elsewhere.of(galaxy, frames, level, sea, ship.at, t)?.let { it.star to it.at } ?: return null
		fun at(t: Double) = Elsewhere.of(galaxy, frames, level, sea, ship.at, t)?.takeIf { it.star == star }?.at
		val before = at(t - STEP) ?: return null
		val after = at(t + STEP) ?: return null
		val play = SystemDimensions.play(galaxy.system(galaxy.star(star) ?: return null))
		val body = play.dominant(now, t)
		if (body.star > 0) return null
		val c = Array(3) { n -> DoubleArray(3).also { play.position(body, t + (n - 1) * STEP, it) } }
		val own = ship.velocity
		return star to Ship(ship.id, ship.name, body.path, List(3) { now[it] - c[1][it] },
			List(3) { ((after[it] - c[2][it]) - (before[it] - c[0][it])) / (2 * STEP) + own[it] / SphereFrames.SYSTEM_GRID })
	}

	/** One told of, as [play]'s map has it: its orbit round [body], and the [points] along it from its middle (a lap; unbound, till it's out of its reach). */
	class Track(play: PlaySystem, val ship: Ship, t: Double) {
		val body: PlayBody = play.body(ship.round) ?: play.bodies[0]
		private val conic = Conic(ship.r.toDoubleArray(), ship.v.toDoubleArray(), body.gm, t)
		val state = OrbitState(ship.r.toDoubleArray(), ship.v.toDoubleArray(), body.gm)
		val points: List<DoubleArray>

		init {
			val lap = conic.period
			val far = minOf(body.reach, play.boundary)
			// (Evenly in time, as many again for a long thin one; unbound, in ever longer steps, going out.)
			points = if (lap.isFinite()) (0..STEPS).map { n -> DoubleArray(3).also { conic.at(t + warped(n / STEPS.toDouble(), lap), it, null) } }
			else generateSequence(0.0) { it * 1.08 + state.distance / maxOf(state.speed, 1e-9) / 40 }.map { dt -> DoubleArray(3).also { conic.at(t + dt, it, null) } }
				.take(STEPS).takeWhile { Vector3d(it).length() < far }.toList()
		}

		/** The [part] of a [lap] from now that's as far round by its eccentric anomaly: as close together where it's fast as slow. */
		private fun warped(part: Double, lap: Double): Double {
			val e = state.e
			val mean = 2 * PI * (1.0 - state.toPeriapsis / lap)
			var big = mean
			repeat(12) { big -= (big - e * sin(big) - mean) / (1.0 - e * cos(big)) }
			val then = big + 2 * PI * part
			return (then - e * sin(then) - mean) / (2 * PI) * lap
		}

		/** Where it is at play time [t], from its body's middle. */
		fun at(t: Double, out: DoubleArray) = conic.at(t, out, null)
	}

	private const val STEPS = 180
}
