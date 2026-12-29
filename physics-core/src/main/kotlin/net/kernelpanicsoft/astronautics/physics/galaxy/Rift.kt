package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/**
 * A tear in space, by its seed: a thin flat sheet, no throat to it, that's one place with another like it elsewhere. What crosses
 * one is at the other at once, just where it was by it and moving as it was, and the other side's seen straight through it.
 *
 * Its [outline] is a jagged shape in its own plane, everything within [reach] of its middle: a trunk along [up], widest in
 * the middle and nothing at its ends, and branches off either side that narrow to nothing, some with a twig of their own. It
 * stands upright, [normal] level, so it's as easily gone through where there's a down.
 */
class Rift(seed: Long, val reach: Double) {
	/** Square to its sheet; along its trunk; and across it, in the sheet. */
	val normal: DoubleArray
	val up: DoubleArray
	val across: DoubleArray

	/** Its edge, in its plane (across, up), blocks from its middle: one closed loop, never crossing itself. */
	val outline: List<DoubleArray>

	init {
		val random = SeededRandom(Hash.of(seed, 0x7712L))
		val facing = random.range(0.0, 2.0 * PI)
		val lean = random.range(-LEAN, LEAN)
		normal = doubleArrayOf(cos(facing), 0.0, sin(facing))
		up = doubleArrayOf(-sin(facing) * sin(lean), cos(lean), cos(facing) * sin(lean))
		across = doubleArrayOf(-sin(facing) * cos(lean), -sin(lean), cos(facing) * cos(lean))
		// (Shapes that cross themselves are drawn again: few do.)
		var made = draw(random)
		while (!simple(made)) made = draw(random)
		val most = made.maxOf { hypot(it[0], it[1]) }
		outline = made.map { doubleArrayOf(it[0] * reach / most, it[1] * reach / most) }
	}

	/** ([x], [y], [z]) from its middle, in its plane (across, up), and how far off the sheet it is, which side by its sign. */
	fun place(x: Double, y: Double, z: Double): DoubleArray {
		fun along(v: DoubleArray) = x * v[0] + y * v[1] + z * v[2]
		return doubleArrayOf(along(across), along(up), along(normal))
	}

	/** How far within its edge ([x], [y]) of its plane is (blocks); less than nothing outside it. */
	fun clearance(x: Double, y: Double): Double {
		var inside = false
		var nearest = Double.MAX_VALUE
		var a = outline.last()
		for (b in outline) {
			if (a[1] > y != b[1] > y && x < (b[0] - a[0]) * (y - a[1]) / (b[1] - a[1]) + a[0]) inside = !inside
			val ex = b[0] - a[0]
			val ey = b[1] - a[1]
			val along = (((x - a[0]) * ex + (y - a[1]) * ey) / (ex * ex + ey * ey)).coerceIn(0.0, 1.0)
			nearest = minOf(nearest, hypot(x - a[0] - along * ex, y - a[1] - along * ey))
			a = b
		}
		return if (inside) nearest else -nearest
	}

	/** Where in its plane something going from [a] to [b] (each a [place]) crosses its sheet, inside its edge; null if it doesn't. */
	fun crossed(a: DoubleArray, b: DoubleArray): DoubleArray? {
		if (a[2] > 0.0 == b[2] > 0.0) return null
		val s = a[2] / (a[2] - b[2])
		val x = a[0] + s * (b[0] - a[0])
		val y = a[1] + s * (b[1] - a[1])
		return if (clearance(x, y) >= 0.0) doubleArrayOf(x, y) else null
	}

	/** A shape, its trunk 2 long. */
	private fun draw(random: SeededRandom): List<DoubleArray> {
		// The trunk's places from the bottom: where its middle is, and half its width there.
		val spine = List(TRUNK + 1) { i ->
			val y = 2.0 * i / TRUNK - 1.0
			val end = i == 0 || i == TRUNK
			val middle = i == TRUNK / 2
			val x = if (middle) 0.0 else if (end) random.range(-0.12, 0.12) else (if (i % 2 == 0) 1 else -1) * random.range(0.02, 0.1)
			val half = if (end) 0.0 else WIDE * (1.0 - abs(y).pow(1.4)) * (if (middle) 1.0 else random.range(0.6, 1.15))
			doubleArrayOf(x, y, half)
		}
		val right = side(spine, 1, random)
		val left = side(spine, -1, random)
		return listOf(doubleArrayOf(spine[0][0], spine[0][1])) + right + listOf(doubleArrayOf(spine[TRUNK][0], spine[TRUNK][1])) + left.reversed()
	}

