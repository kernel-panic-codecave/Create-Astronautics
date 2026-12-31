package net.kernelpanicsoft.astronautics.content.flight.plan

import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Conic
import net.kernelpanicsoft.astronautics.physics.galaxy.Falling
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.Transfers
import net.kernelpanicsoft.astronautics.physics.galaxy.Voyage
import net.kernelpanicsoft.astronautics.space.FarShips
import net.kernelpanicsoft.astronautics.space.GiantAir
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.space.ShipMotion
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.TimeWarp
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import org.joml.Vector3d
import java.util.UUID
import java.util.concurrent.CompletableFuture
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Where a ship's plan is to take it: to a circle [radius] (the system's blocks) from the middle of the body at [body] in its system, or to
 * [ship], round that, or to the ground there at [land] (a way out from its middle, turning with it); and when it comes to that, or to the next on its way, if it's been found ([arrives], its own time).
 */
data class Goal(val body: String, val radius: Double, val arrives: Double? = null, val ship: UUID? = null, val land: List<Double>? = null) {
	fun same(other: Goal) = ship == other.ship && (ship != null || body == other.body && radius == other.radius && land == other.land)
}

/**
 * Ships on their way somewhere (docs/space.md: the autopilot): while a plan has a [Goal] its burns are worked out for it ([Voyage]), again after
 * each and each time the ship's come into another body's pull, so what went wrong is put right on the way; and now and then as it coasts.
 * The finding's done off the server's thread. Whoever's flying, the computer or a hand on the yoke by the navball's mark, it's the same.
 *
 * To another ship it's first to round what that's round, then to it ([Transfers.meet]), in ever shorter hops till it's by it. Run fast, a ship gets round
 * many times while the other's hardly moved: that's reckoned with ([Transfers.Mark]). Run fast up to a burn, it's run so again after.
 */
object Voyages {
	/** What a computer's programs let it do, each with those before it: fly a plan's burns; find its own ways to orbits; to other bodies and ships; up from the ground and down to it. */
	const val BURNS = 1
	const val ORBITS = 2
	const val TRANSFERS = 3
	const val ARRIVALS = 4

	/** How high the lowest orbit it's sent to is over a body, as a share of its radius: well over where flight on its ground begins. */
	private const val LOW = 1.6 * PlanetGravity.BOUNDARY_SHARE

	/** The farthest out a circle may be (of its body's reach). */
	private const val FAR = 0.5

	/** A burn smaller than this isn't worth making (blocks a second), and how long's left over to turn to one. */
	private const val FINE = 0.3
	private const val SPARE = 10.0

	/** How often a ship coasting has its way looked at again (ticks); and how many times one's found over with a longer burn's half to leave for. */
	private const val LOOKS = 100L
	private const val TRIES = 3

	/** How far short of a ship it stops (blocks), and how near that, and how slow by it (blocks a second), is there. */
	private const val STAND = 250.0
	private const val BY = 2.0 * STAND
	private const val STILL = 0.5

	/** Nearer than this (blocks) it goes straight to it, so fast (blocks a second), in so long (seconds) at least and at most; and not from faster past it than that. */
	private const val NEAR = 50_000.0
	private const val HOP = 40.0
	private const val SHORT = 60.0
	private const val LONG = 900.0
	private const val PASSING = 100.0

	/** How round, and how near in (of its body's reach), it's to be to set off to a ship. */
	private const val SETTLED = 0.5

	/** The nearest and farthest circle round [body] a ship's sent to (from its middle, the system's blocks). */
	fun low(body: PlayBody): Double = max(body.radius * (1.0 + LOW), if (body.body?.build?.giant == true) 1.01 * GiantAir.top(body) / SphereFrames.SYSTEM_GRID else 0.0)
	fun far(body: PlayBody): Double = max(FAR * body.reach, low(body))

	/** Which program it takes to go from [from] to [to]. */
	fun takes(from: PlayBody, to: PlayBody): Int = if (from === to) ORBITS else TRANSFERS

	/** Where ship [id] is and how it goes, wherever it is in space (or [anywhere]: on a planet's surface too): as it is, or was last seen (FarShips); null if it's not. */
	fun motion(server: MinecraftServer, id: UUID, anywhere: Boolean = false): ShipMotion? {
		for (level in server.allLevels) {
			val ship = SubLevelContainer.getContainer(level)?.getSubLevel(id) as? ServerSubLevel ?: continue
			if (ship.isRemoved) continue
			val velocity = RigidBodyHandle.of(ship)?.getLinearVelocity(Vector3d()) ?: return null
			return ShipMotion.of(level, ship, velocity) ?: if (anywhere) Arrivals.local(level, Vector3d(ship.logicalPose().position()), velocity)?.going else null
		}
		val (key, there) = FarShips.data(server).known.entries.firstOrNull { id in it.value.by } ?: return null
		val ship = there.by[id]!!
		val frame = LocalFrames.frame(server, key) ?: return null
		return ShipMotion.of(GalaxyWorld.of(server), LocalFrames.about(server, key), key, there.sea, ship.at, ship.velocity, frame.own(LocalFrames.now(server)))
	}

