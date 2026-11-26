package net.kernelpanicsoft.relativity.physics.galaxy

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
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

/**
 * How untidy spiral arms are, as real ones are: their strength varying along them ([patchiness]: 0 even, 1 broken
 * into fragments), their crests wandering off the perfect spiral ([waviness], radians), knots of young stars along
 * their crests (the chance of one every [knotSpacing] in ln ρ, [knotBrightness] times the crest, [knotSize] across in
 * the galaxy's radii, the same anywhere, as star-forming regions are) and spurs feathering off their outer edges at a
 * steeper pitch (the chance of one every [spurSpacing], as bright as [spurBrightness] of the crest at their root,
 * [spurLength] long in ln ρ). Placed by [seed].
 */
class ArmRoughness(
	val seed: Long,
	val patchiness: Double = 0.6,
	val waviness: Double = 0.18,
	val knotSpacing: Double = 0.06,
	val knotChance: Double = 0.7,
	val knotBrightness: Double = 4.0,
	val knotSize: Double = 0.012,
	val spurSpacing: Double = 0.14,
	val spurChance: Double = 0.6,
	val spurBrightness: Double = 0.75,
	val spurLength: Double = 0.45,
	val spurPitch: Double = 30.0 * PI / 180.0,
) {
	companion object {
		/** Perfect arms: none of it. */
		val NONE = ArmRoughness(0L, patchiness = 0.0, waviness = 0.0, knotChance = 0.0, spurChance = 0.0)
	}
}

/**
 * Spiral arms modulating a disk: [count] logarithmic arms of [pitch] radians, [width] radians wide, [contrast] in
 * [0, 1], the first at [phase] where they begin ([inner]: inside it they fade out, or end, if they [start] there: a
 * barred spiral's arms leave its bar's ends; inside that the disk thinned by [hollow], 0..1, as the region a bar
 * sweeps is), made untidy by [roughness]. Each arm is described in its own frame: t = ln ρ along it, d the angle round
 * from its crest at that ρ (mostly along the arm in space, as they're wound tight: a distance across it is about
 * ρ d sin p); everything is found from the few lattice places round (t, d), so the density costs the same anywhere.
 */
