package net.kernelpanicsoft.astronautics.lod

import it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue

/**
 * Sky light for a chunk whose own isn't there (it comes after its blocks, and is gone before them): as the game spreads it, but
 * from what's over this chunk alone. Straight down each column all of it, till something dims it; and from there out every way,
 * a level less a block, so what's under a branch or a ledge is lit from beside it, not black.
 */
object LodLight {
	/**
	 * How much gets to each block of a chunk's columns, 16 by 16 and [height] up (by y, z, x), each stopping so much of it
	 * ([dims]: 0 none, 15 all).
	 */
	fun sky(dims: ByteArray, height: Int): ByteArray {
		val light = ByteArray(dims.size)
		for (i in 0 until 256) {
			var left = 15
			for (y in height - 1 downTo 0) {
				val at = y * 256 + i
				left -= dims[at]
				if (left <= 0) break
				light[at] = left.toByte()
			}
		}
		/** What gets from [at] into the block beside it at [to]. */
		fun into(at: Int, to: Int): Int = light[at] - maxOf(1, dims[to].toInt())
		val from = IntArrayFIFOQueue()
		for (at in dims.indices) if (light[at] > 1) {
			var spreads = false
			beside(at, dims.size) { if (into(at, it) > light[it]) spreads = true }
			if (spreads) from.enqueue(at)
		}
		while (!from.isEmpty) {
			val at = from.dequeueInt()
			beside(at, dims.size) { val l = into(at, it); if (l > light[it]) { light[it] = l.toByte(); if (l > 1) from.enqueue(it) } }
		}
		return light
	}

	/** Each of the blocks beside [at], of [size] in all. */
	private inline fun beside(at: Int, size: Int, each: (Int) -> Unit) {
		val x = at and 15; val z = (at shr 4) and 15
		if (x > 0) each(at - 1)
		if (x < 15) each(at + 1)
		if (z > 0) each(at - 16)
		if (z < 15) each(at + 16)
		if (at >= 256) each(at - 256)
		if (at < size - 256) each(at + 256)
	}
}
