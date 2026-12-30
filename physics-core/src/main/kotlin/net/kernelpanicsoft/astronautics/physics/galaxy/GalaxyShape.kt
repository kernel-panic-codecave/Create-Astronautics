package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * One part of a galaxy's stellar density, in units of the galaxy's radius (x, z in the disk's plane, y its axis): its
 * unnormalised [density] and that density's integral over all space, [mass], known exactly so parts can be weighted
 * without integrating numerically.
 */
interface ShapeComponent {
	fun density(x: Double, y: Double, z: Double): Double
	val mass: Double
	/** The largest [density] anywhere (for sizing the cells stars are generated in). */
	val peak: Double

	/**
	 * A point drawn from this part's own distribution, into [out]: x, y, z (radius units) and how young its stars are
	 * there, in [0, 1] (arm crests, rings and clumps young and blue; bulges and bars old and yellow).
	 */
	fun sample(random: SeededRandom, out: DoubleArray)

	/** How young its stars are at (x, y, z), in [0, 1] (as [sample] gives them). */
	fun youth(x: Double, y: Double, z: Double): Double

	/** How much gas and dust there is at (x, y, z), on the scale of its [density]: none among old stars, whose gas is long used up or blown out. */
	fun gas(x: Double, y: Double, z: Double): Double = 0.0

	/** How far stars are being born at (x, y, z), in [0, 1]: where the gas is lit by its hot new ones. */
	fun births(x: Double, y: Double, z: Double): Double = 0.0
}

/** Sampling helpers: an exponential's radius in d dimensions (a gamma of shape d), and a sech² height. */
internal object Draw {
	fun gamma(random: SeededRandom, shape: Int, scale: Double): Double {
		var sum = 0.0
		repeat(shape) { sum -= ln(1.0 - random.nextDouble()) }
		return scale * sum
	}

	/** A height with density ∝ sech²(y / h): y = h atanh(2u − 1). */
	fun sech2(random: SeededRandom, h: Double): Double {
		val u = random.range(1e-12, 1.0 - 1e-12)
		return h * 0.5 * ln(u / (1.0 - u))
	}

	/** A random unit vector into out[0..2]. */
	fun direction(random: SeededRandom, out: DoubleArray) {
		val z = random.range(-1.0, 1.0)
		val a = 2.0 * PI * random.nextDouble()
		val r = sqrt(1.0 - z * z)
		out[0] = r * cos(a); out[1] = z; out[2] = r * sin(a)
	}
}

/**
 * A galaxy's shape: its components, each weighted by the fraction of the stars it holds. [density] is normalised to
 * integrate to 1 over all space (in units of the galaxy's radius), so N stars have density N ρ / R³.
 */
class GalaxyShape(parts: List<Pair<Double, ShapeComponent>>) {
	private val weights: DoubleArray
	private val components: List<ShapeComponent> = parts.map { it.second }

	init {
		val total = parts.sumOf { it.first }
		weights = DoubleArray(parts.size) { parts[it].first / total / parts[it].second.mass }
	}

	fun density(x: Double, y: Double, z: Double): Double {
		var sum = 0.0
		for (i in components.indices) sum += weights[i] * components[i].density(x, y, z)
		return sum
	}

	private val fractions: DoubleArray = run {
		val total = parts.sumOf { it.first }
		var sum = 0.0
		DoubleArray(parts.size) { sum += parts[it].first / total; sum }
	}

	/** A point drawn from the whole shape (a component by its share, then from it): x, y, z, youth into [out] (4). */
	fun sample(random: SeededRandom, out: DoubleArray) {
		val u = random.nextDouble()
		val i = fractions.indexOfFirst { u < it }.let { if (it < 0) fractions.size - 1 else it }
		components[i].sample(random, out)
	}

	/** How young the stars at (x, y, z) are, in [0, 1]: each component's youth weighted by its density there. */
	fun youth(x: Double, y: Double, z: Double): Double {
		var sum = 0.0
		var weight = 0.0
		for (i in components.indices) {
			val d = weights[i] * components[i].density(x, y, z)
			sum += d * components[i].youth(x, y, z)
			weight += d
		}
		return if (weight > 0.0) sum / weight else 0.0
	}

	/** How much gas and dust there is at (x, y, z), on [density]'s scale: smooth, its clouds' own shapes left to who draws them (GalaxyVolume). */
	fun gas(x: Double, y: Double, z: Double): Double {
		var sum = 0.0
		for (i in components.indices) sum += weights[i] * components[i].gas(x, y, z)
		return sum
	}

	/** How far stars are being born at (x, y, z), in [0, 1]. */
	fun births(x: Double, y: Double, z: Double): Double {
		var most = 0.0
		for (component in components) most = maxOf(most, component.births(x, y, z))
		return most
	}

	/** An upper bound on [density] (every component at its peak together). */
	val peak: Double = components.indices.sumOf { weights[it] * components[it].peak }
}
