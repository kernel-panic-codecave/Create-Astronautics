package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** An exponential disk, [scaleLength] in the plane and sech² [scaleHeight] across it, optionally with [arms]. */
class ExponentialDisk(val scaleLength: Double, val scaleHeight: Double, val arms: SpiralArms? = null) : ShapeComponent {
	override fun density(x: Double, y: Double, z: Double): Double {
		val rho = sqrt(x * x + z * z)
		val c = cosh(y / scaleHeight)
		val plain = exp(-rho / scaleLength) / (c * c)
		return if (arms == null) plain else plain * arms.modulation(rho, atan2(z, x))
	}

	/**
	 * With arms: the knots' share of the disk's mass ([knotFraction]: ∫ ρ e^(−ρ/h) (the ring's knots) dρ over its
	 * mass's), and the most of that share (with the ring mean) any ring has, for sampling the knots by radius.
	 */
	private val knotFraction: Double
	private val knotWeight: Double

	init {
		if (arms == null) {
			knotFraction = 0.0
			knotWeight = 0.0
		} else {
			val steps = 4000
			val dr = 40.0 * scaleLength / steps
			var knots = 0.0
			var all = 0.0
			var most = 0.0
			for (i in 0..steps) {
				val rho = i * dr
				val w = rho * exp(-rho / scaleLength) * (if (i == 0 || i == steps) 1.0 else if (i % 2 == 1) 4.0 else 2.0)
				val share = arms.knotShare(rho) * arms.ringMean(rho)
				knots += w * share
				all += w * arms.ringMean(rho)
				most = max(most, share)
			}
			knotFraction = if (all > 0.0) knots / all else 0.0
			knotWeight = most
		}
	}

	override fun sample(random: SeededRandom, out: DoubleArray) {
		// (Its radius ∝ ρ e^(−ρ/h) (a gamma of shape 2), its height sech². With arms: their knots drawn as knots, by
		// their share; the rest by rejection on what's left, whose bound leaves the knots out, so it's tight.)
		if (arms == null) {
			val rho = Draw.gamma(random, 2, scaleLength)
			val phi = 2.0 * PI * random.nextDouble()
			out[0] = rho * cos(phi); out[1] = Draw.sech2(random, scaleHeight); out[2] = rho * sin(phi)
			out[3] = 0.2
			return
		}
		if (random.nextDouble() < knotFraction) {
			arms.sampleKnot(random, { Draw.gamma(random, 2, scaleLength) }, knotWeight, out)
		} else {
			var rho: Double
			var phi: Double
			do {
				rho = Draw.gamma(random, 2, scaleLength)
				phi = 2.0 * PI * random.nextDouble()
			} while (random.nextDouble() * arms.baseTop > arms.baseModulation(rho, phi))
			out[0] = rho * cos(phi); out[2] = rho * sin(phi)
		}
		out[1] = Draw.sech2(random, scaleHeight)
		out[3] = arms.youth(sqrt(out[0] * out[0] + out[2] * out[2]), atan2(out[2], out[0]))
	}

	override fun youth(x: Double, y: Double, z: Double): Double = arms?.youth(sqrt(x * x + z * z), atan2(z, x)) ?: 0.2

	/** 2H across (sech²) times the plane's ∫ 2πρ e^(−ρ/h) (the arms' ring mean) dρ: 4π h² H for a plain disk. */
	override val mass: Double = arms.let { arms -> if (arms == null || arms.hollow == 0.0) 4.0 * PI * scaleLength * scaleLength * scaleHeight else run {
		// (Simpson's rule to 40 scale lengths.)
		val steps = 4000
		val end = 40.0 * scaleLength
		val dr = end / steps
		var sum = 0.0
		for (i in 0..steps) {
			val rho = i * dr
			val f = 2.0 * PI * rho * exp(-rho / scaleLength) * arms.ringMean(rho)
			sum += f * (if (i == 0 || i == steps) 1.0 else if (i % 2 == 1) 4.0 else 2.0)
		}
		2.0 * scaleHeight * sum * dr / 3.0
	} }
	override val peak: Double = arms?.peak ?: 1.0
}
