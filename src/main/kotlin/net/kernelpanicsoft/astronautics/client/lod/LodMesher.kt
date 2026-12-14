package net.kernelpanicsoft.astronautics.client.lod

import net.kernelpanicsoft.astronautics.lod.VoxyFormat
import net.kernelpanicsoft.astronautics.lod.VoxyFormat.SIZE

/**
 * A voxel section made into quads, Voxy's way (written from a description of its design, none of its code): each face of
 * a voxel that's seen (opaque against what isn't; fluid against what's neither fluid nor opaque; anything else against
 * what isn't opaque, nor itself), the section's own borders against its neighbours' (at its level; none there, open);
 * lit by the voxel it looks into (a see-through block's by its own); merged a slice at a time into rectangles of one
 * kind (block, biome, light), at most 16 × 16; a quad a long, sorted by bucket: see-through (0), both-sided (1, none
 * yet), then a bucket a face (down, up, north, south, west, east: 2 to 7), so a whole face's quads can be left undrawn
 * when the camera's behind them.
 *
 * A quad's long: its face (bits 0–2: axis·2 + side, the axes y, z, x; side 1 positive), its sizes less one across the
 * face (3–6 along its first axis, 7–10 its second: for y faces x then z; z faces x then y; x faces z then y), its
 * voxel's place (z 11–15, y 16–20, x 21–25), its block's look (26–41: the store's block id), biome (46–54), light
 * (55–62: block light the high four bits, sky light the low).
 */
object LodMesher {
	/** What a block id is to the mesher: how it hides and is hidden. */
	enum class Kind { AIR, OPAQUE, FLUID, CLEAR, SEE_THROUGH }

	class Mesh(val quads: LongArray, val counts: IntArray) {
		val size: Int get() = quads.size
	}

	/** Each face's axis (as a place's index: 0 x, 1 y, 2 z) and side, by its number (down, up, north, south, west, east). */
	private val AXIS = intArrayOf(1, 1, 2, 2, 0, 0)
	private val SIDE = intArrayOf(-1, 1, -1, 1, -1, 1)

	/**
	 * [voxels] (Voxy's longs) made into quads. [kind] of each block id; [neighbour]: for a face (0–5), the voxel past the
	 * section's border at the in-plane place (a, b) (as [faceUV] lays them), or [VoxyFormat.OPEN_AIR] if none's known.
	 */
	fun mesh(voxels: LongArray, kind: (Int) -> Kind, neighbour: (face: Int, a: Int, b: Int) -> Long): Mesh {
		val kinds = HashMap<Int, Kind>()
		fun kindOf(v: Long): Kind { val b = VoxyFormat.block(v); return if (b == 0) Kind.AIR else kinds.getOrPut(b) { kind(b) } }
		val buckets = Array(8) { LongArrayList() }
		val payload = LongArray(SIZE * SIZE)
		val p = IntArray(3)
		for (face in 0 until 6) {
			val axis = AXIS[face]; val side = SIDE[face]
			val bucket = 2 + face
			for (slice in 0 until SIZE) {
				var any = false
				for (b in 0 until SIZE) for (a in 0 until SIZE) {
					place(axis, slice, a, b, p)
					val v = voxels[VoxyFormat.index(p[0], p[1], p[2])]
					val k = kindOf(v)
					val inside = slice + side in 0 until SIZE
					val n = if (inside) { p[axis] += side; voxels[VoxyFormat.index(p[0], p[1], p[2])] } else neighbour(face, a, b)
					val nk = kindOf(n)
					val shown = when (k) {
						Kind.AIR -> false
						Kind.OPAQUE -> nk != Kind.OPAQUE
						Kind.FLUID -> nk != Kind.OPAQUE && nk != Kind.FLUID
						Kind.CLEAR, Kind.SEE_THROUGH -> nk != Kind.OPAQUE && VoxyFormat.block(n) != VoxyFormat.block(v)
					}
					if (!shown) { payload[b * SIZE + a] = 0; continue }
					// (Lit by what it looks into; a see-through block by its own cell.)
					val lit = if (k == Kind.OPAQUE || k == Kind.FLUID) n else v
					val light = ((VoxyFormat.light(lit) shl 4) or VoxyFormat.sky(lit)).toLong()
					payload[b * SIZE + a] = (VoxyFormat.block(v).toLong() shl 26) or ((VoxyFormat.biome(v).toLong() and 0x1FF) shl 46) or
						(light shl 55) or (if (k == Kind.CLEAR) 1L shl 63 else 0L) or 1L
					any = true
				}
				if (any) merge(payload, face, axis, slice, buckets, bucket)
			}
		}
		val counts = IntArray(8) { buckets[it].size }
		val out = LongArray(counts.sum())
		var at = 0
		for (bk in buckets) { System.arraycopy(bk.data, 0, out, at, bk.size); at += bk.size }
		return Mesh(out, counts)
	}

	/** A slice's shown faces ([payload], by b then a) merged greedily into rectangles of one kind, at most 16 a side. */
	private fun merge(payload: LongArray, face: Int, axis: Int, slice: Int, buckets: Array<LongArrayList>, bucket: Int) {
		val p = IntArray(3)
		for (b in 0 until SIZE) {
			var a = 0
			while (a < SIZE) {
				val c = payload[b * SIZE + a]
				if (c == 0L) { a++; continue }
				var w = 1
				while (a + w < SIZE && w < 16 && payload[b * SIZE + a + w] == c) w++
				var h = 1
				grow@ while (b + h < SIZE && h < 16) {
					for (k in 0 until w) if (payload[(b + h) * SIZE + a + k] != c) break@grow
					h++
				}
				for (i in 0 until h) for (k in 0 until w) payload[(b + i) * SIZE + a + k] = 0
				place(axis, slice, a, b, p)
				val q = face.toLong() or ((w - 1).toLong() shl 3) or ((h - 1).toLong() shl 7) or
					(p[2].toLong() shl 11) or (p[1].toLong() shl 16) or (p[0].toLong() shl 21) or (c and 0x7FFF_FFFF_FC00_0000L)
				// (See-through ones (the mark's top bit) into their own bucket.)
				buckets[if (c < 0) 0 else bucket].add(q)
				a += w
			}
		}
	}

	/**
	 * The voxel (x, y, z) into [p] at [slice] along [axis] (0 x, 1 y, 2 z) and (a, b) across it: for y faces a is x and
	 * b z; for z faces x and y; for x faces z and y.
	 */
	fun place(axis: Int, slice: Int, a: Int, b: Int, p: IntArray) {
		when (axis) {
			1 -> { p[0] = a; p[1] = slice; p[2] = b }
			2 -> { p[0] = a; p[1] = b; p[2] = slice }
			else -> { p[0] = slice; p[1] = b; p[2] = a }
		}
	}

	/** A growable list of longs. */
	private class LongArrayList {
		var data = LongArray(64)
		var size = 0
		fun add(v: Long) { if (size == data.size) data = data.copyOf(size * 2); data[size++] = v }
	}
}
