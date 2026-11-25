package net.kernelpanicsoft.relativity.physics.galaxy

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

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
}

/** Sampling helpers: an exponential's radius in d dimensions (a gamma of shape d), and a sech² height. */
private object Draw {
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

/** Spiral arms modulating a disk: [count] logarithmic arms of [pitch] radians, [width] radians wide, [contrast] in [0, 1]. */
class SpiralArms(val count: Int, val pitch: Double, val width: Double, val contrast: Double, val phase: Double = 0.0, val inner: Double = 0.1) {
	/** The density's factor at (ρ, φ): 1 on average round each ring, so the disk's mass is unchanged. */
	fun modulation(rho: Double, phi: Double): Double {
		if (count <= 0 || contrast <= 0.0 || rho <= 1e-9) return 1.0
		val along = ln(rho / inner) / tan(pitch)
		var profile = 0.0
		for (k in 0 until count) {
			var d = phi - phase - along - 2.0 * PI * k / count
			d -= 2.0 * PI * floor((d + PI) / (2.0 * PI))
			profile += exp(-0.5 * d * d / (width * width))
		}
		// (Its mean round a ring, for narrow arms: count w sqrt(2 pi) / 2 pi.)
		val mean = count * width * sqrt(2.0 * PI) / (2.0 * PI)
		// (Arms fade in past the inner radius: within it the disk is plain.)
		val fade = rho * rho / (rho * rho + inner * inner)
		return 1.0 - contrast * fade + contrast * fade * profile / mean
	}

	/** About the largest [modulation]: on an arm's crest (the arms apart, a little of the neighbours' tails). */
	val peak: Double get() = 1.0 - contrast + contrast * 1.05 * (2.0 * PI) / (count * width * sqrt(2.0 * PI))
}

/** An exponential disk, [scaleLength] in the plane and sech² [scaleHeight] across it, optionally with [arms]. */
class ExponentialDisk(val scaleLength: Double, val scaleHeight: Double, val arms: SpiralArms? = null) : ShapeComponent {
	override fun density(x: Double, y: Double, z: Double): Double {
		val rho = sqrt(x * x + z * z)
		val c = cosh(y / scaleHeight)
		val plain = exp(-rho / scaleLength) / (c * c)
		return if (arms == null) plain else plain * arms.modulation(rho, atan2(z, x))
	}

	override fun sample(random: SeededRandom, out: DoubleArray) {
		// (Its radius ∝ ρ e^(−ρ/h) (a gamma of shape 2), its height sech²; the arms by rejection on their modulation.)
		var rho: Double
		var phi: Double
		var m = 1.0
		do {
			rho = Draw.gamma(random, 2, scaleLength)
			phi = 2.0 * PI * random.nextDouble()
			if (arms == null) break
			m = arms.modulation(rho, phi)
		} while (random.nextDouble() * arms.peak > m)
		out[0] = rho * cos(phi); out[1] = Draw.sech2(random, scaleHeight); out[2] = rho * sin(phi)
		out[3] = if (arms == null) 0.2 else (0.25 + 0.6 * (m - 1.0) / (arms.peak - 1.0)).coerceIn(0.0, 1.0)
	}

	override fun youth(x: Double, y: Double, z: Double): Double {
		if (arms == null) return 0.2
		val m = arms.modulation(sqrt(x * x + z * z), atan2(z, x))
		return (0.25 + 0.6 * (m - 1.0) / (arms.peak - 1.0)).coerceIn(0.0, 1.0)
	}

	override val mass: Double = 4.0 * PI * scaleLength * scaleLength * scaleHeight
	override val peak: Double = arms?.peak ?: 1.0
}

/** An exponential spheroid (a bulge, or a whole elliptical), [scale] in the plane, flattened by [flattening] along y. */
class Spheroid(val scale: Double, val flattening: Double) : ShapeComponent {
	override fun density(x: Double, y: Double, z: Double): Double {
		val s = sqrt(x * x + z * z + (y / flattening).let { it * it })
		return exp(-s / scale)
	}

