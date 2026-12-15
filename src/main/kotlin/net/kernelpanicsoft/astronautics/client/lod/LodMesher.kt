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
 *
 * Each quad's corners shaded too (our own, not Voxy's: its look is screen-space AO), as the game's smooth lighting
 * shades a block's: at each corner of an opaque face, the two voxels beside it and the one across from it in the layer
 * in front (0 to 3 that hide light, 3 if both beside do), two bits a corner in a byte a quad ([Mesh.shade]: corners
 * (0, 0), (1, 0), (1, 1), (0, 1) across the face). Faces merge only where they're shaded alike, all four corners the
 * same (else each its own quad: shading's spread over a quad, not repeated in its tiles).
 *
 * A face of a block tinted by biome its tint blended as the game blends it: the mean of its block's colour in the biomes
 * round it ([blend] columns either way, each column's its top's in the section), beside its shading ([Mesh.extra]: the
 * shading the low byte, the tint's red, green and blue the next three; none, 0). Faces merge only where they're tinted
 * alike too.
 */
object LodMesher {
	/** What a block id is to the mesher: how it hides and is hidden. */
	enum class Kind { AIR, OPAQUE, FLUID, CLEAR, SEE_THROUGH }

	class Mesh(val quads: LongArray, val extra: IntArray, val counts: IntArray) {
		val size: Int get() = quads.size
	}

	/** Each face's axis (as a place's index: 0 x, 1 y, 2 z) and side, by its number (down, up, north, south, west, east). */
	private val AXIS = intArrayOf(1, 1, 2, 2, 0, 0)
	private val SIDE = intArrayOf(-1, 1, -1, 1, -1, 1)

	/**
	 * [voxels] (Voxy's longs) made into quads. [kind] of each block id; [neighbour]: for a face (0–5), the voxel past the
	 * section's border at the in-plane place (a, b) (as [faceUV] lays them), or [VoxyFormat.OPEN_AIR] if none's known.
	 */
	fun mesh(voxels: LongArray, kind: (Int) -> Kind, tint: (block: Int, biome: Int) -> Int, blend: Int,
			neighbour: (face: Int, a: Int, b: Int) -> Long): Mesh {
		val kinds = HashMap<Int, Kind>()
		fun kindOf(v: Long): Kind { val b = VoxyFormat.block(v); return if (b == 0) Kind.AIR else kinds.getOrPut(b) { kind(b) } }
		val buckets = Array(8) { LongArrayList() }
		val extras = Array(8) { IntList() }
		val payload = LongArray(SIZE * SIZE)
		val tints = IntArray(SIZE * SIZE)
		// (Each column's biome: its top's in the section, what's seen of it.)
		val columnBiome = IntArray(SIZE * SIZE) { n ->
			var biome = -1
			for (y in SIZE - 1 downTo 0) { val v = voxels[VoxyFormat.index(n % SIZE, y, n / SIZE)]; if (VoxyFormat.block(v) != 0) { biome = VoxyFormat.biome(v); break } }
			biome
		}
		val blended = HashMap<Long, Int>()
		/** [block]'s tint at column (x, z), blended (0: not tinted by biome). */
		fun blendedTint(block: Int, x: Int, z: Int, own: Int): Int = blended.getOrPut((block.toLong() shl 10) or (z * SIZE + x).toLong()) {
			if (tint(block, own) == -1) return@getOrPut 0
			var r = 0; var g = 0; var bl = 0; var n = 0
			for (dz in -blend..blend) for (dx in -blend..blend) {
				val cx = (x + dx).coerceIn(0, SIZE - 1); val cz = (z + dz).coerceIn(0, SIZE - 1)
				val biome = columnBiome[cz * SIZE + cx].let { if (it < 0) own else it }
				val c = tint(block, biome)
				if (c == -1) continue
				r += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; bl += c and 0xFF; n++
			}
			if (n == 0) 0 else (((r / n) shl 8) or ((g / n) shl 16) or (((bl / n) or 1) shl 24))
		}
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
					place(axis, slice, a, b, p)
					tints[b * SIZE + a] = blendedTint(VoxyFormat.block(v), p[0], p[2], VoxyFormat.biome(v))
					val ao = if (k == Kind.OPAQUE) shadeOf(voxels, ::kindOf, neighbour, face, axis, side, slice, a, b, p) else 0
					// (Lit by what it looks into; a see-through block by its own cell.)
					val lit = if (k == Kind.OPAQUE || k == Kind.FLUID) n else v
					val light = ((VoxyFormat.light(lit) shl 4) or VoxyFormat.sky(lit)).toLong()
					// (Its shading in bits 1–8; shaded unevenly, its place too (bits 9–18), so it's merged with none.)
					val uneven = ao != 0 && (ao and 3) * 0x55 != ao
					payload[b * SIZE + a] = (VoxyFormat.block(v).toLong() shl 26) or ((VoxyFormat.biome(v).toLong() and 0x1FF) shl 46) or
						(light shl 55) or (if (k == Kind.CLEAR) 1L shl 63 else 0L) or 1L or (ao.toLong() shl 1) or
						(if (uneven) ((b * SIZE + a).toLong() shl 9) else 0L)
					any = true
				}
				if (any) merge(payload, tints, face, axis, slice, buckets, extras, bucket)
			}
		}
		val counts = IntArray(8) { buckets[it].size }
		val out = LongArray(counts.sum())
		val extra = IntArray(out.size)
		var at = 0
		for ((i, bk) in buckets.withIndex()) {
			System.arraycopy(bk.data, 0, out, at, bk.size)
			System.arraycopy(extras[i].data, 0, extra, at, bk.size)
			at += bk.size
		}
		return Mesh(out, extra, counts)
	}

	/**
	 * The shading of face [face]'s corners at (a, b) of [slice]: each corner's occluders in the layer in front (beside it
	 * along a, along b, and across), from the section or (past its border) the neighbour's slice; none known past the
	 * section's sides.
	 */
	private fun shadeOf(voxels: LongArray, kindOf: (Long) -> Kind, neighbour: (Int, Int, Int) -> Long, face: Int, axis: Int, side: Int,
			slice: Int, a: Int, b: Int, p: IntArray): Int {
		val front = slice + side
		fun hides(da: Int, db: Int): Boolean {
			val ca = a + da; val cb = b + db
			if (ca !in 0 until SIZE || cb !in 0 until SIZE) return false
			val v = if (front in 0 until SIZE) { place(axis, front, ca, cb, p); voxels[VoxyFormat.index(p[0], p[1], p[2])] } else neighbour(face, ca, cb)
			return kindOf(v) == Kind.OPAQUE
		}
		var out = 0
		for ((corner, d) in CORNERS.withIndex()) {
			val s1 = hides(d.first, 0); val s2 = hides(0, d.second); val across = hides(d.first, d.second)
			val n = if (s1 && s2) 3 else (if (s1) 1 else 0) + (if (s2) 1 else 0) + (if (across) 1 else 0)
			out = out or (n shl (corner * 2))
		}
		return out
	}

	/** The corners round a face, as the shader numbers them: which way each is along a and b. */
	private val CORNERS = arrayOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1)

	/** A slice's shown faces ([payload], by b then a) merged greedily into rectangles of one kind, at most 16 a side. */
	private fun merge(payload: LongArray, tints: IntArray, face: Int, axis: Int, slice: Int, buckets: Array<LongArrayList>, extras: Array<IntList>, bucket: Int) {
		val p = IntArray(3)
		for (b in 0 until SIZE) {
			var a = 0
			while (a < SIZE) {
				val c = payload[b * SIZE + a]
				if (c == 0L) { a++; continue }
				val t = tints[b * SIZE + a]
				var w = 1
				while (a + w < SIZE && w < 16 && payload[b * SIZE + a + w] == c && tints[b * SIZE + a + w] == t) w++
				var h = 1
				grow@ while (b + h < SIZE && h < 16) {
					for (k in 0 until w) if (payload[(b + h) * SIZE + a + k] != c || tints[(b + h) * SIZE + a + k] != t) break@grow
					h++
				}
				for (i in 0 until h) for (k in 0 until w) payload[(b + i) * SIZE + a + k] = 0
				place(axis, slice, a, b, p)
				val q = face.toLong() or ((w - 1).toLong() shl 3) or ((h - 1).toLong() shl 7) or
					(p[2].toLong() shl 11) or (p[1].toLong() shl 16) or (p[0].toLong() shl 21) or (c and 0x7FFF_FFFF_FC00_0000L)
				// (See-through ones (the mark's top bit) into their own bucket.)
				val into = if (c < 0) 0 else bucket
				buckets[into].add(q)
				extras[into].add(((c ushr 1) and 0xFF).toInt() or t)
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

	/** A growable list of ints. */
	private class IntList {
		var data = IntArray(64)
		var size = 0
		fun add(v: Int) { if (size == data.size) data = data.copyOf(size * 2); data[size++] = v }
	}

	/** A growable list of longs. */
	private class LongArrayList {
		var data = LongArray(64)
		var size = 0
		fun add(v: Long) { if (size == data.size) data = data.copyOf(size * 2); data[size++] = v }
	}
}
