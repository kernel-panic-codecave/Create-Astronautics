package net.kernelpanicsoft.astronautics.content.flight.plan

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.map.Gps
import net.kernelpanicsoft.astronautics.physics.galaxy.Burn
import net.kernelpanicsoft.astronautics.physics.galaxy.Conic
import net.kernelpanicsoft.astronautics.physics.galaxy.Falling
import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import net.kernelpanicsoft.astronautics.physics.galaxy.Guidance
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.space.ShipMotion
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SurfaceCrossing
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.throat.Throats
import net.minecraft.core.SectionPos
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.phys.Vec3
import org.joml.Matrix3d
import org.joml.Vector3d
import java.util.UUID
import java.util.concurrent.CompletableFuture
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Ships up off the ground to orbit, and down to it again (docs/space.md: the autopilot), flown all the way ([Guidance]): these aren't burns at
 * a moment but a push that's worked out anew each tick. Up is straight up out of the planet's own level, then over and round into
 * the lowest circle, whence Voyages goes on. Down is from that circle: turned to pass over the place, braked to a stop over it just outside
 * the shell, and let down through its air on its engines.
 *
 * All in true blocks and seconds from the body's middle, along axes that don't turn.
 */
object Arrivals {
	/** Where a ship on a planet's surface is and how it goes as from space ([going]), and the turn of those axes to its level's. */
	class Local(val planet: PlanetGravity.Planet, val going: ShipMotion, val axes: Matrix3d)

	/** What's to be done now: pushed so hard that way ([thrust], the level's axes; null: nothing yet) and held up by its antigravity drives ([lift]), begun at [from], [left] seconds more, [speed] of it. */
	class Flown(val plan: FlightPlan, val thrust: Vector3d?, val from: Double, val left: Double, val speed: Double, val lift: Vector3d? = null)

	/** How it's come down, so far: turning to pass over its place; waiting to brake; braking; let down. */
	private enum class Down { TURN, WAIT, BRAKE, DROP }

	private class Landing(var site: List<Double>) {
		/** Where it comes down with no exact place to go by ([Gps]): some way off, some way or other; and whether it has one. */
		val off = MISSES * (1.0 + Random.nextDouble()) to Random.nextDouble() * 2 * PI
		var exact = false
		var looked = false
		var stage = Down.TURN
		var turns = 0
		var burn: Burn? = null
		/** When it's over its place, when it's to start braking and be done with it. */
		var over = 0.0
		var from = 0.0
		var end = 0.0
		var job: CompletableFuture<Result<Triple<Burn, Double, Double>?>>? = null
		var still = 0
	}

	/** Ships on their way up, and which way round each is to go (Guidance.round). */
	private val rising = HashMap<UUID, DoubleArray>()

	/** Ships that've been too weak to rise, and since which tick: only for good after [WEAK_FOR] of them (a drive's shaft stands still for a moment as it goes into another level). */
	private val weak = HashMap<UUID, Long>()
	private const val WEAK_FOR = 40L
	private val landings = HashMap<UUID, Landing>()

	/** The orbit each ship on the ground with something planned for after would be come up to, were it to go up now. */
	private val lifts = HashMap<UUID, Falling>()

	/** How hard a ship's taken to push as that's worked out (of its weight): it only says roughly how soon it's round. */
	private const val PUSHES = 2.5

	/** Going over the ground faster than this (blocks a second), it's left. */
	private const val LEAVES = 3.0

	/** How far over the shell it's flown straight up to, as a share of the body's radius; and how far over it braking ends. */
	private const val CLEAR = 0.0025
	private const val OVER = 0.0015

	/** How fast it's sinking as braking ends, as a share of low orbit's speed; and the fastest it's let down. */
	private const val SINKS = 0.03
	private const val FALLS = 0.08

	/** How much of its engines' push it's flown with, and how much more than its weight it takes to fly at all. */
	private const val MOST = 0.96
	private const val LIFTS = 1.15

	/** The same with antigravity drives holding some of it up. */
	private const val CARRIED = 1.05

