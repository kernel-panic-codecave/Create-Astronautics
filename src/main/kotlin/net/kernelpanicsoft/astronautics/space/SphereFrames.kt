package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayScale
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.spacetime.SpacetimeField
import net.kernelpanicsoft.astronautics.world.AstronauticsDimensions
import net.kernelpanicsoft.astronautics.world.DynamicDimensions
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import org.joml.Vector3d
import java.lang.Long.parseUnsignedLong
import java.lang.Long.toHexString

/**
 * The places round a body (docs/space.md: real proportions, frames), each named by a level's key and its body:
 * - **Its sphere** (`sphere/<star>/<path>`), a body with ground's only ([hasSphere]): a real level at true size (grid
 *   1) whose origin is its body's centre wherever its rails have it, falling with it: its globe at the origin (its
 *   surface's shell round it: the planet ↔ space boundary), low orbit near, its body and its moons pulling there, the
 *   star's pull gone. Out to its whole sphere of influence if that fits the room at true size; else inside its map, out
 *   to [NEAR] or short of the first moon whose orbit would cross that ([sphereReach]), the moons inside it in it.
 * - **Its map** (`reach/<star>/<path>`), where its sphere of influence outgrows the room at true size (Earth's reaches
 *   145 of its radii, the Moon 60 out inside it), and a giant's always (it has no ground, and its globe outgrows any
 *   sphere: low orbit round it's flown in frames, true size wherever they are): data, no level, its grid as coarse as
 *   its reach needs ([reachScale]); its sphere at its origin, the moons outside that round it, frames falling through.
 * Where each is needs nothing sent: its key names its body, and either side has the galaxy ([origin]). A body's pull's
 * a rule ([gm]: low orbit round Earth at [LOW_ORBIT] true blocks a second, every other in true proportion, its system laid
 * out true: PlayScale.trueLayout), one clock everywhere. It turns, a day ([day]) set by its ground going a
 * [GROUND_SHARE] of low orbit's speed (Earth's some nine hours): the same Sun and Moon from orbit and from the ground.
 */
object SphereFrames {
	/** Body [path] of star [star]'s sphere (its true-size level round it). */
	fun key(star: Long, path: String): ResourceKey<Level> =
		ResourceKey.create(Registries.DIMENSION, CreateAstronautics.id("sphere/${toHexString(star)}/$path"))

	/** Body [path] of star [star]'s map (its sphere of influence, coarse: a key, no level). */
	fun mapKey(star: Long, path: String): ResourceKey<Level> =
		ResourceKey.create(Registries.DIMENSION, CreateAstronautics.id("reach/${toHexString(star)}/$path"))

	/** The star and body path [key] is the sphere of, or null if it's none's. */
	fun anchorOf(key: ResourceKey<Level>): Pair<Long, String>? = parse(key, "sphere/")

	/** The star and body path [key] is the map of, or null if it's none's. */
	fun mapOf(key: ResourceKey<Level>): Pair<Long, String>? = parse(key, "reach/")

	private fun parse(key: ResourceKey<Level>, prefix: String): Pair<Long, String>? {
		val id = key.location()
		if (id.namespace != CreateAstronautics.MOD_ID || !id.path.startsWith(prefix)) return null
		val rest = id.path.removePrefix(prefix)
		val slash = rest.indexOf('/').takeIf { it > 0 } ?: return null
		return runCatching { parseUnsignedLong(rest.substring(0, slash), 16) }.getOrNull()?.let { it to rest.substring(slash + 1) }
	}

	/** The body [key]'s the sphere or the map of, and its system as laid out for play, in [galaxy]; null if neither. */
	fun body(galaxy: Galaxy, key: ResourceKey<Level>): Pair<PlaySystem, PlayBody>? {
		val (star, path) = anchorOf(key) ?: mapOf(key) ?: return null
		val system = SystemDimensions.play(galaxy.system(galaxy.star(star) ?: return null))
		val body = system.body(path)?.takeIf { it.star < 0 } ?: return null
		return system to body
	}

	/**
	 * A star system's map's grid: how many true blocks one of its blocks spans, the same for every system, coarse enough
	 * that one laid out true (its farthest orbit and margin, Sol's Kuiper belt) fits the room: Earth's globe some 5 of its
	 * blocks.
	 */
	const val SYSTEM_GRID = 250_000.0

	/** The most a sphere or a map may reach from its centre (its own blocks): inside the ±15 000 000 a world works to. */
	const val ROOM = 14_000_000.0

