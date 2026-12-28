package net.kernelpanicsoft.astronautics.client.pack

import net.kernelpanicsoft.astronautics.client.space.SurfaceSky
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.CompactBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.physics.galaxy.StellarKind
import net.kernelpanicsoft.astronautics.space.Grid
import net.kernelpanicsoft.astronautics.space.LocalTime
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.world.phys.Vec3
import org.joml.Matrix3f
import org.joml.Vector3f
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Where the Sun is, for shader packs (docs/space.md: where the Sun is). Iris places it by the time of day alone, on a
 * circle from east to west; it's told instead which way the star is from the camera, on a planet's ground as in space, for
 * its light, its shadows and the Sun it draws. How high it is, the time of day has already (LocalTime.Time.angle).
 */
object PackSun {
	private class Known(val level: ClientLevel, val pos: Vec3, val t: Double, val way: Vector3f?, val lit: Double)

	private var known: Known? = null

	/** Which way the star is, along the axes of the level being drawn, or null where that's the game's to say. */
	@JvmStatic
	fun way(): Vector3f? = known()?.way

	/** How much of the star is seen from the camera in space, past the planets and moons before it, 0 to 1. */
	fun lit(): Double = known()?.lit ?: 1.0

	private fun known(): Known? {
		val mc = Minecraft.getInstance()
		val level = mc.level ?: return null
		val pos = mc.gameRenderer.mainCamera.position
		val t = SpaceClock.seconds(level, mc.timer.getGameTimeDeltaPartialTick(false))
		// (Asked many times a frame, the same each time; another level's through a portal.)
		known?.let { if (it.level === level && it.pos == pos && it.t == t) return it }
		return find(level, pos, t).also { known = it }
	}

	private fun find(level: ClientLevel, pos: Vec3, t: Double): Known {
		val none = Known(level, pos, t, null, 1.0)
		if (LocalTime.has(level)) return SurfaceSky.wayToStar(level, pos, t)?.let { Known(level, pos, t, Vector3f(it[0].toFloat(), it[1].toFloat(), it[2].toFloat()), 1.0) } ?: none
		val (key, at) = SphereFrames.outward(level, t, doubleArrayOf(pos.x, pos.y, pos.z)) ?: return none
		val galaxy = GalaxyWorld.client ?: return none
		val play = SystemDimensions.play(galaxy.system(galaxy.star(SystemDimensions.starOf(key) ?: return none) ?: return none))
		val star = DoubleArray(3).also { play.position(play.bodies[0], t, it) }
		for (i in 0..2) star[i] -= at[i]
		val way = Vector3f(star[0].toFloat(), star[1].toFloat(), star[2].toFloat())
		if (way.lengthSquared() == 0f) return none
		return Known(level, pos, t, way.normalize(), lit(play, at, star, t))
	}

	/** How much of [play]'s star, [star] from [at], is seen from there at [t]: each body before it hides as much of it as it's before, roughly. */
	private fun lit(play: PlaySystem, at: DoubleArray, star: DoubleArray, t: Double): Double {
		val far = sqrt(star.sumOf { it * it })
		val wide = asin((play.bodies[0].radius / far).coerceAtMost(1.0))
		val p = DoubleArray(3)
		var lit = shine(play, far)
		for (body in play.bodies) {
			if (body.body == null) continue
			play.position(body, t, p)
			for (i in 0..2) p[i] -= at[i]
			val off = sqrt(p.sumOf { it * it })
			val radius = SphereFrames.trueRadius(body) / SphereFrames.SYSTEM_GRID
			// (Down in it, a giant's air says how much comes: Giants.Within.)
			if (off <= radius || off >= far) continue
			val hides = asin(radius / off)
			val apart = acos(((0..2).sumOf { p[it] * star[it] } / (off * far)).coerceIn(-1.0, 1.0))
			val least = abs(hides - wide)
			val much = ((hides + wide - apart) / (hides + wide - least)).coerceIn(0.0, 1.0)
			lit *= 1.0 - much * (hides / wide).pow(2).coerceAtMost(1.0)
		}
		return lit
	}

	/** How brightly [play]'s star lights what's [far] off (its blocks), 0 to 1: any but a dead one's remnant, fully; those by how little they give out. */
	private fun shine(play: PlaySystem, far: Double): Double {
		val star = play.system.star
		if (!star.kind.remnant) return 1.0
		if (star.kind === StellarKind.BLACK_HOLE) return if (CompactBody.of(play.system.galaxy, star, 0).feeding > 0.0) FED else 0.0
		// (As the eye takes it: its light against the Sun's at 1 AU, by its root.)
		return (sqrt(star.luminosity) * Grid.AU / (far * SphereFrames.SYSTEM_GRID)).coerceIn(0.0, 1.0)
	}

	/** How brightly a black hole's disk lights what's round it. */
	private const val FED = 0.6

	/** Whether the level being drawn is in space, where it's always day and noon's light. */
	@JvmStatic
	fun inSpace(): Boolean = way() != null && !LocalTime.has(Minecraft.getInstance().level!!)

	/** The turn that lays [toward] along [axis] (1: up, 2: toward the viewer), the rest as near as can be to how Iris has it at noon. */
	@JvmStatic
	fun turned(toward: Vector3f, axis: Int): Matrix3f {
		// (Its other way up: the ground's north, unless that's where the light comes from.)
		val north = if (abs(toward.z) < 0.99f) Vector3f(0f, 0f, -1f) else Vector3f(1f, 0f, 0f)
		val side = Vector3f(north).cross(toward).normalize()
		val up = Vector3f(toward).cross(side)
		// (Columns: where the drawn thing's own axes go; for a view, the way back: what's along the light goes to z.)
		return if (axis == 1) Matrix3f(side, toward, Vector3f(side).cross(toward)) else Matrix3f(side, up, toward).transpose()
	}
}
