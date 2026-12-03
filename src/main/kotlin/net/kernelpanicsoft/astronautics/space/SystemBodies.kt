package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.field.SourceInstance
import net.kernelpanicsoft.astronautics.physics.field.WeakMass
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayScale
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.spacetime.FieldSource
import net.kernelpanicsoft.astronautics.spacetime.SourceFrame
import net.kernelpanicsoft.astronautics.spacetime.SourceKind
import net.kernelpanicsoft.astronautics.spacetime.SourceOutline
import net.kernelpanicsoft.astronautics.spacetime.SpacetimeField
import net.kernelpanicsoft.astronautics.spacetime.box
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import org.joml.Vector3d
import org.joml.Vector3dc
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * A star, planet or moon as a source of gravity: its globe of [radius] (blocks) at [center], its pull [mass] (geometric,
 * GM/c², blocks), a weak mass. Softened only deep inside its globe (SOFTENING of it: Plummer's softening weakens the pull
 * outside too, by (ε/r)², here under 1% just above its surface). Felt everywhere in its system, however faint: far out,
 * its pull's what holds things in orbit.
 */
data class CelestialBody(val name: String, val center: Vector3dc, val mass: Double, val radius: Double, val rgb: Int) {
	fun source() = CelestialKind.of(this)
}

/** Stars, planets and moons ([CelestialBody]). */
object CelestialKind : SourceKind<CelestialBody> {
	override val name = "celestial body"
	override val alwaysFelt = true
	override fun instances(data: CelestialBody, frame: SourceFrame) =
		listOf(SourceInstance(WeakMass, frame.place(data.center), doubleArrayOf(data.mass, SOFTENING * data.radius)))
	override fun strengthAt(data: CelestialBody, position: Vector3dc) = data.mass / (data.center.distanceSquared(position) + data.radius * data.radius)

	/** How far into its globe a body's pull is softened (of its radius). */
	const val SOFTENING = 0.1
	override fun centre(data: CelestialBody) = data.center
	override fun contains(data: CelestialBody, position: Vector3dc) = position.distance(data.center) < data.radius
	override fun region(data: CelestialBody) = box(data.center, 2.0 * data.radius)
	override fun outline(data: CelestialBody) = listOf(SourceOutline.Sphere(data.center, data.radius, data.rgb))
}

/**
 * Each star system's bodies in its dimension (SystemDimensions), on their Kepler rails as laid out for play
 * (PlaySystem, at the configured System Year): its stars, planets and moons as [CelestialBody] sources, where they are
 * at the level's time ([seconds]), the same on server and client (both make the galaxy from its seed).
 */
object SystemBodies {
	private val systems = ConcurrentHashMap<Pair<Long, Double>, PlaySystem>()

	/** Each level's bodies this tick. */
	private val cache: MutableMap<Level, Pair<Long, List<FieldSource<*>>>> = Collections.synchronizedMap(WeakHashMap())

	fun init() {
		SpacetimeField.addProvider { level -> sources(level) }
	}

	/** The play scale now (the configured System Year). */
	fun scale(): PlayScale = PlayScale(yearSeconds = AstronauticsConfig.Server.Galaxy.systemYearMinutes.coerceAtLeast(1.0) * 60.0)

	/** [level]'s system as laid out for play, or null if it's no system's (or the client's galaxy isn't here yet). */
	fun system(level: Level): PlaySystem? {
		val id = SystemDimensions.starOf(level.dimension()) ?: return null
		val galaxy = if (level is ServerLevel) GalaxyWorld.of(level.server) else GalaxyWorld.client ?: return null
		val scale = scale()
		return systems.computeIfAbsent(id to scale.yearSeconds) {
			PlaySystem(galaxy.system(galaxy.star(id) ?: error("no star $id")), scale)
		}
	}

	/** [level]'s play time (seconds): its game time. */
	fun seconds(level: Level, partialTick: Float = 0f): Double = (level.gameTime + partialTick) / 20.0

	/** [body]'s place in [system] at play time [t] (blocks, its dimension's). */
	fun place(system: PlaySystem, body: PlayBody, t: Double): Vector3d {
		val at = DoubleArray(3)
		system.position(body, t, at)
		return Vector3d(at[0], at[1], at[2])
	}

	/** [level]'s bodies as sources, this tick. */
	fun sources(level: Level): List<FieldSource<*>> {
		if (SystemDimensions.starOf(level.dimension()) == null) return emptyList()
		val now = level.gameTime
		cache[level]?.takeIf { it.first == now }?.let { return it.second }
		val system = system(level) ?: return emptyList()
		val c = AstronauticsConfig.speedOfLight(level.dimension())
		val t = seconds(level)
		val sources = system.bodies.map { body ->
			CelestialBody(body.name, place(system, body, t), body.gm / (c * c), body.radius, colour(body)).source()
		}
		cache[level] = now to sources
		return sources
	}

	/** A body's outline's colour: a star's warm, a giant's tan, a world's blue-grey. */
	private fun colour(body: PlayBody): Int = when {
		body.star >= 0 -> 0xffd070
		body.body?.build?.giant == true -> 0xd0a070
		else -> 0x80a0c0
	}
}
