package net.kernelpanicsoft.astronautics.content.flight.plan

import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Falling
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.Voyage
import net.kernelpanicsoft.astronautics.space.GiantAir
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.space.ShipMotion
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import java.util.UUID
import java.util.concurrent.CompletableFuture
import kotlin.math.max

/**
 * Where a ship's plan is to take it: to a circle [radius] (the system's blocks) from the middle of the body at [body] in its system;
 * and when it comes to that, or to the next on its way, if it's been found ([arrives], its own time).
 */
data class Goal(val body: String, val radius: Double, val arrives: Double? = null) {
	fun same(other: Goal) = body == other.body && radius == other.radius
}

/**
 * Ships on their way somewhere (docs/space.md: the autopilot): while a plan has a [Goal] its burns are worked out for it ([Voyage]), again after
 * each and each time the ship's come into another body's pull, so what went wrong is put right on the way; and now and then as it coasts.
 * The finding's done off the server's thread. Whoever's flying, the computer or a hand on the yoke by the navball's mark, it's the same.
 */
object Voyages {
	/** What a computer's programs let it do, each with those before it: fly a plan's burns; find its own ways to orbits; to other bodies. */
	const val BURNS = 1
	const val ORBITS = 2
	const val TRANSFERS = 3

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

	/** The nearest and farthest circle round [body] a ship's sent to (from its middle, the system's blocks). */
	fun low(body: PlayBody): Double = max(body.radius * (1.0 + LOW), if (body.body?.build?.giant == true) 1.01 * GiantAir.top(body) / SphereFrames.SYSTEM_GRID else 0.0)
	fun far(body: PlayBody): Double = max(FAR * body.reach, low(body))

	/** Which program it takes to go from [from] to [to]. */
	fun takes(from: PlayBody, to: PlayBody): Int = if (from === to) ORBITS else TRANSFERS

	/** A ship's way as it's being found: for which goal, round which body it was found last, and whether it's to be again. */
	private class Way(val goal: Goal) {
		var round: String? = null
		var stale = true
		var at = 0L
		var lead = FlightComputers.TURNS + SPARE
		var tries = 0
		var job: CompletableFuture<Result<Voyage.Leg?>>? = null
	}

	private val ways = HashMap<UUID, Way>()

	/** [ship]'s burn is done, or given up: what's next is found afresh. */
	fun burnt(ship: UUID) { ways[ship]?.let { it.stale = true; it.tries = 0; it.lead = FlightComputers.TURNS + SPARE } }

	/** Whether [ship]'s way's being found now. */
	fun finding(ship: UUID): Boolean = ways[ship]?.let { it.stale || it.job != null } == true

	fun forget(but: Set<UUID>) { ways.keys.retainAll(but) }

	/** What the plan of [ship] should be now, its engines giving it [pull] (blocks a second squared), [burning] or not; [tell]s those aboard what's come of it. */
	fun follow(level: ServerLevel, ship: ServerSubLevel, plan: FlightPlan, going: ShipMotion, pull: Double, burning: Boolean, tell: (Component) -> Unit): FlightPlan {
		val id = ship.uniqueId
		val goal = plan.goal ?: return plan.also { ways.remove(id) }
		val to = going.play.body(goal.body)?.takeIf { going.star == plan.star } ?: return plan.with(plan.star, emptyList()).also { ways.remove(id) }
		val way = ways[id]?.takeIf { it.goal.same(goal) } ?: Way(goal).also { ways[id] = it }
		val job = way.job
		if (job != null) {
			if (!job.isDone) return plan
			way.job = null
			val found = job.join().onFailure { CreateAstronautics.LOGGER.error("No way found for {} to {}", id, goal, it) }
			val leg = found.getOrNull()
			if (leg == null) {
				ways.remove(id)
				tell(Component.translatable("message.astronautics.computer.lost", to.name))
				return plan.with(plan.star, emptyList())
			}
			if (leg.done) {
				ways.remove(id)
				tell(Component.translatable("message.astronautics.computer.arrived", to.name))
				return plan.with(plan.star, emptyList())
			}
			// (A burn so long that it'd have to be begun, or turned to, before now: found over, for later.)
			val half = leg.burns.firstOrNull()?.let { it.size * SphereFrames.SYSTEM_GRID / pull / 2 }?.takeIf { it.isFinite() } ?: 0.0
			val first = leg.burns.firstOrNull()?.time
			if (first != null && first - half < going.t + FlightComputers.TURNS && way.tries < TRIES) {
				way.tries++
				way.lead = FlightComputers.TURNS + SPARE + 1.1 * half
			} else {
				way.stale = false
				way.at = level.gameTime
				return plan.with(plan.star, leg.burns, goal.copy(arrives = leg.arrives))
			}
		}
		if (burning) return plan
		val body = going.body.path
		if (way.round != null && way.round != body) burnt(id)
		if (plan.burns.isEmpty() && level.gameTime - way.at > LOOKS) way.stale = true
		if (!way.stale) return plan
		way.round = body
		val from = Falling(going.body, going.r, going.v, going.t)
		val voyage = Voyage(going.play, ::low, FINE / SphereFrames.SYSTEM_GRID)
		val lead = way.lead
		way.job = GalaxyWorld.async { runCatching { voyage.next(from, to, goal.radius, goal.arrives, lead) } }
		return plan
	}
}
