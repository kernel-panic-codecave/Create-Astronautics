package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.galaxy.CloudDrift
import net.kernelpanicsoft.astronautics.physics.galaxy.CloudField
import net.kernelpanicsoft.astronautics.physics.galaxy.CloudField.Layer
import net.kernelpanicsoft.astronautics.physics.galaxy.WindField
import net.kernelpanicsoft.astronautics.physics.galaxy.WeatherField.State
import java.awt.image.BufferedImage
import java.io.File
import java.util.Random
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A planet's clouds (CloudField): as much of the sky as its weather has, over all that rains, taller in storms, with no seam round the map. */
class CloudFieldTest {
	private val clouds = CloudField(42L, 8_000_000.0, 4_000_000.0)

	/** The same, carried by winds over a plain map of the globe, its equator across the middle. */
	private val drift = CloudDrift(8_000_000.0, 4_000_000.0, WindField(42L)) { x, z -> -z / 4_000_000.0 * PI to x / 4_000_000.0 * PI }
	private val blown = CloudField(42L, 8_000_000.0, 4_000_000.0, drift)

	/** The share of [layer]'s cells with cloud in weather [state], and their mean thickness, over cells spread wide. */
	private fun over(layer: Layer, state: State): Pair<Double, Double> {
		var some = 0
		var sum = 0.0
		for (a in 0 until 400) for (b in 0 until 400) {
			val t = clouds.thick(layer, a * 331L, b * 337L, state)
			if (t > 0.0) { some++; sum += t }
		}
		return some / 160_000.0 to if (some == 0) 0.0 else sum / some
	}

	@Test
	fun coversAsMuchAsTheWeatherHas() {
		for (cloud in listOf(0.0, 0.1, 0.3, 0.5, 0.7, 0.9, 1.0)) {
			val found = Layer.entries.map { over(it, State(cloud, 0.0, 0.0)) }
			println("Clouds: weather's $cloud: ${Layer.entries.zip(found).joinToString { (l, f) -> "$l ${"%.3f".format(f.first)} (${"%.1f".format(f.second)} thick)" }}")
			for ((layer, f) in Layer.entries.zip(found)) assertTrue(abs(f.first - cloud * layer.share) < 0.06, "$layer at $cloud covers ${f.first}")
		}
	}

	@Test
	fun rainIsUnderCloudAndStormsAreTall() {
		val fair = over(Layer.LOW, State(0.5, 0.0, 0.0))
		val rain = over(Layer.LOW, State(1.0, 1.0, 0.0))
		val storm = over(Layer.LOW, State(1.0, 1.0, 1.0))
		println("Clouds: fair $fair, rain $rain, storm $storm")
		assertEquals(1.0, rain.first)
		assertTrue(rain.second > 1.5 * fair.second && storm.second > 5 * rain.second)
		val tallest = (0 until 200_000).maxOf { clouds.thick(Layer.LOW, it * 3L, it * 7L, State(1.0, 1.0, 1.0)) }
		assertTrue(Layer.LOW.base + tallest > Layer.MIDDLE.base, "a storm's top at ${Layer.LOW.base + tallest}")
	}

	@Test
	fun noSeamRoundTheMap() {
		val state = State(0.5, 0.2, 0.0)
		for (layer in Layer.entries) {
			for (k in 0L until 2000L) {
				assertEquals(clouds.thick(layer, k, k * 5, state), clouds.thick(layer, k + clouds.across, k * 5 - clouds.down, state))
			}
			// (Neighbours over the edge differ no more often than neighbours anywhere.)
			fun changes(i: Long) = (0L until 20_000L).count { (clouds.thick(layer, i, it, state) > 0.0) != (clouds.thick(layer, i + 1, it, state) > 0.0) }
			val edge = changes(clouds.across - 1); val inside = changes(1003)
			assertTrue(edge < 1.6 * inside + 200, "$layer: $edge changes over the edge, $inside inside")
		}
	}

	/** Still as much of the sky as there should be, all through a round as one pattern gives way to the next. */
	@Test
	fun coversAsMuchWhileItsBlown() {
		for (t in listOf(0.0, 450.0, 900.0, 1350.0, 1.0e6)) for (layer in Layer.entries) for (cover in listOf(0.2, 0.5)) {
			var some = 0
			for (a in 0 until 300) for (b in 0 until 300) if (blown.at(layer, a * 1731.0, b * 837.0, t) > 1.0 - cover) some++
			assertTrue(abs(some / 90_000.0 - cover) < 0.03, "$layer at $t: ${some / 90_000.0} for $cover")
		}
	}

