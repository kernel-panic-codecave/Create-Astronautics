package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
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

	/** Star [star]'s body [path]'s sphere of influence's level, made if it isn't yet. */
	fun level(server: MinecraftServer, star: Long, path: String): ServerLevel =
		DynamicDimensions.getOrCreate(server, key(star, path)) { DynamicDimensions.voidStem(server, AstronauticsDimensions.SPACE) }

	/**
	 * Where [key]'s origin is at play time [t], in the dimension it's in (its parent: returned): a sphere's in its star's
	 * system, its body's place and velocity; a ship's frame (LocalFrames, as [frames] has them: the server's or the
	 * client's) on its orbit through its cell or system. [r] and [v] (either may be null) filled; null if [key] is
	 * neither (a dimension of its own: its origin is its own).
	 */
	fun origin(galaxy: Galaxy, frames: (ResourceKey<Level>) -> LocalFrames.Frame?, key: ResourceKey<Level>, t: Double,
			r: DoubleArray?, v: DoubleArray?): ResourceKey<Level>? {
		frames(key)?.let { frame ->
			frame.at(t, r, v)
			return frame.parent
		}
		val (system, body) = body(galaxy, key) ?: return null
		r?.let { system.position(body, t, it) }
		v?.let { system.velocity(body, t, it) }
		return SystemDimensions.key(anchorOf(key)!!.first)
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
		// (Its body, at its origin, and its moons where they are round it, pulling in it: SystemBodies' sources, moved.)
		SpacetimeField.addProvider { level ->
			val galaxy = if (level is ServerLevel) GalaxyWorld.of(level.server) else GalaxyWorld.client
			val (system, body) = galaxy?.let { body(it, level.dimension()) } ?: return@addProvider emptyList()
			val t = SystemBodies.seconds(level)
			val c = AstronauticsConfig.speedOfLight(level.dimension())
			val centre = DoubleArray(3).also { system.position(body, t, it) }
			system.bodies.filter { it === body || it.parent === body }.map { each ->
				val at = DoubleArray(3).also { system.position(each, t, it) }
				CelestialBody(each.name, Vector3d(at[0] - centre[0], at[1] - centre[1], at[2] - centre[2]), each.gm / (c * c), each.radius, 0x8090a0).source()
			}
		}
	}
}
