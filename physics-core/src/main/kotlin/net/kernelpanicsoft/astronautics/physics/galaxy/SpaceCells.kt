package net.kernelpanicsoft.astronautics.physics.galaxy

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * A face of a space cell: the plane it shares with its [neighbour] (the cell across it; [normal] outward, unit;
 * points p on it have normal · p = [offset], light years) and its corners, in order round it (light years, the galaxy's
 * frame).
 */
class CellFace(val neighbour: Long, val normal: DoubleArray, val offset: Double, val corners: List<DoubleArray>)

/** A space cell: its [id] ([SpaceCells]), its seed's place ([centre], light years) and its [faces] (a convex polyhedron). */
class SpaceCell(val id: Long, val centre: DoubleArray, val faces: List<CellFace>) {
	/** The farthest its corners are from its centre (light years). */
	val reach: Double = faces.flatMap { it.corners }.maxOfOrNull { dist(it, centre) } ?: 0.0
}

private fun dist(a: DoubleArray, b: DoubleArray) = sqrt((a[0] - b[0]).pow(2) + (a[1] - b[1]).pow(2) + (a[2] - b[2]).pow(2))

/**
 * The galaxy's space cut into cells, each the region nearer its seed than any other's (a Voronoi diagram, at galactic
 * time 0: the frame the stars are generated in): a cell round every star and the central black hole, and where stars are farther apart than
 * [spacing], interstellar cells between them, so cells are about that size everywhere but where stars crowd (there, a
 * cell each, smaller). Each cell becomes a dimension; its faces, portals to its neighbours'.
 *
 * Interstellar seeds: one candidate per box of a lattice of [spacing] (its place in the box hashed), kept if no star is
 * within half the spacing. Its id (hidden: never shown) is its box with [INTERSTELLAR_INDEX] as its index, so it can't
 * be a star's (a cell's stars are at most 255).
 */
class SpaceCells(private val galaxy: Galaxy) {
	/** The cells' size where stars are sparse: the stars' spacing round home (light years). */
	val spacing: Double = run {
		val h = galaxy.position(galaxy.home, 0.0)
		SPACING * galaxy.density(h[0], h[1], h[2]).pow(-1.0 / 3.0)
	}

	private val fills = ConcurrentHashMap<Long, DoubleArray>()
	private val noFill = DoubleArray(0)

	/** Whether [id] is an interstellar cell's (else a star's). */
	fun isInterstellar(id: Long): Boolean = id != StarId.HOME && StarId.index(id) == INTERSTELLAR_INDEX

	/** Cell [id]'s seed: its star's place at time 0, its interstellar point, or the centre (the central black hole's); null if it's no cell's. */
	fun seed(id: Long): DoubleArray? =
		if (id == StarId.CORE) DoubleArray(3)
		else if (isInterstellar(id)) fill(StarId.cellX(id), StarId.cellY(id), StarId.cellZ(id))
		else galaxy.star(id)?.let { galaxy.position(it, 0.0) }

	/** Lattice box (i, j, k)'s interstellar seed, or null if a star's too near for one. */
	private fun fill(i: Int, j: Int, k: Int): DoubleArray? {
		val key = StarId.of(i, j, k, INTERSTELLAR_INDEX)
		val found = fills.getOrPut(key) {
			val h = Hash.of(galaxy.seed, 0xF111L, key)
			val p = doubleArrayOf((i + unit(h)) * spacing, (j + unit(Hash.mix(h))) * spacing, (k + unit(Hash.mix(h + 1))) * spacing)
			if (galaxy.near(p[0], p[1], p[2], 0.5 * spacing).isEmpty()) p else noFill
		}
		return if (found.isEmpty()) null else found
	}

	/** The seeds within [range] of [p]: id and place. */
	private fun seedsNear(p: DoubleArray, range: Double): List<Pair<Long, DoubleArray>> {
		val out = ArrayList<Pair<Long, DoubleArray>>()
		for (star in galaxy.near(p[0], p[1], p[2], range)) out += star.id to galaxy.position(star, 0.0)
		if (dist(DoubleArray(3), p) <= range) out += StarId.CORE to DoubleArray(3)
		val r = ceil(range / spacing).toInt() + 1
		val ci = floor(p[0] / spacing).toInt()
		val cj = floor(p[1] / spacing).toInt()
		val ck = floor(p[2] / spacing).toInt()
		for (i in ci - r..ci + r) for (j in cj - r..cj + r) for (k in ck - r..ck + r) {
			if (abs(i) > 32767 || abs(j) > 32767 || abs(k) > 32767) continue
			val f = fill(i, j, k) ?: continue
			if (dist(f, p) <= range) out += StarId.of(i, j, k, INTERSTELLAR_INDEX) to f
		}
		return out
	}

	/**
	 * The cell holding ([x], [y], [z]) (light years, time 0): its seed's id, the nearest seed. One is always within
	 * about 2.3 spacings (a lattice box's point, or the star that kept it from being one, within half a spacing of it).
	 */
	fun cellAt(x: Double, y: Double, z: Double): Long {
		val p = doubleArrayOf(x, y, z)
		var range = 2.5 * spacing
		while (true) {
			val seeds = seedsNear(p, range)
			if (seeds.isNotEmpty()) return seeds.minBy { dist(it.second, p) }.first
			range *= 2.0
		}
	}

	private val cells = ConcurrentHashMap<Long, SpaceCell>()

	/** Cell [id]'s polyhedron (cached); null if it's no cell's. */
	fun cell(id: Long): SpaceCell? {
		cells[id]?.let { return it }
		val centre = seed(id) ?: return null
		if (cells.size > CELL_CACHE) cells.clear()
		return build(id, centre).also { cells[id] = it }
	}

