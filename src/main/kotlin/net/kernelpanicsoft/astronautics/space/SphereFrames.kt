package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import java.lang.Long.parseUnsignedLong
import java.lang.Long.toHexString
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * The places round a body (docs/space.md: real proportions, frames): its **map** (`reach/<star>/<path>`), data, no level:
 * its sphere of influence (out to Laplace's reach, [reachTrue]), its origin its body's centre wherever its rails have
 * it, its grid as coarse as its reach needs to fit the room ([reachScale]), its moons' maps in it, and frames falling
 * through it. Nothing physical's
 * ever in a map; the only real levels are surfaces and frames. Where a map is needs nothing sent: its key names its
 * body, and either side has the galaxy ([origin]). A body's pull's a rule ([gm]: Earth's surface gravity real,
 * [EARTH_GRAVITY], so low orbit round it [LOW_ORBIT] true blocks a second; every other in true proportion, its system
 * laid out true: PlayScale.trueLayout), one clock everywhere. It turns, a day ([day]) set by its ground going a
 * [GROUND_SHARE] of low orbit's speed (Earth's ground [EARTH_GROUND] blocks a second: some nine hours): the same Sun and
 * Moon from orbit and from the ground.
 */
object SphereFrames {
	/** Body [path] of star [star]'s map (its sphere of influence: a key, no level). */
	fun mapKey(star: Long, path: String): ResourceKey<Level> =
		ResourceKey.create(Registries.DIMENSION, CreateAstronautics.id("reach/${toHexString(star)}/$path"))

	/** The star and body path [key] is the map of, or null if it's none's. */
	fun mapOf(key: ResourceKey<Level>): Pair<Long, String>? = parse(key, "reach/")

	private fun parse(key: ResourceKey<Level>, prefix: String): Pair<Long, String>? {
		val id = key.location()
		if (id.namespace != CreateAstronautics.MOD_ID || !id.path.startsWith(prefix)) return null
		val rest = id.path.removePrefix(prefix)
		val slash = rest.indexOf('/').takeIf { it > 0 } ?: return null
		return runCatching { parseUnsignedLong(rest.substring(0, slash), 16) }.getOrNull()?.let { it to rest.substring(slash + 1) }
	}

	/** The body [key]'s the map of, and its system as laid out for play, in [galaxy]; null if it's none's. */
	fun body(galaxy: Galaxy, key: ResourceKey<Level>): Pair<PlaySystem, PlayBody>? {
		val (star, path) = mapOf(key) ?: return null
		val system = SystemDimensions.play(galaxy.system(galaxy.star(star) ?: return null))
		val body = system.body(path)?.takeIf { it.star < 0 } ?: return null
		return system to body
	}

	/**
	 * A star system's map's grid: how many true blocks one of its blocks spans, the same for every system (a map's data,
	 * so a wide system's numbers are only bigger): Earth's globe some 10 of its blocks across.
	 */
	const val SYSTEM_GRID = 250_000.0

	/** How far a body's map may reach from its centre (its own blocks): what sets its grid. */
	const val ROOM = 14_000_000.0

	/** [body]'s sphere of influence's reach, true blocks. */
	fun reachTrue(body: PlayBody): Double = body.reach * SYSTEM_GRID

	/** How many true blocks one of [body]'s map's blocks spans: as much as its reach needs to fit the room, at least 1. */
	fun reachScale(body: PlayBody): Double = maxOf(1.0, reachTrue(body) / ROOM)

	/**
	 * [body]'s globe's radius in true blocks: a body with ground, its surface's width round over 2π (the crossing a block
	 * for a block); a giant, its globe in its system at the system's grid.
	 */
	fun trueRadius(body: PlayBody): Double =
		if (body.body?.build?.giant == false) GlobeMaps.shapeOf(body).side / (2.0 * PI) else body.radius * SYSTEM_GRID

	/** Whether [body] (of star [star]) has ground: a surface, so a shell over its globe to cross. */
	fun hasGround(server: MinecraftServer, star: Long, body: PlayBody): Boolean {
		val b = body.body ?: return false
		return b.overworld || b.nether || PlanetSurfaces.plan(server, star, b) != null
	}