	/** A turn of its orbit smaller than this isn't worth making (blocks a second), and how many are made at most. */
	private const val TURNED = 5.0
	private const val TURNS = 3
	private const val LAPS = 16

	/** How slow and how near the ground is landed (blocks a second, blocks), and for how long (ticks). */
	private const val LANDED = 0.4
	private const val NEAR = 3.0
	private const val RESTS = 15

	fun forget(but: Set<UUID>) { rising.keys.retainAll(but); weak.keys.retainAll(but); landings.keys.retainAll(but); lifts.keys.retainAll(but) }

	/** Whether [ship]'s on its way up. */
	fun rises(ship: UUID): Boolean = ship in rising

	/** What [ship] at [at] going [velocity] in [level] is as from space, if that's a planet's surface. */
	fun local(level: ServerLevel, at: Vector3d, velocity: Vector3d): Local? {
		val planet = PlanetGravity.of(level) ?: return null
		val galaxy = GalaxyWorld.of(level.server)
		val play = SystemDimensions.play(galaxy.system(galaxy.star(planet.star) ?: return null))
		val body = play.body(planet.body.path) ?: return null
		val t = SpaceClock.seconds(level)
		val frame = DoubleArray(9)
		GlobeChart(planet.shape.globe).also { it.startAt((at.x + planet.shape.half) / planet.shape.side, (at.z + planet.shape.halfZ) / planet.shape.sideZ) }.frame(SphereFrames.spin(play, body, t), frame)
		val axes = SurfaceCrossing.shellToPlane(frame)
		val d = planet.radius + at.y - planet.sea
		val r = DoubleArray(3) { frame[it] * d }
		val v = Matrix3d(axes).transpose().transform(Vector3d(velocity))
		val ground = guidance(body).ground(r)
		val k = 1.0 / SphereFrames.SYSTEM_GRID
		return Local(planet, ShipMotion(planet.star, play, body, DoubleArray(3) { r[it] * k }, doubleArrayOf((v.x + ground[0]) * k, (v.y + ground[1]) * k, (v.z + ground[2]) * k), t), axes)
	}

	/** Where a ship on [body]'s ground at [r] (from its middle, the system's blocks) would come up to orbit and when, were it to go up at [t]. */
	fun lifted(body: PlayBody, r: DoubleArray, t: Double): Falling {
		val grid = SphereFrames.SYSTEM_GRID
		val radius = SphereFrames.trueRadius(body)
		val from = DoubleArray(3) { r[it] * grid }
		val d = length(from)
		val (after, there, going) = guidance(body).risen(from, PUSHES * SphereFrames.gm(body) / (d * d), Voyages.low(body) * grid, radius * (1.0 + PlanetGravity.BOUNDARY_SHARE + CLEAR))
		return Falling(body, DoubleArray(3) { there[it] / grid }, DoubleArray(3) { going[it] / grid }, t + after)
	}

	/** [ship], with burns planned for after it's gone up, is on the ground as [local] has it. */
	fun waits(ship: UUID, local: Local) {
		val going = local.going
		if (ship in rising && ship in lifts) return
		val ground = guidance(going.body).ground(going.r)
		if (ship !in lifts || length(DoubleArray(3) { going.v[it] - ground[it] }) * SphereFrames.SYSTEM_GRID < LEAVES) lifts[ship] = lifted(going.body, going.r, going.t)
	}

	/** [burns] planned on the ground, now [ship]'s up and [going]: each as far round as it was planned, the next time it's there. Null till it's in orbit. */
	fun settled(ship: UUID, going: ShipMotion, burns: List<Burn>): List<Burn>? {
		val body = going.body
		val conic = Conic(going.r, going.v, body.gm, going.t)
		if (ship in rising || conic.periapsis < body.radius * (1.0 + PlanetGravity.BOUNDARY_SHARE)) return null
		val first = burns.firstOrNull()?.time ?: return burns
		val soonest = going.t + FlightComputers.TURNS + READY
		val lift = lifts.remove(ship)?.takeIf { it.body === body }
		val at = if (lift == null) max(going.t + first, soonest) else {
			val planned = lift.after(first)
			guidance(body).again(conic, planned.r, soonest, planned.t)
		}
		return burns.map { it.copy(time = it.time - first + at) }
	}