	/** Clouds go the way the wind there blows and as fast, as much as their layer does: a while later, found that far on, not where they were. */
	@Test
	fun goesWithItsWind() {
		val random = Random(4)
		val speed = DoubleArray(6)
		for (layer in Layer.entries) {
			var on = 0.0; var still = 0.0; var fastest = 0.0; var n = 0
			repeat(4000) {
				val x = (random.nextDouble() - 0.5) * 8.0e6; val z = (random.nextDouble() - 0.5) * 3.0e6
				val t = random.nextDouble() * 1.0e5
				val a = x / blown.cellX + blown.across / 2; val b = z / blown.cellZ + blown.down / 2
				blown.blown(x, z, t, speed)
				val east = speed[2 * layer.ordinal] * 60.0; val south = speed[2 * layer.ordinal + 1] * 60.0
				fastest = maxOf(fastest, sqrt(east * east + south * south) / 60.0 * blown.cellX)
				if (sqrt(east * east + south * south) < 16.0) return@repeat
				val was = blown.at(layer, a, b, t)
				on += abs(blown.at(layer, a + east, b + south, t + 60.0) - was); still += abs(blown.at(layer, a, b, t + 60.0) - was); n++
			}
			println("Clouds: $layer a minute on: ${on / n} off with the wind, ${still / n} where they were ($n places), at most $fastest blocks a second")
			assertTrue(n > 100 && on < 0.35 * still, "$layer: ${on / n} and ${still / n}")
			assertTrue(fastest in 5.0..80.0, "$layer goes $fastest")
		}
	}

	/** Nothing leaps as a round ends and another begins. */
	@Test
	fun roundsRunOn() {
		val turn = 40 * CloudDrift.LASTS / 2
		var most = 0.0
		for (k in 0 until 5000) most = maxOf(most, abs(blown.at(Layer.LOW, k * 1331.0 + 0.5, k * 77.0 + 0.5, turn + 1.0e-3) - blown.at(Layer.LOW, k * 1331.0 + 0.5, k * 77.0 + 0.5, turn - 1.0e-3)))
		assertTrue(most < 1.0e-3, "$most from one moment to the next")
	}

	@Test
	fun quick() {
		val start = System.nanoTime()
		var sum = 0.0
		for (i in 0L until 500L) for (j in 0L until 500L) sum += clouds.thick(Layer.LOW, i, j, State(0.5, 0.0, 0.0))
		println("Clouds: ${(System.nanoTime() - start) / 250_000} ns a cell ($sum)")
		repeat(3) {
			val then = System.nanoTime()
			blown.patterns(DoubleArray(6) { k -> k * 1000.0 + it }, 4L, 512, 1.0e5)
			println("Clouds: a square of every layer's in ${(System.nanoTime() - then) / 1_000_000} ms")
		}
	}

	/** What each layer looks like from over it (ASTRONAUTICS_SKIES, a folder): fair, cloudy and stormy, a pixel four cells. */
	@Test
	fun pictures() {
		val folder = System.getenv("ASTRONAUTICS_SKIES")?.let(::File) ?: return
		folder.mkdirs()
		for ((name, state) in listOf("fair" to State(0.3, 0.0, 0.0), "cloudy" to State(0.6, 0.0, 0.0), "storm" to State(1.0, 1.0, 1.0))) for (layer in Layer.entries) {
			val image = BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB)
			for (y in 0 until 300) for (x in 0 until 400) {
				val t = clouds.thick(layer, x * 4L, y * 4L, state)
				val v = if (t <= 0.0) 0 else (110 + 145 * minOf(t / (if (state.thunder > 0) 1300.0 else 40.0), 1.0)).toInt()
				image.setRGB(x, y, if (t <= 0.0) 0x5080C0 else (v shl 16) or (v shl 8) or v)
			}
			ImageIO.write(image, "png", File(folder, "cloud_${name}_${layer.ordinal}_$layer.png"))
		}
	}
}
