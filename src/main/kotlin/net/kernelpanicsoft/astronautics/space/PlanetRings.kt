package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.physics.galaxy.RingRocks
import net.kernelpanicsoft.astronautics.physics.galaxy.Rings
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap

/** Giants' rings (physics-core's Rings: which have them, and how they lie) and the rocks in them ([RingRocks]) at the game's size. */
object PlanetRings {
	private val rings = ConcurrentHashMap<PlayBody, Optional<RingRocks>>()

	/** [body] of [system]'s rings' rocks; null if it has no rings. */
	fun rocks(system: PlaySystem, body: PlayBody): RingRocks? {
		if (rings.size > 256) rings.clear()
		return rings.computeIfAbsent(body) {
			Optional.ofNullable(body.body?.let { Rings.of(system.system.star, it) }?.let { RingRocks(it, SphereFrames.trueRadius(body), SphereFrames.gm(body)) })
		}.orElse(null)
	}

	fun of(system: PlaySystem, body: PlayBody): Rings? = rocks(system, body)?.rings

	/** The body at [path] of [star]'s system's. */
	fun rocks(galaxy: Galaxy, star: Long, path: String): RingRocks? {
		val system = SystemDimensions.play(galaxy.system(galaxy.star(star) ?: return null))
		return rocks(system, system.body(path) ?: return null)
	}
}