	/** How far from [body]'s centre (true blocks) its shell is (its globe and its surface's top over its sea), or null if it has no ground. */
	fun shell(server: MinecraftServer, star: Long, body: PlayBody): Double? {
		if (!hasGround(server, star, body)) return null
		val b = body.body ?: return null
		return trueRadius(body) + (SurfaceCrossing.shellHeight(mapKey(star, body.path)) { PlanetSurfaces.surface(server, star, b) } ?: return null)
	}

	/** Earth's surface gravity (true blocks a second squared): real, the rule every body's pull's set by. */
	const val EARTH_GRAVITY = 9.81

	/** Low orbit's speed round Earth (true blocks a second): its gravity's at its globe, √(g R) (some 3 500). */
	val LOW_ORBIT: Double = sqrt(EARTH_GRAVITY * Grid.EARTH_RADIUS)

	/**
	 * A system's surface gravity at Earth's globe (its blocks a second squared): low orbit there [LOW_ORBIT] true blocks a
	 * second, its system's blocks that over [SYSTEM_GRID], Earth's globe its true radius over it.
	 */
	val SYSTEM_GRAVITY: Double = (LOW_ORBIT / SYSTEM_GRID) * (LOW_ORBIT / SYSTEM_GRID) / (Grid.EARTH_RADIUS / SYSTEM_GRID)

	/** How an orbit round a sun at 1 AU goes against low orbit round Earth: Earth's own round the Sun, as real. */
	const val HELIO = 3.8

	/** [body]'s pull in true units (GM, true blocks³ a second²): its system's, times its grid cubed. */
	fun gm(body: PlayBody): Double = body.gm * SYSTEM_GRID * SYSTEM_GRID * SYSTEM_GRID

	/** How fast Earth's ground goes at its equator (true blocks a second): what sets its day, some nine hours. */
	const val EARTH_GROUND = 250.0

	/** How fast [body]'s ground goes at its equator, as a share of low orbit's speed there (Earth's): what sets its day. */
	val GROUND_SHARE: Double = EARTH_GROUND / LOW_ORBIT

	/** How many times [body] turns for each time round its orbit, where the two are tied (Body.turning, Body.locked), or null. */
	private fun tied(body: PlayBody): Double? = body.body?.let { it.turning ?: it.locked }

	/** Whether [body]'s a moon that keeps one face to its planet: its map's middle ([spin]). (Not a planet that does to its star.) */
	fun faces(body: PlayBody): Boolean = body.parent?.let { it.star < 0 } == true && tied(body) == 1.0

	/**
	 * How long [body] takes to turn once against the stars (seconds; less than none: it turns west): one tied to its orbit
	 * ([tied]), as that has it; any other, its ground at its equator going [GROUND_SHARE] of low orbit's speed. */
	fun day(body: PlayBody): Double {
		tied(body)?.let { return body.orbit!!.period / it }
		val r = trueRadius(body)
		return 2.0 * PI * r / (GROUND_SHARE * sqrt(gm(body) / r))
	}

	/**
	 * How far [body]'s turned (radians, east) at play time [t]: a turn each [day], from where its system has it at 0; one
	 * tied to its orbit, so that its map's middle faces what it's round as it's nearest it.
	 */
	fun spin(system: PlaySystem, body: PlayBody, t: Double): Double {
		val turned = 2.0 * PI * t / day(body)
		if (tied(body) == null) return system.spin(body, 0.0) + turned
		val orbit = body.orbit!!
		val nearest = -orbit.meanAnomaly / orbit.motion
		val r = DoubleArray(3).also { orbit.position(nearest, it) }
		return atan2(-r[2], r[0]) + turned - 2.0 * PI * nearest / day(body)
	}

	/** How long [body]'s star takes from noon to noon over it (seconds; less than none: it goes east), or infinite where it stands still. */
	fun solarDay(body: PlayBody): Double {
		// (Round the star with its planet, if it's a moon.)
		val year = (body.parent?.takeIf { it.star < 0 } ?: body).orbit?.period ?: return day(body)
		return 1.0 / (1.0 / day(body) - 1.0 / year).let { if (abs(it) < 1e-12) 0.0 else it }
	}

	/** The body [body]'s round (a moon's, its planet), or null for a planet (round its star). */
	fun parentOf(system: PlaySystem, body: PlayBody): PlayBody? = body.parent?.takeIf { it.star < 0 }

