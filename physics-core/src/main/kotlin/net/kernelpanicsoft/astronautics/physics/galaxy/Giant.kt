package net.kernelpanicsoft.astronautics.physics.galaxy

import net.kernelpanicsoft.astronautics.physics.galaxy.GiantStyle.Layer
import java.util.stream.IntStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A gas or ice giant's air (docs/space.md: giants as thick air), as its [style] has it, all of its own [seed], how warm its
 * star keeps it ([temperature], K) and what [gases] it's of (its class's, by share): haze over three decks of cloud, in bands by latitude that blow past each other, an oval storm or
 * two among them, and under them murk that thickens till nothing's seen through it. Heights here are in its scale
 * heights (its pressure up by e each one down) from where it's one atmosphere, its globe's radius.
 */
class Giant(val seed: Long, val style: GiantStyle, val temperature: Double, private val gases: Map<String, Double> = PlanetClass.J.gases) {
	/** An oval storm: its middle's longitude at time 0 and latitude (radians), its half widths, how fast it goes round against the globe (radians a second), its [tint] and how far it winds its clouds. */
	class Storm(val longitude: Double, val latitude: Double, val wide: Double, val high: Double, val rate: Double, val tint: DoubleArray, val winds: Double)

	/** What its high clouds, those in its belts and its lowest look like in full light (red, green and blue). */
	val zone: DoubleArray
	val belt: DoubleArray
	val deep: DoubleArray

	/** How deep each of its three decks is, straight down. */
	val decks: DoubleArray

	/** How deep the haze over them is, and what it gives back of each colour. */
	val haze: Double
	val given: DoubleArray

	/** How deep its clear gas is to red, green and blue over one atmosphere. */
	val gas: DoubleArray

	/** What it glows with by its own heat, deep down: nothing but for the hottest. */
	val glow: DoubleArray

	/** Its fastest wind (blocks a second). */
	val gale: Double

	val storms: List<Storm>

	/** By latitude, south to north, [BANDS] of them: how open its high clouds are, how stained they are, the wind (−1 to 1, east), and how rough. */
	val bands: FloatArray

	init {
		val random = SeededRandom(Hash.of(seed, 0x61A7))
		val luck = random.nextDouble()
		val cold = style.cools.of(temperature, luck)
		fun colour(layer: Layer): DoubleArray {
			val deck = style.deck(layer)
			fun of(gas: String) = style.gases.getValue(gas).colours.getValue(layer).toDoubleArray()
			return deck.stirred.fold(of(deck.gas)) { all, stir -> mix(all, of(stir.gas), (stir.much.of(cold, luck) * plenty(stir.gas)).coerceIn(0.0, 1.0)) }
		}
		fun depth(layer: Layer): Double = style.deck(layer).let { max(it.depth.of(cold, luck) * plenty(it.gas), 0.0) }
		zone = colour(Layer.HIGH)
		belt = colour(Layer.BELTS)
		deep = colour(Layer.DEEP)
		decks = doubleArrayOf(depth(Layer.HIGH), depth(Layer.BELTS), depth(Layer.DEEP))
		haze = depth(Layer.HAZE)
		given = colour(Layer.HAZE)
		gas = style.clear.toDoubleArray()
		gale = style.winds.speed.of(random) + style.winds.cold * cold
		val hot = ((temperature - 850.0) / 1000.0).coerceIn(0.0, 1.5)
		glow = doubleArrayOf(0.050 * hot, 0.014 * hot * hot, 0.004 * hot.pow(3.0))
		bands = bands(random)
		storms = storms(random)
	}

	/** How much of [gas] there is over what its style's told for: its class's share of it over the style's. */
	private fun plenty(gas: String): Double = style.gases[gas]?.share?.let { ((gases[gas] ?: 0.0) / it).coerceAtMost(MOST) } ?: 1.0

