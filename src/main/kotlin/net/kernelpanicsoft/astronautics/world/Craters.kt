package net.kernelpanicsoft.astronautics.world

import com.mojang.serialization.Codec
import com.mojang.serialization.MapCodec
import com.mojang.serialization.codecs.RecordCodecBuilder
import dev.nyon.klf.MOD_BUS
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.physics.galaxy.GuyouMap
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.util.KeyDispatchDataCodec
import net.minecraft.util.Mth
import net.minecraft.world.level.levelgen.DensityFunction
import net.minecraft.world.level.levelgen.DensityFunctions
import net.minecraft.world.level.levelgen.SurfaceRules
import net.minecraft.world.level.levelgen.synth.NormalNoise
import net.neoforged.neoforge.registries.DeferredRegister
import java.util.concurrent.atomic.AtomicReferenceArray
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Impact craters on an airless world: a field of them over a planet, as a height ([Field.height]) laid on its terrain
 * ([Gradient]), and what they leave on its ground: lava in the old basins ([Field.lava]), pale rubble round the fresh
 * ([Field.fresh]), and paler rims and darker floors on all of them ([Field.tone]): how they're seen when their star's behind
 * whoever's looking, a full Moon's, and nothing on it has a shadow.
 *
 * They come in sizes, each a third the last's and nine times as many, from basins a third of the world's radius down to
 * [smallest] blocks; [chance] how many of the places for one have it. Each is a bowl ([depth] of its radius deep below
 * the ground round it) in a raised rim ([rim] of its radius), its ejecta thinning out past that. The bigger, the shallower
 * for their width, none ever more than [deepest] blocks; flat-floored, with a peak in the middle of the large.
 */
