package net.kernelpanicsoft.astronautics.physics.land

import net.kernelpanicsoft.astronautics.physics.galaxy.Hash
import java.util.concurrent.atomic.AtomicReferenceArray
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * [land]'s ice, where it's cold enough for any to last: sheets over all but the highest ground at its poles, thin at their
 * edges and a dome inland; glaciers down its valleys as far as they stay cold; where a sheet comes to the sea a shelf of it
 * afloat, ending in a cliff, and off that the bergs it's shed, flat ones, smaller and fewer the farther off.
 */
internal class Ice(private val land: Land) {
	/** Ice at a place: up to [top], from [from] up (the ground, or, afloat, some way down in the sea); whether it's a glacier's edge, with what that's brought down on it ([rubble]). */
	class Query {
		var top = Land.NONE
		var from = Land.NONE
		var rubble = false
	}

	private class Berg(val x: Double, val z: Double, val wide: Double, val high: Double, val seed: Double)
	private class Kept(val key: Long, val berg: Berg?)

	private val noise = GlobeNoise(land.seed xor 0x1CE)
	private val lattice = Lattice(land.side.toDouble(), 2 * max(2, (land.side / 2.0 / APART).roundToInt()))
	private val bergs = AtomicReferenceArray<Kept>(KEPT)

	/** What there is at ([x], [z]) (at [gx], [gy], [gz] on the globe, blocks), of [country], its ground [ground] high and water up to [water], any glaciers in its valleys as [valleys] has them; how far [within] a sheet it is (blocks; less than 0: outside); seen every [cell] blocks. */
	fun ask(x: Double, z: Double, gx: Double, gy: Double, gz: Double, country: Land.Country, ground: Double, water: Double, valleys: Drainage.Query, within: Double, cell: Double, out: Query) {
		out.top = Land.NONE; out.from = Land.NONE; out.rubble = false
		val sea = land.settings.sea
		val inland = country.inland - Land.COAST
		if (within > -SHED && land.settings.wet && inland < 0.0 && ground < sea) { afloat(x, z, gx, gy, gz, inland, ground, within, cell, out); return }
		// (Its edge in lobes.)
		val inside = if (within > -3.0 * LOBES) within + LOBES * noise.at(gx / 9000.0, gy / 9000.0, gz / 9000.0, 4) else -1.0
		// (Where a greater valley's cut away the ground it'd lie on, it ends, breaking off over the edge: not a tower as high as it was.)
		var top = Land.NONE
		for (k in 0 until valleys.glaciers) top = max(top, valleys.ices[k] - BREAKS * max(valleys.rivers[k] - ground - HANGS, 0.0))
		if (inside > 0.0) {
			val swell = 5.0 * noise.at(gx / 900.0, gy / 900.0, gz / 900.0, 2)
			val base = if (inland < 0.0) (if (land.settings.wet) max(ground, sea) else ground) else country.low + 0.12 * (country.summit - country.low)
			val sheet = base + (14.0 + swell + (12.0 + DOME * (1.0 - exp(-inside / 14_000.0))) * (if (land.settings.wet) Land.smooth(inland / 0.12) else 1.0)) * sqrt(min(1.0, inside / 420.0))
			top = max(top, sheet)
		}
		if (top <= ground + 0.5 || top <= water) return
		val deep = top - ground
		// (Cracked where it goes over uneven ground, on the whole; not to the bottom.)
		if (cell < 4.0 && deep > 9.0) {
			val where = noise.at(gx / 300.0, gy / 300.0, gz / 300.0, 2)
			if (where > 0.12) {
				// (Side by side, all one way.)
				val crack = abs(noise.at((gx + 0.6 * gz) / 21.0 + 2.0 * where, gy / 150.0, (gz - 0.6 * gx) / 150.0, 1))
				if (crack < 0.06) top -= min(4.0 + 60.0 * (where - 0.12), 0.7 * deep) * (1.0 - crack / 0.06).let { sqrt(it) }
			}
		}
		out.top = top + if (cell < 16.0) 0.5 * noise.at(gx / 17.0, gy / 17.0, gz / 17.0, 1) else 0.0
		out.from = ground
		out.rubble = inside <= 0.0 && deep < 3.5
	}

