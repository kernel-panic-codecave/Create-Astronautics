package net.kernelpanicsoft.relativity.spacetime

import net.kernelpanicsoft.relativity.physics.orbit.KerrOrbits
import net.minecraft.world.phys.Vec3
import org.joml.Vector3dc
import java.util.UUID
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * A black hole in a level: centre in block coordinates, Schwarzschild radius `r_s = 2M` in blocks, and
 * dimensionless spin `χ = a/M` about world up (positive: counter-clockwise seen from above; negative: clockwise).
 * Size is set in blocks rather than mass, so it means the same thing whatever the dimension's speed of light is;
 * mass follows from the units.
 *
 * An immutable snapshot of a [net.kernelpanicsoft.relativity.entity.BlackHoleEntity]; [id] is the entity's UUID.
 *
 * [accretionRate] is the recent rate of swallowed mass (Sable mass units per second, smoothed); it drives the disk's
 * brightness and radiation pressure. [feedRate] is a steady artificial feed through the disk (`/relativity bh feed`).
 */
data class BlackHole(
	val id: String = UUID.randomUUID().toString(),
	val x: Double,
	val y: Double,
	val z: Double,
	val schwarzschildRadius: Double,
	val spin: Double = 0.0,
	val accretionRate: Double = 0.0,
	val feedRate: Double = 0.0,
) {
	init {
		require(schwarzschildRadius > 0.0) { "Schwarzschild radius must be positive" }
		require(spin in -MAX_SPIN..MAX_SPIN) { "spin must be within ±$MAX_SPIN (Thorne limit)" }
	}

	val center: Vec3 get() = Vec3(x, y, z)

	/** Geometric mass `M = r_s / 2`, in blocks. */
	val mass: Double get() = schwarzschildRadius / 2.0

	/** Kerr's a = χ M (blocks). */
	private val a: Double get() = spin * mass

	/** Outer horizon, in Boyer–Lindquist radius (blocks): M + √(M² − a²). */
	val horizonRadius: Double get() = mass + sqrt(mass * mass - a * a)

	/**
	 * The Kerr–Schild spheroidal radius r of a point ([x], [y], [z]) relative to the hole, physics axes (GameFrame: spin
	 * along +z): r² = ½ w + √(¼ w² + a² z²), w = x² + y² + z² − a². Horizons and the singularity are spheroids of it.
	 */
	fun spheroidalRadius(x: Double, y: Double, z: Double): Double {
		val w = x * x + y * y + z * z - a * a
		return sqrt(0.5 * w + sqrt(0.25 * w * w + a * a * z * z))
	}

	/**
	 * The inner horizon's spheroidal radius (0 without spin). A wall nothing passes: what falls in meets light piled up
	 * against it from outside, blue-shifted without limit (mass inflation), and is destroyed there; so nothing reaches
	 * the region past it, nor the ring singularity and the time loops beyond (SpacetimeField.atSingularity).
	 */
	val innerHorizonRadius: Double get() = mass - sqrt(mass * mass - a * a)

	/** [prograde] means co-rotating with the hole, whichever way it spins. */
	fun photonOrbit(prograde: Boolean): Double = KerrOrbits.photonOrbit(mass, abs(spin), prograde)

	/** [prograde] means co-rotating with the hole, whichever way it spins. */
	fun isco(prograde: Boolean): Double = KerrOrbits.isco(mass, abs(spin), prograde)

	/** Cylindrical radius in the equatorial plane of the Boyer–Lindquist circle [r] (Kerr–Schild: `√(r² + a²)`). */
	/**
	 * Outer edge of the ergosphere (spheroidal r) at polar angle with cosine [cosTheta] from the spin axis:
	 * M + √(M² − a² cos²θ). Inside it nothing can stay still; everything is dragged around with the spin.
	 */
	fun ergosphereRadius(cosTheta: Double): Double {
		val a = spin * mass
		return mass + sqrt(mass * mass - a * a * cosTheta * cosTheta)
	}

	fun equatorialExtent(r: Double): Double = sqrt(r * r + (spin * mass) * (spin * mass))

	/** It as a field source ([BlackHoleKind]). */
	fun source() = BlackHoleKind.of(this)

	companion object {
		/**
		 * Inside this fraction of `r_s` the field isn't evaluated: the point is well inside the horizon, where anything
		 * is already captured, and the connection diverges toward the singularity.
		 */
		const val SINGULARITY_CUTOFF = 0.1

		/**
		 * Whether holes spin. Off for now (spinning holes don't render right yet): every hole reads as non-spinning,
		 * everywhere (lens, free fall, frame dragging, disk), its stored spin kept for when this is back on
		 * (BlackHoleEntity.snapshot / apply). On while GameTests run (CreateRelativity), so the spinning paths stay tested.
		 */
		@JvmField
		@Volatile
		var spinning = false

		/** Thorne's limit: photons from the disk swallowed with the wrong angular momentum stop spin-up here. */
		const val MAX_SPIN = 0.998
	}
}
