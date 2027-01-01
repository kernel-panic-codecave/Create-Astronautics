package net.kernelpanicsoft.astronautics.client.maglev

import net.minecraft.client.renderer.block.model.BakedQuad
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Guideway track, maglev's and Krasnikov's: an open ladder between two rails, its [Part]s swept along any track, a block's
 * straight path or a curve, as a chain of [Frame]s. Where other track runs through it (a crossing, a curve leaving at a
 * junction), every part of both is sliced, mitred where they meet: a point is kept where it's at least as far from the
 * other's centre line as from its own. So two crossing tracks open into one floor, and where a curve leaves a straight,
 * the rails between them rise where the two have diverged. The bogey's room is all within 15 px of the centre line, over
 * 1 px up: nothing's there but the ladder.
 */
object MaglevGuideway {
	/**
	 * A cross-section of the track: where the profile's origin (the centre line, at the bottom of a block's track) is,
	 * which way is across ([r], toward +x of the profile) and up ([u]), unit vectors, and how far along the track it is
	 * ([s], in lengths of the pattern: a block, a little more or less so a whole number fits).
	 */
	class Frame(
		val x: Double, val y: Double, val z: Double,
		val rx: Double, val ry: Double, val rz: Double,
		val ux: Double, val uy: Double, val uz: Double,
		val s: Double,
	) {
		fun toward(o: Frame, t: Double): Frame {
			fun mix(p: Double, q: Double) = p + (q - p) * t
			return Frame(mix(x, o.x), mix(y, o.y), mix(z, o.z), mix(rx, o.rx), mix(ry, o.ry), mix(rz, o.rz), mix(ux, o.ux), mix(uy, o.uy), mix(uz, o.uz), mix(s, o.s))
		}
	}

	/**
	 * Another track's centre line, seen from above: (x, z) pairs (in the frames' coordinates), and its [rank]: what's as far
	 * from two tracks is the lower rank's (each direction and overlapping curve has its own), so nothing's drawn twice.
	 */
	data class Line(val points: List<Double>, val rank: Int) {
		/** How far (x, z) is from the line, anywhere along it (blocks). */
		fun nearest(x: Double, z: Double): Double {
			var best = Double.MAX_VALUE
			var i = 0
			while (i <= points.size - 4) {
				val ax = points[i]
				val az = points[i + 1]
				val dx = points[i + 2] - ax
				val dz = points[i + 3] - az
				val length2 = dx * dx + dz * dz
				val t = if (length2 > 0) (((x - ax) * dx + (z - az) * dz) / length2).coerceIn(0.0, 1.0) else 0.0
				best = minOf(best, hypot(x - ax - dx * t, z - az - dz * t))
				i += 2
			}
			return best
		}

		/**
		 * How far (x, z) is from the line: only alongside it (not past its open ends: track that stops there cuts
		 * nothing beyond), and leaving out its pieces running along the track at (cx, cz), unit tangent (tx, tz) (its
		 * own line, or one going on from it: a wall is never cut by those); [Double.MAX_VALUE] if none count.
		 */
		fun distance(x: Double, z: Double, cx: Double, cz: Double, tx: Double, tz: Double): Double {
			var best = Double.MAX_VALUE
			val last = points.size - 4
			var i = 0
			while (i <= last) {
				val ax = points[i]
				val az = points[i + 1]
				val dx = points[i + 2] - ax
				val dz = points[i + 3] - az
				val length2 = dx * dx + dz * dz
				val length = sqrt(length2)
				val along = length2 > 0 && abs(dx * tz - dz * tx) / length < PARALLEL && abs((cx - ax) * dz - (cz - az) * dx) / length < ON_LINE
				if (length2 > 0 && !along) {
					val t = ((x - ax) * dx + (z - az) * dz) / length2
					val slack = END_SLACK / sqrt(length2)
					// (Between two of its pieces, the nearer joint counts: past its first or last, nothing.)
					val ok = (i > 0 || t >= -slack) && (i < last || t <= 1 + slack)
					if (ok) {
						val c = t.coerceIn(0.0, 1.0)
						best = minOf(best, hypot(x - ax - dx * c, z - az - dz * c))
					}
				}
				i += 2
			}
			return best
		}