	/** A shelf, or a berg. */
	private fun afloat(x: Double, z: Double, gx: Double, gy: Double, gz: Double, inland: Double, ground: Double, within: Double, cell: Double, out: Query) {
		val sea = land.settings.sea
		val lobe = noise.at(gx / 7000.0, gy / 7000.0, gz / 7000.0, 5)
		// (Out from the shore so far, by how far inland the sea's floor is.)
		if (within > 0.0 && inland > -0.05 - 0.05 * lobe) {
			val high = 13.0 + 6.0 * noise.at(gx / 1500.0, gy / 1500.0, gz / 1500.0, 2)
			out.top = sea + high; out.from = max(sea - 2.2 * high, ground)
			return
		}
		val far = max(-within, 0.0)
		if (cell > 64.0) return
		val near = exp(-far / 30_000.0)
		val ci = floor(x / lattice.cell).toInt(); val cj = floor(z / lattice.cell).toInt()
		for (j in cj - 1..cj + 1) for (i in ci - 1..ci + 1) {
			val own = lattice.own(i, j)
			val berg = berg(own) ?: continue
			val turned = own and 1L != 0L
			// (Smaller and fewer the farther off.)
			if (berg.seed > 0.42 * near) continue
			val dx = (x - i * lattice.cell).let { if (turned) lattice.cell - it else it } - berg.x
			val dz = (z - j * lattice.cell).let { if (turned) lattice.cell - it else it } - berg.z
			val r = sqrt(dx * dx + dz * dz)
			val wide = berg.wide * (0.35 + 0.65 * near)
			if (r > 1.5 * wide) continue
			val a = if (r > 0.0) dx / r else 1.0; val b = if (r > 0.0) dz / r else 0.0
			val edge = wide * (1.0 + 0.55 * noise.at(1.4 * a + 97.0 * berg.seed, 1.4 * b, 31.0 * berg.seed, 3))
			if (r > edge) continue
			val high = berg.high * (0.4 + 0.6 * near)
			// (Flat, a little tilted, each its own way, and not quite even; its foot worn in under the water.)
			val lean = 40.0 * berg.seed
			val top = sea + high * (1.0 + 0.22 * (dx * cos(lean) + dz * sin(lean)) / wide) + 1.6 * noise.at(gx / 38.0, gy / 38.0, gz / 38.0, 2)
			if (top <= out.top) continue
			out.top = top
			out.from = max(sea - 2.5 * high * min(1.0, 0.35 + 3.0 * (1.0 - r / edge)), ground)
		}
	}

	private fun berg(own: Long): Berg? {
		val key = own and 1L.inv()
		val slot = ((key * -0x61c8864680b583ebL) ushr (64 - KEPT_BITS)).toInt()
		bergs.get(slot)?.let { if (it.key == key) return it.berg }
		val h = Hash.mix(land.seed + 0xBE26 + key)
		fun unit(n: Int) = (Hash.mix(h + n) ushr 11) * (1.0 / (1L shl 53))
		val big = unit(3) * unit(4)
		val berg = if (unit(0) > 0.45) null else Berg(unit(1) * lattice.cell, unit(2) * lattice.cell, 14.0 + 130.0 * big, 6.0 + 16.0 * unit(5), unit(0))
		bergs.set(slot, Kept(key, berg))
		return berg
	}

	companion object {
		/** How far (blocks) from a sheet any berg gets. */
		const val SHED = 120_000.0

		/** How far the sheets' edges come and go, and how thick they get inland. */
		private const val LOBES = 2_600.0
		private const val DOME = 85.0

		/** How far apart bergs are at the nearest, about. */
		private const val APART = 280.0
		private const val KEPT_BITS = 12
		private const val KEPT = 1 shl KEPT_BITS

		/** How high (blocks) the lowest of a river's valley is that a glacier comes down to, where it's so [warm] (the game's temperature, −1 to 1). */
		fun lowest(warm: Double): Double = 195.0 + 150.0 * warm

		/** How high a glacier stands over the river there'd be, [off] blocks from its middle, in a valley of the [size]th size, that river's [level] so far over the lowest it comes to; so far [down] from its spring (gathered from nothing), its valley as deep as [room]; narrower the steeper it [falls] (blocks a block). */
		fun glacier(size: Int, level: Double, lowest: Double, off: Double, down: Double, falls: Double, room: Double): Double {
			val wide = min(WIDE[size], NARROW / max(falls, 1e-6))
			if (off >= wide) return Land.NONE
			// (Bigger ones come down farther.)
			val fed = (level - lowest + 14.0 * (2 - size)) / 9.0
			if (fed <= 0.0) return Land.NONE
			val t = off / wide
			val deep = min(DEEP[size] * min(1.0, down / (5.0 * WIDE[size])), 0.34 * room)
			return level + deep * sqrt(min(fed, 1.0)) * (1.0 - t * t * t * t)
		}

		private const val NARROW = 7.0
		/** How far (blocks) the ground may be under a glacier's river before it breaks off, and how fast it's gone past that. */
		private const val HANGS = 8.0
		private const val BREAKS = 3.0
		private val WIDE = doubleArrayOf(210.0, 135.0, 60.0)
		private val DEEP = doubleArrayOf(52.0, 38.0, 17.0)
	}
}