	/** To meet [other], going as [there] has it: round what it's round first, as far out. */
	fun to(there: ShipMotion, other: UUID): Goal = Goal(there.body.path, sqrt(there.r.sumOf { it * it }).coerceIn(low(there.body), far(there.body)), null, other)

	/** A ship's way as it's being found: for which goal, round which body it was found last, and whether it's to be again. */
	private class Way(val goal: Goal) {
		var round: String? = null
		var stale = true

		/** Found without holding to when it was to be there. */
		var anew = false
		var at = 0L
		var lead = FlightComputers.TURNS + SPARE
		var tries = 0
		var job: CompletableFuture<Result<Voyage.Leg?>>? = null

		/** How many times the game's pace it's run at as it coasts, by those aboard (1: it's not). */
		var fast = 1.0
	}

	private val ways = HashMap<UUID, Way>()

	/** [ship]'s burn is done, or given up: what's next is found afresh. */
	fun burnt(ship: UUID) { ways[ship]?.let(::again) }

	private fun again(way: Way) { way.stale = true; way.tries = 0; way.lead = FlightComputers.TURNS + SPARE }

	/** [ship]'s way down is known, and it's only waiting for when that begins: run fast till then, if it was before. */
	fun waits(level: ServerLevel, ship: ServerSubLevel) {
		val way = ways[ship.uniqueId] ?: return
		way.stale = false; way.job = null
		haste(level, way, ship)
	}

	/** Whether [ship]'s way's being found now. */
	fun finding(ship: UUID): Boolean = ways[ship]?.let { it.stale || it.job != null } == true

	fun forget(but: Set<UUID>) { ways.keys.retainAll(but) }

	/** What the plan of [ship] should be now, its engines giving it [pull] (blocks a second squared), [burning] or not; [tell]s those aboard what's come of it. */
	fun follow(level: ServerLevel, ship: ServerSubLevel, plan: FlightPlan, going: ShipMotion, pull: Double, burning: Boolean, tell: (Component) -> Unit): FlightPlan {
		val id = ship.uniqueId
		val goal = plan.goal ?: return plan.also { ways.remove(id) }
		val way = ways[id]?.takeIf { it.goal.same(goal) } ?: Way(goal).also { ways[id] = it }
		fun over(told: Component?): FlightPlan {
			ways.remove(id)
			told?.let(tell)
			return plan.with(plan.star, emptyList())
		}
		val to = going.play.body(goal.body)?.takeIf { going.star == plan.star } ?: return over(null)
		val job = way.job
		if (job != null) {
			if (!job.isDone) return plan
			way.job = null
			val leg = job.join().onFailure { CreateAstronautics.LOGGER.error("No way found for {} to {}", id, goal, it) }.getOrNull()
				?: return over(if (goal.ship != null) Component.translatable("message.astronautics.computer.lost_ship") else Component.translatable("message.astronautics.computer.lost", to.name))
			if (leg.done && goal.land != null) return plan.also { way.stale = false; way.at = level.gameTime }
			if (leg.done) return over(if (goal.ship != null) Component.translatable("message.astronautics.computer.met") else Component.translatable("message.astronautics.computer.arrived", to.name))
			// (A burn so long that it'd have to be begun, or turned to, before now: found over, for later.)
			val half = leg.burns.firstOrNull()?.let { it.size * SphereFrames.SYSTEM_GRID / pull / 2 }?.takeIf { it.isFinite() } ?: 0.0
			val first = leg.burns.firstOrNull()?.time
			if (first != null && first - half < going.t + FlightComputers.TURNS && way.tries < TRIES) {
				way.tries++
				way.lead = FlightComputers.TURNS + SPARE + 1.1 * half
			} else {
				way.stale = false
				way.anew = false
				way.at = level.gameTime
				return plan.with(plan.star, leg.burns, goal.copy(arrives = leg.arrives))
			}
		}
		if (burning) return plan
		val body = going.body.path
		if (way.round != null && way.round != body) again(way)
		if (plan.burns.isEmpty() && level.gameTime - way.at > LOOKS) way.stale = true
		haste(level, way, ship)
		if (!way.stale) return plan
		// (Round the ship it's to meet's own body, wherever that's gone.)
		val other = goal.ship?.let { motion(level.server, it)?.takeIf { there -> there.star == plan.star && there.body.star < 0 } ?: return over(Component.translatable("message.astronautics.computer.gone")) }
		val aim = if (other == null) goal else to(other, goal.ship).copy(arrives = goal.arrives)
		val round = going.play.body(aim.body) ?: return over(null)
		val arrives = aim.arrives.takeIf { !way.anew }
		way.round = body
		val from = Falling(going.body, going.r, going.v, going.t)
		val lead = way.lead
		val mark = other?.takeIf { it.body === going.body }?.let { mark(level, way, it, going.t) }
		way.job = GalaxyWorld.async { runCatching {
			val voyage = Voyage(going.play, ::low, FINE / SphereFrames.SYSTEM_GRID)
			if (mark != null) meet(Transfers(going.play), from, mark, arrives, lead) ?: voyage.next(from, round, aim.radius, arrives, lead)?.takeIf { !it.done }
			else voyage.next(from, round, aim.radius, arrives, lead)
		} }
		return if (aim == goal) plan else plan.with(plan.star, plan.burns, aim)
	}