	/** Its winds and belts: edges from pole to pole, a jet along each, east and west by turns, and between them zones and belts by turns. */
	private fun bands(random: SeededRandom): FloatArray {
		val how = style.bands; val winds = style.winds
		val each = how.wide.of(random)
		val edges = ArrayList<Double>()
		// (The zone or belt over the equator the widest.)
		val first = each * random.range(0.6, 0.8)
		var at = first
		while (at < 1.25) { edges += at; at += each * random.range(0.65, 1.3) * (1.0 - 0.25 * at) }
		edges.addAll(0, edges.map { -it * random.range(0.92, 1.08) }.reversed())
		val opens = DoubleArray(edges.size + 1) { how.belts.of(random) }
		val stains = DoubleArray(edges.size + 1) { random.nextDouble() }
		val middle = edges.size / 2
		// (Hot giants' winds are one great jet round their middles.)
		val strengths = DoubleArray(edges.size) { k ->
			val near = exp(-(edges[k] / winds.middle).pow(2))
			(if ((k + (if (k >= middle) 1 else 0) + middle) % 2 == 0) 1.0 else -winds.back) * (winds.away + (1.0 - winds.away) * near) * random.range(0.7, 1.0)
		}
		val out = FloatArray(BANDS * 4)
		for (i in 0 until BANDS) {
			val lat = ((i + 0.5) / BANDS - 0.5) * PI
			val k = edges.count { it < lat }
			fun belt(k: Int): Double = if ((k + middle) % 2 == 0) how.zones.min + (how.zones.max - how.zones.min) * stains[k] else opens[k]
			// (Soft at its edges.)
			var open = belt(k); var stain = stains[k]
			for ((edge, other) in listOf(k - 1 to k - 1, k to k + 1)) if (edge in edges.indices) {
				val far = abs(lat - edges[edge]) / (how.blended * each)
				if (far < 1.0) { val by = 0.5 * (1.0 - soft(far)); open += (belt(other) - open) * by; stain += (stains[other] - stain) * by }
			}
			val before = edges.getOrNull(k - 1) ?: -PI / 2; val after = edges.getOrNull(k) ?: (PI / 2)
			val from = strengths.getOrNull(k - 1) ?: 0.0; val to = strengths.getOrNull(k) ?: 0.0
			val wind = from + (to - from) * soft((lat - before) / (after - before))
			// (Toward the poles, no bands: all one, and rough.)
			val polar = soft((abs(lat) - how.poles) / how.fading)
			out[i * 4] = (open + (0.55 - open) * polar).toFloat()
			out[i * 4 + 1] = (stain + (0.5 - stain) * polar).toFloat()
			out[i * 4 + 2] = (wind * cos(lat)).toFloat()
			out[i * 4 + 3] = (style.turbulence.rough + (1.0 - style.turbulence.rough) * max(polar, abs(to - from) * 0.6).coerceAtMost(1.0)).toFloat()
		}
		return out
	}

	private fun storms(random: SeededRandom): List<Storm> {
		val out = ArrayList<Storm>()
		val how = style.storms
		fun shade(of: GiantStyle.Shade): DoubleArray = of.given?.toDoubleArray() ?: when (of.layer) { Layer.BELTS -> belt; Layer.DEEP -> deep; Layer.HAZE -> given; else -> zone }
		val count = how.least + random.nextInt(how.most - how.least + 1)
		var side = if (random.chance(0.6)) -1.0 else 1.0
		for (n in 0 until minOf(count, STORMS)) {
			val great = if (n == 0) 1.0 else how.lesser.of(random)
			val wide = how.wide.of(random) * great
			val tint = (if (n == 0) how.great else how.others).let { mix(shade(it.from), shade(it.into), it.much.of(random)) }
			val lat = side * how.latitude.of(random)
			out += Storm(random.range(0.0, 2.0 * PI), lat, wide, wide * how.tall.of(random), random.range(-1.0, 1.0) * 2.0e-6, tint, -side * how.winding.of(random))
			side = -side
		}
		return out
	}

	/** [of] the four that [bands] has, at latitude [lat]. */
	fun band(lat: Double, of: Int): Double {
		val at = ((lat / PI + 0.5) * BANDS - 0.5).coerceIn(0.0, BANDS - 1.0)
		val i = at.toInt().coerceAtMost(BANDS - 2); val f = at - i
		return bands[i * 4 + of] * (1.0 - f) + bands[(i + 1) * 4 + of] * f
	}

