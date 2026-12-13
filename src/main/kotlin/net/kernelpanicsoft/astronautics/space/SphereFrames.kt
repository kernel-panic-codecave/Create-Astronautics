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
 * A planet's sphere of influence (docs/space.md: a frame anchored on its body): a space dimension
 * (`sphere/<star>/<path>`) whose origin is its body's centre wherever its rails have it, falling with it through its
 * star's system. Its globe's at the origin, what's in low orbit round it near; the body pulls there (and its moons), the
 * star's pull gone (the frame falls with the planet). Where it is needs nothing sent: its key names the body, and
 * either side has the galaxy ([origin]).
 *
 * The planet's surface's boundary (docs/space.md: the planet ↔ space boundary) is a shell round its globe in here.
 *
 * **At its true size.** In here the planet's as big as its surface: its globe's radius the surface's width over 2π (its
 * map's equirectangular, the surface twice as wide as high), so a block over the globe is a block over the ground, and
 * the boundary between them scales nothing. That's [scale] times its globe in its system (the system's compressed to
 * fit its cell): a place here is the scale times its offset from the body there. Its pull's a rule ([gm]: low orbit at
 * [LOW_ORBIT] blocks a second round Earth, others in proportion as in the system; a weak pull at the shell, as light's
 * and sound's speeds are set), and its moons are where they are round it, at the scale, timed to its pull
 * ([timeScale]). It turns, a day ([day]) set by its ground going a [GROUND_SHARE] of low orbit's speed (Earth's some
 * nine hours), and its surface's time of day is that turn's: the same Sun and Moon seen from orbit and from the ground.
 */
object SphereFrames {
	/** Body [path] of star [star]'s sphere of influence's dimension. */
	fun key(star: Long, path: String): ResourceKey<Level> =
		ResourceKey.create(Registries.DIMENSION, CreateAstronautics.id("sphere/${toHexString(star)}/$path"))

	/** The star and body path [key] is the sphere of influence of, or null if it's none's. */
	fun anchorOf(key: ResourceKey<Level>): Pair<Long, String>? {
		val id = key.location()
		if (id.namespace != CreateAstronautics.MOD_ID || !id.path.startsWith("sphere/")) return null
		val rest = id.path.removePrefix("sphere/")
		val slash = rest.indexOf('/').takeIf { it > 0 } ?: return null
		return runCatching { parseUnsignedLong(rest.substring(0, slash), 16) }.getOrNull()?.let { it to rest.substring(slash + 1) }
	}

	/** The body [key]'s anchored on, and its system as laid out for play, in [galaxy]; null if it's no sphere's. */
	fun body(galaxy: Galaxy, key: ResourceKey<Level>): Pair<PlaySystem, PlayBody>? {
		val (star, path) = anchorOf(key) ?: return null
		val system = SystemDimensions.play(galaxy.system(galaxy.star(star) ?: return null))
		val body = system.body(path)?.takeIf { it.star < 0 } ?: return null
		return system to body
	}

	/**
	 * A star system's grid's scale: how many true blocks one of its blocks spans, the same for every system (so true
	 * units are one physics throughout: docs/space.md, grids). Earth's globe there ([PlayScale.EARTH_GLOBE]) is its
	 * surface's width round ([GlobeMaps.EARTH_SIDE]) at its true size.
	 */
	val SYSTEM_GRID: Double = GlobeMaps.EARTH_SIDE / (2.0 * Math.PI * PlayScale.EARTH_GLOBE)

	/** The most a sphere of influence may reach from its centre (its own blocks): inside the ±15 000 000 a world works to. */
	const val ROOM = 14_000_000.0

	/**
	 * How many true blocks one of [body]'s sphere's blocks spans: 1 for a body with ground (its true size: the crossing to
	 * its surface a block for a block; its reach kept inside [ROOM] by PlayScale.rockyReach); a giant's, as much as its
	 * reach needs to fit the room (it has no surface to match).
	 */
	fun gridScale(body: PlayBody): Double =
		if (body.body?.build?.giant == true) maxOf(1.0, body.reach * SYSTEM_GRID / ROOM) else 1.0

	/** How many of [body]'s sphere's blocks make one of its system's: the system's grid's scale over its own. */
	fun scale(body: PlayBody): Double = SYSTEM_GRID / gridScale(body)

	/**
	 * [body]'s globe's radius in its sphere's blocks: a body with ground, its surface's width round over 2π (its true
	 * size, the crossing a block for a block); a giant, its system globe's at its sphere's [scale].
	 */
	fun trueRadius(body: PlayBody): Double =
		if (body.body?.build?.giant == false) GlobeMaps.shapeOf(body).side / (2.0 * Math.PI) else body.radius * scale(body)

	/** Low orbit's speed round Earth in its sphere of influence (blocks a second): the rule its pull's set by. */
	const val LOW_ORBIT = 1000.0

	/**
	 * A system's surface gravity at Earth's globe (its blocks a second squared): low orbit there [LOW_ORBIT] true blocks a
	 * second, its system's blocks that over [SYSTEM_GRID] (true units: docs/space.md, grids).
	 */
	val SYSTEM_GRAVITY: Double = (LOW_ORBIT / SYSTEM_GRID) * (LOW_ORBIT / SYSTEM_GRID) / PlayScale.EARTH_GLOBE

	/** How an orbit round a sun at 1 AU goes against low orbit round Earth: Earth's own round the Sun, as real. */
	const val HELIO = 3.8