	/** How far a body's sphere reaches (true blocks) where its sphere of influence outgrows the room: inside it, short of its map's edge. */
	const val NEAR = 12_000_000.0

	/** [body]'s sphere of influence's reach, true blocks. */
	fun reachTrue(body: PlayBody): Double = body.reach * SYSTEM_GRID

	/** How many true blocks one of [body]'s map's blocks spans: as much as its reach needs to fit the room (1: no map). */
	fun reachScale(body: PlayBody): Double = maxOf(1.0, reachTrue(body) / ROOM)

	/** Whether [body] has a sphere (a true-size level round it): a body with ground; a giant's only a map. */
	fun hasSphere(body: PlayBody): Boolean = body.body?.build?.giant == false

	/** Whether [body] has a map (a giant, or its sphere of influence too big for the room at true size). */
	fun hasMap(body: PlayBody): Boolean = !hasSphere(body) || reachScale(body) > 1.0

	/** How far clear of a moon's orbit and reach a sphere's edge keeps (true blocks), inside or out. */
	private const val MOON_CLEAR = 16_384.0

	private val reaches = java.util.Collections.synchronizedMap(java.util.WeakHashMap<PlayBody, Double>())

	/**
	 * How far [body]'s sphere reaches (true blocks: its own; 0 if it has none): its whole sphere of influence; or, inside
	 * its map, [NEAR], drawn in short of each moon whose orbit (and reach, and [MOON_CLEAR]) it would cut, so each moon's
	 * wholly in the sphere or wholly out in the map.
	 */
	fun sphereReach(system: PlaySystem, body: PlayBody): Double {
		if (!hasSphere(body)) return 0.0
		if (!hasMap(body)) return reachTrue(body)
		return reaches.getOrPut(body) {
			val spans = system.bodies.filter { it.parent === body }.mapNotNull { moon -> span(moon)?.let { (lo, hi) -> lo - MOON_CLEAR to hi + MOON_CLEAR } }
			var r = NEAR
			do {
				val cut = spans.firstOrNull { (lo, hi) -> r > lo && r < hi }
				if (cut != null) r = cut.first
			} while (cut != null)
			maxOf(r, 0.0)
		}
	}

	/** How near and far [moon] and its reach come to its planet (true blocks), or null if it's on no orbit. */
	private fun span(moon: PlayBody): Pair<Double, Double>? {
		val o = moon.orbit ?: return null
		val reach = reachTrue(moon)
		return o.a * (1.0 - o.e) * SYSTEM_GRID - reach to o.a * (1.0 + o.e) * SYSTEM_GRID + reach
	}

	/** Whether [moon]'s in its planet's sphere (that sphere inside a map, the moon's orbit wholly inside it). */
	fun inPlanetsSphere(system: PlaySystem, moon: PlayBody): Boolean {
		val planet = parentOf(system, moon) ?: return false
		if (!hasSphere(planet) || !hasMap(planet)) return false
		return (span(moon)?.second ?: return false) < sphereReach(system, planet)
	}

	/** How many of [body]'s sphere's blocks make one of its system's: its system's grid (its sphere's at true size). */
	fun scale(@Suppress("UNUSED_PARAMETER") body: PlayBody): Double = SYSTEM_GRID

	/**
	 * [body]'s globe's radius in its sphere's (true) blocks: a body with ground, its surface's width round over 2π (the
	 * crossing a block for a block); a giant, its globe in its system at the system's grid.
	 */
	fun trueRadius(body: PlayBody): Double =
		if (body.body?.build?.giant == false) GlobeMaps.shapeOf(body).side / (2.0 * Math.PI) else body.radius * SYSTEM_GRID

	/** Low orbit's speed round Earth (true blocks a second): the rule its pull's set by. */
	const val LOW_ORBIT = 1000.0

	/**
	 * A system's surface gravity at Earth's globe (its blocks a second squared): low orbit there [LOW_ORBIT] true blocks a
	 * second, its system's blocks that over [SYSTEM_GRID], Earth's globe its true radius over it.
	 */
	val SYSTEM_GRAVITY: Double = (LOW_ORBIT / SYSTEM_GRID) * (LOW_ORBIT / SYSTEM_GRID) / (Grid.EARTH_RADIUS / SYSTEM_GRID)

	/** How an orbit round a sun at 1 AU goes against low orbit round Earth: Earth's own round the Sun, as real. */
	const val HELIO = 3.8

	/** [body]'s pull in true units (GM, true blocks³ a second²): its system's, times its grid cubed. */
	fun gm(body: PlayBody): Double = body.gm * SYSTEM_GRID * SYSTEM_GRID * SYSTEM_GRID

