package net.kernelpanicsoft.astronautics.content.flight.plan

import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.content.flight.ImpulseDrive
import net.kernelpanicsoft.astronautics.content.flight.PilotInput
import net.kernelpanicsoft.astronautics.content.warp.WarpCoreBlockEntity
import net.kernelpanicsoft.astronautics.content.warp.WarpDrive
import net.kernelpanicsoft.astronautics.content.warp.WarpFlight
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.WarpPower
import net.kernelpanicsoft.astronautics.physics.WarpScale
import net.kernelpanicsoft.astronautics.physics.galaxy.Cruise
import net.kernelpanicsoft.astronautics.physics.galaxy.Dash
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.space.Grid
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.space.ShipMotion
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Ships on their way somewhere at warp ([Cruise]; docs/space.md: warp with the autopilot): to a world of the star's they're by, or of any other star's, and
 * left there on its circle as they come out of it. From there it's by ordinary burns ([Voyages], [Arrivals]): to a place on its ground, or to a ship.
 */
object Warps {
	/** Nearer than this (blocks) it isn't worth it. */
	private const val LEAST = 2e6

	/** How near a world's middle it's not to go, and how near it's to pass, going round one that's in the way (of its radius): any world, a star. */
	private const val KEEP = 1.035
	private const val WIDE = 2.0
	private const val KEEP_STAR = 3.0
	private const val WIDE_STAR = 5.0

	/** How far out it's left round a star it's sent to: of its radius, and at the least (astronomical units). */
	private const val OFF_STAR = 40.0
	private const val LEAST_OFF = 0.1

	/** How near its circle is there (of that); and from how near (of that) which way it comes to it is kept. */
	private const val NEAR = 0.02
	private const val COMES = 30.0

	/** How much more fuel than it's reckoned to take it sets out with. */
	private const val SPARE = 1.25

	private class Way(val goal: Goal, val star: Long) {
		val cruise = Cruise()
		var comes: Vector3d? = null
	}

	private val ways = HashMap<UUID, Way>()

	fun forget(but: Set<UUID>) { ways.keys.retainAll(but) }

	/** The drive that'd carry [ship] in [level]: of those aboard with fuel in them, the one that's to go fastest; any at all, if it needn't [run]. */
	fun drive(level: Level, ship: UUID, run: Boolean = true): WarpCoreBlockEntity? = WarpDrive.loaded(level).filter { PilotInput.shipAt(level, it) == ship }
		.mapNotNull { level.getBlockEntity(it) as? WarpCoreBlockEntity }.filter { it.formed && (it.runs || !run) }.maxByOrNull(::top)

	/** The highest warp [core] gets to: as it's set, as far as it reaches. */
	fun top(core: WarpCoreBlockEntity): Double = min(core.maxWarp, core.reach)

	/** How far out from the middle of [body] it's left there: [radius], or clear of a star. */
	fun circle(body: PlayBody, radius: Double): Double =
		if (body.star >= 0) max(OFF_STAR * body.radius, LEAST_OFF * Grid.AU / SphereFrames.SYSTEM_GRID) else radius.coerceIn(Voyages.low(body), Voyages.far(body))

	/** About how long it is (seconds) for [core] over [far] blocks, from one star to another's ([between]) or by one. */
	fun takes(core: WarpCoreBlockEntity, far: Double, between: Boolean): Double =
		Cruise.takes(far, WarpScale.speed(top(core)) * SystemDimensions.LIGHT, if (between) max(AstronauticsConfig.Server.Flight.interstellarWarp, 1.0) else 1.0, WarpPower.OPENS * Grid.AU)

	/** How far (blocks) it is from [pos] in [level] to star [star]'s system's middle; null if it's nowhere in space, nor by a star. */
	fun far(level: Level, pos: Vec3, star: Long): Double? {
		val galaxy = (if (level is ServerLevel) GalaxyWorld.of(level.server) else GalaxyWorld.client) ?: return null
		// (On a world's ground, it's by that one's star.)
		val here = PlanetGravity.of(level)?.let { galaxy.position(galaxy.star(it.star) ?: return null, 0.0) } ?: SpaceDimensions.lyAt(galaxy, level, pos) ?: return null
		val there = galaxy.position(galaxy.star(star) ?: return null, 0.0)
		return sqrt((0..2).sumOf { (there[it] - here[it]) * (there[it] - here[it]) }) * Grid.LIGHT_YEAR
	}

	/** What's against [ship] in [level] going [far] blocks at warp (to another star, if it's [between]); null: nothing. */
	fun lacks(level: ServerLevel, ship: UUID, far: Double, between: Boolean): Component? {
		val core = drive(level, ship) ?: return Component.translatable(if (drive(level, ship, false) == null) "message.astronautics.warp.none" else "message.astronautics.warp.dry")
		if (top(core) <= 0.0) return Component.translatable("message.astronautics.warp.unset")
		val takes = WarpPower.takes(core.power, top(core), core.reach) * takes(core, far, between) * AstronauticsConfig.Server.Flight.warpFuel * SPARE
		val has = min(core.fuel(0), core.fuel(1))
		return if (takes > has) Component.translatable("message.astronautics.warp.short", "%.2f".format(takes), "%.2f".format(has)) else null
	}

	/** What's to be done now: [guide] for those aboard, its drive [core] facing [nose] (the ship's axes), with [far] left to go, to what goes [past] what the ship does (blocks a second; null: another star's); null [guide]: it's there. */
	class Flown(val guide: BurnGuide?, val core: WarpCoreBlockEntity?, val nose: Vector3d, val far: Double, val past: Vector3d? = null)