	/**
	 * How much faster orbits go in a sphere of influence's blocks than its system's: the system's grid's scale (the same
	 * motion, in a finer grid), its system in true units.
	 */
	val SPEED: Double = SYSTEM_GRID

	/**
	 * [body]'s pull in its sphere of influence (GM, in its blocks): low orbit as fast in true blocks a second as in its
	 * system's at [SPEED] times (the rule), in its sphere's grid: its system's times [scale] and [SPEED] squared, over its
	 * grid's scale squared.
	 */
	fun gm(body: PlayBody): Double = body.gm * scale(body) * SPEED * SPEED / (gridScale(body) * gridScale(body))

	/**
	 * How much longer an orbit round [body] takes in its sphere of influence than the same one in its system: the
	 * system's grid's scale over [SPEED], whatever its sphere's own grid (an orbit's period the same in any).
	 */
	fun timeScale(body: PlayBody): Double = SYSTEM_GRID / SPEED

	/** How fast [body]'s ground goes at its equator, as a share of low orbit's speed there: what sets its day. */
	const val GROUND_SHARE = 0.25

	/** How long [body] takes to turn once (seconds): its ground at its equator going [GROUND_SHARE] of low orbit's speed. */
	fun day(body: PlayBody): Double {
		val r = trueRadius(body)
		return 2.0 * Math.PI * r / (GROUND_SHARE * Math.sqrt(gm(body) / r))
	}

	/** How far [body]'s turned (radians, east) at play time [t]: a turn each [day], from where its system has it at 0. */
	fun spin(system: PlaySystem, body: PlayBody, t: Double): Double = system.spin(body, 0.0) + 2.0 * Math.PI * t / day(body)

	/** Star [star]'s body [path]'s sphere of influence's level, made if it isn't yet. */
	fun level(server: MinecraftServer, star: Long, path: String): ServerLevel =
		DynamicDimensions.getOrCreate(server, key(star, path)) { DynamicDimensions.voidStem(server, AstronauticsDimensions.SPACE) }

	/**
	 * The sphere of influence [body]'s is inside: its parent body's (a moon's, its planet's: nested, each its own grid),
	 * or null for a planet's (its system's the dimension it's in).
	 */
	fun parentOf(system: PlaySystem, body: PlayBody): PlayBody? = body.parent?.takeIf { it.star < 0 }

	/** How many of [body]'s sphere's blocks make one of the dimension it's in (its parent's sphere's, or its system's). */
	fun ratio(system: PlaySystem, body: PlayBody): Double = scale(body) / (parentOf(system, body)?.let { scale(it) } ?: 1.0)

	/**
	 * Where [key]'s origin is at play time [t], in the dimension it's in (its parent: returned), in that dimension's
	 * blocks: a sphere's in its parent's sphere (a moon's, its planet's) or its star's system, its body's place and
	 * velocity there; a ship's frame (LocalFrames, as [frames] has them: the server's or the client's) on its orbit
	 * through its cell or system. [r] and [v] (either may be null) filled; null if [key] is neither (a dimension of its
	 * own: its origin is its own).
	 */
	fun origin(galaxy: Galaxy, frames: (ResourceKey<Level>) -> LocalFrames.Frame?, key: ResourceKey<Level>, t: Double,
			r: DoubleArray?, v: DoubleArray?): ResourceKey<Level>? {
		frames(key)?.let { frame ->
			frame.at(t, r, v)
			return frame.parent
		}
		val (system, body) = body(galaxy, key) ?: return null
		val star = anchorOf(key)!!.first
		val parent = parentOf(system, body)
		r?.let { system.position(body, t, it) }
		v?.let { system.velocity(body, t, it) }
		if (parent == null) return SystemDimensions.key(star)
		// (Its offset from its parent, in its parent's sphere's grid.)
		val k = scale(parent)
		r?.let { val p = DoubleArray(3).also { system.position(parent, t, it) }; for (i in 0..2) it[i] = (it[i] - p[i]) * k }
		v?.let { val p = DoubleArray(3).also { system.velocity(parent, t, it) }; for (i in 0..2) it[i] = (it[i] - p[i]) * k }
		return key(star, parent.path)
	}

	/**
	 * [pos] in [key] carried out through its frames and spheres (each origin added, each grid's ratio taken: Grid.ratio;
	 * a ship's frame's at true size in its system's map) to the outermost dimension it's in (a system, a cell; [key]
	 * itself if it's in none): that dimension, and the place there.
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
		// (Its body, at its origin, and its moons where they are round it, pulling in it: SystemBodies' sources, moved, and
		// at its true size ([scale]: places, radii and pulls).)
		SpacetimeField.addProvider { level ->
			val galaxy = if (level is ServerLevel) GalaxyWorld.of(level.server) else GalaxyWorld.client
			val (system, body) = galaxy?.let { body(it, level.dimension()) } ?: return@addProvider emptyList()
			val t = SystemBodies.seconds(level)
			val c = AstronauticsConfig.speedOfLight(level.dimension())
			val centre = DoubleArray(3).also { system.position(body, t, it) }
			val k = scale(body)
			// (Each as [gm] has its body's: in this sphere's grid.)
			val pull = k * SPEED * SPEED / (gridScale(body) * gridScale(body))
			system.bodies.filter { it === body || it.parent === body }.map { each ->
				val at = DoubleArray(3).also { system.position(each, t, it) }
				CelestialBody(each.name, Vector3d(at[0] - centre[0], at[1] - centre[1], at[2] - centre[2]).mul(k), each.gm * pull / (c * c), each.radius * k, 0x8090a0).source()
			}
		}
	}
}
