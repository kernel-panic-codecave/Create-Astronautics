package net.kernelpanicsoft.astronautics.physics.galaxy

import net.kernelpanicsoft.astronautics.physics.toRadians
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A planet's weather (docs/space.md: weather by region): how much cloud, rain and thunder there is at a place on it at a
 * time, a pure function of its [seed], so a server and its clients, the ground and the globe from orbit all have the
 * same without a word sent. Wide systems, seen from space, and showers in them that pass over a place in minutes, both
 * carried by the winds of their latitudes: west in the tropics and by the poles, east between. Noise over the globe
 * itself, so there's no seam in it, each pattern fading into the next as time goes on.
 *
 * [round] is how far round the planet is at its equator (blocks), [climate] how wet it is.
 */
class WeatherField(private val seed: Long, private val round: Double, val climate: Climate) {
	/** The share of the time it rains, over all the planet ([rain]), the share of that it thunders ([storms]), and how much of the sky's cloud ([cloud]). */
	data class Climate(val rain: Double, val storms: Double, val cloud: Double) {
		companion object {
			/** The game's own: a quarter of an hour's rain in an hour and a half, a tenth of it thunder. */
			val EARTH = Climate(0.16, 0.1, 0.55)
			val NONE = Climate(0.0, 0.0, 0.0)
		}
	}

	/** The weather at a place, each 0 to 1: the sky covered by [cloud], [rain] and [thunder] as the game has their levels (raining over 0.2, thundering over 0.9). */
	data class State(val cloud: Double, val rain: Double, val thunder: Double) {
		companion object {
			val CLEAR = State(0.0, 0.0, 0.0)
		}
	}

	private val radius = round / (2.0 * PI)
	private val systems = Pattern(1L, minOf(SYSTEMS, round / 8.0), SYSTEMS_LAST)
	private val showers = Pattern(2L, minOf(SHOWERS, round / 16.0), SHOWERS_LAST)
	private val finer = Pattern(3L, minOf(SHOWERS, round / 16.0) / 2.0, SHOWERS_LAST / 2.0)
	private val unrest = Pattern(4L, minOf(UNREST, round / 12.0), SYSTEMS_LAST / 4.0)

	/** How high the noise is where it begins to rain, to cloud over, and to storm. */
	private val rains = above(climate.rain)
	private val clouds = above(climate.cloud)
	private val storms = above(climate.storms / HEAVY)

	/** The weather at [latitude] and [longitude] (radians, north and east) at play time [t] (seconds). */
	fun at(latitude: Double, longitude: Double, t: Double): State {
		if (climate.rain <= 0.0 && climate.cloud <= 0.0) return State.CLEAR
		val wet = REGION * sample(systems, latitude, longitude, t) +
			SHOWER * (sample(showers, latitude, longitude, t) + 0.5 * sample(finer, latitude, longitude, t)) / FINER + wetness(latitude)
		val rain = if (climate.rain <= 0.0) 0.0 else smooth((wet - rains) / GATHERS + 0.29)
		val cloud = if (climate.cloud <= 0.0) 0.0 else if (climate.cloud >= 1.0) 1.0 else smooth(wet - clouds + 0.5)
		val thunder = if (climate.storms <= 0.0 || wet < rains + GATHERS * 0.7) 0.0
			else smooth((sample(unrest, latitude, longitude, t) + STORMY * cos(2.0 * latitude) - storms) / GATHERS + 0.8)
		return State(maxOf(cloud, rain), rain, thunder)
	}

	/** One of the noises: [size] blocks to a cell of it, each pattern lasting about [lasts] seconds. */
	private inner class Pattern(val kind: Long, size: Double, val lasts: Double) {
		val cells = radius / size
	}

	/** [pattern] there and then, spread about zero by one: its winds' (two latitudes' winds' between them), one pattern of it going as the next comes. */
	private fun sample(pattern: Pattern, latitude: Double, longitude: Double, t: Double): Double {
		val north = abs(latitude)
		val first = if (north < WINDS[0]) 0 else if (north < WINDS[1]) 1 else 2
		// (Within [MEET] of where two winds meet, of both.)
		val edge = if (first == 0 || first == 1 && north > 0.5 * (WINDS[0] + WINDS[1])) minOf(first, 1) else first - 1
		val over = 0.5 + 0.5 * (north - WINDS[edge]) / MEET
		if (over <= 0.0 || over >= 1.0) return wind(pattern, first, latitude, longitude, t)
		return mix(wind(pattern, edge, latitude, longitude, t), wind(pattern, edge + 1, latitude, longitude, t), over)
	}

	private fun wind(pattern: Pattern, wind: Int, latitude: Double, longitude: Double, t: Double): Double {
		val turned = longitude - (t * SPEEDS[wind] / (radius * cos(MIDDLES[wind]))).mod(2.0 * PI)
		val x = cos(latitude) * cos(turned) * pattern.cells
		val y = sin(latitude) * pattern.cells
		val z = cos(latitude) * sin(turned) * pattern.cells
		val since = t / pattern.lasts
		val age = floor(since)
		fun of(age: Double) = noise(Hash.of(seed, pattern.kind, if (latitude < 0.0) -1L - wind else wind.toLong(), age.toLong()), x, y, z) / SPREAD
		return mix(of(age), of(age + 1.0), since - age)
	}