	/** How long's left over to turn to the first of those burns (seconds). */
	private const val READY = 10.0

	private fun guidance(body: PlayBody, carry: Double = 0.0) = Guidance(SphereFrames.gm(body), 2.0 * PI / SphereFrames.day(body), carry)

	/** Whether [body] has ground to land on. */
	fun ground(level: ServerLevel, star: Long, body: PlayBody): Boolean = SphereFrames.hasGround(level.server, star, body)

	/** [site] (a way out from [body]'s middle, turning with it) as it is at [t], [far] out. */
	private fun place(play: PlaySystem, body: PlayBody, site: List<Double>, t: Double, far: Double): DoubleArray =
		DoubleArray(3).also { GlobeChart.toLevel(site.toDoubleArray(), SphereFrames.spin(play, body, t), it) }.let { s -> DoubleArray(3) { s[it] * far } }

	/**
	 * What [ship]'s to do for [plan]'s goal, if it's for this to say: [going] as from space, [local] on a planet's surface, its engines giving it [pull]
	 * (blocks a second squared) and its antigravity drives up to [carry] more, straight up. Null when it's Voyages': in orbit, or on its way between them.
	 */
	fun fly(level: ServerLevel, ship: ServerSubLevel, plan: FlightPlan, going: ShipMotion, local: Local?, pull: Double, carry: Double, tell: (Component) -> Unit): Flown? {
		val id = ship.uniqueId
		val goal = plan.goal ?: return null.also { rising.remove(id); weak.remove(id); landings.remove(id) }
		val body = going.body
		if (body.star >= 0) return null
		val grid = SphereFrames.SYSTEM_GRID
		val r = DoubleArray(3) { going.r[it] * grid }
		val v = DoubleArray(3) { going.v[it] * grid }
		val radius = SphereFrames.trueRadius(body)
		val d = length(r)
		val gravity = SphereFrames.gm(body) / (d * d)
		val land = goal.land?.takeIf { goal.body == body.path && going.star == plan.star }
		// (Beside somebody, it's the same way down as they go: put right as it's let down.)
		val landing = land?.let { site -> landings[id]?.takeIf { it.site == site || goal.beside != null && apart(it.site, site) * radius < (if (it.stage == Down.TURN) STRAYS else NEARBY * radius) }
			?.also { if (it.stage == Down.DROP) it.site = site } ?: Landing(site) }
		if (landing == null) landings.remove(id)
		val guidance = guidance(body, carry)
		fun over(told: Component): Flown { rising.remove(id); landings.remove(id); tell(told); return Flown(plan.with(plan.star, if (plan.before) plan.burns else emptyList(), null, plan.before), null, going.t, 0.0, 0.0) }
		fun turned(a: DoubleArray) = Vector3d(a[0], a[1], a[2]).also { local?.axes?.transform(it) }
		fun held(by: Double) = if (by > 0.0) turned(DoubleArray(3) { r[it] / d * by }) else null
		val conic = Conic(r, v, SphereFrames.gm(body), going.t)
		val low = Voyages.low(body) * grid

		// (Let down where it's to land: over it already, however it came there.)
		if (landing != null && landing.stage != Down.DROP && local != null) {
			val site = place(going.play, body, landing.site, going.t, d)
			if (length(DoubleArray(3) { site[it] - r[it] }) < NEARBY * radius) { landing.stage = Down.DROP; rising.remove(id) }
		}
		if (landing?.stage == Down.DROP) {
			landings[id] = landing
			return drop(level, ship, plan, going, local, landing, guidance, r, v, pull, gravity) ?: over(Component.translatable("message.astronautics.computer.landed"))
		}

		// (Up: off the ground, or thrown up from it and not yet round.)
		val clear = radius * (1.0 + PlanetGravity.BOUNDARY_SHARE + CLEAR)
		if (local != null || id in rising && d < clear) rising[id] = guidance.round(r, v)
		val north = rising[id]
		if (north != null) {
			landings.remove(id)
			if (pull * MOST + guidance.holds(d) < (if (guidance.holds(d) > 0.0) CARRIED else LIFTS) * gravity) {
				val now = level.server.overworld().gameTime
				if (now - weak.getOrPut(id) { now } > WEAK_FOR) return over(Component.translatable("message.astronautics.computer.weak")).also { weak.remove(id) }
			} else weak.remove(id)
			val push = guidance.rise(r, v, pull * MOST, low, clear, north)
			if (push == null || push.left < 0.1) { rising.remove(id); Voyages.burnt(id); return null }
			return Flown(plan, turned(push.thrust), going.t, push.left, sqrt(max(SphereFrames.gm(body) / low, 0.0)) - length(v), held(push.lift))
		}
		if (landing == null) return null
		if (landing.stage == Down.TURN && (conic.eccentricity > ROUND || abs(conic.periapsis / low - 1.0) > ROUND)) return null
		landings[id] = landing
		val shell = radius * (1.0 + PlanetGravity.BOUNDARY_SHARE)
		val high = shell + max(OVER * radius, 300.0)
		val sinking = SINKS * sqrt(SphereFrames.gm(body) / radius)
		when (landing.stage) {
			Down.TURN -> {
				// (Its burn's flown as any planned.)
				if (plan.burns.isNotEmpty()) return null
				val job = landing.job
				if (job == null) {
					val site = place(going.play, body, landing.site, going.t, high)
					landing.job = GalaxyWorld.async { runCatching { guidance.over(conic, going.t, going.t + 2 * FlightComputers.TURNS, site, LAPS) } }
					return Flown(plan, null, Double.POSITIVE_INFINITY, 0.0, 0.0)
				}
				if (!job.isDone) return Flown(plan, null, Double.POSITIVE_INFINITY, 0.0, 0.0)
				landing.job = null
				val (burn, _, over) = job.join().getOrNull() ?: return over(Component.translatable("message.astronautics.computer.no_landing"))
				landing.over = over
				if (burn.size > TURNED && landing.turns++ < TURNS) return Flown(plan.with(plan.star, listOf(burn.copy(prograde = burn.prograde / grid, normal = burn.normal / grid, radial = burn.radial / grid)), goal), null, Double.POSITIVE_INFINITY, 0.0, 0.0)
				val begin = max(going.t + FlightComputers.TURNS, over - conic.period / 2)
				val (from, takes) = guidance.start(conic, begin, place(going.play, body, landing.site, begin, high), sinking, pull, over - begin + 0.1 * conic.period)
					?: return over(Component.translatable("message.astronautics.computer.weak"))
				landing.from = from; landing.end = from + takes
				landing.stage = Down.WAIT
				return Flown(plan, null, from, takes, takes * pull * 0.8)
			}
			Down.WAIT -> {
				val there = DoubleArray(3); val then = DoubleArray(3)
				if (going.t < landing.from) {
					// (Turned to how it's to start.)
					conic.at(landing.from, there, then)
					val push = guidance.brake(there, then, place(going.play, body, landing.site, landing.from, high), sinking, landing.end - landing.from)
					return Flown(plan, turned(push.thrust), landing.from, landing.end - landing.from, (landing.end - landing.from) * pull * 0.8)
				}
				landing.end = going.t + guidance.easiest(r, v, place(going.play, body, landing.site, going.t, high), sinking, pull).first
				landing.stage = Down.BRAKE
			}
			else -> {}
		}
		val left = landing.end - going.t
		if (left < 0.5) { landing.stage = Down.DROP; return drop(level, ship, plan, going, local, landing, guidance, r, v, pull, gravity) }
		val push = guidance.brake(r, v, place(going.play, body, landing.site, going.t, high), sinking, left)
		return Flown(plan, turned(push.thrust), landing.from, left, left * pull * 0.8, held(push.lift))
	}

