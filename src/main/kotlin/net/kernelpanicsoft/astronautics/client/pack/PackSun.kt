package net.kernelpanicsoft.astronautics.client.pack

import net.kernelpanicsoft.astronautics.client.space.SurfaceSky
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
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

/**
 * Where the Sun is, for shader packs (docs/space.md: where the Sun is). Iris places it by the time of day alone, on a
 * circle from east to west; it's told instead which way the star is from the camera, on a planet's ground as in space, for
 * its light, its shadows and the Sun it draws. How high it is, the time of day has already (LocalTime.Time.angle).
 */
object PackSun {
	private class Known(val level: ClientLevel, val pos: Vec3, val t: Double, val way: Vector3f?)

	private var known: Known? = null

	/** Which way the star is, along the axes of the level being drawn, or null where that's the game's to say. */
	@JvmStatic
	fun way(): Vector3f? {
		val mc = Minecraft.getInstance()
		val level = mc.level ?: return null
		val pos = mc.gameRenderer.mainCamera.position
		val t = SpaceClock.seconds(level, mc.timer.getGameTimeDeltaPartialTick(false))
		// (Asked many times a frame, the same each time; another level's through a portal.)
		known?.let { if (it.level === level && it.pos == pos && it.t == t) return it.way }
		return find(level, pos, t).also { known = Known(level, pos, t, it) }
	}

	private fun find(level: ClientLevel, pos: Vec3, t: Double): Vector3f? {
		if (LocalTime.has(level)) return SurfaceSky.wayToStar(level, pos, t)?.let { Vector3f(it[0].toFloat(), it[1].toFloat(), it[2].toFloat()) }
		val (key, at) = SphereFrames.outward(level, t, doubleArrayOf(pos.x, pos.y, pos.z)) ?: return null
		val galaxy = GalaxyWorld.client ?: return null
		val play = SystemDimensions.play(galaxy.system(galaxy.star(SystemDimensions.starOf(key) ?: return null) ?: return null))
		val star = DoubleArray(3).also { play.position(play.bodies[0], t, it) }
		return Vector3f((star[0] - at[0]).toFloat(), (star[1] - at[1]).toFloat(), (star[2] - at[2]).toFloat()).takeIf { it.lengthSquared() > 0f }?.normalize()
	}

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