		/** Whether any piece of it doesn't run along the track at (cx, cz), unit tangent (tx, tz). */
		fun leaves(cx: Double, cz: Double, tx: Double, tz: Double): Boolean {
			for (i in 0..points.size - 4 step 2) {
				val dx = points[i + 2] - points[i]
				val dz = points[i + 3] - points[i + 1]
				val length = hypot(dx, dz)
				if (length > 0 && (abs(dx * tz - dz * tx) / length >= PARALLEL || abs((cx - points[i]) * dz - (cz - points[i + 1]) * dx) / length >= ON_LINE)) return true
			}
			return false
		}
	}

	/** How far (blocks) past a line's end a point still counts as alongside it (its end's wall cap). */
	private const val END_SLACK = 1.0 / 16.0

	/** A piece of line within this (sine of the angle) of a track's direction, and [ON_LINE] (blocks) of its centre, runs along it. */
	private const val PARALLEL = 0.02
	private const val ON_LINE = 0.05

	/** A profile point (pixels: across from the centre line, up from the bottom of a block's track). */
	private data class P(val x: Double, val y: Double)

	/**
	 * A part: a convex profile on one side of the centre line ([side]: 1 or -1), [from] and [to] along the pattern (pixels;
	 * null: all along). Its faces' texture runs along the track, and across from [row] at its inner or upper edge. [hidden]:
	 * the edges (from their point to the next) and [capped]: whether the ends, against other parts, aren't drawn.
	 */
	private class Part(val points: List<P>, val skin: PartSkin, val from: Double?, val to: Double?, val row: Double, val hidden: Set<Int>, val capped: Boolean) {
		fun mirrored() = Part(points.map { P(-it.x, it.y) }, skin, from, to, row, hidden, capped)
	}

	/** A track's parts, being listed: each with its mirror image. */
	private class Look {
		val parts = ArrayList<Part>()

		fun shape(vararg points: Pair<Double, Double>, skin: PartSkin, from: Double? = null, to: Double? = null, row: Double = 0.0, hidden: Set<Int> = emptySet(), capped: Boolean = true) {
			val part = Part(points.map { P(it.first, it.second) }, skin, from, to, row, hidden, capped)
			parts += part
			parts += part.mirrored()
		}

		/** (Its edges, for [hidden]: 0 its bottom, 1 its outer side, 2 its top, 3 its inner side.) */
		fun box(x0: Double, y0: Double, x1: Double, y1: Double, skin: PartSkin, from: Double? = null, to: Double? = null, row: Double = 0.0, hidden: Set<Int> = emptySet(), capped: Boolean = true) =
			shape(x0 to y0, x1 to y0, x1 to y1, x0 to y1, skin = skin, from = from, to = to, row = row, hidden = hidden, capped = capped)

		/** The ladder's ties, from [inner] out, and the rails and posts either side. */
		fun ladder(inner: Double) {
			for (s in listOf(2.3, 10.3)) {
				box(inner, BOTTOM, 13.0, 0.6, PartSkin.DARK, s, s + 3.4, hidden = setOf(1, 3))
				box(13.0, BOTTOM, 15.0, 0.9, PartSkin.STEEL, s - 0.3, s + 3.7, hidden = setOf(1))
			}
			box(15.0, BOTTOM, 22.0, 0.6, PartSkin.INCONEL, row = 1.0)
			box(16.6, 8.0, 21.0, 9.8, PartSkin.INCONEL, row = 1.0)
			// (A strut a block, leaning on the rail from outside.)
			shape(20.0 to 8.0, 20.0 to 5.6, 21.8 to 0.6, 23.0 to 0.6, 23.0 to 1.4, 21.0 to 8.0, skin = PartSkin.STEEL, from = 6.8, to = 9.2, hidden = setOf(5))
		}
	}

	private const val BOTTOM = -2.0

	/** A track's half-width (blocks): out to its struts' feet. */
	const val HALF_WIDTH = 23.0 / 16.0