	/** Where [body]'s map is: its planet's map, or its system. */
	fun containerOf(star: Long, system: PlaySystem, body: PlayBody): ResourceKey<Level> =
		parentOf(system, body)?.let { mapKey(star, it.path) } ?: SystemDimensions.key(star)

	/** The bodies whose maps are in [key] (a system's planets; a planet's map's moons), and its system. */
	fun inside(galaxy: Galaxy, key: ResourceKey<Level>): Pair<PlaySystem, List<PlayBody>>? {
		SystemDimensions.starOf(key)?.let { star ->
			val system = SystemDimensions.play(galaxy.system(galaxy.star(star) ?: return null))
			return system to system.bodies.filter { it.star < 0 && parentOf(system, it) == null }
		}
		val (system, body) = body(galaxy, key) ?: return null
		return system to system.bodies.filter { it.star < 0 && it.parent === body }
	}

	/**
	 * Where [key]'s origin is at play time [t], in the place it's in (returned), in that place's blocks: a map, its body's
	 * place and velocity in its container (its planet's map, its system); a frame (LocalFrames, as [frames] has them) on
	 * its orbit through its parent. [r] and [v] (either may be null) filled; null if [key] is neither.
	 */
	fun origin(galaxy: Galaxy, frames: (ResourceKey<Level>) -> LocalFrames.Frame?, key: ResourceKey<Level>, t: Double,
			r: DoubleArray?, v: DoubleArray?): ResourceKey<Level>? {
		frames(key)?.let { frame ->
			frame.at(t, r, v)
			return frame.parent
		}
		val (system, body) = body(galaxy, key) ?: return null
		val star = mapOf(key)!!.first
		val container = containerOf(star, system, body)
		r?.let { system.position(body, t, it) }
		v?.let { system.velocity(body, t, it) }
		val parent = parentOf(system, body) ?: return container
		// (Its offset from its planet, in its container's grid.)
		val k = SYSTEM_GRID / Grid.scale(galaxy, container)
		r?.let { val p = DoubleArray(3).also { system.position(parent, t, it) }; for (i in 0..2) it[i] = (it[i] - p[i]) * k }
		v?.let { val p = DoubleArray(3).also { system.velocity(parent, t, it) }; for (i in 0..2) it[i] = (it[i] - p[i]) * k }
		return container
	}

	/**
	 * [pos] in [key] carried out through its frames and maps (each origin added, each grid's ratio taken: Grid.ratio) to
	 * the outermost place it's in (a system, a cell; [key] itself if it's in none): that place,
	 * and where it is there.
	 */
	fun outward(galaxy: Galaxy, frames: (ResourceKey<Level>) -> LocalFrames.Frame?, key: ResourceKey<Level>, t: Double,
			pos: DoubleArray): Pair<ResourceKey<Level>, DoubleArray> {
		var at = key
		val p = pos.copyOf()
		val r = DoubleArray(3)
		while (true) {
			val parent = origin(galaxy, frames, at, t, r, null) ?: return at to p
			val ratio = Grid.ratio(galaxy, at, parent)
			for (i in 0..2) p[i] = r[i] + p[i] / ratio
			at = parent
		}
	}

	/** [outward] on [level]'s own side (the server's frames and galaxy, or the client's). */
	fun outward(level: Level, t: Double, pos: DoubleArray): Pair<ResourceKey<Level>, DoubleArray>? {
		val server = (level as? ServerLevel)?.server
		val galaxy = server?.let { GalaxyWorld.of(it) } ?: GalaxyWorld.client ?: return null
		val frames: (ResourceKey<Level>) -> LocalFrames.Frame? =
			if (server != null) { key -> LocalFrames.frame(server, key) } else LocalFrames::clientFrame
		return outward(galaxy, frames, level.dimension(), t, pos)
	}

	/** [level]'s origin as [origin] has it, on its own side (the server's frames and galaxy, or the client's). */
	fun origin(level: Level, t: Double, r: DoubleArray?, v: DoubleArray?): ResourceKey<Level>? {
		val server = (level as? ServerLevel)?.server
		val galaxy = server?.let { GalaxyWorld.of(it) } ?: GalaxyWorld.client ?: return null
		val frames: (ResourceKey<Level>) -> LocalFrames.Frame? =
			if (server != null) { key -> LocalFrames.frame(server, key) } else LocalFrames::clientFrame
		return origin(galaxy, frames, level.dimension(), t, r, v)
	}
}
