package net.kernelpanicsoft.astronautics.physics.land

import net.kernelpanicsoft.astronautics.physics.galaxy.Hash
import java.util.concurrent.atomic.AtomicReferenceArray
import kotlin.math.PI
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
 * [land]'s volcanoes: mostly along its ranges' feet, a few alone, and in its seas chains of islands, each older than the
 * last along it as its ground's moved on over what feeds them: worn lower, then a reef, then drowned. Steep cones, broad
 * shields, and those fallen in (a caldera, maybe a lake in it).
 *
 * Which there are is worked out from the place alone: a lattice of regions that folds with the ground, each with its own.
 */
internal class Volcanoes(private val land: Land) {
	enum class Kind { CONE, SHIELD, CALDERA, REEF }

	/** One, at ([x], [z]) from its region's corner: [wide] from its middle to its foot and [high] from its [base], its crater so [open] and [deep] (blocks); how [old] it is, 0 (just made) to 1; whether it's [active]; its lake's top, if it has one. */
	class Volcano(val x: Double, val z: Double, val kind: Kind, val base: Double, val high: Double, val wide: Double, val open: Double, val deep: Double,
		val old: Double, val active: Boolean, val lake: Double, val seed: Long) {
		/** How high its rim stands. */
		val rim: Double = base + high * profile(kind, open / wide)

		/** Whether its lake's sour: with what still comes up into it, where it's not long quiet. */
		var sour = false
	}

	/** What a volcano makes of a place: how [high] its ground is, how far it is from its middle (1: its foot), what's in it to what height ([lake]; [lava]), how [bare] it is of soil and which it is. */
	class Query {
		var high = -Double.MAX_VALUE
		var lake = Land.NONE
		var lava = Land.NONE
		/** The top of what a crater holds that this is the rim of. */
		var rim = Land.NONE
		var out = 1.0
		/** Whether it's within a crater. */
		var within = false
		var bare = 0.0
		var volcano: Volcano? = null
		/** How far from its middle, as its region has it: [turn]ed round (−1), or not (1). */
		var dx = 0.0; var dz = 0.0; var turn = 1.0
		/** How far aside of a lava tube's middle it is (blocks), and how deep that is under it; no nearer than [Land.FAR], none. */
		var aside = Land.FAR; var deep = 0.0
	}

	private val much = land.settings.volcanoes
	private class Kept(val key: Long, val all: Array<Volcano>)

	/** Regions about [size] blocks a side, each with its own ([made], by its place on the lattice), those last asked for kept. */
	private inner class Regions(size: Double, val made: (Regions, Int, Int) -> Array<Volcano>) : Lattice(land.side.toDouble(), 2 * max(2, (land.side / 2.0 / size).roundToInt())) {
		private val kept = AtomicReferenceArray<Kept>(KEPT)

		fun of(own: Long): Array<Volcano> {
			val key = own and 1L.inv()
			val slot = ((key * -0x61c8864680b583ebL) ushr (64 - KEPT_BITS)).toInt()
			kept.get(slot)?.let { if (it.key == key) return it.all }
			return made(this, (key shr 32).toInt(), ((key and 0xffffffffL) shr 1).toInt()).also { kept.set(slot, Kept(key, it)) }
		}
	}

	private val ashore = Regions(PLOT, ::onLand)
	private val atSea = Regions(REGION, ::chain)
	private val lumps = GlobeNoise(land.seed xor 0x51AB27)

	private fun unit(hash: Long, n: Int): Double = (Hash.mix(hash + n) ushr 11) * (1.0 / (1L shl 53))

