package net.kernelpanicsoft.astronautics.physics.land

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * [land]'s dunes: seas of sand here and there in its deserts' low country. Ridges across the wind (east, on the whole, bent
 * by the way), gentle up their backs and down a steep face; where there's little sand they break into crescents, bare ground
 * between; where the wind comes from two ways, peaks and hollows. On their backs lesser ones.
 */
internal class Dunes(private val land: Land) {
	private val noise = GlobeNoise(land.seed xor 0x5A4D)

	/** Those across the wind, about [apart] blocks from one to the next: a whole number of them round the globe. */
	private inner class Ridges(apart: Double, private val seed: Double, private val across: Boolean) {
		private val turns = max(1, (land.side / apart).roundToInt())
		private val apart = land.side.toDouble() / turns

		/** How high (of 1) they stand at ([gx], [gy], [gz]) (on the globe, blocks), those [strong] there (0 to 1). */
		fun at(gx: Double, gy: Double, gz: Double, strong: Double): Double {
			// (How far round, or, across that, how far north.)
			val on = if (across) turns * atan2(gz, sqrt(gx * gx + gy * gy)) / (2.0 * PI) else turns * atan2(gy, gx) / (2.0 * PI)
			val a = 1.0 / (6.5 * apart); val b = 1.0 / (1.7 * apart)
			val bent = 1.9 * noise.at(gx * a + seed, gy * a, gz * a, 2) + 0.4 * noise.at(gx * b, gy * b + seed, gz * b, 1)
			// (Lower ones go faster: so their ends run on ahead, and what's alone is a crescent.)
			val t = (on + bent + 0.55 * strong).let { it - floor(it) }
			return if (t < BACK) (t / BACK).let { it * it * (3.0 - 2.0 * it) * 0.35 + it.pow(1.15) * 0.65 } else 1.0 - (t - BACK) / (1.0 - BACK)
		}

		/** How strong they are at a place: along each, higher and lower. */
		fun strong(gx: Double, gy: Double, gz: Double): Double {
			val c = 1.0 / (1.5 * apart)
			return (0.5 + 1.1 * noise.at(gx * c, gy * c, gz * c + seed, 2)).coerceIn(0.0, 1.0)
		}
	}

	private val great = Ridges(330.0, 11.3, false)
	private val other = Ridges(280.0, 57.1, true)
	private val small = Ridges(52.0, 91.7, false)

	/** What's of them at a place: how [much] a sea of sand it is (0 to 1; its ground's own ups and downs are buried by it), and how [deep] on that its dunes stand. */
	class Query { var much = 0.0; var deep = 0.0 }

	/** What's at ([gx], [gy], [gz]) into [out], of [country] as [warm] as it is, [shore] from a river; seen every [cell] blocks. Whether there's any. */
	fun ask(gx: Double, gy: Double, gz: Double, country: Land.Country, warm: Double, shore: Double, cell: Double, out: Query): Boolean {
		if (warm < WARM || country.range > 0.35 || country.inland < Land.COAST + 0.02) return false
		val sea = noise.at(gx / 11_000.0, gy / 11_000.0, gz / 11_000.0, 3) + 0.1
		if (sea <= 0.0) return false
		val much = Land.smooth(sea / 0.3) * Land.smooth((warm - WARM) / 0.08) * (1.0 - Land.smooth(country.range / 0.35)) *
			(1.0 - 0.7 * country.hills) * Land.smooth((shore - 25.0) / 260.0) * Land.smooth((country.inland - Land.COAST - 0.02) / 0.04)
		if (much < 0.02) return false
		out.much = much
		// (Seen from so far that they'd be told apart no more: as deep as they are on the whole.)
		if (cell > 40.0) { out.deep = 9.0 * much; return true }
		val tall = (0.55 + 1.0 * noise.at(gx / 2600.0, gy / 2600.0, gz / 2600.0, 2)).coerceIn(0.25, 1.3)
		val strong = great.strong(gx, gy, gz)
		var high = great.at(gx, gy, gz, strong) * (0.25 + 0.75 * strong)
		val both = Land.smooth((noise.at(gx / 7000.0 + 5.0, gy / 7000.0, gz / 7000.0, 2) - 0.12) / 0.15)
		if (both > 0.0) { val s = other.strong(gx, gy, gz); high = high + both * 0.75 * other.at(gx, gy, gz, s) * (0.25 + 0.75 * s) * (0.4 + 0.6 * high) }
		// (Little sand's all in the highest of them.)
		var deep = 34.0 * tall * (high - 0.75 * (1.0 - much)) * sqrt(much)
		if (deep < -4.0) { out.deep = 0.0; return true }
		if (cell < 8.0) deep += 2.6 * small.at(gx, gy, gz, small.strong(gx, gy, gz)) * Land.smooth((deep + 1.0) / 8.0)
		out.deep = max(deep + 3.0 * (much - 0.5), 0.0)
		return true
	}

	private companion object {
		/** The coolest desert is (the game's temperature: its deserts are over 0.55); and how much of each dune is its back. */
		const val WARM = 0.54
		const val BACK = 0.84
	}
}
