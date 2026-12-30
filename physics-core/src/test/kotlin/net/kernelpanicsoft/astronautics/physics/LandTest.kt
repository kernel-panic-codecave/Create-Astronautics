package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.galaxy.GuyouMap
import net.kernelpanicsoft.astronautics.physics.land.Drainage
import net.kernelpanicsoft.astronautics.physics.land.GlobeNoise
import net.kernelpanicsoft.astronautics.physics.land.Land
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Realistic land: one on both sides of every edge and fold, its rivers held in their banks and running down to the sea. */
class LandTest {
	private val side = 2_000_000

	private fun land(seed: Long = 4L, settings: Land.Settings = Land.Settings(), dry: Boolean = false): Land {
		val globe = GuyouMap(side / 2.0)
		val noise = GlobeNoise(seed)
		return Land(seed, side, settings, { _, _ -> dry }) { x, z ->
			val at = DoubleArray(3)
			globe.toGlobe(x, z, at)
			(0.1 + 1.6 * noise.at(at[0] * 2.2, at[1] * 2.2, at[2] * 2.2, 5)).coerceIn(-1.0, 1.0)
		}
	}

	private val land by lazy { land() }

	/** Places inland (the first [n] tried that are), each from its own seed. */
	private fun inland(n: Int, seed: Int, least: Double = 0.0): List<Pair<Double, Double>> {
		val random = Random(seed)
		return generateSequence { random.nextDouble(0.0, side.toDouble()) to random.nextDouble(0.0, side.toDouble()) }
			.filter { land.inland.at(it.first, it.second) > least }.take(n).toList()
	}

	/** Squares [n] columns across, each about a river. */
	private fun rivers(count: Int, n: Int): List<Array<Array<Land.Place>>> = inland(4000, 7).asSequence().mapNotNull { (x, z) ->
		(0 until 60).firstOrNull { land.at(x + 25 * it, z).water != Land.NONE }?.let { x + 25 * it to z }
	}.take(count).map { (x, z) ->
		val x0 = floor(x) - n / 2 + 0.5; val z0 = floor(z) - n / 2 + 0.5
		Array(n) { j -> Array(n) { i -> land.at(x0 + i, z0 + j) } }
	}.toList()

	@Test
	fun `the same land for the same seed, whichever is asked first`() {
		val again = land()
		val places = inland(300, 1)
		val first = places.map { (x, z) -> land.at(x, z).height }
		assertEquals(first, places.reversed().map { (x, z) -> again.at(x, z).height }.reversed())
		assertTrue(places.zip(first).count { (p, h) -> abs(land(5L).at(p.first, p.second).height - h) > 1.0 } > 150, "another seed's is another")
	}

	@Test
	fun `round the planet and over its folds it is the same ground`() {
		for ((x, z) in inland(300, 2)) {
			val here = land.at(x, z)
			for ((ox, oz) in listOf(x + side to z, x to z - side, side / 2.0 - x to side / 2.0 - z)) {
				val there = land.at(ox, oz)
				assertEquals(here.height, there.height, 1e-3, "at $x, $z and $ox, $oz")
				assertEquals(here.water, there.water, 1e-3)
			}
		}
	}

	@Test
	fun `no cracks in it, and none too steep to be ground`() {
		var steps = 0; var steep = 0; var most = 0.0
		for ((x, z) in inland(400, 3)) {
			var last = land.at(x, z)
			for (k in 1..100) {
				val next = land.at(x + k, z)
				if (last.water == Land.NONE && next.water == Land.NONE) {
					val up = abs(next.height - last.height)
					steps++; most = max(most, up)
					if (up > 5.0) steep++
				}
				last = next
			}
		}
		println("LAND steps over 5 blocks: $steep of $steps, most $most")
		assertTrue(steep < steps / 500, "$steep of $steps steps over 5 blocks")
		assertTrue(most < 40.0, "a step of $most")
	}