	/** Down onto its place from over it, upright on its engines; null once it's landed. */
	private fun drop(level: ServerLevel, ship: ServerSubLevel, plan: FlightPlan, going: ShipMotion, local: Local?, landing: Landing, guidance: Guidance, r: DoubleArray, v: DoubleArray, pull: Double, gravity: Double): Flown? {
		val d = length(r)
		val up = DoubleArray(3) { r[it] / d }
		val ground = guidance.ground(r)
		val over = DoubleArray(3) { v[it] - ground[it] }
		val rising = (0..2).sumOf { over[it] * up[it] }
		if (local != null) warm(level, ship)
		val high = if (local != null) height(level, ship) else d - SphereFrames.trueRadius(going.body)
		if (local != null && high < NEAR && length(over) < LANDED) { if (++landing.still > RESTS) return null } else landing.still = 0
		// (By GPS just there; without, only thereabouts: it's as it was once it's nearly down.)
		if (!landing.looked || high > KNOWS && level.gameTime % KNOW_EVERY == 0L) { landing.looked = true; landing.exact = Gps.exact(level.server, ship.uniqueId) }
		val site = place(going.play, going.body, if (landing.exact) landing.site else missed(going.body, landing), going.t, d)
		val aside = DoubleArray(3) { site[it] - r[it] }
		val off = length(aside)
		// (Sideways: toward its place, slower the nearer, leaning no more than it can hold itself up at.)
		// (What its drives hold up its engines needn't, but for enough that it's never leant further than that.)
		val most = pull * MOST
		val holds = guidance.holds(d)
		val lean = LEANS * if (holds > 0.0) min(gravity, most * UPRIGHT) else gravity
		val goes = min(off / SLOWS, sqrt(lean * off)).coerceAtMost(max(FALLS * sqrt(gravity * d), 5.0))
		val push = DoubleArray(3) { k -> ((if (off > 1e-6) aside[k] / off * goes else 0.0) - (over[k] - rising * up[k])) / STEADIES }
		val sideways = length(push)
		if (sideways > lean) for (k in 0..2) push[k] *= lean / sideways
		val sinks = min(FALLS * sqrt(gravity * d), sqrt(2.0 * EASY * max(most + holds - gravity, 0.05 * gravity) * max(high - 1.0, 0.0)) + SETTLES).let { if (off > FAR) min(it, high * goes / off) else it }
		val lift = ((-sinks - rising) / STOPS + gravity).coerceIn(0.0, holds + sqrt(max(most * most - min(sideways, lean).let { it * it }, 0.0)))
		val own = max(lift - holds, min(lift, min(sideways, lean) / LEANS))
		// (Upright even as it only falls.)
		val thrust = DoubleArray(3) { push[it] + max(own, 0.02 * gravity) * up[it] }
		return Flown(plan, Vector3d(thrust[0], thrust[1], thrust[2]).also { local?.axes?.transform(it) }, going.t, high / max(-rising, 1.0), length(over),
			if (lift > own) Vector3d(up[0], up[1], up[2]).mul(lift - own).also { local?.axes?.transform(it) } else null)
	}