	/** The one on land in plot ([i], [j]) of [lattice], if there is: the likelier by a range's foot. */
	private fun onLand(lattice: Regions, i: Int, j: Int): Array<Volcano> {
		val s = Hash.mix(Hash.mix(land.seed + 0x5043) xor (i.toLong() shl 32) xor j.toLong())
		val most = max(much.arcs, much.lone)
		if (unit(s, 0) >= most) return NONE
		val x0 = i * lattice.cell; val z0 = j * lattice.cell
		val country = Land.Country(); val q = Drainage.Query()
		var x = 0.0; var z = 0.0
		// (Whether there is, by its country alone, that's soon told.)
		fun there(): Boolean {
			land.country(x0 + x, z0 + z, country)
			if (country.inland < Land.COAST + 0.06) return false
			val foot = 4.0 * country.range * (1.0 - country.range) + if (country.range < 0.5) 0.7 * country.foot else 0.0
			return unit(s, 1) * most < much.lone + (much.arcs - much.lone) * min(foot, 1.0)
		}
		// (Where rivers part, not over one.)
		var bx = 0.0; var bz = 0.0; var best = -1.0
		for (k in 0 until 6) {
			x = unit(s, 10 + 2 * k) * lattice.cell; z = unit(s, 11 + 2 * k) * lattice.cell
			if (!there()) continue
			val clear = if (land.settings.worn) { land.drainage.ask(x0 + x, z0 + z, country, 3, q); min(q.shore, 1500.0) } else 1500.0
			if (clear > best) { best = clear; bx = x; bz = z }
			if (best > 700.0) break
		}
		if (best < 400.0) return NONE
		land.country(x0 + bx, z0 + bz, country)
		val kind = unit(s, 3).let { if (it < much.shields) Kind.SHIELD else if (it < much.shields + (1.0 - much.shields) * 0.3) Kind.CALDERA else Kind.CONE }
		return arrayOf(one(s, bx, bz, kind, country.low + 0.35 * (country.summit - country.low), unit(s, 2), min(best * 1.1 * much.size.coerceAtLeast(1.0), FARTHEST), 1.0))
	}

	/** The chain of islands in region ([i], [j]) of [lattice], if there is: straight on or bent, the youngest first. */
	private fun chain(lattice: Regions, i: Int, j: Int): Array<Volcano> {
		val h = Hash.mix(Hash.mix(land.seed + 0x5044) xor (i.toLong() shl 32) xor j.toLong())
		if (unit(h, 1) >= much.chains) return NONE
		val x0 = i * lattice.cell; val z0 = j * lattice.cell
		val country = Land.Country()
		val found = ArrayList<Volcano>()
		val bent = unit(h, 3) < 0.35
		val bend = (unit(h, 4) - 0.5) * if (bent) 0.34 else 0.07
		val count = 5 + (unit(h, 5) * 7).toInt()
		var x = lattice.cell * (0.2 + 0.6 * unit(h, 6)); var z = lattice.cell * (0.2 + 0.6 * unit(h, 7)); var on = 2.0 * PI * unit(h, 2)
		for (n in 0 until count) {
			val s = Hash.mix(h + 5000 + n)
			land.country(x0 + x, z0 + z, country)
			val old = (n + 0.5 * unit(s, 2)) / count
			if (country.inland < Land.COAST - 0.04 && abs(x - 0.5 * lattice.cell) < lattice.cell && abs(z - 0.5 * lattice.cell) < lattice.cell && (n == 0 || unit(s, 9) < 0.9)) {
				// (An arc's are cones, all of an age; those of a chain shields, till they're drowned.)
				val kind = if (bent) (if (unit(s, 3) < 0.25) Kind.CALDERA else Kind.CONE) else if (old > 0.72) Kind.REEF else if (unit(s, 3) < 0.6) Kind.SHIELD else Kind.CONE
				found += one(s, x, z, kind, land.settings.sea - 42.0, if (bent) 0.6 * unit(s, 2) else old, FARTHEST, if (bent) 1.0 else 1.25 - 0.75 * old)
			}
			val step = (1500.0 + 1700.0 * unit(s, 4)) * if (bent) 0.9 else 1.0
			val aside = (unit(s, 5) - 0.5) * 900.0
			x += cos(on) * step - sin(on) * aside; z += sin(on) * step + cos(on) * aside
			on += bend
		}
		return found.toTypedArray()
	}

