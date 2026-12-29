package net.kernelpanicsoft.astronautics.physics.land

import net.kernelpanicsoft.astronautics.physics.galaxy.Hash
import java.util.concurrent.atomic.AtomicReferenceArray
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * [land]'s caverns: here and there under it, chambers far bigger than its other caves, one to four of them joined by
 * passages, all by one water: lakes in them and a river between, where the ground's wet; the taller the more there's over them. Some have
 * fallen in: a hole down to them from the ground, and maybe a pool in it.
 *
 * Each is told by its floor and roof over a place, so it's one hollow however many chambers meet there.
 */
internal class Caverns(private val land: Land) {
	/** A chamber at ([x], [z]) from its region's corner, [wide] and [high] at most (its radius, and over the water; blocks), [fallen] in or not. */
	private class Chamber(val x: Double, val z: Double, val wide: Double, val high: Double, val seed: Double, val fallen: Double)
	/** Some, all by water at [level] ([wet], or where it would be). */
	private class System(val chambers: Array<Chamber>, val level: Double, val wet: Boolean, val seed: Double)
	private class Kept(val key: Long, val of: System?)

	/** What there is under a place: its [floor] and [roof] ([floor] over [roof]: nothing), its water's top ([Land.NONE]: none), and how far down into a hole it is, if it's in one ([hole], over 0). */
	class Query {
		var floor = Double.MAX_VALUE
		var roof = -Double.MAX_VALUE
		var level = Land.NONE
		var hole = 0.0
		/** Whether what there is only might be ([Land.cave] has the ground's say). */
		val any: Boolean get() = roof > floor
	}

	private val lattice = Lattice(land.side.toDouble(), 2 * max(2, (land.side / 2.0 / APART).roundToInt()))
	private val kept = AtomicReferenceArray<Kept>(KEPT)
	private val lumps = GlobeNoise(land.seed xor 0xCA7E)

	private fun unit(hash: Long, n: Int): Double = (Hash.mix(hash + n) ushr 11) * (1.0 / (1L shl 53))

	private fun of(own: Long, again: () -> Unit): System? {
		val key = own and 1L.inv()
		val slot = ((key * -0x61c8864680b583ebL) ushr (64 - KEPT_BITS)).toInt()
		kept.get(slot)?.let { if (it.key == key) return it.of }
		val i = (key shr 32).toInt(); val j = ((key and 0xffffffffL) shr 1).toInt()
		return made(i, j, again).also { kept.set(slot, Kept(key, it)) }
	}

	private fun made(i: Int, j: Int, again: () -> Unit): System? {
		val s = Hash.mix(Hash.mix(land.seed + 0x5060) xor (i.toLong() shl 32) xor j.toLong())
		if (unit(s, 0) > MANY) return null
		val x0 = i * lattice.cell; val z0 = j * lattice.cell
		var x = lattice.cell * (0.3 + 0.4 * unit(s, 1)); var z = lattice.cell * (0.3 + 0.4 * unit(s, 2)); var on = 2.0 * PI * unit(s, 3)
		val count = 1 + (4.0 * unit(s, 4) * unit(s, 5) + 0.6).toInt()
		val room = lattice.cell * 0.12
		class Spot(val x: Double, val z: Double, val wide: Double, val over: Double, val range: Double, val dry: Boolean, val h: Long)
		val spots = ArrayList<Spot>()
		for (n in 0 until count) {
			val h = Hash.mix(s + 50 + n)
			if (x < room || z < room || x > lattice.cell - room || z > lattice.cell - room) break
			// (As low as the ground gets about it.)
			val at = land.ground(x0 + x, z0 + z, 1.0)
			if (at.fire == null && at.height > land.settings.sea + 4.0) {
				val wide = 50.0 + 100.0 * unit(h, 0) * (0.5 + 0.5 * unit(h, 1))
				var over = at.height
				for (k in 0 until 4) over = min(over, land.ground(x0 + x + 0.6 * wide * cos(k * PI / 2.0), z0 + z + 0.6 * wide * sin(k * PI / 2.0), 1.0).height)
				spots += Spot(x, z, wide, over, at.range, at.water == Land.NONE && at.bank == Land.NONE && at.shore > 60.0, h)
			}
			val step = 230.0 + 190.0 * unit(h, 2)
			on += (unit(h, 3) - 0.5) * 1.8
			x += cos(on) * step; z += sin(on) * step
		}
		again()
		if (spots.isEmpty()) return null
		val least = spots.minOf { it.over }
		val level = floor((least - 42.0 - 50.0 * unit(s, 6)).coerceIn(-36.0, 90.0))
		return System(Array(spots.size) { n ->
			val p = spots[n]
			val high = min(26.0 + 36.0 * unit(p.h, 4) + 55.0 * p.range, p.over - level - 14.0).coerceAtLeast(14.0)
			// (Fallen in where there's not much over it.)
			Chamber(p.x, p.z, p.wide, high, 60.0 * unit(p.h, 5), if (p.dry && p.over - level - high < 34.0 && unit(p.h, 6) < FALLEN) 12.0 + 14.0 * unit(p.h, 7) else 0.0)
		}, level, land.settings.wet && unit(s, 7) < 0.85, 60.0 * unit(s, 8))
	}