	/** Where [landing] is without GPS, on [body]. */
	private fun missed(body: PlayBody, landing: Landing): List<Double> {
		val (far, way) = landing.off
		val s = landing.site
		// (East of it, and north.)
		val l = hypot(s[0], s[2]).coerceAtLeast(1e-9)
		val e = doubleArrayOf(-s[2] / l, 0.0, s[0] / l)
		val n = doubleArrayOf(s[1] * e[2] - s[2] * e[1], s[2] * e[0] - s[0] * e[2], s[0] * e[1] - s[1] * e[0])
		val by = far / SphereFrames.trueRadius(body)
		return List(3) { s[it] + by * (cos(way) * e[it] + sin(way) * n[it]) }.let { out -> length(out.toDoubleArray()).let { r -> out.map { it / r } } }
	}

	/** How far apart two places are (ways out from a body's middle), in its radii. */
	private fun apart(a: List<Double>, b: List<Double>) = length(DoubleArray(3) { a[it] - b[it] })

	/** Whether [ship], as [going] has it in [level], is on the ground (or hardly off it) so near [land] that there's no going there by orbit. */
	fun beside(level: ServerLevel, ship: UUID, going: ShipMotion, land: List<Double>): Boolean {
		if (PlanetGravity.of(level) == null) return false
		val there = SubLevelContainer.getContainer(level)?.getSubLevel(ship) as? ServerSubLevel ?: return false
		val site = place(going.play, going.body, land, going.t, 1.0)
		val d = length(going.r)
		val off = length(DoubleArray(3) { going.r[it] / d - site[it] }) * SphereFrames.trueRadius(going.body)
		return off < NEARBY * SphereFrames.trueRadius(going.body) && height(level, there) < min(off, LOWEST)
	}