	/** Maglev's: a spine down the ladder, and standing coils between the rails, red and blue poles by turns. */
	private val MAGLEV = Look().apply {
		ladder(1.8)
		box(0.0, BOTTOM, 1.8, 1.0, PartSkin.INCONEL, row = 1.0, hidden = setOf(3))
		for ((s, pole) in listOf(1.0 to PartSkin.RED, 9.0 to PartSkin.BLUE)) {
			val e = s + 6.0
			box(17.4, 0.6, 20.0, 2.1, PartSkin.COPPER, s, e, hidden = setOf(0))
			box(17.4, 6.5, 20.0, 8.0, PartSkin.COPPER, s, e, hidden = setOf(2))
			box(17.4, 2.1, 20.0, 6.5, PartSkin.COPPER_ACROSS, s, s + 1.5, hidden = setOf(0, 2))
			box(17.4, 2.1, 20.0, 6.5, PartSkin.COPPER_ACROSS, e - 1.5, e, hidden = setOf(0, 2))
			box(17.9, 2.1, 19.5, 6.5, pole, s + 1.5, e - 1.5, hidden = setOf(0, 2), capped = false)
		}
		for ((a, b) in listOf(0.0 to 1.0, 7.0 to 9.0, 15.0 to 16.0)) box(18.0, 0.6, 19.4, 8.0, PartSkin.DARK, a, b, hidden = setOf(0, 2), capped = false)
	}.parts

	/** Krasnikov's: a glowing channel down the ladder, under bars, and glowing cells between the rails. */
	private val KRASNIKOV = Look().apply {
		ladder(3.8)
		box(0.0, BOTTOM, 2.4, 0.2, PartSkin.VIOLET, hidden = setOf(1, 3))
		box(2.4, BOTTOM, 3.8, 1.2, PartSkin.INCONEL, row = 1.0)
		for (s in listOf(1.3, 5.3, 9.3, 13.3)) shape(0.0 to 0.2, 2.4 to 0.2, 2.4 to 1.0, 1.8 to 1.6, 0.0 to 1.6, skin = PartSkin.STEEL, from = s, to = s + 1.4, hidden = setOf(0, 1, 4))
		for ((s, cell) in listOf(0.0 to PartSkin.VIOLET, 8.0 to PartSkin.TEAL)) {
			box(17.6, 0.6, 19.8, 8.0, cell, s + 2.2, s + 5.8, hidden = setOf(0, 2), capped = false)
			box(17.2, 0.6, 20.2, 8.0, PartSkin.DARK, s + 0.8, s + 2.2, hidden = setOf(0, 2))
			box(17.2, 0.6, 20.2, 8.0, PartSkin.DARK, s + 5.8, s + 7.2, hidden = setOf(0, 2))
		}
	}.parts

	/** How finely (blocks) a track's cut follows what cuts it, and how finely it bends where nothing does. */
	private const val CUT_STEP = 1.0 / 8.0
	private const val BEND_STEP = 1.0 / 4.0

	/**
	 * The track along [frames] ([straight]: or a curve), of [rank], sliced by [others], as quads. [krasnikov]: Krasnikov's.
	 */
	fun build(frames: List<Frame>, straight: Boolean, others: List<Line>, rank: Int, krasnikov: Boolean, out: MutableList<BakedQuad>) {
		if (frames.size < 2) return
		val length = frames.last().s
		for (part in if (krasnikov) KRASNIKOV else MAGLEV) {
			if (part.from == null || part.to == null) piece(frames, straight, part, 0.0, length, others, rank, out)
			else for (k in 0 until length.roundToInt()) piece(frames, straight, part, k + part.from / 16, k + part.to / 16, others, rank, out)
		}
	}

	/** One of [part]'s stretches, [a] to [b] along. */
	private fun piece(frames: List<Frame>, straight: Boolean, part: Part, a: Double, b: Double, others: List<Line>, rank: Int, out: MutableList<BakedQuad>) {
		if (others.isNotEmpty()) {
			val sections = sections(frames, part, a, b, CUT_STEP, others, rank)
			if (sections.all { it.all { v -> v.keep < 0 } }) return
			if (sections.any { it.any { v -> v.keep < 0 } }) return solid(sections, part, out)
		}
		solid(sections(frames, part, a, b, if (straight) b - a else BEND_STEP, emptyList(), rank), part, out)
	}

	/** Where [s] along [frames] is. */
	private fun at(frames: List<Frame>, s: Double): Frame {
		var i = 0
		while (i < frames.size - 2 && frames[i + 1].s <= s) i++
		val a = frames[i]
		val b = frames[i + 1]
		return a.toward(b, if (b.s > a.s) (s - a.s) / (b.s - a.s) else 0.0)
	}