	@Test
	fun `rivers are held in their banks`() {
		var rim = 0; var spills = 0; var falls = 0; var wet = 0
		for (square in rivers(30, 160)) for (j in 1 until square.size - 1) for (i in 1 until square.size - 1) {
			val here = square[j][i]
			if (here.water == Land.NONE) continue
			wet++
			assertTrue(here.height <= here.water - 1.0, "a bed with no room for its water")
			for ((di, dj) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
				val by = square[j + dj][i + di]
				if (by.water == Land.NONE) { rim++; if (by.inland > Land.COAST && by.height < here.water) spills++ }
				else if (abs(by.water - here.water) > 3.0) falls++
			}
		}
		println("LAND wet $wet, rim $rim, spills $spills, falls over 3 blocks $falls")
		assertTrue(wet > 5000 && spills <= rim / 200, "$spills of $rim banks lower than their river")
		assertTrue(falls <= wet / 200, "$falls falls in $wet")
	}

	@Test
	fun `a river followed down comes to the sea`() {
		// (Along the two widest sizes' channels, a few blocks at a time; each of them on its own, all at once.)
		val starts = inland(60, 11, 0.1)
		val walks = starts.parallelStream().map { (x, z) -> down(x, z) }.toList()
		val reached = walks.count { it.sea }; val ends = walks.sumOf { it.ends }; val rises = walks.count { it.rise > 0.5 }; val most = walks.maxOf { it.rise }
		for ((n, walk) in walks.withIndex()) if (!walk.sea) println("LAND river from ${starts[n]} left at ${walk.x}, ${walk.z} after ${walk.steps} steps")
		println("LAND rivers to the sea: $reached of ${starts.size}, rises $rises, most $most, dry ends $ends")
		assertEquals(starts.size, reached)
		assertEquals(0, ends, "rivers ending on land")
		assertEquals(0, rises, "water running up, by $most at most")
	}

	@Test
	fun `rivers run into one another, not across`() {
		for ((size, n) in listOf(100, 300).withIndex()) {
			val crossed = land.drainage.crossings(size, n, 4)
			println("LAND rivers of size $size that cross another: $crossed of $n")
			assertTrue(crossed <= n / 50, "$crossed of $n cross another")
		}
	}

	@Test
	fun `a stream that goes under the ground runs on through its cave and out lower down`() {
		val found = inland(1500, 21).asSequence().flatMap { (x, z) -> land.sunk(x, z) }.distinctBy { it.x.toInt() to it.z.toInt() }.take(12).toList()
		assertTrue(found.size == 12, "only ${found.size} streams under the ground")
		for (s in found) {
			val x0 = floor(min(s.x, s.outX)) - 130; val z0 = floor(min(s.z, s.outZ)) - 130
			val wide = (abs(s.outX - s.x) + 260).toInt(); val long = (abs(s.outZ - s.z) + 260).toInt()
			val places = Array(long) { j -> Array(wide) { i -> land.at(x0 + i + 0.5, z0 + j + 0.5) } }
			val caves = Array(long) { j -> Array(wide) { i -> places[j][i].let { p -> land.cave(x0 + i + 0.5, z0 + j + 0.5, p.height, p.water != Land.NONE, p.hole, p.fire, p.stream) } } }
			// (Its water's top: a river's, or a cave's.)
			fun water(i: Int, j: Int): Double = places[j][i].water.takeIf { it != Land.NONE } ?: caves[j][i]?.takeIf { it.stream && it.floor < it.level }?.level ?: Land.NONE
			assertTrue(s.outLevel <= s.level, "out higher than in, at ${s.x}, ${s.z}")
			// (From just inside where it goes in, along its water, to where it's a river again at the lower end.)
			val from = (s.z - z0).toInt() * wide + (s.x - x0).toInt(); val to = (s.outZ - z0).toInt() * wide + (s.outX - x0).toInt()
			val open = ArrayDeque(listOf(from)); val seen = hashSetOf(from)
			while (open.isNotEmpty()) {
				val k = open.removeFirst(); val i = k % wide; val j = k / wide
				for ((di, dj) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
					val a = i + di; val b = j + dj
					if (a !in 0 until wide || b !in 0 until long || water(a, b) == Land.NONE || !seen.add(b * wide + a)) continue
					assertTrue(abs(water(a, b) - water(i, j)) <= 2.0, "its water falls ${water(i, j)} to ${water(a, b)} at ${x0 + a}, ${z0 + b}")
					open += b * wide + a
				}
			}
			assertTrue(to in seen, "no water through from ${s.x}, ${s.z} to ${s.outX}, ${s.outZ}")
			var under = 0
			for (j in 1 until long - 1) for (i in 1 until wide - 1) {
				val cave = caves[j][i]?.takeIf { it.stream } ?: continue
				val place = places[j][i]
				if (place.stream!!.off < 1.0 && place.stream.end > 8.0) { under++; assertTrue(cave.roof - cave.level > 4.0 && place.height - cave.roof > 3.0, "roof ${cave.roof} over ${cave.level}, ground ${place.height} at ${x0 + i}, ${z0 + j}") }
				// (Held in: rock beside it, or the bank, or more water.)
				if (cave.floor < cave.level) for ((di, dj) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
					val by = caves[j + dj][i + di]; val beside = places[j + dj][i + di]
					if (by == null || !by.stream) assertTrue(beside.height >= cave.level - 1.0 || beside.water != Land.NONE, "open beside it at ${x0 + i}, ${z0 + j}")
					else assertTrue(by.floor < by.level || by.floor >= cave.level, "a bank ${by.floor} under its water ${cave.level} at ${x0 + i}, ${z0 + j}")
				}
			}
			assertTrue(under > 60, "only $under under the ground at ${s.x}, ${s.z}")
		}
	}

