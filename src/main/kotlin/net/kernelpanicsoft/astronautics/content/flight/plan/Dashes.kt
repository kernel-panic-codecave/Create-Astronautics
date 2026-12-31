package net.kernelpanicsoft.astronautics.content.flight.plan

import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.flight.ImpulseDrive
import net.kernelpanicsoft.astronautics.physics.galaxy.Dash
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.space.ShipMotion
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import org.joml.Vector3d
import java.util.UUID
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Ships on their way to another world at impulse ([Dash]; docs/space.md: the autopilot): straight to the side of it, to be going round it as
 * they stop. From there it's by ordinary burns ([Voyages], [Arrivals]): to a place on its ground, or to a ship in orbit round it.
 */
object Dashes {
	/** Nearer than this (blocks) it isn't worth it. */
	private const val LEAST = 2e6

	/** How near a world's middle it's not to go, and how near it's to pass, going round one that's in the way (of its radius): the one it's by, others, a star. */
	private const val KEEP_BY = 1.035
	private const val WIDE_BY = 2.0
	private const val KEEP = 1.5
	private const val WIDE = 2.5
	private const val KEEP_STAR = 3.0
	private const val WIDE_STAR = 5.0

	/** How near its circle is there (of that). */
	private const val NEAR = 0.02

	private class Way(val goal: Goal) {
		val dash = Dash(SystemDimensions.LIGHT)

		/** Which way it comes to it; kept once it's slowing. */
		var comes: Vector3d? = null
		var stage: Dash.Stage? = null
	}

	/** How much more fuel than it's reckoned to take it sets out with. */
	private const val SPARE = 1.25

	private val ways = HashMap<UUID, Way>()

	fun forget(but: Set<UUID>) { ways.keys.retainAll(but) }

	/** What's to be done now: [guide] for those aboard, and how hard it's to be pushed (blocks a second squared). Null [guide]: it's there. */
	class Flown(val guide: BurnGuide?, val push: Double)

	/**
	 * What [ship]'s to do for [plan]'s goal, [going] so, its engines at impulse pushing it [hardest] at the most; null if it's not to go at impulse: not so
	 * [heavy] with only so many beads of [fuel], which it's [told].
	 */
	fun fly(level: ServerLevel, ship: ServerSubLevel, plan: FlightPlan, going: ShipMotion, hardest: Double, heavy: Double, fuel: Double, told: (Component) -> Unit): Flown? {
		val id = ship.uniqueId
		val goal = plan.goal?.takeIf { it.impulse && hardest > 0.0 && ImpulseDrive.may(level) } ?: return null.also { ways.remove(id) }
		val play = going.play
		val to = play.body(goal.body)?.takeIf { it.star < 0 && going.star == plan.star } ?: return null.also { ways.remove(id) }
		val grid = SphereFrames.SYSTEM_GRID
		val here = DoubleArray(3).also { play.position(going.body, going.t, it) }
		val moves = DoubleArray(3).also { play.velocity(going.body, going.t, it) }
		fun from(body: PlayBody) = DoubleArray(3).also { play.position(body, going.t, it) }.let { p -> DoubleArray(3) { (p[it] - here[it] - going.r[it]) * grid } }
		val middle = Vector3d(from(to))
		val past = DoubleArray(3).also { play.velocity(to, going.t, it) }
		val radius = goal.radius * grid
		var way = ways[id]?.takeIf { it.goal.same(goal) }
		if (way == null) {
			// (Round it already, or nearly by it: there's no going there.)
			if (going.body === to || middle.length() < LEAST) return null
			val takes = ImpulseDrive.beads(heavy, Dash.spends(middle.length(), hardest, SystemDimensions.LIGHT)) * SPARE
			if (fuel < takes) return null.also { told(Component.translatable("message.astronautics.impulse.short", "%.2f".format(takes), "%.2f".format(fuel))) }
			way = Way(goal).also { ways[id] = it }
		}
		val stage = way.dash.stage
		val comes = way.comes?.takeIf { stage == Dash.Stage.BRAKE || middle.length() < 30.0 * radius } ?: Vector3d(middle).normalize().also { way.comes = it }
		// (To its side, so as to go round it the way it goes itself.)
		val north = north(to, going.play, going.t)
		val side = Vector3d(comes).cross(north).let { if (it.length() > 1e-6) it.normalize() else Vector3d(comes).cross(Vector3d(1.0, 0.0, 0.0)).normalize() }
		val circles = sqrt(SphereFrames.gm(to) / radius)
		val off = Vector3d(middle).fma(radius, side)
		val v = DoubleArray(3) { (moves[it] + going.v[it] - past[it]) * grid - comes[it] * circles }
		val rounds = play.bodies.map { body ->
			val solid = SphereFrames.trueRadius(body)
			val by = body === going.body && body.star < 0
			val at = from(body)
			when {
				body === to -> Dash.Round(at, min(KEEP * solid, 0.97 * radius), WIDE * solid, false)
				by -> Dash.Round(at, KEEP_BY * solid, WIDE_BY * solid, true)
				body.star >= 0 -> Dash.Round(at, KEEP_STAR * solid, WIDE_STAR * solid, false)
				else -> Dash.Round(at, KEEP * solid, WIDE * solid, false)
			}
		}
		val order = way.dash.next(doubleArrayOf(off.x, off.y, off.z), v, hardest, FlightComputers.TURNS, rounds, NEAR * radius)
		if (order.stage != way.stage) {
			way.stage = order.stage
			CreateAstronautics.LOGGER.info("Impulse: {} to {}: {}, {} blocks off, going {} of light, {} s left", id, to.name, order.stage, off.length(), sqrt(v.sumOf { it * it }) / SystemDimensions.LIGHT, order.left)
		}
		if (order.stage == Dash.Stage.THERE) {
			ways.remove(id)
			// (What's left of its stop, at once: going round where it's come to.)
			val out = Vector3d(middle).negate()
			val round = Vector3d(comes).fma(-comes.dot(out) / out.lengthSquared(), out).normalize(sqrt(SphereFrames.gm(to) / out.length()))
			ImpulseDrive.settle(level, ship, Vector3d(round.x + (past[0] - moves[0] - going.v[0]) * grid, round.y + (past[1] - moves[1] - going.v[1]) * grid, round.z + (past[2] - moves[2] - going.v[2]) * grid))
			return Flown(null, 0.0)
		}
		return Flown(BurnGuide(Vector3d(order.way), sqrt(v.sumOf { it * it }), order.left, going.t, true), order.push)
	}

	/** The way out from the plane [body] of [play] goes round in, north of it, at [t]. */
	fun north(body: PlayBody, play: PlaySystem, t: Double): Vector3d {
		val r = DoubleArray(3).also { play.position(body, t, it) }
		val v = DoubleArray(3).also { play.velocity(body, t, it) }
		body.parent?.let { round ->
			val at = DoubleArray(3).also { play.position(round, t, it) }
			val with = DoubleArray(3).also { play.velocity(round, t, it) }
			for (k in 0..2) { r[k] -= at[k]; v[k] -= with[k] }
		}
		return Vector3d(r).cross(Vector3d(v)).let { if (it.lengthSquared() > 0.0) it.normalize() else Vector3d(0.0, 1.0, 0.0) }
	}
}