	/** What's under ([x], [z]) (at [gx], [gy], [gz] on the globe, blocks), into [out]; [again] works out again what the thread had. Whether there's any. */
	fun ask(x: Double, z: Double, gx: Double, gy: Double, gz: Double, out: Query, again: () -> Unit): Boolean {
		out.floor = Double.MAX_VALUE; out.roof = -Double.MAX_VALUE; out.level = Land.NONE; out.hole = 0.0
		val i = floor(x / lattice.cell).toInt(); val j = floor(z / lattice.cell).toInt()
		val own = lattice.own(i, j)
		val turned = own and 1L != 0L
		val rx = (x - i * lattice.cell).let { if (turned) lattice.cell - it else it }
		val rz = (z - j * lattice.cell).let { if (turned) lattice.cell - it else it }
		val system = of(own, again) ?: return false
		if (system.wet) out.level = system.level
		val rough = lumps.at(gx / 34.0, gy / 34.0, gz / 34.0, 3)
		val broad = lumps.at(gx / 95.0, gy / 95.0 + 7.0, gz / 95.0, 2)
		val all = system.chambers
		// (How far within a chamber: no pillars in what joins them.)
		var within = 0.0
		for (n in all.indices) {
			val c = all[n]
			val dx = rx - c.x; val dz = rz - c.z
			val r = sqrt(dx * dx + dz * dz)
			if (r < 1.5 * c.wide) {
				val ax = if (r > 0.0) dx / r else 1.0; val az = if (r > 0.0) dz / r else 0.0
				val wide = c.wide * (1.0 + 0.55 * lumps.at(ax * 1.3 + c.seed, az * 1.3, c.seed, 2) + 0.12 * rough)
				val t = r / wide
				if (t < 1.0) {
					val e = 1.0 - t * t
					within = max(within, min(1.0, 4.0 * (1.0 - t)))
					// (A dome, higher and lower in places; its floor from a lake on one side up in steps to what's come down off its walls.)
					val roof = system.level + 3.0 + c.high * sqrt(e) * (0.86 + 0.4 * broad) + 5.0 * rough
					val lean = (ax * cos(c.seed) + az * sin(c.seed)) * t
					val up = 7.0 * lean + 9.0 * broad + 3.5 * rough + 0.12 * c.high * t * t * t * 2.0
					out.floor = min(out.floor, system.level + stepped(up) - if (t < 0.9) 0.0 else -6.0 * (t - 0.9) / 0.1)
					out.roof = max(out.roof, roof)
				}
				if (c.fallen > 0.0) out.hole = max(out.hole, c.fallen * (1.0 + 0.5 * rough) - r)
			}
			// (On to the next: a river between banks, no lower than it's level.)
			if (n + 1 < all.size) {
				val o = all[n + 1]
				val lx = o.x - c.x; val lz = o.z - c.z; val long = lx * lx + lz * lz
				val at = ((dx * lx + dz * lz) / long).coerceIn(0.0, 1.0)
				val bx = dx - at * lx; val bz = dz - at * lz
				val aside = (bx * -lz + bz * lx) / sqrt(long)
				val d = if (at > 0.0 && at < 1.0) abs(aside + 38.0 * sin(PI * at) * lumps.at(at * 3.0 + c.seed, system.seed, 0.5, 2) * 2.0) else sqrt(bx * bx + bz * bz)
				val wide = 11.0 + 4.0 * broad + 3.0 * rough
				if (d < wide) {
					within = min(within, Land.smooth((d - 0.5 * wide) / (0.5 * wide)))
					val e = 1.0 - (d / wide) * (d / wide)
					out.floor = min(out.floor, system.level - 3.5 * e + 2.0 + 1.5 * rough)
					out.roof = max(out.roof, system.level + 3.0 + 11.0 * sqrt(e) * (1.0 + 0.5 * broad))
				}
			}
		}
		if (!out.any) return false
		// (Pillars, where it's not so high: thick where they meet the floor and the roof; of the rock over it.)
		val pillar = lumps.at(gx / 17.0 + 3.0, gy / 17.0, gz / 17.0, 1) + 0.25 * lumps.at(gx / 6.0, gy / 6.0, gz / 6.0, 1)
		val thick = within * (pillar - 0.40) / 0.12
		if (thick > 0.0) {
			val mid = 0.55 * out.floor + 0.45 * out.roof
			val closed = min(thick, 1.0)
			out.floor += (mid - out.floor) * closed * closed; out.roof += (mid - out.roof) * closed * closed
		}
		return out.any
	}

	/** [up] in steps, as what drips leaves it: flat, then a rise of two or three. */
	private fun stepped(up: Double): Double { val n = floor(up / STEP); return STEP * (n + Land.smooth((up / STEP - n - 0.55) / 0.45)) }

	private companion object {
		/** How far apart they're looked for (blocks), and how many of those places have any; how many chambers with little over them have fallen in. */
		const val APART = 2_400.0
		const val MANY = 0.5
		const val FALLEN = 0.22
		const val STEP = 3.0
		const val KEPT_BITS = 11
		const val KEPT = 1 shl KEPT_BITS
	}
}