	/**
	 * A box round [centre] cut by the bisector planes of the seeds nearest first, until the next is more than twice
	 * as far as any corner (no farther seed can cut it); widened and begun again if the seeds gathered ran out first.
	 */
	private fun build(id: Long, centre: DoubleArray): SpaceCell {
		var range = 2.5 * spacing
		while (true) {
			val others = seedsNear(centre, range).filter { it.first != id }.sortedBy { dist(it.second, centre) }
			var poly = Polyhedron.box(range)
			var done = false
			for ((other, place) in others) {
				val d = dist(place, centre)
				if (d > 2.0 * poly.reach()) { done = true; break }
				val n = DoubleArray(3) { (place[it] - centre[it]) / d }
				poly = poly.clip(n, 0.5 * d, other)
			}
			if (!done && poly.reach() * 2.0 <= range) done = true
			if (done && poly.faces.none { it.neighbour == null }) {
				val faces = poly.faces.map { f ->
					val corners = f.corners.map { c -> DoubleArray(3) { c[it] + centre[it] } }
					val offset = f.normal[0] * corners[0][0] + f.normal[1] * corners[0][1] + f.normal[2] * corners[0][2]
					CellFace(f.neighbour!!, f.normal, offset, corners)
				}
				return SpaceCell(id, centre, faces)
			}
			range *= 2.0
		}
	}

	private fun unit(h: Long): Double = (h ushr 11) * (1.0 / (1L shl 53))

	companion object {
		/** The index marking an interstellar cell's id (a star's is at most 255). */
		const val INTERSTELLAR_INDEX = 0xFFFF

		/** The cells' size against the stars' mean spacing round home. */
		const val SPACING = 1.0

		private const val CELL_CACHE = 4096
	}
}

/** A convex polyhedron round the origin as its faces, each from the plane of a neighbour (null: the bounding box's). */
private class Polyhedron(val faces: List<Face>) {
	class Face(val neighbour: Long?, val normal: DoubleArray, val corners: List<DoubleArray>)

	fun reach(): Double = faces.flatMap { it.corners }.maxOfOrNull { sqrt(it[0] * it[0] + it[1] * it[1] + it[2] * it[2]) } ?: 0.0

	/** This cut by the plane n · x = d, kept on the origin's side; the cut its [neighbour]'s face. */
	fun clip(n: DoubleArray, d: Double, neighbour: Long): Polyhedron {
		fun side(p: DoubleArray) = n[0] * p[0] + n[1] * p[1] + n[2] * p[2] - d
		val kept = ArrayList<Face>()
		val onPlane = ArrayList<DoubleArray>()
		for (face in faces) {
			val out = ArrayList<DoubleArray>()
			val c = face.corners
			for (i in c.indices) {
				val a = c[i]
				val b = c[(i + 1) % c.size]
				val sa = side(a)
				val sb = side(b)
				if (sa <= EPS) out += a
				if ((sa < -EPS && sb > EPS) || (sa > EPS && sb < -EPS)) {
					val t = sa / (sa - sb)
					val p = DoubleArray(3) { a[it] + (b[it] - a[it]) * t }
					out += p
					onPlane += p
				}
				if (abs(sa) <= EPS) onPlane += a
			}
			if (out.size >= 3) kept += Face(face.neighbour, face.normal, out)
		}
		val cap = order(onPlane, n)
		if (cap.size >= 3) kept += Face(neighbour, n, cap)
		return Polyhedron(kept)
	}

	/** [points] (on a plane of normal [n]) without repeats, in order round their middle. */
	private fun order(points: List<DoubleArray>, n: DoubleArray): List<DoubleArray> {
		val unique = ArrayList<DoubleArray>()
		for (p in points) if (unique.none { dist(it, p) < 1e-7 }) unique += p
		if (unique.size < 3) return unique
		val mid = DoubleArray(3) { k -> unique.sumOf { it[k] } / unique.size }
		// (A basis in the plane: u any direction across n, v = n × u.)
		val ref = if (abs(n[0]) < 0.9) doubleArrayOf(1.0, 0.0, 0.0) else doubleArrayOf(0.0, 1.0, 0.0)
		val u = cross(n, ref).let { v -> val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); DoubleArray(3) { v[it] / l } }
		val v = cross(n, u)
		return unique.sortedBy { p ->
			val q = DoubleArray(3) { p[it] - mid[it] }
			atan2(q[0] * v[0] + q[1] * v[1] + q[2] * v[2], q[0] * u[0] + q[1] * u[1] + q[2] * u[2])
		}
	}

	private fun cross(a: DoubleArray, b: DoubleArray) =
		doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])

	companion object {
		const val EPS = 1e-9

		/** A cube of half-side [h] round the origin. */
		fun box(h: Double): Polyhedron {
			val faces = ArrayList<Face>()
			for (axis in 0..2) for (sign in listOf(-1.0, 1.0)) {
				val n = DoubleArray(3).also { it[axis] = sign }
				val a = (axis + 1) % 3
				val b = (axis + 2) % 3
				val corners = listOf(-1.0 to -1.0, 1.0 to -1.0, 1.0 to 1.0, -1.0 to 1.0).map { (p, q) ->
					DoubleArray(3).also { it[axis] = sign * h; it[a] = p * h; it[b] = q * h }
				}
				faces += Face(null, n, if (sign > 0) corners else corners.reversed())
			}
			return Polyhedron(faces)
		}
	}
}