	/** Whether it's run fast, as those aboard have it; run so again once a burn it was stopped for is done, and what's next is known. */
	private fun haste(level: ServerLevel, way: Way, ship: ServerSubLevel) {
		val frame = LocalFrames.frame(level.server, level.dimension()) ?: return
		val asked = TimeWarp.asked(frame)
		val was = way.fast
		if (asked > 1.0) way.fast = asked else if (TimeWarp.stopped(frame) != TimeWarp.Held.BURN) way.fast = 1.0
		// (To a ship it's another way, run fast or not.)
		if (way.goal.ship != null && was > 1.0 != way.fast > 1.0) { again(way); way.anew = true }
		if (way.stale || asked > 1.0 || way.fast <= 1.0 || level.gameTime - way.at < 2) return
		if ((FlightComputers.left(ship.uniqueId) ?: Double.POSITIVE_INFINITY) > SPARE && TimeWarp.may(level.server, frame)) TimeWarp.ask(level.server, frame, way.fast)
	}

	/** [other] as it's to be come to by what's in [level], at its own time [t]: the one going on by everyone's time as the other coasts, run fast or not. */
	private fun mark(level: ServerLevel, way: Way, other: ShipMotion, t: Double): Transfers.Mark {
		val server = level.server
		val conic = Conic(other.r, other.v, other.body.gm, SpaceClock.now(server))
		val frame = LocalFrames.frame(server, level.dimension())
		if (way.fast <= 1.0 || frame == null) return Transfers.Mark(conic, t, SpaceClock.now(server))
		// (How long it takes, for so far to coast: by as many more each time, and between them.)
		val turn = FlightComputers.TURNS + SPARE
		val far = DoubleArray(HASTES) { GROWS * it * it }
		val takes = DoubleArray(HASTES) { TimeWarp.takes(server, frame, far[it], way.fast) }
		return Transfers.Mark(conic, t, SpaceClock.now(server)) { coasted ->
			if (coasted <= turn) coasted else {
				val left = coasted - turn
				val n = sqrt(left / GROWS).toInt().coerceIn(0, HASTES - 2)
				turn + takes[n] + (takes[n + 1] - takes[n]) * (left - far[n]) / (far[n + 1] - far[n])
			}
		}
	}
	private const val HASTES = 200
	private const val GROWS = 25.0

	/** What's next for [from] on its way to [other], round the same body as it; null if it's to be in orbit there first, or there's no way. */
	private fun meet(ways: Transfers, from: Falling, other: Transfers.Mark, arrives: Double?, lead: Double): Voyage.Leg? {
		val conic = Conic(from.r, from.v, from.body.gm, from.t)
		if (conic.eccentricity > SETTLED || conic.apoapsis > SETTLED * from.body.reach && from.body.parent != null || conic.periapsis <= from.body.radius) return null
		val r = DoubleArray(3); val v = DoubleArray(3)
		other.at(r, v)
		val off = sqrt((0..2).sumOf { (r[it] - from.r[it]) * (r[it] - from.r[it]) }) * SphereFrames.SYSTEM_GRID
		val past = sqrt((0..2).sumOf { (v[it] - from.v[it]) * (v[it] - from.v[it]) }) * SphereFrames.SYSTEM_GRID
		if (off < BY && past < STILL) return Voyage.Leg(emptyList(), done = true)
		val stand = STAND / SphereFrames.SYSTEM_GRID
		val floor = from.body.radius * (1.0 + PlanetGravity.BOUNDARY_SHARE)
		val at = from.t + lead
		// (On its way: put right, if it's worth it, and then only its stop.)
		if (arrives != null && arrives > at + SHORT) ways.close(from, other, at, arrives - at, stand, floor)?.let { route ->
			return Voyage.Leg(if (route.burns[0].size * SphereFrames.SYSTEM_GRID < FINE) route.burns.drop(1) else route.burns, arrives)
		}
		if (arrives != null && arrives > from.t && off > BY) {
			// (Too near its stop to do more than that.)
			ways.close(from, other, from.t, max(arrives - from.t, 1.0), stand, floor)?.let { return Voyage.Leg(it.burns.drop(1), arrives) }
		}
		val route = if (off < NEAR && past < PASSING) ways.close(from, other, at, (off / HOP).coerceIn(SHORT, LONG) + lead, stand, floor) else ways.meet(from, other, stand, floor, lead)
		return route?.let { Voyage.Leg(it.burns, it.arrives) }
	}
}
