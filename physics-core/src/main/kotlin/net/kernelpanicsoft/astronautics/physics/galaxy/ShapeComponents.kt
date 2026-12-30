package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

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

/**
 * A bar: a Ferrers ellipsoid (density (1 − s²)², s the ellipsoidal radius) of semi-axes [length] along its [angle] in
 * the plane, [breadth] and [height]: flat-topped with definite ends, as real bars are, so arms can leave from them.
 */
class Bar(val length: Double, val breadth: Double, val height: Double, val angle: Double) : ShapeComponent {
	private val c = cos(angle)
	private val s = sin(angle)

	override fun density(x: Double, y: Double, z: Double): Double {
		val u = (c * x + s * z) / length
		val v = (-s * x + c * z) / breadth
		val w = y / height
		val q = 1.0 - (u * u + v * v + w * w)
		return if (q <= 0.0) 0.0 else q * q
	}

	override fun sample(random: SeededRandom, out: DoubleArray) {
		// (Its ellipsoidal radius ∝ s² (1 − s²)² on [0, 1] (rejection; at most 0.105 near s 0.45), its direction even.)
		var r: Double
		do r = random.nextDouble() while (random.nextDouble() * 0.11 > r * r * (1.0 - r * r) * (1.0 - r * r))
		Draw.direction(random, out)
		val u = out[0] * r * length
		val v = out[2] * r * breadth
		out[1] *= r * height
		out[0] = c * u - s * v
		out[2] = s * u + c * v
		out[3] = 0.05
	}

	override fun youth(x: Double, y: Double, z: Double): Double = 0.05

	override val mass: Double = 32.0 * PI * length * breadth * height / 105.0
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

	/** Its gas: a thinner ring, on its stars' inner side. */
	override fun gas(x: Double, y: Double, z: Double): Double {
		val d = (sqrt(x * x + z * z) - radius + 0.5 * width) / (0.9 * width)
		val c = cosh(y / (0.45 * height))
		return 1.2 * exp(-0.5 * d * d) / (c * c)
	}

	override fun births(x: Double, y: Double, z: Double): Double = 0.55 * density(x, 2.0 * y, z)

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

	/** Its gas: spread wider than its stars. */
	override fun gas(x: Double, y: Double, z: Double): Double = 0.7 * density(x0 + (x - x0) / 1.3, y, z0 + (z - z0) / 1.3)

	override fun births(x: Double, y: Double, z: Double): Double = density(x, y, z).let { 0.7 * it * it }

	override val mass: Double = (2.0 * PI).pow(1.5) * size * size * size * flattening
	override val peak: Double = 1.0
}