class SpiralArms(
	val count: Int,
	val pitch: Double,
	val width: Double,
	val contrast: Double,
	val phase: Double = 0.0,
	val inner: Double = 0.1,
	val start: Double = 0.0,
	val hollow: Double = 0.0,
	val roughness: ArmRoughness = ArmRoughness.NONE,
) {
	private val r = roughness
	private val tanPitch = tan(pitch)
	private val sinPitch = sin(pitch)
	private val cosPitch = cos(pitch)
	/** A spur's angle against its arm's, per unit of ln ρ: it winds less. */
	private val spurSlope = 1.0 / tan(pitch + r.spurPitch) - 1.0 / tanPitch
	private val spurWidth = 0.45 * width

	/** A knot's size in ρ's at [rho] (its size in radii, at most [MOST_KNOT] of ρ near the middle). */
	private fun knotSize(rho: Double): Double = min(r.knotSize / rho, MOST_KNOT)

	/** The arms' mean round a ring, but for the knots': crests' gaussians and spurs' (strength 1 on average). */
	private val baseMean: Double = run {
		val crest = width * sqrt(2.0 * PI)
		val spur = r.spurChance / r.spurSpacing * r.spurBrightness * 0.5 * r.spurLength * spurWidth * sqrt(2.0 * PI)
		count * (crest + spur) / (2.0 * PI)
	}

	/**
	 * The arms' mean round the ring at [rho], over its angle (and along them): [baseMean] and the knots' share (a round
	 * gaussian of size s in space covers 2π s² in (t, φ): the map's a rotation; the mean size² over its spread 0.6..1.4
	 * is 1.0533 of the middle's).
	 */
	private fun mean(rho: Double): Double {
		val s = knotSize(rho)
		return baseMean + count * r.knotChance / r.knotSpacing * r.knotBrightness * 2.0 * PI * s * s * 1.0533 / (2.0 * PI)
	}

	/** The density's factor at (ρ, φ): about [ringMean] on average round the ring at ρ; at most [peak]. */
	fun modulation(rho: Double, phi: Double): Double = min(evaluate(rho, phi, null, knots = true), peak)

	/** [modulation] but for the knots' part (what's left: the disk, crests and spurs), at most [baseTop]. */
	fun baseModulation(rho: Double, phi: Double): Double = evaluate(rho, phi, null, knots = false)

	/** The knots' share of the ring at [rho] (of [ringMean]): what [baseModulation] leaves out on average. */
	fun knotShare(rho: Double): Double {
		val fade = onset(rho)
		if (fade <= 0.0 || r.knotChance <= 0.0) return 0.0
		val m = mean(rho)
		return contrast * fade * (m - baseMean) / m / ringMean(rho)
	}

	/** The factor's mean round the ring at [rho]: 1, but less inside a [hollow] start. */
	fun ringMean(rho: Double): Double = 1.0 - hollow * (1.0 - onset(rho))

	/** How far the arms have begun at [rho]: 0 inside their [start], 1 past it (or their fade in from [inner]). */
	private fun onset(rho: Double): Double = if (start > 0.0) smooth(start, start * 1.25, rho) else rho * rho / (rho * rho + inner * inner)

	/** How young the stars at (ρ, φ) are: old between the arms, young on the crests, youngest in the knots. */
	fun youth(rho: Double, phi: Double): Double {
		val out = DoubleArray(2)
		evaluate(rho, phi, out, knots = true)
		// (A bare crest's below the nebulae's 0.7: only the knots read as star-forming regions.)
		return (0.2 + 0.4 * out[0] + 0.8 * out[1]).coerceIn(0.0, 1.0)
	}

	/** The factor; and, into [parts] if given, how much of a crest (0..1) and of a knot (0..1) it is there. */
	private fun evaluate(rho: Double, phi: Double, parts: DoubleArray?, knots: Boolean): Double {
		if (count <= 0 || contrast <= 0.0 || rho <= 1e-9) return ringMean(rho)
		val fade = onset(rho)
		if (fade <= 0.0) return ringMean(rho)
		val t = ln(rho)
		val along = ln(rho / inner) / tanPitch
		var profile = 0.0
		var crest = 0.0
		var knotness = 0.0
		for (k in 0 until count) {
			val strength = (1.0 + r.patchiness * noise(k, 1, t / 0.18)).coerceAtLeast(0.0)
			if (strength <= 0.0) continue
			val stretch = 1.0 + 0.35 * r.patchiness * noise(k, 2, t / 0.25)
			val w = width * stretch
			var d = phi - phase - along - 2.0 * PI * k / count - r.waviness * noise(k, 3, t / 0.3)
			d -= 2.0 * PI * floor((d + PI) / (2.0 * PI))
			val ridge = exp(-0.5 * d * d / (w * w))
			profile += strength / stretch * ridge
			// (Young stars on a narrower crest than the old: they've not yet drifted off it.)
			crest = max(crest, ridge * ridge * min(strength, 1.0))
			// (Knots: round in space, on the crest; their places along it jittered.)
			if (knots && r.knotChance > 0.0) {
				val j0 = floor(t / r.knotSpacing).toLong()
				for (j in j0 - 1..j0 + 1) {
					val h = Hash.of(r.seed, k.toLong(), 7L, j)
					if (unit(h) >= r.knotChance) continue
					val tj = (j + unit(Hash.mix(h))) * r.knotSpacing
					val size = knotSize(rho) * (0.6 + 0.8 * unit(Hash.mix(h + 1)))
					// (Its offset from the knot, in ρ's: radially Δt, round Δφ = Δd + Δt / tan p; then along the arm and
					// across it, so it's round in space.)
					val dt = t - tj
					val dphi = d - 0.3 * w * (unit(Hash.mix(h + 2)) - 0.5) + dt / tanPitch
					val lengthwise = dt * sinPitch + dphi * cosPitch
					val sideways = dt * cosPitch - dphi * sinPitch
					val g = exp(-0.5 * (lengthwise * lengthwise + sideways * sideways) / (size * size))
					val bright = r.knotBrightness * (0.5 + unit(Hash.mix(h + 3)))
					profile += strength * bright * g
					knotness = max(knotness, g * min(strength, 1.0))
				}
			}
			// (Spurs: from the crest's outer side outwards, winding less, fading to their ends.)
			if (r.spurChance > 0.0) {
				val last = floor(t / r.spurSpacing).toLong()
				val first = floor((t - r.spurLength) / r.spurSpacing).toLong()
				for (j in first..last) {
					val h = Hash.of(r.seed, k.toLong(), 11L, j)
					if (unit(h) >= r.spurChance) continue
					val tj = (j + unit(Hash.mix(h))) * r.spurSpacing
					val length = r.spurLength * (0.5 + unit(Hash.mix(h + 1)))
					val u = (t - tj) / length
					if (u < 0.0 || u > 1.0) continue
					val offset = d - (t - tj) * spurSlope
					profile += strength * r.spurBrightness * (1.0 - u) * exp(-0.5 * offset * offset / (spurWidth * spurWidth))
				}
			}
		}
		if (parts != null) { parts[0] = crest * fade; parts[1] = knotness * fade }
		return ringMean(rho) - contrast * fade + contrast * fade * profile / mean(rho)
	}

	/** A bound on [baseModulation]: a crest at its strongest and narrowest with spurs' roots on it. */
	val baseTop: Double = run {
		val strongest = 1.0 + r.patchiness
		val narrowest = 1.0 - 0.35 * r.patchiness
		1.0 + contrast * 1.05 * strongest * (1.0 / narrowest + (if (r.spurChance > 0.0) 2.0 * r.spurBrightness else 0.0)) / baseMean
	}

	/**
	 * A point in a knot, into [out] (x, z; the ρ it was drawn at in out[1]), from radii drawn by [radius]: a ring
	 * by its knots' share (which [knotWeight] bounds), then an arm's knot near it by its presence and brightness, then a
	 * place round the knot's middle as its gaussian spreads it.
	 */
	fun sampleKnot(random: SeededRandom, radius: () -> Double, knotWeight: Double, out: DoubleArray) {
		val brightest = (1.0 + r.patchiness) * 1.5 * r.knotBrightness
		while (true) {
			val rho = radius()
			if (rho <= 1e-9 || random.nextDouble() * knotWeight > knotShare(rho) * ringMean(rho)) continue
			val t = ln(rho)
			val k = (random.nextDouble() * count).toInt().coerceAtMost(count - 1)
			val j = floor(t / r.knotSpacing).toLong()
			val h = Hash.of(r.seed, k.toLong(), 7L, j)
			if (unit(h) >= r.knotChance) continue
			val tj = (j + unit(Hash.mix(h))) * r.knotSpacing
			val strength = (1.0 + r.patchiness * noise(k, 1, tj / 0.18)).coerceAtLeast(0.0)
			val bright = r.knotBrightness * (0.5 + unit(Hash.mix(h + 3)))
			if (random.nextDouble() * brightest > strength * bright) continue
			// (Its middle: on its arm's crest at tj, offset round as evaluate puts it.)
			val stretch = 1.0 + 0.35 * r.patchiness * noise(k, 2, tj / 0.25)
			val centre = exp(tj)
			val phi = phase + ln(centre / inner) / tanPitch + 2.0 * PI * k / count + r.waviness * noise(k, 3, tj / 0.3) +
				0.3 * width * stretch * (unit(Hash.mix(h + 2)) - 0.5)
			val size = knotSize(centre) * (0.6 + 0.8 * unit(Hash.mix(h + 1))) * centre
			out[0] = centre * cos(phi) + size * random.gaussian()
			out[2] = centre * sin(phi) + size * random.gaussian()
			out[1] = rho
			return
		}
	}

	/**
	 * The most [modulation] gives: a crest at its strongest and narrowest with a knot of the usual brightest on it and
	 * spurs' roots (the arms apart, a little of the neighbours' tails). [modulation] is held to it, so it's a true
	 * bound (generation sizes its cells by it) without allowing for the rare strongest-arm-and-brightest-knot spot.
	 */
	val peak: Double = run {
		val strongest = 1.0 + r.patchiness
		val narrowest = 1.0 - 0.35 * r.patchiness
		val top = strongest * (1.0 / narrowest + (if (r.knotChance > 0.0) r.knotBrightness else 0.0) +
			(if (r.spurChance > 0.0) 2.0 * r.spurBrightness else 0.0))
		1.0 - contrast + contrast * 1.05 * top / baseMean
	}

	/** Smooth value noise in [−1, 1] along [x], one stream per arm [k] and [channel]. */
	private fun noise(k: Int, channel: Long, x: Double): Double {
		if (r.patchiness == 0.0 && r.waviness == 0.0) return 0.0
		val i = floor(x).toLong()
		val f = x - i
		val a = 2.0 * unit(Hash.of(r.seed, k.toLong(), channel, i)) - 1.0
		val b = 2.0 * unit(Hash.of(r.seed, k.toLong(), channel, i + 1)) - 1.0
		val e = f * f * (3.0 - 2.0 * f)
		return a + (b - a) * e
	}

	private companion object {
		/** The largest a knot may be, in ρ's (near the middle, where a fixed size would cover the arms). */
		const val MOST_KNOT = 0.05
	}

	private fun unit(h: Long): Double = (h ushr 11) * (1.0 / (1L shl 53))

	private fun smooth(from: Double, to: Double, v: Double): Double {
		val x = ((v - from) / (to - from)).coerceIn(0.0, 1.0)
		return x * x * (3.0 - 2.0 * x)
	}
}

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