	/**
	 * How its winds have curled its clouds, all round it ([wide] by half that; longitude across, north at the top), four to
	 * a place: how far north or south (radians) what's there has come from, its streaks (−1 to 1), finer ones, and 0. Each
	 * place followed back along the jets and the eddies between them. Many threads'.
	 */
	fun swirls(wide: Int): FloatArray {
		val high = wide / 2
		val curl = style.turbulence.curl; val shear = style.turbulence.shear
		// (The winds there, on a coarser grid: east and north, radians a step.)
		val gw = 512; val gh = 256
		val push = FloatArray(gw * gh)
		eachRow(gh) { j ->
			val lat = (0.5 - (j + 0.5) / gh) * PI
			val rough = band(lat, 3)
			for (i in 0 until gw) {
				val lon = 2.0 * PI * i / gw
				val x = cos(lat) * cos(lon); val y = sin(lat); val z = -cos(lat) * sin(lon)
				val where = 0.5 + 0.8 * noise(x * 3.0, y * 5.0, z * 3.0, 11)
				push[j * gw + i] = ((noise(x * 9.0, y * 13.0, z * 9.0, 12) / 11.0 + 0.8 * noise(x * 21.0, y * 27.0, z * 21.0, 13) / 24.0) * rough * where.coerceIn(0.15, 1.2) * curl).toFloat()
			}
		}
		val east = FloatArray(gw * gh); val north = FloatArray(gw * gh)
		for (j in 0 until gh) {
			val lat = (0.5 - (j + 0.5) / gh) * PI
			val c = max(cos(lat), 0.08)
			val fade = soft((PI / 2 - abs(lat)) / 0.15)
			for (i in 0 until gw) {
				fun at(i: Int, j: Int) = push[j.coerceIn(0, gh - 1) * gw + Math.floorMod(i, gw)].toDouble()
				east[j * gw + i] = ((fade * (at(i, j + 1) - at(i, j - 1)) / (2.0 * PI / gh) + band(lat, 2) * shear) / STEPS / c).toFloat()
				north[j * gw + i] = (fade * (at(i + 1, j) - at(i - 1, j)) / (4.0 * PI / gw) / c / STEPS).toFloat()
			}
		}
		val out = FloatArray(wide * high * 4)
		val long = style.turbulence.fine
		eachRow(high) { j ->
			val lat = (0.5 - (j + 0.5) / high) * PI
			for (i in 0 until wide) {
				var u = (i + 0.5) / wide * gw
				var v = (j + 0.5) / high * gh - 0.5
				repeat(STEPS) {
					val a = floor(u); val b = floor(v).coerceIn(0.0, gh - 2.0)
					val fu = u - a; val fv = (v - b).coerceIn(0.0, 1.0)
					val i0 = Math.floorMod(a.toInt(), gw); val i1 = (i0 + 1) % gw; val r0 = b.toInt() * gw; val r1 = r0 + gw
					fun of(g: FloatArray) = (g[r0 + i0] * (1 - fu) + g[r0 + i1] * fu) * (1 - fv) + (g[r1 + i0] * (1 - fu) + g[r1 + i1] * fu) * fv
					val e = of(east); val n = of(north)
					u -= e * gw / (2.0 * PI)
					v = (v + n * gh / PI).coerceIn(0.0, gh - 1.0)
				}
				val from = (0.5 - (v + 0.5) / gh) * PI
				val lon = 2.0 * PI * u / gw
				val x = cos(from) * cos(lon); val y = sin(from); val z = -cos(from) * sin(lon)
				// (Drawn out along the bands.)
				val k = (j * wide + i) * 4
				out[k] = (from - lat).toFloat()
				out[k + 1] = ((0.6 * noise(x * 7.0, y * 60.0 * long, z * 7.0, 21) + 0.4 * noise(x * 18.0, y * 130.0 * long, z * 18.0, 22)) * 1.6).coerceIn(-1.0, 1.0).toFloat()
				out[k + 2] = ((0.6 * noise(x * 50.0, y * 150.0 * long, z * 50.0, 23) + 0.4 * noise(x * 110.0, y * 260.0 * long, z * 110.0, 24)) * 1.6).coerceIn(-1.0, 1.0).toFloat()
			}
		}
		return out
	}

	private inline fun eachRow(rows: Int, crossinline row: (Int) -> Unit) = IntStream.range(0, rows).parallel().forEach { row(it) }

	/** Smooth noise, −1 to 1, its lattice [of] its own. */
	private fun noise(x: Double, y: Double, z: Double, of: Int): Double {
		val xi = floor(x).toInt(); val yi = floor(y).toInt(); val zi = floor(z).toInt()
		val u = soft(x - xi); val v = soft(y - yi); val w = soft(z - zi)
		val own = seed.toInt() xor (seed ushr 32).toInt()
		fun h(a: Int, b: Int, c: Int): Double {
			var n = a * 374761393 + b * 668265263 + c * 1274126177 + (own + of) * 1442695041
			n = (n xor (n ushr 13)) * 1274126177
			return ((n xor (n ushr 16)) and 0xFFFF) / 32767.5 - 1.0
		}
		fun lerp(a: Double, b: Double, t: Double) = a + (b - a) * t
		return lerp(
			lerp(lerp(h(xi, yi, zi), h(xi + 1, yi, zi), u), lerp(h(xi, yi + 1, zi), h(xi + 1, yi + 1, zi), u), v),
			lerp(lerp(h(xi, yi, zi + 1), h(xi + 1, yi, zi + 1), u), lerp(h(xi, yi + 1, zi + 1), h(xi + 1, yi + 1, zi + 1), u), v), w)
	}