	@Test
	fun `lakes lie level, held in their shores, and where it is dry a few rivers end in one`() {
		for (dry in listOf(false, true)) {
			val land = land(dry = dry)
			fun at(x: Double, z: Double): Pair<Drainage.Query, Land.Country> { val q = Drainage.Query(); val c = Land.Country(); land.country(x, z, c); land.drainage.ask(x, z, c, 5, q); return q to c }
			val found = inland(60_000, 21, if (dry) 0.25 else 0.0).parallelStream().filter { (x, z) -> at(x, z).first.lake }.toList()
			var wet = 0; var rim = 0; var spills = 0; var steps = 0; var most = 0.0; var deepest = 0.0; var ends = 0
			for ((x, z) in found.take(40)) {
				val level = land.at(x, z).water
				if (at(x, z).first.down < 1.0) ends++
				for ((dx, dz) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
					var last = land.at(x, z)
					for (k in 1..900) {
						val px = x + k * dx; val pz = z + k * dz
						val next = land.at(px, pz)
						if (next.water == Land.NONE) { rim++; if (next.inland > Land.COAST && next.height < last.water) spills++; break }
						// (Between a lake and its shore, or out in one of its rivers.)
						if (!at(px, pz).first.lake) { last = next; continue }
						wet++; deepest = max(deepest, next.water - next.height)
						if (next.water != level) steps++
						most = max(most, abs(next.water - last.water))
						last = next
					}
				}
			}
			println("LAND lakes, dry $dry: ${found.size} found, wet $wet, off their level $steps, most at once $most, deepest $deepest, rim $rim, spills $spills, at a river's end $ends")
			assertTrue(found.size > 20 && deepest > 6.0, "${found.size} lakes, $deepest deep")
			assertTrue(steps <= wet / 50, "$steps of $wet off their lake's level")
			assertTrue(spills <= rim / 50, "$spills of $rim shores lower than their lake")
			assertEquals(dry, ends > 0, "lakes with no way out: $ends")
		}
	}

	private class Walk(val sea: Boolean, val ends: Int, val rise: Double, val x: Double, val z: Double, val steps: Int)

