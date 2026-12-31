package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.world.PlanetNoise
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import java.util.Collections
import java.util.Optional
import java.util.WeakHashMap
import kotlin.math.exp

/**
 * A planet's surface as a place under its sky (docs/space.md: the planet ↔ space boundary): which body it is, its pull
 * there (its own: Earth's real, [SphereFrames.EARTH_GRAVITY]; less with height, GM / r²), and how high its air reaches
 * before orbit ([boundary]: its lowest stable orbit, scaled with it as Earth's is with Earth). Everything under that
 * flies on the surface level; over it, in a frame. Either side's ([of]: by its galaxy).
 */
object PlanetGravity {
	/** How high a body's lowest stable orbit is over its sea, as a share of its radius: Earth's, as real. */
	const val BOUNDARY_SHARE = 0.025

	/** How many of its air's scale heights its lowest stable orbit is over its sea: Earth's (8.5 km, 160 km), as real. */
	const val SCALE_HEIGHTS = 19.0

	/**
	 * How far over a planet's build height (blocks) it's high: nothing loaded round a player there (nothing's built: the
	 * ground's drawn far off), a ship there kept whatever's under it.
	 */
	const val HIGH = 256

	/** Whether [y] in [level] is high over a planet's ground ([HIGH] over its build height). */
	@JvmStatic
	fun isHigh(level: Level, y: Double): Boolean = y > level.maxBuildHeight + HIGH && of(level) != null

	/** A surface's planet: its [body], its globe's [radius] and pull ([gm], true units), its [day], its [sea] and map's [shape]. */
	class Planet(val star: Long, val body: PlayBody, val radius: Double, val gm: Double, val day: Double, val sea: Int, val shape: PlanetNoise.Shape) {
		/** How high its air reaches over its sea (blocks): its lowest stable orbit's height. */
		val boundary: Double get() = BOUNDARY_SHARE * radius

		/** Its pull (blocks a second squared) at height [y] in its surface level: GM / r², r its radius and the height over its sea. */
		fun gravity(y: Double): Double {
			val r = radius + (y - sea)
			return gm / (r * r)
		}

		/**
		 * Its air's pressure (Earth's sea's, 1) at height [y] in its surface level: its class's at its sea, falling by e
		 * each scale height ([SCALE_HEIGHTS] of them to its orbit boundary), at most half again its sea's under it.
		 */
		fun pressure(y: Double): Double {
			val sea = body.body?.planetClass?.pressure ?: 0.0
			if (sea <= 0.0) return 0.0
			return sea * minOf(exp(-(y - this.sea) * SCALE_HEIGHTS / boundary), 1.5)
		}

		/** The latitude (radians, north) at ([x], [z]) in its surface level; the longitude (east of the ground's middle); and which way true north is there (clockwise from −z). */
		fun latitude(x: Double, z: Double): Double = PlanetNoise.latitude(shape, x, z)
		fun longitude(x: Double, z: Double): Double = PlanetNoise.longitude(shape, x, z)
		fun north(x: Double, z: Double): Double = PlanetNoise.north(shape, x, z)
	}

	private val planets = Collections.synchronizedMap(WeakHashMap<Level, Optional<Planet>>())

	/** [level]'s planet, if it's a planet's surface (worked out once its side has its galaxy). */
	@JvmStatic
	fun of(level: Level): Planet? {
		planets[level]?.let { return it.orElse(null) }
		// (Asked as a level's still being made (Sable's physics set up in its constructor): no server, nor galaxy, yet;
		// nothing kept till there is.)
		val galaxy = if (level is ServerLevel) {
			val server: MinecraftServer? = runCatching { level.server }.getOrNull()
			if (server?.overworld() == null) return null
			GalaxyWorld.of(server)
		} else GalaxyWorld.client ?: return null
		val planet = run {
			val (star, body) = PlanetSurfaces.bodyOf(galaxy, level.dimension()) ?: return@run null
			val play = SystemDimensions.play(galaxy.system(galaxy.star(star) ?: return@run null)).body(body.path) ?: return@run null
			if (play.body?.build?.giant != false) return@run null
			Planet(star, play, SphereFrames.trueRadius(play), SphereFrames.gm(play), SphereFrames.day(play), level.seaLevel, GlobeMaps.shapeOf(play))
		}
		planets[level] = Optional.ofNullable(planet)
		return planet
	}

	/** The client's galaxy is another (a world joined after another: till then it had that one's): its levels' planets found anew in it. */
	fun forgetClient() = synchronized(planets) { planets.keys.removeIf { it !is ServerLevel } }
}
