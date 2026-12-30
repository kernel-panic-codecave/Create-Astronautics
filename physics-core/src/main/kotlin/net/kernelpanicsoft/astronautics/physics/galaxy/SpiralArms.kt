package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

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

	/** How far stars are being born at (ρ, φ): the arms' knots. */
	fun births(rho: Double, phi: Double): Double {
		val out = DoubleArray(2)
		evaluate(rho, phi, out, knots = true)
		return out[1]
	}

	/**
	 * The gas's factor at (ρ, φ), about 1 on average: a dark lane down each arm's inner edge, where gas falling into
	 * the arm piles up, more about its crest, and feathers off the lane across the arm, where its spurs leave it. The
	 * arms' own strength and wandering, so the lanes break off and bend as they do. Swept nearly clear inside a
	 * [hollow] start.
	 */
	fun lanes(rho: Double, phi: Double): Double {
		if (count <= 0 || contrast <= 0.0 || rho <= 1e-9) return 1.0
		val fade = onset(rho)
		val t = ln(rho)
		val along = ln(rho / inner) / tanPitch
		var sum = 0.0
		if (fade > 0.0) for (k in 0 until count) {
			val strength = (1.0 + r.patchiness * noise(k, 1, t / 0.18)).coerceAtLeast(0.0)
			val w = width * (1.0 + 0.35 * r.patchiness * noise(k, 2, t / 0.25))
			var d = phi - phase - along - 2.0 * PI * k / count - r.waviness * noise(k, 3, t / 0.3)
			d -= 2.0 * PI * floor((d + PI) / (2.0 * PI))
			val lane = (d - LANE_AT * w) / (LANE_WIDTH * w)
			val crest = d / (1.3 * w)
			sum += (0.35 + 0.65 * strength) * (LANE * exp(-0.5 * lane * lane) + 0.5 * exp(-0.5 * crest * crest))
			if (r.spurChance > 0.0) {
				val last = floor(t / r.spurSpacing).toLong()
				val first = floor((t - r.spurLength) / r.spurSpacing).toLong()
				for (j in first..last) {
					val h = Hash.of(r.seed, k.toLong(), 11L, j)
					if (unit(h) >= r.spurChance) continue
					val tj = (j + unit(Hash.mix(h))) * r.spurSpacing
					val u = (t - tj) / (r.spurLength * (0.5 + unit(Hash.mix(h + 1))))
					if (u < 0.0 || u > 1.0) continue
					val offset = (d - LANE_AT * w - (t - tj) * spurSlope) / (LANE_WIDTH * w)
					sum += FEATHER * strength * (1.0 - u) * exp(-0.5 * offset * offset)
				}
			}
		}
		val between = BETWEEN * (1.0 - hollow * (1.0 - fade))
		return between + contrast * fade * sum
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

		/** Where an arm's dark lane lies off its crest, how wide it is (both in the arm's widths), how thick beside the gas about the crest, and its feathers beside that. */
		const val LANE_AT = 0.85
		const val LANE_WIDTH = 0.26
		const val LANE = 5.0
		const val FEATHER = 3.0

		/** How much gas is between the arms. */
		const val BETWEEN = 0.12
	}

	private fun unit(h: Long): Double = (h ushr 11) * (1.0 / (1L shl 53))

	private fun smooth(from: Double, to: Double, v: Double): Double {
		val x = ((v - from) / (to - from)).coerceIn(0.0, 1.0)
		return x * x * (3.0 - 2.0 * x)
	}
}