	/** How fast [body]'s ground goes at its equator, as a share of low orbit's speed there: what sets its day. */
	const val GROUND_SHARE = 0.25

	/** How long [body] takes to turn once (seconds): its ground at its equator going [GROUND_SHARE] of low orbit's speed. */
	fun day(body: PlayBody): Double {
		val r = trueRadius(body)
		return 2.0 * Math.PI * r / (GROUND_SHARE * Math.sqrt(gm(body) / r))
	}

	/** How far [body]'s turned (radians, east) at play time [t]: a turn each [day], from where its system has it at 0. */
	fun spin(system: PlaySystem, body: PlayBody, t: Double): Double = system.spin(body, 0.0) + 2.0 * Math.PI * t / day(body)

	/** Star [star]'s body [path]'s sphere's level, made if it isn't yet. */
	fun level(server: MinecraftServer, star: Long, path: String): ServerLevel =
		DynamicDimensions.getOrCreate(server, key(star, path)) { DynamicDimensions.voidStem(server, AstronauticsDimensions.SPACE) }

	/** The body [body]'s round (a moon's, its planet), or null for a planet (round its star). */
	fun parentOf(system: PlaySystem, body: PlayBody): PlayBody? = body.parent?.takeIf { it.star < 0 }

	/**
	 * Where [body]'s outermost (its map, or its sphere if it has none) is: its planet's sphere if it's inside that
	 * ([inPlanetsSphere]), else its planet's outermost; or its system.
	 */
	fun containerOf(star: Long, system: PlaySystem, body: PlayBody): ResourceKey<Level> =
		parentOf(system, body)?.let { if (inPlanetsSphere(system, body)) key(star, it.path) else outermost(star, it) } ?: SystemDimensions.key(star)

	/** [body]'s outermost: its map, or its sphere if it has none. */
	fun outermost(star: Long, body: PlayBody): ResourceKey<Level> = if (hasMap(body)) mapKey(star, body.path) else key(star, body.path)

	/**
	 * Where [key]'s origin is at play time [t], in the place it's in (returned), in that place's blocks: a sphere with a
	 * map, at its map's origin, still; a map or a sphere without one, its body's place and velocity in its container (its
	 * planet's map or sphere, its system); a ship's frame (LocalFrames, as [frames] has them) on its orbit through its
	 * parent. [r] and [v] (either may be null) filled; null if [key] is none of these.
	 */
	fun origin(galaxy: Galaxy, frames: (ResourceKey<Level>) -> LocalFrames.Frame?, key: ResourceKey<Level>, t: Double,
			r: DoubleArray?, v: DoubleArray?): ResourceKey<Level>? {
		frames(key)?.let { frame ->
			frame.at(t, r, v)
			return frame.parent
		}
		val (system, body) = body(galaxy, key) ?: return null
		val star = (anchorOf(key) ?: mapOf(key))!!.first
		if (anchorOf(key) != null && hasMap(body)) {
			r?.fill(0.0)
			v?.fill(0.0)
			return mapKey(star, body.path)
		}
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
	 * [pos] in [key] carried out through its frames, spheres and maps (each origin added, each grid's ratio taken:
	 * Grid.ratio) to the outermost place it's in (a system, a cell; [key] itself if it's in none): that place, and where
	 * it is there.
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

	fun init() {
		// (Its body, at its origin, and its moons where they are round it, pulling in it: SystemBodies' sources, moved, at
		// true size (places and radii its system's grid times, pulls its cube).)
		SpacetimeField.addProvider { level ->
			val galaxy = if (level is ServerLevel) GalaxyWorld.of(level.server) else GalaxyWorld.client
			if (anchorOf(level.dimension()) == null) return@addProvider emptyList()
			val (system, body) = galaxy?.let { body(it, level.dimension()) } ?: return@addProvider emptyList()
			val t = SystemBodies.seconds(level)
			val c = AstronauticsConfig.speedOfLight(level.dimension())
			val centre = DoubleArray(3).also { system.position(body, t, it) }
			val k = SYSTEM_GRID
			val pull = k * k * k
			system.bodies.filter { it === body || it.parent === body }.map { each ->
				val at = DoubleArray(3).also { system.position(each, t, it) }
				CelestialBody(each.name, Vector3d(at[0] - centre[0], at[1] - centre[1], at[2] - centre[2]).mul(k), each.gm * pull / (c * c), each.radius * k, 0x8090a0).source()
			}
		}
	}
}