	// A vertex while cutting: position, distance along the track, profile point (pixels), and how far it is inside
	// what's kept (blocks; negative: cut away).
	private class V(val x: Double, val y: Double, val z: Double, val s: Double, val qx: Double, val qy: Double, val keep: Double) {
		fun toward(o: V, t: Double) = V(
			x + (o.x - x) * t, y + (o.y - y) * t, z + (o.z - z) * t, s + (o.s - s) * t, qx + (o.qx - qx) * t, qy + (o.qy - qy) * t,
			keep + (o.keep - keep) * t,
		)
	}

	/** [part]'s cross-sections from [a] to [b] along, no further than [step] (blocks) apart. */
	private fun sections(frames: List<Frame>, part: Part, a: Double, b: Double, step: Double, others: List<Line>, rank: Int): List<List<V>> {
		val n = ceil((b - a) / step - 1e-6).toInt().coerceAtLeast(1)
		return List(n + 1) { i ->
			val s = a + (b - a) * i / n
			val f = at(frames, s)
			// (The track's direction here, seen from above: square to across.)
			val h = hypot(f.rx, f.rz).takeIf { it > 1e-9 } ?: 1.0
			val tx = -f.rz / h
			val tz = f.rx / h
			part.points.map { q ->
				val x = q.x / 16
				val y = q.y / 16
				val px = f.x + f.rx * x + f.ux * y
				val pz = f.z + f.rz * x + f.uz * y
				// (Nothing that counts: kept, with room, so cuts between vertices interpolate sanely.)
				var nearest = abs(x) + 1.0
				for (other in others) nearest = minOf(nearest, other.distance(px, pz, f.x, f.z, tx, tz) + when {
					other.rank > rank -> TIE
					other.rank < rank -> -TIE
					else -> 0.0
				})
				V(px, f.y + f.ry * x + f.uy * y, pz, s, q.x, q.y, nearest - abs(x))
			}
		}
	}

	/** What's this near (blocks) as far from two tracks is the lower rank's. */
	private const val TIE = 0.02 / 16

	/**
	 * A convex [part] through its cross-sections ([vs]), as the slabs between each two: each clipped to where it's kept,
	 * its section there capped, its ends capped.
	 */
	private fun solid(vs: List<List<V>>, part: Part, out: MutableList<BakedQuad>) {
		val pts = part.points
		val n = pts.size
		val left = pts.minOf { it.x }
		val low = pts.minOf { it.y }
		fun section(points: List<V>, outward: DoubleArray) =
			PartQuads.face(points.map { PartQuads.Corner(it.x, it.y, it.z, it.qx - left + part.row, it.qy - low + part.row) }, planeNormal(points, outward), part.skin, out)
		for (i in 0 until vs.size - 1) {
			val p = vs[i]
			val q = vs[i + 1]
			if (p.all { it.keep < 0 } && q.all { it.keep < 0 }) continue
			// The faces along the track.
			for (k in 0 until n) {
				if (k in part.hidden) continue
				val k1 = (k + 1) % n
				val face = clip(listOf(p[k], p[k1], q[k1], q[k]))
				if (face.size < 3) continue
				// (Which end of the edge its texture starts from: the inner one of a level edge, the upper of an upright one.)
				val level = abs(pts[k1].x - pts[k].x) >= abs(pts[k1].y - pts[k].y)
				val start = if (if (level) abs(pts[k].x) <= abs(pts[k1].x) else pts[k].y >= pts[k1].y) pts[k] else pts[k1]
				// (Out from the part's middle, across the slab.)
				val mx = (p[k].x + p[k1].x + q[k].x + q[k1].x) / 4 - (p.sumOf { it.x } + q.sumOf { it.x }) / (2 * n)
				val my = (p[k].y + p[k1].y + q[k].y + q[k1].y) / 4 - (p.sumOf { it.y } + q.sumOf { it.y }) / (2 * n)
				val mz = (p[k].z + p[k1].z + q[k].z + q[k1].z) / 4 - (p.sumOf { it.z } + q.sumOf { it.z }) / (2 * n)
				PartQuads.face(
					face.map { PartQuads.Corner(it.x, it.y, it.z, it.s * 16, part.row + hypot(it.qx - start.x, it.qy - start.y)) },
					planeNormal(listOf(p[k], p[k1], q[k1], q[k]), doubleArrayOf(mx, my, mz)), part.skin, out,
				)
			}
			// The cut: the slab's section where it stops being kept.
			val all = p + q
			val removed = all.filter { it.keep < 0 }
			if (removed.isEmpty()) continue
			val cut = ArrayList<V>()
			fun edge(v: V, w: V) {
				if ((v.keep < 0) != (w.keep < 0)) cut += v.toward(w, v.keep / (v.keep - w.keep))
			}
			for (k in 0 until n) {
				edge(p[k], p[(k + 1) % n])
				edge(q[k], q[(k + 1) % n])
				edge(p[k], q[k])
			}
			if (cut.size < 3) continue
			val outward = doubleArrayOf(
				removed.sumOf { it.x } / removed.size - cut.sumOf { it.x } / cut.size,
				removed.sumOf { it.y } / removed.size - cut.sumOf { it.y } / cut.size,
				removed.sumOf { it.z } / removed.size - cut.sumOf { it.z } / cut.size,
			)
			val ordered = ordered(cut, outward)
			if (ordered.size >= 3) section(ordered, outward)
		}
		if (!part.capped) return
		for ((end, next) in listOf(vs.first() to vs[1], vs.last() to vs[vs.size - 2])) {
			val face = clip(end)
			if (face.size >= 3) section(face, doubleArrayOf(end[0].x - next[0].x, end[0].y - next[0].y, end[0].z - next[0].z))
		}
	}