	private fun one(s: Long, x: Double, z: Double, kind: Kind, base: Double, old: Double, room: Double, big: Double): Volcano {
		val sea = land.settings.sea
		val size = unit(s, 40)
		val most = Land.HIGHEST - 8.0 - base
		val active = kind != Kind.REEF && old < much.active * 0.55
		return when (kind) {
			Kind.CONE -> {
				val high = min((sea - base).coerceAtLeast(0.0) + (120.0 + 95.0 * size) * big * (1.0 - 0.25 * old), most)
				val wide = min(high * (3.4 + 1.2 * unit(s, 41)), max(room, 480.0))
				soured(s, old, active, 26.0 + 34.0 * unit(s, 42), 22.0 + 26.0 * unit(s, 43)) { open, deep, lake -> Volcano(x, z, kind, base, high, wide, open, deep, old, active, lake(base + high * profile(kind, open / wide)), s) }
			}
			Kind.SHIELD -> {
				val high = min((sea - base).coerceAtLeast(0.0) + (75.0 + 85.0 * size) * big * much.size * (1.0 - 0.3 * old), most)
				val wide = min(high * (12.0 + 8.0 * unit(s, 41)) * min(much.size, 1.6), max(room, 700.0))
				Volcano(x, z, kind, base, high, wide, 60.0 + 110.0 * unit(s, 42), 14.0 + 18.0 * unit(s, 43), old, active, Land.NONE, s)
			}
			Kind.CALDERA -> {
				val high = min((sea - base).coerceAtLeast(0.0) + (190.0 + 60.0 * size) * big, most + 60.0)
				val wide = min(high * (3.6 + 1.2 * unit(s, 41)), max(room, 600.0))
				val open = wide * (0.26 + 0.12 * unit(s, 42)); val deep = 50.0 + 40.0 * unit(s, 43)
				val rim = base + high * profile(kind, open / wide)
				Volcano(x, z, kind, base, high, wide, open, deep, old, active && unit(s, 44) < 0.4, if (much.lakes && unit(s, 45) < 0.65) floor(rim - 24.0 - 14.0 * unit(s, 46)) else Land.NONE, s)
			}
			Kind.REEF -> Volcano(x, z, kind, base, sea - base + 1.0 - 60.0 * max(old - 0.86, 0.0), 420.0 + 500.0 * size, 0.0, 0.0, old, false, Land.NONE, s)
		}
	}

	/** A cone ([made] with how open and deep its crater is, and its lake's top, by its rim's), with a sour lake in it if it's one of those. */
	private inline fun soured(s: Long, old: Double, active: Boolean, open: Double, deep: Double, made: (Double, Double, (Double) -> Double) -> Volcano): Volcano {
		val sour = !active && much.lakes && old < 0.7 && unit(s, 49) < SOURED
		return made(if (sour) 1.5 * open else open, if (sour) deep + 8.0 else deep) { rim -> if (sour) floor(rim - 0.5 * (deep + 8.0)) else Land.NONE }.also { it.sour = sour }
	}

	/** What volcano there is at ([x], [z]) (at [gx], [gy], [gz] on the globe, blocks), into [out]; the ground seen every [cell] blocks. Whether there's any. */
	fun ask(x: Double, z: Double, gx: Double, gy: Double, gz: Double, cell: Double, out: Query): Boolean {
		out.high = -Double.MAX_VALUE; out.lake = Land.NONE; out.lava = Land.NONE; out.rim = Land.NONE; out.bare = 0.0; out.volcano = null; out.out = 1.0; out.within = false
		if (cell > COARSE) return false
		if (much.chains > 0.0) near(atSea, x, z, gx, gy, gz, cell, out)
		if (max(much.arcs, much.lone) > 0.0) near(ashore, x, z, gx, gy, gz, cell, out)
		return out.volcano != null
	}

	private fun near(lattice: Regions, x: Double, z: Double, gx: Double, gy: Double, gz: Double, cell: Double, out: Query) {
		val ci = floor(x / lattice.cell).toInt(); val cj = floor(z / lattice.cell).toInt()
		for (j in cj - 1..cj + 1) for (i in ci - 1..ci + 1) {
			val own = lattice.own(i, j)
			val turned = own and 1L != 0L
			val rx = (x - i * lattice.cell).let { if (turned) lattice.cell - it else it }
			val rz = (z - j * lattice.cell).let { if (turned) lattice.cell - it else it }
			// (None of the next plot's that far in.)
			if (lattice === ashore && (rx < -REACH || rz < -REACH || rx > lattice.cell + REACH || rz > lattice.cell + REACH)) continue
			for (v in lattice.of(own)) {
				val dx = rx - v.x; val dz = rz - v.z
				val far = v.wide * WIDER
				if (dx * dx + dz * dz < far * far) one(v, dx, dz, if (turned) -1.0 else 1.0, gx, gy, gz, cell, out)
			}
		}
	}

