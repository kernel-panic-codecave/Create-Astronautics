package net.kernelpanicsoft.astronautics.physics.land

import net.kernelpanicsoft.astronautics.physics.galaxy.Hash
import java.util.concurrent.atomic.AtomicReferenceArray
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * [land]'s hot springs: fields of pools on the sides of volcanoes not long quiet, each held in by a rim of what its water
 * leaves, that goes down in steps; ringed in colours by what lives in it, the hotter the bluer. In some there's sulphur: sour, and nothing does.
 */
internal class Springs(private val land: Land) {
	/** A pool at ([x], [z]) from its volcano's middle, about [wide] (its radius, blocks), its water up to [level]. */
	private class Pool(val x: Double, val z: Double, val wide: Double, val level: Double, val seed: Double)
	private class Field(val x: Double, val z: Double, val wide: Double, val sour: Boolean, val pools: Array<Pool>)
	private class Kept(val key: Long, val all: Array<Field>)

	private val kept = AtomicReferenceArray<Kept>(KEPT)
	private val lumps = GlobeNoise(land.seed xor 0x40757)

	private fun unit(hash: Long, n: Int): Double = (Hash.mix(hash + n) ushr 11) * (1.0 / (1L shl 53))

	/** Those of [v], whose middle's at block ([mx], [mz]), [turn]ed round or not (−1, 1); [again] works the place asked for out again. */
	private fun of(v: Volcanoes.Volcano, mx: Double, mz: Double, turn: Double, again: () -> Unit): Array<Field> {
		val slot = (Hash.mix(v.seed) and (KEPT - 1L)).toInt()
		kept.get(slot)?.let { if (it.key == v.seed) return it.all }
		val s = Hash.mix(v.seed + 0x5059)
		val fields = ArrayList<Field>()
		val count = if (v.kind == Volcanoes.Kind.REEF || v.old > QUIET || unit(s, 0) > MANY) 0 else 1 + (unit(s, 1) * 2.6).toInt()
		for (n in 0 until count) {
			val h = Hash.mix(s + 100 + n)
			val on = 2.0 * PI * unit(h, 0); val out = v.wide * (0.42 + 0.3 * unit(h, 1))
			val fx = cos(on) * out; val fz = sin(on) * out
			val wide = 60.0 + 70.0 * unit(h, 2)
			val pools = ArrayList<Pool>()
			for (k in 0 until 26) {
				val p = Hash.mix(h + 10 + k)
				val r = if (k == 0) 15.0 + 12.0 * unit(p, 0) else 3.5 + 8.0 * unit(p, 0) * unit(p, 1)
				val a = 2.0 * PI * unit(p, 2); val d = if (k == 0) 0.2 * wide * unit(p, 3) else wide * sqrt(unit(p, 3)) * 0.9
				val x = fx + cos(a) * d; val z = fz + sin(a) * d
				// (Room for each one's rim, and for some of the way down from it.)
				if (pools.any { (it.x - x) * (it.x - x) + (it.z - z) * (it.z - z) < (1.35 * (it.wide + r) + 12.0).let { m -> m * m } }) continue
				fun ground(ax: Double, az: Double): Land.Place = land.ground(mx + turn * ax, mz + turn * az, 1.0)
				val here = ground(x, z)
				// (On its own ground, not over a river's, a crater's or the sea.)
				if (here.fire == null || here.water != Land.NONE || here.bank != Land.NONE || here.height < land.settings.sea + 3.0) continue
				val round = (0 until 4).map { ground(x + r * cos(it * PI / 2.0), z + r * sin(it * PI / 2.0)) }
				if (round.any { it.water != Land.NONE || it.bank != Land.NONE } || round.maxOf { it.height } - round.minOf { it.height } > 7.0 + 0.3 * r) continue
				pools += Pool(x, z, r, floor((here.height + 2.0 * round.minOf { it.height }) / 3.0 + 0.5), 40.0 * unit(p, 4))
			}
			if (pools.isNotEmpty()) fields += Field(fx, fz, wide, unit(h, 3) < SOUR, pools.toTypedArray())
		}
		// (The places looked at were worked out where the one asked for had been.)
		if (count > 0) again()
		return fields.toTypedArray().also { kept.set(slot, Kept(v.seed, it)) }
	}

