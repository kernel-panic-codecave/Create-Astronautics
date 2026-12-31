package net.kernelpanicsoft.astronautics.content.flight

import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlChannels
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlPanelBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.panel.ShipPanels
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.Relativity
import net.kernelpanicsoft.astronautics.space.Grid
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import org.joml.Vector3d
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Impulse engines at impulse (docs/space.md: the impulse engine): switched to it in space ([ControlChannels.IMPULSE]), they don't push on the ship but
 * on the space it's in, its frame, everything aboard with it, so nothing's felt however hard they do. There's no top speed: each push adds as much to
 * its momentum, and that's worth ever less speed the nearer light's it goes ([Relativity.pushed]). Its clocks run slower by as much ([slowed]).
 *
 * What they run on is degenerate matter (the synchrotron's), and only so: a bead gives so much momentum, so what's spent goes by how heavy the ship is and
 * how much its speed's changed ([BEAD]), and one with none left doesn't push.
 *
 * Anywhere else they push as any thruster does, for moving about a planet or a station.
 *
 * Whatever's going so fast is stopped short of running into a world or a star, and left in orbit round it ([guard]).
 */
object ImpulseDrive {
	/** How many times as hard they push at impulse, at full throttle, as they do as thrusters: a ship they'd push at 20 blocks a second squared (2 g) is at half of light's speed in a minute. */
	private const val HARDER = 1.45e5

	/** A lever's way up is a wide one: at half of it they push a sixteenth as hard, at a tenth a ten thousandth. */
	private const val EASES = 4

	/** Faster than this (blocks a second) it's looked out for what's ahead ([guard]). */
	private const val FAST = 5e4

	/** How near a world's or a star's middle it's stopped (of its radius), and how far out it's left. */
	private const val NEAR = 1.0 + 1.2 * PlanetGravity.BOUNDARY_SHARE
	private const val NEAR_STAR = 2.0
	private const val LEFT = 1.15
	private const val LEFT_STAR = 3.0

	/** As fast as this (of light), a speed's told against light's. */
	private const val TOLD = 0.001

	/** How much momentum a bead gives (a block's mass, at light's speed): a small ship, some 70 blocks heavy, is to Mars and back on one. */
	private const val BEAD = 600.0

	/** How long a tick is (seconds). */
	private const val TICK = 0.05

	/** How near a ship's middle one's aboard it, to be told of it (blocks). */
	private const val ABOARD = 64.0

	/** What a ship's [engines] push it with this tick: which way ([push], the level's axes, blocks a second squared). */
	private class Push(val ship: ServerSubLevel, val level: ServerLevel, val push: Vector3d, val engines: List<ThrusterBlockEntity>, val mass: Double)

	private val pushes = ArrayList<Push>()

	/** Whether engines may be at impulse in [level]: out in space, by nothing's mouth nor in its throat. */
	fun may(level: Level): Boolean = level is ServerLevel && LocalFrames.frame(level.server, level.dimension())?.let { it.beside == null && it.passage == null } == true

	/** [ship] pushed at impulse for this tick, by engines that'd give it [thrust] (blocks a second squared, the level's axes) as thrusters, at [throttle] (each physics step; the last is what's done). */
	fun push(ship: ServerSubLevel, level: ServerLevel, thrust: Vector3d, throttle: Double, engines: List<ThrusterBlockEntity>, mass: Double) {
		pushes.removeIf { it.ship === ship }
		if (throttle > 0.0 && thrust.lengthSquared() > 0.0) pushes += Push(ship, level, Vector3d(thrust).mul(HARDER * throttle.pow(EASES)), engines, mass)
	}

	/** Whether [engine]'s one that'd push at impulse: there's fuel in it. */
	fun runs(engine: ThrusterBlockEntity): Boolean = engine.kind === ThrusterKind.IMPULSE && (engine.fuel > 0.0 || AstronauticsConfig.Server.Flight.impulseFuel <= 0.0)

	/** How many beads it takes to change the speed of what's [mass] heavy by so much momentum for its mass ([change], of light's speed). */
	fun beads(mass: Double, change: Double): Double = mass * change / BEAD * AstronauticsConfig.Server.Flight.impulseFuel

	/** Those aboard [ship] told its engines are out of fuel, now and then. */
	fun dry(ship: ServerSubLevel, level: ServerLevel) {
		if (level.server.tickCount % 40 != 0) return
		for (player in aboard(level, ship)) player.displayClientMessage(Component.translatable("message.astronautics.impulse.dry"), true)
	}

	private fun aboard(level: ServerLevel, ship: ServerSubLevel) = level.players().filter { it.position().distanceTo(ship.logicalPose().position().let { Vec3(it.x(), it.y(), it.z()) }) < ABOARD }

	/** A speed (blocks a second) as it's told: against light's, near enough to it. */
	fun told(speed: Double, otherwise: (Double) -> Component): Component =
		if (speed < TOLD * SystemDimensions.LIGHT) otherwise(speed) else Component.translatable("panel.astronautics.light", "%.3f".format(speed / SystemDimensions.LIGHT))

	/** How hard engines giving [pull] (blocks a second squared) as thrusters push at impulse, all the way up; and how far up is so hard as [push]. */
	fun hardest(pull: Double): Double = pull * HARDER
	fun throttle(pull: Double, push: Double): Double = (push / hardest(pull)).coerceIn(0.0, 1.0).pow(1.0 / EASES)

	/** How many times slower time goes in [level] for how fast its frame goes: 1 anywhere else, and to no more than a hair's breadth at any ordinary speed. */
	fun slowed(level: Level): Double = 1.0 / Relativity.gamma(length(beta(level)))

	/** How fast (of light's speed, along the level's axes) [level]'s frame goes in the map it's in; nothing for what's none's. */
	fun beta(level: Level): DoubleArray {
		val key = level.dimension()
		val frame = (if (level is ServerLevel) LocalFrames.frame(level.server, key) else LocalFrames.clientFrame(key)) ?: return DoubleArray(3)
		if (frame.passage != null) return DoubleArray(3)
		val v = DoubleArray(3)
		// (At warp it's its bubble that goes: in it, it's as it was.)
		frame.warp?.rest?.forEachIndexed { k, each -> v[k] = each } ?: frame.fall.at(frame.fall.epoch, null, v)
		val galaxy = (if (level is ServerLevel) GalaxyWorld.of(level.server) else GalaxyWorld.client) ?: return DoubleArray(3)
		val k = Grid.scale(galaxy, frame.parent) / SystemDimensions.LIGHT
		return DoubleArray(3) { v[it] * k }.also { b -> length(b).let { if (it > Relativity.NEAREST) for (n in 0..2) b[n] *= Relativity.NEAREST / it } }
	}

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { tick(it.server) }
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> { pushes.clear() }
	}

	private fun tick(server: MinecraftServer) {
		var moved = false
		for (push in pushes) if (!push.ship.isRemoved && go(server, push)) moved = true
		pushes.clear()
		// (Those at warp are looked out for as they go: WarpFlight.)
		for (frame in LocalFrames.frames(server).toList()) if (frame.warp == null) guard(server, frame)?.let { told(server, frame, it); moved = true }
		if (moved) LocalFrames.changed(server)
	}

	/** [push] given for a tick to its ship's frame; whether it was. */
	private fun go(server: MinecraftServer, push: Push): Boolean {
		val from = LocalFrames.frame(server, push.level.dimension())?.takeIf { it.pace == 1.0 } ?: return false
		val share = spent(push)
		if (share <= 0.0) return false
		// (Only it goes: what's by it is left.)
		val frame = LocalFrames.alone(server, from, push.level, push.ship) ?: return false
		val grid = Grid.scale(GalaxyWorld.of(server), frame.parent)
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		val now = LocalFrames.now(server)
		frame.at(now, r, v)
		val hard = push.push.length() * share
		val way = push.push.length().let { doubleArrayOf(push.push.x / it, push.push.y / it, push.push.z / it) }
		val k = grid / SystemDimensions.LIGHT
		val going = Relativity.pushed(DoubleArray(3) { v[it] * k }, way, hard * TICK / SystemDimensions.LIGHT)
		LocalFrames.turn(frame, r, DoubleArray(3) { going[it] / k }, now)
		return true
	}

	/** What [push] takes spent, as evenly as its engines have it; how much of it they'd enough for (0..1). */
	private fun spent(push: Push): Double {
		val takes = beads(push.mass, push.push.length() * TICK / SystemDimensions.LIGHT)
		if (takes <= 0.0) return 1.0
		var left = takes
		for ((i, engine) in push.engines.sortedBy { it.fuel }.withIndex()) left -= engine.burn(left / (push.engines.size - i))
		return 1.0 - left.coerceAtLeast(0.0) / takes
	}

	/** What's left of a stop [ship] has made, less than its engines give in a tick: it's going [by] (the level's axes, blocks a second) differently now. */
	fun settle(level: ServerLevel, ship: ServerSubLevel, by: Vector3d) {
		val server = level.server
		pushes.removeIf { it.ship === ship }
		val frame = LocalFrames.alone(server, LocalFrames.frame(server, level.dimension())?.takeIf { it.pace == 1.0 } ?: return, level, ship) ?: return
		val grid = Grid.scale(GalaxyWorld.of(server), frame.parent)
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		val now = LocalFrames.now(server)
		frame.at(now, r, v)
		LocalFrames.turn(frame, r, doubleArrayOf(v[0] + by.x / grid, v[1] + by.y / grid, v[2] + by.z / grid), now)
		LocalFrames.changed(server)
	}

	/** [frame], going so fast that it'd be into a world or a star by the tick after next, put in orbit round that instead; what that is, if it was. */
	internal fun guard(server: MinecraftServer, frame: LocalFrames.Frame): PlayBody? {
		if (frame.beside != null || frame.passage != null || frame.pace != 1.0) return null
		val galaxy = GalaxyWorld.of(server)
		val grid = Grid.scale(galaxy, frame.parent)
		val now = LocalFrames.now(server)
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		frame.at(now, r, v)
		if (length(v) * grid < FAST) return null
		val star = SphereFrames.mapOf(frame.parent)?.first ?: SystemDimensions.starOf(frame.parent) ?: return null
		val own = frame.own(now)
		val zero = DoubleArray(3)
		// (What its map's round, at its middle, and the bodies in it.)
		val round = SphereFrames.body(galaxy, frame.parent)?.second ?: SystemDimensions.play(galaxy.system(galaxy.star(star) ?: return null)).stars[0]
		if (stopped(frame, round, r, v, zero, zero, grid, now)) return round
		val br = DoubleArray(3)
		val bv = DoubleArray(3)
		for (body in SphereFrames.inside(galaxy, frame.parent)?.second.orEmpty()) {
			SphereFrames.origin(galaxy, { null }, SphereFrames.mapKey(star, body.path), own, br, bv) ?: continue
			if (stopped(frame, body, r, v, br, bv, grid, now)) return body
		}
		return null
	}

	/** Whether [frame] at [r] going [v] comes too near [body] at [br] going [bv] (its map's blocks) within two ticks: it's in orbit round it then. */
	private fun stopped(frame: LocalFrames.Frame, body: PlayBody, r: DoubleArray, v: DoubleArray, br: DoubleArray, bv: DoubleArray, grid: Double, now: Double): Boolean {
		val radius = SphereFrames.trueRadius(body)
		val near = (if (body.star >= 0) NEAR_STAR else NEAR) * radius
		val at = DoubleArray(3) { (r[it] - br[it]) * grid }
		val going = DoubleArray(3) { (v[it] - bv[it]) * grid }
		val speed2 = dot(going, going)
		// (Only what's more than its fall there gives it: into a black hole it goes as fast by that alone, and in.)
		if (speed2 - 2.0 * SphereFrames.gm(body) / max(length(at), 1e-6) < FAST * FAST) return false
		// (Where it's nearest on its way over them, as good as straight.)
		val nearest = (-dot(at, going) / speed2).coerceIn(0.0, 2 * TICK)
		val there = DoubleArray(3) { at[it] + going[it] * nearest }
		if (length(there) >= near) return false
		// (Left where it came from, on a circle the way it was passing.)
		val far = (if (body.star >= 0) LEFT_STAR else LEFT) * radius
		val from = if (length(at) > 0.0) at else doubleArrayOf(1.0, 0.0, 0.0)
		val out = length(from).let { l -> DoubleArray(3) { from[it] / l } }
		val across = DoubleArray(3) { going[it] - dot(going, out) * out[it] }
		val way = if (length(across) > 1e-6 * sqrt(speed2)) length(across).let { l -> DoubleArray(3) { across[it] / l } }
			else Vector3d(out[0], out[1], out[2]).let { o -> (if (abs(o.y) < 0.9) Vector3d(0.0, 1.0, 0.0) else Vector3d(1.0, 0.0, 0.0)).cross(o).normalize() }.let { doubleArrayOf(it.x, it.y, it.z) }
		val circles = sqrt(SphereFrames.gm(body) / far)
		LocalFrames.turn(frame, DoubleArray(3) { br[it] + out[it] * far / grid }, DoubleArray(3) { bv[it] + way[it] * circles / grid }, now)
		return true
	}

	/** Those aboard told it's been stopped short of [body], and its engines let down. */
	private fun told(server: MinecraftServer, frame: LocalFrames.Frame, body: PlayBody) {
		CreateAstronautics.LOGGER.info("Impulse: frame {} stopped short of {}", frame.id, body.name)
		val level = server.getLevel(frame.key) ?: return
		for (player in level.players()) player.displayClientMessage(Component.translatable("message.astronautics.impulse.stopped", body.name), true)
		for (pos in Flight.loaded(level)) if (level.getBlockEntity(pos) is ControlPanelBlockEntity) ShipPanels.set(level, pos, ControlChannels.THROTTLE.get(), 0f)
	}

	private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
	private fun length(a: DoubleArray) = sqrt(dot(a, a))
}