data class Craters(
	val depth: Double = 0.35,
	val rim: Double = 0.07,
	val deepest: Double = 45.0,
	val chance: Double = 0.6,
	val smallest: Double = 5.0,
) {
	/** The field of these craters over [shape], from [seed]. */
	fun field(shape: PlanetNoise.Shape, seed: Long): Field = Field(this, shape, seed)

	/**
	 * What the craters make of each column of a planet's ground.
	 *
	 * The three biggest sizes are placed one by one on the globe of a ground that folds ([Big]), so they're round on it
	 * wherever they are, corners and folds with them. The rest are in cells on the ground, a crater to a cell at most, which
	 * wrap with it; by a corner, laid on the globe there ([round]).
	 */
	class Field(val craters: Craters, val shape: PlanetNoise.Shape, val seed: Long) {
		/** The world's radius, in blocks of its ground: of a globe with as much of it. */
		private val radius = sqrt(shape.side.toDouble() * shape.sideZ / (4.0 * PI))

		/** Each size in cells: its cells east-west and north-south across the rectangle (whole numbers of them, so they wrap), and its biggest radius. */
		private class Size(val cells: Int, val cellsZ: Int, val biggest: Double)

		private val sizes = generateSequence(radius * if (shape.folded) BIGGEST / 27.0 else BIGGEST) { it / 3.0 }.takeWhile { it >= craters.smallest }.map { biggest ->
			val spacing = biggest * APART
			// (On a ground that folds, a whole number to half of it, and the same as far round north to south: its lattice
			// then on itself turned half round about a corner.)
			val folded = 2 * max(1, (shape.half / spacing).roundToInt())
			if (shape.folded) Size(folded, folded, biggest)
			else Size(max(1, (shape.side / spacing).roundToInt()), max(1, (shape.sideZ / spacing).roundToInt()), biggest)
		}.toList()

		/** Those placed on the globe, the biggest first; none on a ground that doesn't fold. */
		private val bigs: List<Big> = shape.globe?.let { place() } ?: emptyList()

		/** Which of [bigs] reach each part of the ground ([BINS] by half that), as they're first asked for. */
		private val bins = AtomicReferenceArray<IntArray>(BINS * BINS / 2)

		/** What's at a column: how far its ground's raised, how much of it's lava, how fresh its rubble is (each 0 to 1), and how pale it is ([tone]). */
		private class Sum {
			var height = 0.0
			var lava = 0.0
			var fresh = 0.0
			var tone = 0.0

			fun clear() { height = 0.0; lava = 0.0; fresh = 0.0; tone = 0.0 }
		}

		/** The columns a thread's lately asked for (the gradients ask for the same one many times), and room to work one out. */
		private class Recent {
			var least = 0.0
			val keys = LongArray(512) { Long.MIN_VALUE }
			val sums = Array(512) { Sum() }
			val at = DoubleArray(3)
		}

		private val recent = ThreadLocal.withInitial { Recent() }

		/** How far the ground's raised (down, in a crater) at column ([x], [z]). */
		fun height(x: Int, z: Int): Double = at(x, z).height

		/** Whether there's old lava at column ([x], [z]). */
		fun lava(x: Int, z: Int): Boolean = at(x, z).lava > 0.5

		/** How much of the ground at column ([x], [z]) is a fresh crater's rubble, 0 to 1. */
		fun fresh(x: Int, z: Int): Double = at(x, z).fresh

		/** How much paler (darker, below 0) than the ground round it column ([x], [z])'s is, by what its patches' noise is moved (PlanetStyles.Patch). */
		fun tone(x: Int, z: Int): Double = at(x, z).tone.coerceIn(-PALE, PALE)

		private fun at(x: Int, z: Int): Sum {
			val recent = recent.get()
			val least = LEAST.get()
			if (recent.least != least) { recent.keys.fill(Long.MIN_VALUE); recent.least = least }
			val key = (x.toLong() shl 32) or (z.toLong() and 0xffffffffL)
			val slot = ((key * -0x61c8864680b583ebL) ushr 55).toInt()
			val sum = recent.sums[slot]
			if (recent.keys[slot] == key) return sum
			compute(x, z, least, recent.at, sum)
			recent.keys[slot] = key
			return sum
		}

		private fun compute(x: Int, z: Int, least: Double, at: DoubleArray, sum: Sum) {
			sum.clear()
			val side = shape.side
			val folded = shape.folded
			if (bigs.isNotEmpty()) big(x, z, least, at, sum)
			val sideZ = if (folded) side else shape.sideZ
			val u = (if (folded) x else x - (shape.centreX - shape.half)).mod(side).toDouble()
			val v = (if (folded) z else z - (shape.centreZ - shape.halfZ)).mod(sideZ).toDouble()
			// (By a corner a folding ground turns about: those with their middles near it laid on the globe round it, round there.)
			val by = if (folded) WholeNoise.Corner.by(x.toDouble(), z.toDouble(), side.toDouble()) else null
			for ((octave, size) in sizes.withIndex()) {
				if (size.biggest < least) break
				if (by != null) round(by, octave, size, least, sum)
				val cell = side.toDouble() / size.cells
				val cellZ = sideZ.toDouble() / size.cellsZ
				val ci = (u / cell).toInt()
				val cj = (v / cellZ).toInt()
				for (di in -1..1) for (dj in -1..1) {
					val i = (ci + di).mod(size.cells)
					val j = (cj + dj).mod(size.cellsZ)
					// (Each cell and the one it's turned onto are one: its crater the first's, turned round in the second.)
					val i2 = (size.cells / 2 - 1 - i).mod(size.cells)
					val j2 = (size.cellsZ / 2 - 1 - j).mod(size.cellsZ)
					if (folded && i == i2 && j == j2) continue
					val turned = folded && (j2 < j || j2 == j && i2 < i)
					val r = if (turned) random(octave, i2, j2) else random(octave, i, j)
					if (unit(r, 0) >= craters.chance) continue
					val radius = radius(size.biggest, r)
					if (radius < least) continue
					// (Its centre in its cell; the way to it the short way round the square.)
					val cx = (i + if (turned) 1.0 - unit(r, 2) else unit(r, 2)) * cell
					val cz = (j + if (turned) 1.0 - unit(r, 3) else unit(r, 3)) * cellZ
					val dx = wrap(u - cx, side.toDouble())
					val dz = wrap(v - cz, sideZ.toDouble())
					if (dx * dx + dz * dz >= REACH * REACH * radius * radius) continue
					if (by != null && (WholeNoise.Corner.by(cx, cz, side.toDouble())?.out(side.toDouble()) ?: 1.0) < OWN) continue
					if (turned) add(sum, r, radius, -dx, -dz, floods(r, radius)) else add(sum, r, radius, dx, dz, floods(r, radius))
				}
			}
			// (However many are one in another, there's still ground under the lowest.)
			if (sum.height < -LOW) sum.height = -LOW - LOWER * (1.0 - exp((sum.height + LOW) / LOWER))
		}

		/** Adds [size]'s craters round a corner to [sum], at [by] by it. */
		private fun round(by: WholeNoise.Corner, octave: Int, size: Size, least: Double, sum: Sum) {
			val within = OWN * sqrt(0.5) * GuyouMap.SQUASHED * shape.half
			val cell = shape.side.toDouble() / size.cells
			val ci = floor(by.x / cell).toInt()
			val cj = floor(by.z / cell).toInt()
			for (i in ci - 1..ci + 1) for (j in cj - 1..cj + 1) {
				val r = random(octave + sizes.size * (by.which + 1), i, j)
				if (unit(r, 0) >= craters.chance) continue
				val cx = (i + unit(r, 2)) * cell
				val cz = (j + unit(r, 3)) * cell
				if (cx * cx + cz * cz >= within * within) continue
				val radius = radius(size.biggest, r)
				if (radius >= least) add(sum, r, radius, by.x - cx, by.z - cz, floods(r, radius))
			}
		}

		private fun radius(biggest: Double, r: Long) = biggest * (0.35 + 0.65 * unit(r, 1))

		/** Whether a crater in a cell is flooded: on a ground that doesn't fold, which has no [bigs], some of its biggest; else those do for it. */
		private fun floods(r: Long, radius: Double): Boolean =
			shape.globe == null && unit(r, 4) < FLOODED * Mth.clamp((radius / this.radius - 0.02) / 0.1, 0.0, 1.0)

		/**
		 * Adds to [sum] what the crater of [r] (its random number), [radius] blocks wide from its middle to its rim, does
		 * ([dx], [dz]) blocks from its middle: after all those bigger than it. A [basin]'s flooded with lava, its shore [ragged] (of its
		 * radius, farther out or in) there.
		 */
		private inline fun add(sum: Sum, r: Long, radius: Double, dx: Double, dz: Double, basin: Boolean, ragged: () -> Double = { 0.0 }) {
			val off = sqrt(dx * dx + dz * dz)
			val d = off / radius
			if (d >= REACH) return
			val share = radius / this.radius
			// (Most are older than the lava: where it lies, they're under it.)
			val fresh = !basin && unit(r, 5) < FRESH
			val left = if (!basin && unit(r, 5) < YOUNG) 1.0 else 1.0 - sum.lava
			val shallow = 1.0 / (1.0 + radius * craters.depth / craters.deepest)
			val deep = craters.depth * radius * shallow
			val rim = craters.rim * radius * shallow
			val flat = 0.75 * Mth.clamp(ln(radius / 25.0) / ln(40.0), 0.0, 1.0)
			val floor = -deep + if (basin) FILL * (deep + rim) else 0.0
			var h = when {
				d >= 1.0 -> rim * (1.0 / (d * d * d) - EDGE) / (1.0 - EDGE)
				d <= flat -> -deep
				else -> { val t = (d - flat) / (1.0 - flat); rim - (deep + rim) * (1.0 - t * t) }
			}
			if (basin) {
				h = max(h, floor)
				// (Its shore's not a ring: it bulges a few ways.)
				val c = if (off > 0.0) dx / off else 1.0
				val s = if (off > 0.0) dz / off else 0.0
				val c2 = c * c - s * s; val s2 = 2.0 * c * s
				val c3 = c2 * c - s2 * s; val s3 = s2 * c + c2 * s
				val c5 = c3 * c2 - s3 * s2; val s5 = s3 * c2 + c3 * s2
				val shore = d * (1.0 + 0.1 * bulge(r, 6, c2, s2) + 0.08 * bulge(r, 7, c3, s3) + 0.05 * bulge(r, 8, c5, s5)) + if (d in 0.45..1.55) ragged() else 0.0
				sum.lava = max(sum.lava, Mth.clamp((0.94 - shore) / 0.04, 0.0, 1.0))
			} else if (radius > 120.0 && share < 0.12 && d < 0.2) {
				val t = 1.0 - d * d / 0.04
				h += 0.45 * deep * t * t
			}
			sum.height += h * left
			if (!basin) {
				// (Its rim's fresh rock, slid clean, its floor where the dust gathers: the plainer the younger it is.)
				val ring = (d - 0.92) / 0.2
				val dusty = Mth.clamp(1.0 - d / 0.7, 0.0, 1.0)
				val pale = exp(-ring * ring) - 0.6 * min(1.0, 2.0 * dusty) + if (d > 1.0) 0.3 * (REACH - d) / (REACH - 1.0) else 0.0
				sum.tone += PALE * (1.0 - 0.7 * unit(r, 5)) * pale * left
			}
			if (fresh) sum.fresh = max(sum.fresh, if (d < 1.0) 0.9 else 0.9 * (1.0 - (d - 1.0) / (REACH - 1.0)))
		}

		/** How far a shore bulges one of its ways ([c], [s]: which way it is, so many times round), turned as [r]'s [n]th number has it. */
		private fun bulge(r: Long, n: Int, c: Double, s: Double): Double = (2.0 * PI * unit(r, n)).let { cos(it) * c + sin(it) * s }

		/** One of the biggest, on the globe: its middle ([x], [y], [z], a unit vector) and two ways square to it along the globe there. */
		private class Big(val r: Long, val radius: Double, val x: Double, val y: Double, val z: Double, val rays: Rays?, val basin: Boolean = false) {
			val ax: Double; val ay: Double; val az: Double
			val bx: Double; val by: Double; val bz: Double

			/** How far from its middle anything of it is, in blocks. */
			val reach = radius * max(REACH, rays?.length ?: 0.0)

			init {
				// (Square to it and to whichever axis is least along it.)
				val k = if (abs(x) <= abs(y) && abs(x) <= abs(z)) 0 else if (abs(y) <= abs(z)) 1 else 2
				val px = if (k == 0) 1.0 else 0.0; val py = if (k == 1) 1.0 else 0.0; val pz = if (k == 2) 1.0 else 0.0
				val cx = y * pz - z * py; val cy = z * px - x * pz; val cz = x * py - y * px
				val c = sqrt(cx * cx + cy * cy + cz * cz)
				ax = cx / c; ay = cy / c; az = cz / c
				bx = y * az - z * ay; by = z * ax - x * az; bz = x * ay - y * ax
			}
		}

		/** The rays of rubble thrown out from a fresh one: which way each goes ([c], [s]), how wide it starts and how long it is, in its radii. */
		private class Rays(val c: DoubleArray, val s: DoubleArray, val wide: DoubleArray, val long: DoubleArray) {
			val length = long.max()

			/** How much of the ground ([u], [v]) radii from the crater's middle is under a ray. */
			fun at(u: Double, v: Double): Double {
				var most = 0.0
				for (k in c.indices) {
					val along = u * c[k] + v * s[k]
					if (along <= 0.0 || along >= long[k]) continue
					val out = 1.0 - along / long[k]
					val across = abs(v * c[k] - u * s[k]) / (wide[k] * sqrt(out))
					if (across < 1.0) most = max(most, min(1.0, 2.0 * (1.0 - across)) * min(1.0, 0.45 + out))
				}
				return most
			}
		}

		/** The [bigs], each size's scattered over the globe, none two of a size much one in another. */
		private fun place(): List<Big> {
			val all = ArrayList<Big>()
			// (The basins the lava filled, running into one another: on a moon that keeps one side to its planet (PlanetNoise.Shape.faces)
			// most of them together on that side, as our Moon's are, and a few small ones anywhere; on any other world, all anywhere.)
			for (n in 0 until SEAS + STRAY) for (attempt in 0 until 12) {
				val r = random(-1 - BIGS, n, attempt)
				val stray = n >= SEAS
				val up = if (stray || !shape.faces) 2.0 * unit(r, 2) - 1.0 else 1.0 - (1.0 - SIDE) * unit(r, 2)
				val turn = 2.0 * PI * unit(r, 3)
				val across = sqrt(1.0 - up * up)
				val y = across * cos(turn); val z = across * sin(turn)
				val wide = radius * BIGGEST * if (stray) 0.1 + 0.18 * unit(r, 1) else LEAST_SEA + (1.0 - LEAST_SEA) * unit(r, 1) * unit(r, 1)
				val clear = all.all { o ->
					val apart = 0.6 * (o.radius + wide) / radius
					(o.x - up) * (o.x - up) + (o.y - y) * (o.y - y) + (o.z - z) * (o.z - z) > apart * apart
				}
				if (!clear) continue
				all += Big(r, wide, up, y, z, null, basin = true)
				break
			}
			if (shape.faces) toMiddle(all)
			for (octave in 0 until BIGS) {
				val biggest = radius * BIGGEST / 3.0.pow(octave.toDouble())
				val from = all.size
				val count = (4.0 * PI * (radius / (biggest * APART)) * (radius / (biggest * APART)) * craters.chance).roundToInt()
				for (n in 0 until count) for (attempt in 0 until 12) {
					val r = random(-1 - octave, n, attempt)
					val z = 2.0 * unit(r, 2) - 1.0
					val turn = 2.0 * PI * unit(r, 3)
					val across = sqrt(1.0 - z * z)
					val x = across * cos(turn); val y = across * sin(turn)
					val wide = radius(biggest, r)
					val clear = (from until all.size).all { k ->
						val o = all[k]
						val apart = 0.85 * (o.radius + wide) / radius
						(o.x - x) * (o.x - x) + (o.y - y) * (o.y - y) + (o.z - z) * (o.z - z) > apart * apart
					}
					if (!clear) continue
					val rayed = octave > 0 && unit(r, 5) < FRESH * RAYED
					all += Big(r, wide, x, y, z, if (rayed) rays(r) else null)
					break
				}
			}
			return all.sortedByDescending { it.radius }
		}

		/** Turns [seas] (but the strays) over the globe together, the least they can be, so that as a whole they're about its ground's middle: chance has them well off to one side of it on some worlds. */
		private fun toMiddle(seas: MutableList<Big>) {
			val together = seas.filter { it.radius >= radius * BIGGEST * LEAST_SEA }
			var x = 0.0; var y = 0.0; var z = 0.0
			for (o in together) { val by = o.radius * o.radius; x += by * o.x; y += by * o.y; z += by * o.z }
			val far = sqrt(x * x + y * y + z * z)
			x /= far; y /= far; z /= far
			// (Half a turn about the way half way from there to the middle, then half a turn about the middle.)
			val half = sqrt((x + 1.0) * (x + 1.0) + y * y + z * z)
			val hx = (x + 1.0) / half; val hy = y / half; val hz = z / half
			seas.replaceAll { o ->
				if (o !in together) return@replaceAll o
				val along = 2.0 * (o.x * hx + o.y * hy + o.z * hz)
				Big(o.r, o.radius, along * hx - o.x, o.y - along * hy, o.z - along * hz, null, basin = true)
			}
		}

		/** How ragged a shore is at the way out ([x], [y], [z]): from bays as wide as a small basin down to a thousandth of the world's radius, about 0. */
		private fun rough(x: Double, y: Double, z: Double): Double {
			var sum = 0.0; var by = 0.24; var fine = 5.0
			for (octave in 0 until 8) {
				sum += by * smooth(x * fine, y * fine, z * fine, octave)
				by *= 0.62; fine *= 2.1
			}
			return sum
		}

		/** Noise, -1 to 1, a cell a unit across: random at its cells' corners, eased between them. */
		private fun smooth(x: Double, y: Double, z: Double, octave: Int): Double {
			val i = floor(x).toInt(); val j = floor(y).toInt(); val k = floor(z).toInt()
			fun ease(t: Double) = t * t * (3.0 - 2.0 * t)
			val u = ease(x - i); val v = ease(y - j); val w = ease(z - k)
			fun corner(a: Int, b: Int, c: Int) = 2.0 * unit(random(100 + octave, i + a, j + b) xor (k + c) * 0x5851F42D4C957F2DL, 0) - 1.0
			fun row(b: Int, c: Int) = corner(0, b, c) * (1.0 - u) + corner(1, b, c) * u
			return (row(0, 0) * (1.0 - v) + row(1, 0) * v) * (1.0 - w) + (row(0, 1) * (1.0 - v) + row(1, 1) * v) * w
		}

		private fun rays(r: Long): Rays {
			val n = 7 + (unit(r, 9) * 7).toInt()
			val turns = DoubleArray(n) { 2.0 * PI * (it + 0.9 * unit(r, 10 + it)) / n }
			return Rays(DoubleArray(n) { cos(turns[it]) }, DoubleArray(n) { sin(turns[it]) },
				DoubleArray(n) { 0.15 + 0.35 * unit(r, 30 + it) }, DoubleArray(n) { 4.0 + 8.0 * unit(r, 50 + it) * unit(r, 70 + it) })
		}

		/** Adds the [bigs] to [sum] at column ([x], [z]) ([at]: room for its place on the globe). */
		private fun big(x: Int, z: Int, least: Double, at: DoubleArray, sum: Sum) {
			val globe = shape.globe!!
			globe.home(x.toDouble(), z.toDouble(), at)
			val i = ((at[0] / shape.side + 0.5) * BINS).toInt().coerceIn(0, BINS - 1)
			val j = ((at[1] / shape.sideZ + 0.5) * BINS / 2).toInt().coerceIn(0, BINS / 2 - 1)
			val near = bins.get(j * BINS + i) ?: near(i, j).also { bins.set(j * BINS + i, it) }
			if (near.isEmpty()) return
			globe.toGlobe(x.toDouble(), z.toDouble(), at)
			// (The same for all the basins there, so where they've run together their shore's one.)
			var ragged = Double.NaN
			for (k in near) {
				val big = bigs[k]
				if (big.radius < least) break
				val ox = at[0] - big.x; val oy = at[1] - big.y; val oz = at[2] - big.z
				val off = sqrt(ox * ox + oy * oy + oz * oz) * radius
				if (off >= big.reach) continue
				// (Which way it is along the globe, as far as it is.)
				val a = ox * big.ax + oy * big.ay + oz * big.az
				val b = ox * big.bx + oy * big.by + oz * big.bz
				val flat = sqrt(a * a + b * b)
				val by = if (flat > 0.0) off / flat else 0.0
				add(sum, big.r, big.radius, a * by, b * by, big.basin) {
					if (ragged.isNaN()) ragged = rough(at[0], at[1], at[2])
					ragged
				}
				big.rays?.let { sum.fresh = max(sum.fresh, it.at(a * by / big.radius, b * by / big.radius)) }
			}
		}

		/** Which of the [bigs] reach part ([i], [j]) of the ground. */
		private fun near(i: Int, j: Int): IntArray {
			val globe = shape.globe!!
			val wide = shape.side.toDouble() / BINS
			fun at(u: Double, v: Double) = DoubleArray(3).also { globe.toGlobe(-shape.half + (i + u) * wide, -shape.halfZ + (j + v) * wide, it) }
			fun off(a: DoubleArray, x: Double, y: Double, z: Double) = sqrt((a[0] - x) * (a[0] - x) + (a[1] - y) * (a[1] - y) + (a[2] - z) * (a[2] - z)) * radius
			val middle = at(0.5, 0.5)
			var round = 0.0
			for (a in 0..4) for (b in 0..4) if (a % 4 == 0 || b % 4 == 0) { val p = at(a / 4.0, b / 4.0); round = max(round, off(middle, p[0], p[1], p[2])) }
			return bigs.indices.filter { off(middle, bigs[it].x, bigs[it].y, bigs[it].z) < 1.1 * round + bigs[it].reach }.toIntArray()
		}

		private fun wrap(d: Double, side: Double): Double = d - side * (d / side).roundToLong()

		private fun random(octave: Int, i: Int, j: Int): Long {
			var r = seed xor (octave * 0x9E3779B97F4A7C15uL.toLong()) xor (i * 0x632BE59BD9B4E019L) xor (j * 0x8CB92BA72F3D8DD7uL.toLong())
			r = (r xor (r ushr 33)) * -0xae502812aa7333L
			r = (r xor (r ushr 33)) * -0x3b314601e57a13adL
			return r xor (r ushr 33)
		}

		/** The [n]th of a few numbers in [0, 1) from [r]. */
		private fun unit(r: Long, n: Int): Double {
			var s = r + n * 0x9E3779B97F4A7C15uL.toLong()
			s = (s xor (s ushr 30)) * -0x40a7b892e31b1a47L
			s = (s xor (s ushr 27)) * -0x6b2fb644ecceee15L
			s = s xor (s ushr 31)
			return (s ushr 11) * (1.0 / (1L shl 53))
		}
	}

	/**
	 * [gradient] (one of the terrain's heights: its depth, its slides) read with the ground raised by [field] in each
	 * column: what was at y is at y + h. Its x and z untouched, so the noise chunk's caches and interpolation work as
	 * they did.
	 */
	class Gradient(val gradient: DensityFunctions.YClampedGradient, val field: Field) : DensityFunction.SimpleFunction {
		override fun compute(context: DensityFunction.FunctionContext): Double =
			Mth.clampedMap(context.blockY() - field.height(context.blockX(), context.blockZ()),
				gradient.fromY().toDouble(), gradient.toY().toDouble(), gradient.fromValue(), gradient.toValue())

		override fun minValue(): Double = gradient.minValue()
		override fun maxValue(): Double = gradient.maxValue()
		override fun codec(): KeyDispatchDataCodec<out DensityFunction> = KeyDispatchDataCodec.of(MapCodec.unit(this))
	}

	/** A cratered planet's climate's [depth], with its [field]: how its biomes (PlanetBiomeSource), given only its climate, come by it. */
	class Depth(val depth: DensityFunction, val field: Field) : DensityFunction {
		override fun compute(context: DensityFunction.FunctionContext): Double = depth.compute(context)
		override fun fillArray(values: DoubleArray, provider: DensityFunction.ContextProvider) = depth.fillArray(values, provider)
		override fun mapAll(visitor: DensityFunction.Visitor): DensityFunction = visitor.apply(Depth(depth.mapAll(visitor), field))
		override fun minValue(): Double = depth.minValue()
		override fun maxValue(): Double = depth.maxValue()
		override fun codec(): KeyDispatchDataCodec<out DensityFunction> = KeyDispatchDataCodec.of(MapCodec.unit(this))
	}

	/** Whether a column's ground is a fresh crater's rubble, as a surface rule asks: ragged where it thins out ([RUBBLE]). */
	object Fresh : SurfaceRules.ConditionSource {
		private val CODEC = KeyDispatchDataCodec.of(MapCodec.unit(this))

		override fun codec(): KeyDispatchDataCodec<out SurfaceRules.ConditionSource> = CODEC

		override fun apply(context: SurfaceRules.Context): SurfaceRules.Condition {
			val field = PlanetSurfaces.craters(context.randomState) ?: return SurfaceRules.Condition { false }
			val noise = context.randomState.getOrCreateNoise(RUBBLE)
			return SurfaceRules.Condition {
				val x = context.blockX
				val z = context.blockZ
				val fresh = field.fresh(x, z)
				fresh > 0.0 && fresh + 0.6 * PlanetSurfaces.surfaceNoise(noise, x.toDouble(), 0.0, z.toDouble(), 1.0) { nx, nz -> noise.getValue(nx, 0.0, nz) } > 0.5
			}
		}
	}

	companion object {
		/** The biggest crater, of its world's radius; how many sizes from it down are placed on the globe; and how far apart each size's places are, of its biggest's radius. */
		private const val BIGGEST = 0.32
		private const val BIGS = 3
		private const val APART = 2.67

		/** How far out from its middle a crater's ejecta go, of its radius (less than a cell, so only those next to one's reach into it); and what a cube falls to by there. */
		private const val REACH = 2.4
		private const val EDGE = 1.0 / (REACH * REACH * REACH)

		/** How many of the biggest are flooded with lava, and how full; how many craters are younger than it, and how many fresh; and how many of the big fresh have rays. */
		private const val FLOODED = 0.8
		private const val FILL = 0.4
		private const val YOUNG = 0.35
		private const val FRESH = 0.025
		private const val RAYED = 0.9

		/** How much paler than the ground round it a young crater's rim is ([Field.tone]). */
		private const val PALE = 0.5

		/**
		 * How many basins of lava there are together on the side of a moon toward its planet, how much of it that side is (the
		 * cosine of how far out their middles are), the least of them (of [BIGGEST]), and how many smaller are anywhere.
		 */
		private const val SEAS = 16
		private const val SIDE = 0.55
		private const val LEAST_SEA = 0.3
		private const val STRAY = 4

		/** How far down the ground goes as its craters have it, and how much farther it can at all (blocks): the lowest ground there is (a sea bed, some 20 up) still over the depth where the game puts molten lava (54 down). */
		private const val LOW = 40.0
		private const val LOWER = 30.0

		/** How far out from a corner (of [WholeNoise.Corner]'s reach) craters are its own. */
		private const val OWN = 0.8

		/** How many parts the ground's in east-west. */
		private const val BINS = 128

		/** The least radius of a crater that's asked for on this thread. */
		private val LEAST = ThreadLocal.withInitial { 0.0 }

		/**
		 * [make], with craters less than [cell] blocks from middle to rim left out: for ground looked at only every [cell]
		 * blocks, where they'd be not craters but noise.
		 */
		fun <T> over(cell: Double, make: () -> T): T {
			val before = LEAST.get()
			LEAST.set(if (cell > 1.0) cell else 0.0)
			try { return make() } finally { LEAST.set(before) }
		}

		/** How far apart the ground's looked at on this thread ([over]); 0: every block. */
		fun cell(): Double = LEAST.get()

		/** What frays the edges of fresh craters' rubble. */
		val RUBBLE: ResourceKey<NormalNoise.NoiseParameters> = ResourceKey.create(Registries.NOISE, CreateAstronautics.id("rubble"))

		private val REGISTER = DeferredRegister.create(Registries.MATERIAL_CONDITION, CreateAstronautics.MOD_ID)

		init {
			REGISTER.register("fresh_crater") { -> Fresh.codec().codec() }
			REGISTER.register("patch") { -> PlanetStyles.Patch.CODEC }
		}

		fun register() {
			REGISTER.register(MOD_BUS)
		}

		val CODEC: Codec<Craters> = RecordCodecBuilder.create { instance ->
			instance.group(
				Codec.doubleRange(0.0, 2.0).optionalFieldOf("depth", 0.35).forGetter(Craters::depth),
				Codec.doubleRange(0.0, 1.0).optionalFieldOf("rim", 0.07).forGetter(Craters::rim),
				Codec.doubleRange(1.0, 200.0).optionalFieldOf("deepest", 45.0).forGetter(Craters::deepest),
				Codec.doubleRange(0.0, 1.0).optionalFieldOf("chance", 0.6).forGetter(Craters::chance),
				Codec.doubleRange(2.0, 4096.0).optionalFieldOf("smallest", 5.0).forGetter(Craters::smallest),
			).apply(instance, ::Craters)
		}
	}
}