	data class Placed(val x: Double, val z: Double, val volcano: Volcano, val turn: Double)

	/** Those of the plot and the region ([x], [z]) is in (for tests). */
	fun of(x: Double, z: Double): List<Placed> = listOf(ashore, atSea).flatMap { lattice ->
		val i = floor(x / lattice.cell).toInt(); val j = floor(z / lattice.cell).toInt(); val own = lattice.own(i, j)
		fun place(n: Int, at: Double) = n * lattice.cell + if (own and 1L != 0L) lattice.cell - at else at
		lattice.of(own).map { Placed(place(i, it.x), place(j, it.z), it, if (own and 1L != 0L) -1.0 else 1.0) }
	}

	private fun one(v: Volcano, dx: Double, dz: Double, turn: Double, gx: Double, gy: Double, gz: Double, cell: Double, out: Query) {
		val r = sqrt(dx * dx + dz * dz)
		val ax = if (r > 0.0) dx / r else 1.0; val az = if (r > 0.0) dz / r else 0.0
		val odd = (v.seed and 0xffff) * 0.013
		// (Not round: its foot out further on some sides, its crater a little.)
		val lean = lumps.at(ax * 0.9 + odd, az * 0.9, odd * 0.7, 2)
		val wide = v.wide * (1.0 + 0.3 * lean)
		val t = r / wide
		if (t >= 1.0) return
		// (What runs down it doesn't run straight.)
		val bent = t * (1.1 * lumps.at(gx / 900.0, gy / 900.0, gz / 900.0, 2) + 0.35 * lumps.at(gx / 210.0, gy / 210.0, gz / 210.0, 2))
		val wx = ax - bent * az; val wz = az + bent * ax
		val open = v.open * (1.0 + 0.3 * lumps.at(ax * 1.3, az * 1.3 + odd, odd, 2))
		var high: Double
		var bare = 0.0
		if (v.kind == Kind.REEF) {
			// (A ring of reef round a lagoon, just awash; over older ones the sea.)
			val ring = exp(-((t - 0.62) / 0.11).let { it * it }) * (1.0 + 0.9 * lumps.at(gx / 90.0, gy / 90.0, gz / 90.0, 2))
			val top = v.base + v.high
			high = v.base + (v.high - 9.0) * Land.smooth((1.0 - t) / 0.3) + 9.0 * ring.coerceIn(0.0, 1.12)
			high = min(high, top + 1.5)
		} else {
			high = v.base + v.high * profile(v.kind, max(t, open / wide))
			// (Gullies down its sides, deeper the older; none by its rim.)
			val down = ((r - open) / (wide - open)).coerceIn(0.0, 1.0)
			if (cell < 64.0) {
				val turns = if (v.kind == Kind.SHIELD) 5.0 else 3.4
				val gully = 1.0 - min(1.0, 2.6 * abs(lumps.at(wx * turns, wz * turns + odd, odd + t * 0.8, 2)))
				high -= v.high * (0.04 + 0.2 * v.old) * gully * gully * 4.0 * down * (1.0 - down) * if (v.kind == Kind.SHIELD) 0.7 else 1.0
				high += (1.5 + 0.02 * v.high) * lumps.at(gx / 70.0, gy / 70.0, gz / 70.0, 3) * min(1.0, 6.0 * down)
			}
			if (r < open) {
				val rim = v.base + v.high * profile(v.kind, open / wide)
				val floor = rim - v.deep
				val wall = (open - r) * if (v.kind == Kind.CALDERA) 1.15 else 1.0
				val within = if (v.kind == Kind.SHIELD) rim - v.deep * Land.smooth((open - r) / (0.35 * open)) else max(rim - wall, floor + 0.12 * v.deep * (r / v.open))
				high = min(high, within) + 1.6 * lumps.at(gx / 40.0, gy / 40.0, gz / 40.0, 2)
				// (A little cone in the middle of some.)
				if (v.kind == Kind.CALDERA && unit(v.seed, 47) < 0.6) high = max(high, floor + (28.0 + 30.0 * unit(v.seed, 48)) * exp(-(r / (0.2 * open)).let { it * it }))
			}
			// (What it holds; and round that, its rim.)
			val lava = if (v.active && v.lake == Land.NONE) floor(v.rim - 0.65 * v.deep) else Land.NONE
			val held = max(v.lake, lava)
			if (held != Land.NONE && r < 1.4 * open + 30.0) {
				if (r < open && high <= held - 1.0) { if (v.lake != Land.NONE) out.lake = max(out.lake, held) else out.lava = max(out.lava, held) }
				else out.rim = max(out.rim, held)
			}
			// (Bare by its top, and where it's run down its sides not so long ago.)
			val runs = lumps.at(wx * 2.2 + odd, wz * 2.2, odd * 1.3 + 0.25 * t, 2) + 0.06 * lumps.at(gx / 45.0, gy / 45.0, gz / 45.0, 2)
			bare = max(Land.smooth((0.34 - t + 0.14 * lumps.at(gx / 160.0, gy / 160.0, gz / 160.0, 3)) / 0.12), if (runs > 0.18 + 0.5 * v.old + 0.35 * t) 1.0 else 0.0) * if (v.active) 1.0 else Land.smooth((0.5 - v.old) / 0.4)
		}
		// (Within its rim its floor's its own, whatever stands round it.)
		out.within = out.within || r < open && v.kind != Kind.REEF
		if (high > out.high) { out.high = high; out.out = t; out.bare = bare; out.volcano = v; out.dx = dx; out.dz = dz; out.turn = turn; tube(v, r, t, wx, wz, out) }
	}