	/** The biggest pool of each field of [v]'s, for looking for them ([of]). */
	fun list(v: Volcanoes.Volcano, mx: Double, mz: Double, turn: Double): List<Land.Pool> =
		of(v, mx, mz, turn) {}.map { f -> f.pools.maxBy { it.wide }.let { Land.Pool(mx + turn * it.x, mz + turn * it.z, it.level, it.wide, f.sour) } }

	/** [place] (at [x], [z]) as springs have it, on the volcano [q] tells of. */
	fun at(x: Double, z: Double, place: Land.Place, q: Volcanoes.Query, again: () -> Unit): Land.Place {
		val v = q.volcano ?: return place
		val fire = place.fire!!
		if (place.water != Land.NONE || place.bank != Land.NONE) {
			// (A crater's lake that's sour: its shore too.)
			val held = if (place.water != Land.NONE) place.water else place.bank
			if (!v.sour || !q.within || place.height > held + SHORE) return place
			return place.with(fire.with(Land.Spring(true, true, place.height - held)))
		}
		val dx = q.dx; val dz = q.dz; val turn = q.turn
		for (field in of(v, x - turn * dx, z - turn * dz, turn, again)) {
			val ex = dx - field.x; val ez = dz - field.z
			val far = ex * ex + ez * ez
			if (far > (field.wide + 60.0) * (field.wide + 60.0)) continue
			var near: Pool? = null; var best = Double.MAX_VALUE; var edge = 0.0
			for (p in field.pools) {
				val px = dx - p.x; val pz = dz - p.z
				val d = sqrt(px * px + pz * pz)
				if (d > 3.0 * p.wide + 40.0) continue
				val ax = if (d > 0.0) px / d else 1.0; val az = if (d > 0.0) pz / d else 0.0
				val wide = p.wide * (1.0 + 0.45 * lumps.at(ax * 1.2 + p.seed, az * 1.2, p.seed, 2))
				if (d - wide < best) { best = d - wide; near = p; edge = d / wide }
			}
			val p = near ?: continue
			if (best < 0.0) {
				// (A shelf a block or so under, then down.)
				val bed = p.level - 1.0 - (1.5 + 0.3 * p.wide) * Land.smooth((0.72 - edge) / 0.45)
				return place.with(fire.with(Land.Spring(field.sour, false, edge)), bed, p.level)
			}
			if (best < RIM) return place.with(fire.with(Land.Spring(field.sour, false, edge)), p.level, bank = p.level)
			val by = 8.0 + 0.8 * p.wide
			val w = Land.smooth((best - RIM) / by)
			val high = p.level + (place.height - p.level) * w
			// (White with what's been left; ragged, further off.)
			val left = best < 0.7 * by + 9.0 * lumps.at(x / 19.0, z / 19.0, p.seed, 2)
			if (w >= 1.0 && !left) { if (far < field.wide * field.wide) return place.with(fire.with(Land.Spring(field.sour, false, Land.FAR))); continue }
			return place.with(fire.with(Land.Spring(field.sour, false, if (left) max(edge, 1.3) else Land.FAR)), high)
		}
		return place
	}

	private companion object {
		/** How many volcanoes that aren't older than so have any; and how many of their fields are sour. */
		const val MANY = 0.7
		const val QUIET = 0.7
		const val SOUR = 0.35
		/** How wide a pool's rim is, and how far up from a sour lake its shore is (blocks). */
		const val RIM = 3.0
		const val SHORE = 7.0
		const val KEPT = 256
	}
}