	/** What [ship] at [pos] is to do for [plan]'s goal, [going] so if it's in a star's system at all; null if there's no going there so, or no more, which those aboard are [told]. */
	fun fly(level: ServerLevel, ship: ServerSubLevel, plan: FlightPlan, going: ShipMotion?, told: (Component) -> Unit): Flown? {
		val id = ship.uniqueId
		val goal = plan.goal?.takeIf { it.warp } ?: return null.also { ways.remove(id) }
		fun over(why: Component?): Flown? { ways.remove(id); why?.let(told); return null }
		if (!ImpulseDrive.may(level)) return over(Component.translatable("message.astronautics.warp.held"))
		val galaxy = GalaxyWorld.of(level.server)
		val here = going?.takeIf { it.star == plan.star }
		val play = here?.play ?: SystemDimensions.play(galaxy.system(galaxy.star(plan.star) ?: return over(null)))
		val to = play.body(goal.body) ?: return over(null)
		val t = going?.t ?: SpaceClock.seconds(level)
		val grid = SphereFrames.SYSTEM_GRID
		val radius = circle(to, goal.radius) * grid
		val middle = middle(level, ship, play, to, here, t) ?: return over(null)
		val way = ways[id]?.takeIf { it.goal.same(goal) && it.star == plan.star } ?: run {
			if (here != null && (here.body === to && to.star < 0 || middle.length() < LEAST)) return over(null)
			lacks(level, id, middle.length(), here == null)?.let { return over(it) }
			Way(goal, plan.star).also { ways[id] = it }
		}
		val core = drive(level, id)?.takeIf { top(it) > 0.0 } ?: return over(Component.translatable("message.astronautics.warp.dry"))
		val comes = way.comes?.takeIf { middle.length() < COMES * radius } ?: Vector3d(middle).normalize().also { way.comes = it }
		// (To its side, so as to be going round it the way it goes itself.)
		val north = Dashes.north(to, play, t)
		val side = Vector3d(comes).cross(north).let { if (it.length() > 1e-6) it.normalize() else Vector3d(comes).cross(Vector3d(1.0, 0.0, 0.0)).normalize() }
		val off = Vector3d(middle).fma(radius, side)
		val nose = core.facing.let { Vector3d(it.stepX.toDouble(), it.stepY.toDouble(), it.stepZ.toDouble()) }
		// (How the world goes, past how the ship does.)
		val past = here?.let {
			val its = DoubleArray(3).also { v -> play.velocity(to, t, v) }
			val moves = DoubleArray(3).also { v -> play.velocity(here.body, t, v) }
			Vector3d(its[0] - moves[0] - here.v[0], its[1] - moves[1] - here.v[1], its[2] - moves[2] - here.v[2]).mul(grid)
		}
		if (past != null && off.length() < NEAR * radius) {
			ways.remove(id)
			val circles = sqrt(SphereFrames.gm(to) / radius)
			WarpFlight.leave(level, ship, off, Vector3d(past).fma(circles, comes))
			CreateAstronautics.LOGGER.info("Warp: {} is at {}, {} blocks from its middle", id, to.name, radius)
			return Flown(null, core, nose, 0.0)
		}
		val order = way.cruise.next(doubleArrayOf(off.x, off.y, off.z), going?.let(::rounds).orEmpty())
		val left = takes(core, off.length(), here == null)
		return Flown(BurnGuide(Vector3d(order.way[0], order.way[1], order.way[2]), off.length(), left, t, true), core, nose, order.far, past)
	}

	/** The middle of [to] from [ship] (blocks): in its star's system, or from wherever it is by the galaxy's map. */
	private fun middle(level: ServerLevel, ship: ServerSubLevel, play: PlaySystem, to: PlayBody, here: ShipMotion?, t: Double): Vector3d? {
		val grid = SphereFrames.SYSTEM_GRID
		val there = DoubleArray(3).also { play.position(to, t, it) }
		if (here != null) {
			val round = DoubleArray(3).also { play.position(here.body, t, it) }
			return Vector3d(there[0] - round[0] - here.r[0], there[1] - round[1] - here.r[1], there[2] - round[2] - here.r[2]).mul(grid)
		}
		val galaxy = GalaxyWorld.of(level.server)
		val pose = ship.logicalPose().position()
		val at = SpaceDimensions.lyAt(galaxy, level, Vec3(pose.x(), pose.y(), pose.z())) ?: return null
		val star = galaxy.position(play.system.star, 0.0)
		return Vector3d((star[0] - at[0]) * Grid.LIGHT_YEAR + there[0] * grid, (star[1] - at[1]) * Grid.LIGHT_YEAR + there[1] * grid, (star[2] - at[2]) * Grid.LIGHT_YEAR + there[2] * grid)
	}

	/** What may be in the way in the system it's in. */
	private fun rounds(going: ShipMotion): List<Dash.Round> {
		val here = DoubleArray(3).also { going.play.position(going.body, going.t, it) }
		return going.play.bodies.map { body ->
			val solid = SphereFrames.trueRadius(body)
			val at = DoubleArray(3).also { going.play.position(body, going.t, it) }.let { p -> DoubleArray(3) { (p[it] - here[it] - going.r[it]) * SphereFrames.SYSTEM_GRID } }
			if (body.star >= 0) Dash.Round(at, KEEP_STAR * solid, WIDE_STAR * solid, false) else Dash.Round(at, KEEP * solid, WIDE * solid, false)
		}
	}
}
