package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.galaxy.CloudField
import net.kernelpanicsoft.astronautics.physics.galaxy.CloudField.Layer
import net.kernelpanicsoft.astronautics.physics.galaxy.WeatherField.State
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A planet's clouds (CloudField): as much of the sky as its weather has, over all that rains, taller in storms, with no seam round the map. */
class CloudFieldTest {
	private val clouds = CloudField(42L, 8_000_000.0, 4_000_000.0)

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

	@Test
	fun quick() {
		val start = System.nanoTime()
		var sum = 0.0
		for (i in 0L until 500L) for (j in 0L until 500L) sum += clouds.thick(Layer.LOW, i, j, State(0.5, 0.0, 0.0))
		println("Clouds: ${(System.nanoTime() - start) / 250_000} ns a cell ($sum)")
		repeat(3) {
			val then = System.nanoTime()
			clouds.patterns(LongArray(6) { k -> k * 1000L + it }, 4L, 512)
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