	/** The trunk's edge on its [way] side (1 right, −1 left), its ends left out, from the bottom, with what branches off it there. */
	private fun side(spine: List<DoubleArray>, way: Int, random: SeededRandom): List<DoubleArray> {
		val out = ArrayList<DoubleArray>()
		for (i in 1 until TRUNK) {
			val at = doubleArrayOf(spine[i][0] + way * spine[i][2], spine[i][1])
			out += at
			// (Every other stretch on a side, the two sides' in turn; none off the last, too thin.)
			if (i >= TRUNK - 1 || (i + (if (way > 0) 0 else 1)) % 2 != 0) continue
			val next = doubleArrayOf(spine[i + 1][0] + way * spine[i + 1][2], spine[i + 1][1])
			val y = (at[1] + next[1]) / 2.0
			val steep = random.range(0.35, 0.8) * if (abs(y) < 0.1) (if (random.chance(0.5)) 1.0 else -1.0) else sign(y)
			branch(out, at, next, way * cos(steep), sin(steep), random.range(0.45, 0.8) * (1.0 - 0.45 * abs(y)), way, true, random)
		}
		return out
	}

	/** Into [out], a branch out of the edge from [a] to [b] (both there but for it), going ([dx], [dy]), [length] long, to a point. */
	private fun branch(out: MutableList<DoubleArray>, a: DoubleArray, b: DoubleArray, dx: Double, dy: Double, length: Double, way: Int, twig: Boolean, random: SeededRandom) {
		fun between(s: Double) = doubleArrayOf(a[0] + s * (b[0] - a[0]), a[1] + s * (b[1] - a[1]))
		val from = between(random.range(0.15, 0.3))
		val to = between(random.range(0.7, 0.85))
		val root = hypot(to[0] - from[0], to[1] - from[1]) / 2.0
		// (Square to the way it goes, toward the edge's further end.)
		val square = if ((b[0] - a[0]) * -dy + (b[1] - a[1]) * dx > 0.0) 1.0 else -1.0
		val near = ArrayList<DoubleArray>()
		val far = ArrayList<DoubleArray>()
		val mx = (from[0] + to[0]) / 2.0
		val my = (from[1] + to[1]) / 2.0
		for (k in 1 until BRANCH) {
			val s = k.toDouble() / BRANCH
			val off = (if (k % 2 == 0) 1 else -1) * random.range(0.02, 0.06) * length
			val half = root * (1.0 - s) * random.range(0.45, 0.8)
			val x = mx + dx * s * length - dy * square * off
			val y = my + dy * s * length + dx * square * off
			near += doubleArrayOf(x + dy * square * half, y - dx * square * half)
			far += doubleArrayOf(x - dy * square * half, y + dx * square * half)
		}
		out += from
		out += near
		out += doubleArrayOf(mx + dx * length, my + dy * length)
		val back = far.reversed()
		out += back.first()
		for (k in 0 until back.size - 1) {
			// (A twig off its far side, halfway along.)
			if (twig && k == back.size / 2 - 1 && random.chance(0.6)) {
				val turn = 0.8 * square
				branch(out, back[k], back[k + 1], dx * cos(turn) - dy * sin(turn), dx * sin(turn) + dy * cos(turn), 0.4 * length, way, false, random)
			}
			out += back[k + 1]
		}
		out += to
	}

	private companion object {
		/** Stretches of the trunk, and of a branch. */
		const val TRUNK = 10
		const val BRANCH = 5

		/** Half the trunk's width at its middle, in half its length, and how far it leans at most (radians). */
		const val WIDE = 0.24
		const val LEAN = 0.3

		/** Whether loop [p] never crosses or touches itself. */
		fun simple(p: List<DoubleArray>): Boolean {
			fun turn(a: DoubleArray, b: DoubleArray, c: DoubleArray) = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])
			for (i in p.indices) for (j in i + 2 until p.size) {
				if (i == 0 && j == p.size - 1) continue
				val a = p[i]; val b = p[i + 1]
				val c = p[j]; val d = p[(j + 1) % p.size]
				if (turn(a, b, c) * turn(a, b, d) <= 0.0 && turn(c, d, a) * turn(c, d, b) <= 0.0) return false
			}
			return true
		}
	}
}