	/** Down the river from ([sx], [sz]): whether it came to the sea, how often it ended on land, and the most it rose. */
	private fun down(sx: Double, sz: Double): Walk {
		val country = Land.Country(); val q = Drainage.Query()
		var x = sx; var z = sz
		var level = Double.MAX_VALUE; var left = Double.MAX_VALUE
		var ends = 0; var rise = 0.0; var wet = false
		for (k in 0 until 60_000) {
			land.country(x, z, country)
			if (country.inland < Land.COAST) return Walk(true, ends, rise, x, z, k)
			land.drainage.ask(x, z, country, 2, q)
			if (q.level > level - 1e-9 && q.down > left - 1e-6) {
				// (At the end of one, and the next turns sharply from it: whichever way by here is lowest, or if level, nearest the sea.)
				val ox = q.x; val oz = q.z
				var least = Double.MAX_VALUE; var nearest = Double.MAX_VALUE
				for (turn in 0 until 16) {
					val tx = ox + 30.0 * cos(turn * PI / 8); val tz = oz + 30.0 * sin(turn * PI / 8)
					land.country(tx, tz, country)
					land.drainage.ask(tx, tz, country, 2, q)
					if (q.level < least - 1e-6 || q.level < least + 1e-6 && q.down < nearest) { least = q.level; nearest = q.down; x = tx; z = tz }
				}
				land.country(x, z, country)
				land.drainage.ask(x, z, country, 2, q)
			}
			if (k > 0) rise = max(rise, q.level - level)
			level = q.level; left = q.down
			// (A river, once it's one, is till the sea.)
			if (k % 8 == 0 && land.inland.at(q.x, q.z) > Land.COAST + 0.01) {
				val water = land.at(q.x, q.z).water != Land.NONE
				if (wet && !water) ends++
				wet = wet || water
			}
			val run = sqrt(q.runX * q.runX + q.runZ * q.runZ)
			x = q.x + q.runX / run * 12.0; z = q.z + q.runZ / run * 12.0
		}
		return Walk(false, ends, rise, x, z, 60_000)
	}

	@Test
	fun `a side valley's glacier ends where a greater one has cut its ground away`() {
		val land = Land(20L, 8_000_000, Land.Settings(1.0, true, 63.0, Land.Beds(1.0, 1.0, 1.0, 0.0), Land.Volcanism(0.3, 0.015, 0.3, 0.2, 1.0, 0.4, true), true), { _, _ -> false },
			{ _, _, out -> out[0] = -0.6; out[1] = -1.0e9; out[2] = 0.0 }) { _, _ -> 0.3 }
		// (Where they stood on as towers, 70 blocks and more over the ground.)
		for ((x, z) in listOf(1774399.0 to 243445.0, -2449875.0 to -24522.0, 2314278.0 to -1476111.0, -1896786.0 to 59364.0, 1899299.0 to -633647.0)) {
			val deep = (-15..15).flatMap { j -> (-15..15).map { i -> land.at(x + i * 8, z + j * 8).let { p -> p.ice?.let { p.height - it.ground } ?: 0.0 } } }
			assertTrue(deep.any { it > 5.0 }, "no ice by $x, $z")
			assertTrue(deep.all { it < 60.0 }, "ice ${deep.max()} thick by $x, $z")
		}
		// (And the greater one goes on under it.)
		assertTrue(land.at(1774399.0, 243445.0).ice != null)
	}

	@Test
	fun `from far off it is as high as from near`() {
		var sum = 0.0; var square = 0.0; val places = inland(150, 5)
		for ((x, z) in places) {
			var near = 0.0; var far = 0.0
			for (j in 0 until 16) for (i in 0 until 16) {
				near += land.at(x + i * 32, z + j * 32).height / 256
				far += land.at(x + i * 32, z + j * 32, 256.0).height / 256
			}
			sum += far - near; square += (far - near) * (far - near)
		}
		val mean = sum / places.size; val spread = sqrt(square / places.size)
		println("LAND far less near: $mean, spread $spread")
		assertTrue(abs(mean) < 6.0 && spread < 14.0, "$mean, $spread")
	}
}