	companion object {
		/** How far across a system, a shower and a stormy stretch are (blocks to a cell of their noise; less on a planet too small for them). */
		private const val SYSTEMS = 700_000.0
		private const val SHOWERS = 24_000.0
		private const val UNREST = 60_000.0

		/** How long a system and a shower last (seconds of play). */
		private const val SYSTEMS_LAST = 30_000.0
		private const val SHOWERS_LAST = 10_000.0

		/** How much of the wet is its region's and how much its shower's (their squares sum to 1), and the two showers' noises' spread together. */
		private const val REGION = 0.6
		private const val SHOWER = 0.8
		private val FINER = sqrt(1.25)

		/** How much wetter it gets while the rain comes on, or the thunder. */
		private const val GATHERS = 0.3

		/** How much of a storm's unrest finds rain heavy enough for its thunder (measured: WeatherFieldTest). */
		private const val HEAVY = 1.1

		/** How much more storms like the tropics than the poles. */
		private const val STORMY = 0.2

		/** The latitudes where the winds change (radians), half how far they mix over, how fast each blows (blocks a second, east), and the latitude that's true at. */
		private val WINDS = doubleArrayOf(toRadians(30.0), toRadians(60.0))
		private val MEET = toRadians(5.0)
		private val SPEEDS = doubleArrayOf(-10.0, 14.0, -8.0)
		private val MIDDLES = doubleArrayOf(0.0, toRadians(45.0), toRadians(70.0))

		/** How wet each latitude is, every 15 degrees from the equator: the tropics' rains, the dry belts, the middle latitudes', the poles'. */
		private val WETNESS = doubleArrayOf(0.4, 0.0, -0.35, 0.1, 0.25, 0.0, -0.3)

		/** The noise's own spread (its standard deviation, measured: WeatherFieldTest). */
		internal const val SPREAD = 0.27

		private fun wetness(latitude: Double): Double {
			val at = (abs(latitude) / toRadians(15.0)).coerceIn(0.0, WETNESS.size - 1.001)
			val i = at.toInt()
			return WETNESS[i] + (WETNESS[i + 1] - WETNESS[i]) * (at - i)
		}

		private fun smooth(x: Double): Double = x.coerceIn(0.0, 1.0).let { it * it * (3.0 - 2.0 * it) }

		/** From [a] to [b], [t] of the way, both noises spread by one: and so all the way between. */
		private fun mix(a: Double, b: Double, t: Double): Double {
			val s = smooth(t)
			return (a * (1.0 - s) + b * s) / sqrt((1.0 - s) * (1.0 - s) + s * s)
		}

		/** What a normal number is over [share] of the time (Abramowitz and Stegun 26.2.23, to a few thousandths). */
		private fun above(share: Double): Double {
			if (share <= 0.0) return Double.POSITIVE_INFINITY
			if (share >= 1.0) return Double.NEGATIVE_INFINITY
			if (share > 0.5) return -above(1.0 - share)
			val t = sqrt(-2.0 * ln(share))
			return t - (2.515517 + t * (0.802853 + t * 0.010328)) / (1.0 + t * (1.432788 + t * (0.189269 + t * 0.001308)))
		}

		/** Gradient noise at ([x], [y], [z]), a gradient from [seed] at each corner of its unit cell. */
		internal fun noise(seed: Long, x: Double, y: Double, z: Double): Double {
			val i = floor(x); val j = floor(y); val k = floor(z)
			val u = x - i; val v = y - j; val w = z - k
			val a = i.toLong(); val b = j.toLong(); val c = k.toLong()
			fun corner(p: Int, q: Int, r: Int): Double {
				val h = Hash.mix(seed xor (a + p) * 0x1F123BB5159A55E5L xor (b + q) * 0x5851F42D4C957F2DL xor (c + r) * 0x2545F4914F6CDD1DL).toInt()
				val dx = u - p; val dy = v - q; val dz = w - r
				// (To the middle of one of the cube's twelve edges.)
				val m = if (h and 1 == 0) 1.0 else -1.0
				val n = if (h and 2 == 0) 1.0 else -1.0
				return when ((h ushr 2 and 0xFFFF) % 3) {
					0 -> m * dx + n * dy
					1 -> m * dx + n * dz
					else -> m * dy + n * dz
				}
			}
			fun fade(s: Double) = s * s * s * (s * (s * 6.0 - 15.0) + 10.0)
			fun lerp(s: Double, p: Double, q: Double) = p + s * (q - p)
			val fu = fade(u); val fv = fade(v)
			return lerp(fade(w),
				lerp(fv, lerp(fu, corner(0, 0, 0), corner(1, 0, 0)), lerp(fu, corner(0, 1, 0), corner(1, 1, 0))),
				lerp(fv, lerp(fu, corner(0, 0, 1), corner(1, 0, 1)), lerp(fu, corner(0, 1, 1), corner(1, 1, 1))))
		}
	}
}