	override fun sample(random: SeededRandom, out: DoubleArray) {
		val r = Draw.gamma(random, 3, scale)
		Draw.direction(random, out)
		out[0] *= r; out[1] *= r * flattening; out[2] *= r
		out[3] = 0.0
	}

	override fun youth(x: Double, y: Double, z: Double): Double = 0.0

	override val mass: Double = 8.0 * PI * scale * scale * scale * flattening
	override val peak: Double = 1.0
}

/** A bar: an exponential ellipsoid of semi-axes [length] (along its [angle] in the plane), [breadth], [height]. */
class Bar(val length: Double, val breadth: Double, val height: Double, val angle: Double) : ShapeComponent {
	private val c = cos(angle)
	private val s = sin(angle)

	override fun density(x: Double, y: Double, z: Double): Double {
		val u = (c * x + s * z) / length
		val v = (-s * x + c * z) / breadth
		return exp(-sqrt(u * u + v * v + (y / height).let { it * it }))
	}

	override fun sample(random: SeededRandom, out: DoubleArray) {
		val r = Draw.gamma(random, 3, 1.0)
		Draw.direction(random, out)
		val u = out[0] * r * length
		val v = out[2] * r * breadth
		out[1] *= r * height
		out[0] = c * u - s * v
		out[2] = s * u + c * v
		out[3] = 0.05
	}

	override fun youth(x: Double, y: Double, z: Double): Double = 0.05

	override val mass: Double = 8.0 * PI * length * breadth * height
	override val peak: Double = 1.0
}

/** A ring of [radius], gaussian [width] across and sech² [height]. */
class Ring(val radius: Double, val width: Double, val height: Double) : ShapeComponent {
	override fun density(x: Double, y: Double, z: Double): Double {
		val d = (sqrt(x * x + z * z) - radius) / width
		val c = cosh(y / height)
		return exp(-0.5 * d * d) / (c * c)
	}

	override fun sample(random: SeededRandom, out: DoubleArray) {
		// (Its radius gaussian round the ring, weighted by ρ (rejection), its height sech².)
		var rho: Double
		do rho = radius + width * random.gaussian() while (rho <= 0.0 || random.nextDouble() * (radius + 4.0 * width) > rho)
		val phi = 2.0 * PI * random.nextDouble()
		out[0] = rho * cos(phi); out[1] = Draw.sech2(random, height); out[2] = rho * sin(phi)
		out[3] = 0.85
	}

	override fun youth(x: Double, y: Double, z: Double): Double = 0.85

	override val mass: Double = 2.0 * PI * radius * width * sqrt(2.0 * PI) * 2.0 * height
	override val peak: Double = 1.0
}

/** A gaussian clump at ([x0], [y0], [z0]) of [size], flattened by [flattening] along y (irregular galaxies' knots). */
class Clump(val x0: Double, val y0: Double, val z0: Double, val size: Double, val flattening: Double) : ShapeComponent {
	override fun density(x: Double, y: Double, z: Double): Double {
		val dx = (x - x0) / size
		val dy = (y - y0) / (size * flattening)
		val dz = (z - z0) / size
		return exp(-0.5 * (dx * dx + dy * dy + dz * dz))
	}

	override fun sample(random: SeededRandom, out: DoubleArray) {
		out[0] = x0 + size * random.gaussian(); out[1] = y0 + size * flattening * random.gaussian(); out[2] = z0 + size * random.gaussian()
		out[3] = 0.75
	}

	override fun youth(x: Double, y: Double, z: Double): Double = 0.75

	override val mass: Double = (2.0 * PI).pow(1.5) * size * size * size * flattening
	override val peak: Double = 1.0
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

	/** An upper bound on [density] (every component at its peak together). */
	val peak: Double = components.indices.sumOf { weights[it] * components[it].peak }
}