	/** [poly] (a convex polygon, in order) cut to where it's kept. */
	private fun clip(poly: List<V>): List<V> {
		if (poly.all { it.keep >= 0 }) return poly
		val out = ArrayList<V>()
		for (k in poly.indices) {
			val p = poly[k]
			val q = poly[(k + 1) % poly.size]
			if (p.keep >= 0) out += p
			if ((p.keep < 0) != (q.keep < 0)) out += p.toward(q, p.keep / (p.keep - q.keep))
		}
		return out
	}

	/** Points of a convex section, in order round it (seen along [axis]). */
	private fun ordered(points: List<V>, axis: DoubleArray): List<V> {
		val cx = points.sumOf { it.x } / points.size
		val cy = points.sumOf { it.y } / points.size
		val cz = points.sumOf { it.z } / points.size
		val al = sqrt(axis[0] * axis[0] + axis[1] * axis[1] + axis[2] * axis[2]).takeIf { it > 1e-12 } ?: 1.0
		val n = DoubleArray(3) { axis[it] / al }
		val helper = if (abs(n[1]) < 0.9) doubleArrayOf(0.0, 1.0, 0.0) else doubleArrayOf(1.0, 0.0, 0.0)
		val e1 = cross(n, helper).let { v -> val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); DoubleArray(3) { v[it] / l } }
		val e2 = cross(n, e1)
		val unique = ArrayList<V>()
		for (p in points) if (unique.none { abs(it.x - p.x) + abs(it.y - p.y) + abs(it.z - p.z) < 1e-7 }) unique += p
		return unique.sortedBy { p ->
			val dx = p.x - cx
			val dy = p.y - cy
			val dz = p.z - cz
			atan2(dx * e2[0] + dy * e2[1] + dz * e2[2], dx * e1[0] + dy * e1[1] + dz * e1[2])
		}
	}

	private fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])

	/** [poly]'s plane's normal, facing along [toward]. */
	private fun planeNormal(poly: List<V>, toward: DoubleArray): DoubleArray {
		val n = DoubleArray(3)
		for (k in poly.indices) {
			val p = poly[k]
			val q = poly[(k + 1) % poly.size]
			n[0] += (p.y - q.y) * (p.z + q.z)
			n[1] += (p.z - q.z) * (p.x + q.x)
			n[2] += (p.x - q.x) * (p.y + q.y)
		}
		if (n[0] * toward[0] + n[1] * toward[1] + n[2] * toward[2] < 0) for (i in 0..2) n[i] = -n[i]
		return n
	}
}