	/**
	 * The colour (red, green and blue, 0 to 1 as on the screen) of the air about a place [height] up with its star at a
	 * cosine [m] from straight up, taken [exposure] bright: what things there fade into.
	 */
	fun about(height: Double, m: Double, exposure: Double): DoubleArray {
		val own = if (height > MIDDLES[0]) mix(zone, belt, 0.5) else if (height > MIDDLES[2]) mix(belt, zone, 0.3) else mix(deep, belt, 0.4)
		val light = DoubleArray(3) { c ->
			val lost = over(height, c) / sqrt(max(m, 0.0).pow(2) + 0.02)
			val day = 1.0 / (1.0 + exp(-20.0 * (m + 0.05)))
			own[c] * day * (exp(-lost) + exp(-0.35 * lost) + 1.2 * exp(-0.1 * lost)) / (4.0 * PI) + glow[c]
		}
		// (As the shader has it: by its brightest colour, the rest in their shares to it.)
		val bright = max(light.max(), 1.0e-6)
		val seen = 1.0 - exp(-(bright * exposure).pow(1.55))
		return DoubleArray(3) { ((light[it] / bright).pow(1.55) * seen).pow(1.0 / 2.2) }
	}

	/** How much of its star's light (red, green and blue) comes straight to a place [height] up, the star at a cosine [m] from straight up there: the rest's scattered on its way, or past the giant's edge. */
	fun straight(height: Double, m: Double): DoubleArray {
		val day = 1.0 / (1.0 + exp(-20.0 * (m + 0.05)))
		return DoubleArray(3) { exp(-over(height, it) / sqrt(max(m, 0.0).pow(2) + 0.02)) * day }
	}

	/** How deep all that's over [height] is to colour [c], straight up. */
	private fun over(height: Double, c: Int): Double {
		var sum = gas[c] * exp(-height) + haze * exp(-height / HAZE_SCALE) + 0.5 * MURK * exp(-2.0 * height)
		for (k in 0..2) sum += decks[k] * (if (k == 0) 0.4 else 1.0) / (1.0 + exp(SHARP * (height - MIDDLES[k])))
		return sum
	}

	/** How much is lost to each scale height gone through at [height]: how thick the air is to see through. */
	fun thickness(height: Double): Double {
		var sum = gas[1] * exp(-height) + MURK * exp(-2.0 * height)
		for (k in 0..2) (1.0 / (1.0 + exp(SHARP * (height - MIDDLES[k])))).let { sum += decks[k] * (if (k == 0) 0.4 else 1.0) * SHARP * it * (1.0 - it) }
		return sum
	}

	/** How it looks as a point of light (0xRRGGBB). */
	val plain: Int get() {
		val c = mix(zone, belt, 0.4)
		return c.fold(0) { all, v -> (all shl 8) or (v.pow(1.0 / 2.2) * 255.0).toInt().coerceIn(0, 255) }
	}

	companion object {
		/** How many latitudes [bands] has, and how many storms there may be. */
		const val BANDS = 512
		const val STORMS = 3

		/** How high the middle of each deck lies, and how sharp its top and bottom are. */
		val MIDDLES = doubleArrayOf(0.3, -1.2, -2.8)
		const val SHARP = 6.0

		/** How the haze over the decks thins with height. */
		const val HAZE_SCALE = 1.4

		/** How much its murk hides, at one atmosphere, in a scale height: as the square of the pressure. */
		const val MURK = 0.03

		private const val STEPS = 40

		/** No more than this many times as much of a gas as its style's told for is reckoned with. */
		private const val MOST = 4.0

		/** Its pressure (atmospheres) [height] scale heights over where it's one. */
		fun pressure(height: Double): Double = exp(-height.coerceIn(-DEEPEST, 700.0))

		/** No thicker is reckoned with than this many scale heights down. */
		private const val DEEPEST = 12.0

		private fun mix(a: DoubleArray, b: DoubleArray, t: Double) = DoubleArray(3) { a[it] + (b[it] - a[it]) * t }
		private fun soft(t: Double): Double = t.coerceIn(0.0, 1.0).let { it * it * (3.0 - 2.0 * it) }
	}
}