	/** The ground under [ship] coming down loaded before it's low enough to need it (PlanetGravity.isHigh: a ship lower than that over ground that isn't is put away). */
	private fun warm(level: ServerLevel, ship: ServerSubLevel) {
		val at = ship.logicalPose().position()
		if (at.y() > level.maxBuildHeight + PlanetGravity.HIGH + WARMS || level.gameTime % WARM_EVERY != 0L) return
		Throats.warmRound(level, Vec3(at.x(), at.y(), at.z()), wait = false)
	}

	/** How far [ship]'s lowest is over the ground under it (blocks); where that's not loaded, over as low as it may be there. */
	private fun height(level: ServerLevel, ship: ServerSubLevel): Double {
		val box = ship.boundingBox()
		var top = Double.NEGATIVE_INFINITY
		for (x in listOf(box.minX(), (box.minX() + box.maxX()) / 2, box.maxX())) for (z in listOf(box.minZ(), (box.minZ() + box.maxZ()) / 2, box.maxZ())) {
			val bx = floor(x).toInt(); val bz = floor(z).toInt()
			top = max(top, if (level.hasChunk(SectionPos.blockToSectionCoord(bx), SectionPos.blockToSectionCoord(bz))) level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz).toDouble() else level.maxBuildHeight.toDouble() + PlanetGravity.HIGH + WAITS)
		}
		return box.minY() - top
	}

	private fun length(a: DoubleArray) = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])

	/** The ground's loaded from this far (blocks) over where it's needed, asked for again so often (ticks); not loaded yet, it's waited for this far over that. */
	private const val WARMS = 1500.0
	private const val WARM_EVERY = 10L
	private const val WAITS = 48.0

	/** Within this (of the body's radius) of its place, on the body's surface, it's only let down there. */
	private const val NEARBY = 0.004

	/** How far off it lands without GPS: this to twice as much (blocks); how high it's last looked at whether it has any, and how often (ticks). */
	private const val MISSES = 150.0
	private const val KNOWS = 250.0
	private const val KNOW_EVERY = 20L

	/** Who it's to land beside gone farther than this (blocks) as it's turned to pass over them, it's turned anew. */
	private const val STRAYS = 1000.0

	/** Farther than this off (blocks), it's let down no faster than it gets there. */
	private const val FAR = 40.0

	/** Lower than this over the ground (blocks), it's not over a place near by to be let down on it. */
	private const val LOWEST = 500.0

	/** How round and near its height the circle it's to come down from is to be. */
	private const val ROUND = 0.03

	/** Let down: how far it leans (of its weight), how soon it's over its place and steady (seconds), how much of what's over from holding it up slows it, and how fast it touches down. */
	private const val LEANS = 0.35
	private const val UPRIGHT = 0.9
	private const val SLOWS = 8.0
	private const val STEADIES = 2.0
	private const val STOPS = 0.7
	private const val EASY = 0.6
	private const val SETTLES = 1.5
}
