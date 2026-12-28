package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.physics.galaxy.BodyBuild
import net.kernelpanicsoft.astronautics.physics.galaxy.Giant
import net.kernelpanicsoft.astronautics.physics.galaxy.Hash
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import java.util.concurrent.ConcurrentHashMap

/**
 * Gas and ice giants' air (docs/space.md: giants as thick air) worked out from their galaxy's own bodies, and how high it goes.
 */
object GiantAir {
	/** How many scale heights over one atmosphere the air's taken to go. */
	const val HEIGHTS = 10.0

	/** What a giant's all worked out from. */
	private data class Made(val seed: Long, val ice: Boolean, val temperature: Double)

	private val giants = ConcurrentHashMap<Made, Giant>()

	/** [body]'s air, in [system]; null if it's no giant. */
	fun of(system: PlaySystem, body: PlayBody): Giant? {
		val star = system.system.star
		val planet = body.body?.takeIf { it.build.giant } ?: return null
		val made = Made(Hash.of(star.id, body.path.hashCode().toLong()), planet.build == BodyBuild.ICE_GIANT, PlanetClass.equilibrium(star.totalLuminosity, planet.orbit.a))
		return giants.getOrPut(made) { Giant(made.seed, made.ice, made.temperature) }
	}

	/** How high (true blocks) [body]'s air thins by e in: as far beside its lowest orbit as a planet's. */
	fun scale(body: PlayBody): Double = PlanetGravity.BOUNDARY_SHARE * SphereFrames.trueRadius(body) / PlanetGravity.SCALE_HEIGHTS
}