	/** What lava ran down through, roofed over since, of [v]: some down each, the way its flows went, out at the ground well down it. */
	private fun tube(v: Volcano, r: Double, t: Double, wx: Double, wz: Double, out: Query) {
		out.aside = Land.FAR
		if (v.kind == Kind.REEF || v.kind == Kind.CALDERA || v.lake != Land.NONE || t > TUBE || t < 0.12) return
		val count = if (v.kind == Kind.SHIELD) 1 + (3.0 * unit(v.seed, 60)).toInt() else (1.6 * unit(v.seed, 60)).toInt()
		val long = sqrt(wx * wx + wz * wz)
		for (k in 0 until count) {
			val on = 2.0 * PI * unit(v.seed, 61 + k)
			if (wx * cos(on) + wz * sin(on) <= 0.0) continue
			val aside = abs(wz * cos(on) - wx * sin(on)) / long * r
			if (aside < out.aside) { out.aside = aside; out.deep = 4.0 + 13.0 * Land.smooth((TUBE - t) / 0.1) }
		}
	}

	companion object {
		/** How far down a volcano its lava tubes come out (of the way to its foot). */
		private const val TUBE = 0.8

		/** How far apart those on land are looked for (blocks), and chains at sea. */
		private const val PLOT = 6_500.0
		private const val REGION = 26_000.0

		/** The widest one is, from its middle; how much wider than that on some sides, at most; so how far off one's to be looked for. */
		private const val FARTHEST = 4_500.0
		private const val WIDER = 1.35
		private const val REACH = FARTHEST * WIDER

		/** Ground seen every so many blocks has none to be seen. */
		private const val COARSE = 3_000.0

		/** How many cones not long quiet have a sour lake. */
		private const val SOURED = 0.6

		private val NONE = emptyArray<Volcano>()

		private const val KEPT_BITS = 13
		private const val KEPT = 1 shl KEPT_BITS

		/** How high a [kind]'s side stands, [t] of the way out to its foot: a cone's steeper the higher; a shield's round-shouldered. */
		private fun profile(kind: Kind, t: Double): Double = if (t >= 1.0) 0.0 else if (kind == Kind.SHIELD) (1.0 - t * t).let { it * sqrt(it) } * (1.0 - 0.25 * t) else (exp(-2.5 * t) - exp(-2.5)) / (1.0 - exp(-2.5))
	}
}
