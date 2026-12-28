package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.galaxy.Atmosphere
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertTrue

/** A planet's air (Atmosphere): blue by day, red round a low star, dark at night, black from over it; the globe's rim from orbit. */
class AtmosphereTest {
	private val earth = Atmosphere(1_273_240.0, 2600.0, 1.0, 1.0)

	private fun at(view: FloatArray, round: Double, high: Double): FloatArray {
		val i = (round * (Atmosphere.WIDE - 1)).toInt(); val j = (high * (Atmosphere.HIGH - 1)).toInt()
		return view.copyOfRange((j * Atmosphere.WIDE + i) * 4, (j * Atmosphere.WIDE + i) * 4 + 4)
	}

	@Test
	fun blueByDayRedAtDusk() {
		earth.view(80.0, 0.5)
		val start = System.nanoTime()
		val noon = earth.view(80.0, 1.2)
		println("Atmosphere: a view in ${(System.nanoTime() - start) / 1.0e6} ms; noon overhead ${at(noon, 0.5, 0.9).toList()}, low ${at(noon, 0.5, 0.1).toList()}")
		assertTrue(noon.all { it.isFinite() && it >= 0f })
		at(noon, 0.5, 0.9).let { assertTrue(it[2] > 2 * it[0] && it[3] > 0.7f) }
		val dusk = earth.view(80.0, 0.01)
		println("Atmosphere: dusk towards the Sun ${at(dusk, 0.0, 0.1).toList()}, away ${at(dusk, 1.0, 0.5).toList()}, overhead ${at(dusk, 0.5, 0.95).toList()}")
		at(dusk, 0.0, 0.1).let { assertTrue(it[0] > it[2]) }
		val night = earth.view(80.0, -0.6)
		println("Atmosphere: night ${at(night, 0.5, 0.5).toList()}")
		assertTrue(at(night, 0.5, 0.5)[2] < 0.001f)
		val orbit = earth.view(200_000.0, 0.8)
		assertTrue(at(orbit, 0.5, 0.9).let { it[2] == 0f && it[3] == 1f }, "black over the air")
		assertTrue(at(orbit, 0.5, 0.05).let { it[2] > 0.0f }, "a rim")
	}

	/** What it looks like, where it's asked for (ASTRONAUTICS_SKIES, a folder): each view as a strip, towards the Sun in the middle, a bright picture's levels. */
	@Test
	fun pictures() {
		val folder = System.getenv("ASTRONAUTICS_SKIES")?.let(::File) ?: return
		folder.mkdirs()
		val mars = Atmosphere(670_000.0, 1900.0, 0.05, 6.0, 1.0, 0xFFAD61)
		for ((name, air, height, sun) in listOf(
			Look("1_noon", earth, 80.0, 60.0), Look("2_afternoon", earth, 80.0, 20.0), Look("3_low", earth, 80.0, 5.0), Look("4_sunset", earth, 80.0, 0.0), Look("5_dusk", earth, 80.0, -4.0),
			Look("6_late", earth, 80.0, -9.0), Look("7_high_10k", earth, 10_000.0, 40.0), Look("8_edge_31k", earth, 31_000.0, 40.0), Look("9_mars_noon", mars, 80.0, 60.0), Look("9_mars_sunset", mars, 80.0, 1.0))) {
			val view = air.view(height, toRadians(sun))
			val level = air.horizon(height)
			// (As SurfaceSky's: eyes open to the dusk.)
			fun smooth(x: Double) = x.coerceIn(0.0, 1.0).let { it * it * (3 - 2 * it) }
			val high = toRadians(sun)
			val exposure = EXPOSURE * (1 + 2 * smooth(0.5 - high / 0.35)) * 25.0.pow(smooth((-0.01 - high) / 0.22))
			val w = 480; val h = 270
			val image = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
			for (y in 0 until h) for (x in 0 until w) {
				val round = abs(x / (w - 1.0) * 2 - 1)
				val e = PI / 2 * (1 - y / (h * 0.9)) + level * 0
				val s = if (e < level) 0.0 else ((e - level) / (PI / 2 - level)).pow(0.5)
				val i = round * (Atmosphere.WIDE - 1); val j = s * (Atmosphere.HIGH - 1)
				val i0 = i.toInt().coerceAtMost(Atmosphere.WIDE - 2); val j0 = j.toInt().coerceAtMost(Atmosphere.HIGH - 2)
				fun c(p: Int): Int {
					fun v(a: Int, b: Int) = view[(b * Atmosphere.WIDE + a) * 4 + p].toDouble()
					val l = (v(i0, j0) * (1 - i + i0) + v(i0 + 1, j0) * (i - i0)) * (1 - j + j0) + (v(i0, j0 + 1) * (1 - i + i0) + v(i0 + 1, j0 + 1) * (i - i0)) * (j - j0)
					return ((1 - exp(-l * exposure)).pow(1 / 2.2) * 255).toInt().coerceIn(0, 255)
				}
				image.setRGB(x, y, (c(0) shl 16) or (c(1) shl 8) or c(2))
			}
			ImageIO.write(image, "png", File(folder, "$name.png"))
		}
	}

	private data class Look(val name: String, val air: Atmosphere, val height: Double, val sun: Double)

	private companion object {
		const val EXPOSURE = 16.0
	}
}
