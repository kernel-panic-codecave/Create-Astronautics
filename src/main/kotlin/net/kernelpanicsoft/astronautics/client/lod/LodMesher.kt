package net.kernelpanicsoft.astronautics.client.lod

import net.kernelpanicsoft.astronautics.lod.LodFormat
import net.kernelpanicsoft.astronautics.lod.LodFormat.SIZE
import java.lang.Float.floatToFloat16
import kotlin.math.abs

/**
 * A voxel section made into quads, Voxy's way (written from a description of its design, none of its code): each face of
 * a voxel that's seen (opaque against what isn't; fluid against what's neither fluid (nor has it in it) nor opaque;
 * anything else against what isn't opaque, nor itself), the section's own borders against its neighbours' (at its level);
 * lit by the voxel it looks into (a see-through block's by its own); merged a slice at a time into rectangles of one
 * kind (block, biome, light), at most 16 × 16; a quad a long, sorted by bucket: translucent (0: water, ice, stained
 * glass, drawn blended in a pass of their own after all the rest), both-sided (1, none yet), then a bucket a face (down, up, north, south, west, east: 2 to 7), so a whole face's quads can be left undrawn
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
 * round it ([blend] columns either way, each column's its top's in the section; past its sides, the neighbour's first there), beside its shading ([Mesh.extra]: the
 * shading the low byte, the tint's red, green and blue six bits each from bit 8; none, 0). Faces merge only where
 * they're tinted alike too.
 *
 * A voxel filled only so high ([LodFormat.fill]: a column's top, at its true height) has its top face there and its
 * side faces up to there (bits 26–30 of [Mesh.extra], in 32nds; 0 the whole voxel); a side face's shown where its
 * neighbour's lower than it, even if that's solid (below the neighbour's top it's inside it, never seen, so drawn from
 * the voxel's bottom). Faces merge only at one height; a side face short of its voxel's top, never upward.
 *
 * From level [SLOPED] up (voxels of 16 blocks), a section has its ground's lie besides ([Mesh.lie]), its normal map: how steeply it
 * rises where each four of its columns meet, so its light goes smoothly over it, and on into the next section's, which has the
 * same along their side. An opaque column's top has a mark there, that it's lit by it, in place of its corners' shading (which
 * says little of ground so far off).
 *
 * A fluid's faces aren't shaded; their shading's bits say instead (all of them, 0x55) that a side face is its fluid's
 * topmost voxel's, to end where its lowered surface is, not stand up past it.
 */
object LodMesher {
	/** What a block id is to the mesher: how it hides and is hidden, and whether it's drawn blended ([translucent]). */
	enum class Kind(val translucent: Boolean = false) {
		AIR, OPAQUE,
		/** A fluid not seen through (lava), and one that is (water). */
		FLUID, CLEAR_FLUID(translucent = true),
		/** A block seen through all over (ice, stained glass); one with gaps (panes, fences); one of those with a fluid in it (kelp). */
		CLEAR(translucent = true), SEE_THROUGH, WATERLOGGED,
		/** Leaves with their gaps seen through (fancy, and near: else they're [OPAQUE]): every face of them, those between them too, so there's more of them behind. */
		LEAVES,
		/** A plant (grass, flowers, crops), near: each in a patch of them drawn, not only those round its edge. */
		PLANT;

		/** Whether a clear fluid's face against this is inside the fluid. */
		val wet: Boolean get() = this == FLUID || this == CLEAR_FLUID || this == WATERLOGGED

		/** Whether a column stands as high as this in it, to its ground's lie: ground, and water and ice at their surface (its floor's seen through it, but a shore's no cliff). */
		val stands: Boolean get() = this == OPAQUE || this == LEAVES || this == CLEAR || wet
	}

	/**
	 * [quads], what's beside each ([extra]), how many are in each bucket ([counts]); and the ground's [lie], if any of it's lit by it:
	 * [LIE] by [LIE] places (east, then south), a voxel apart, how steeply it rises at each (blocks a block) east in the low half, south
	 * in the high, both half floats.
	 */
	class Mesh(val quads: LongArray, val extra: IntArray, val counts: IntArray, val lie: IntArray? = null) {
		val size: Int get() = quads.size
	}

	/** Each face's axis (as a place's index: 0 x, 1 y, 2 z) and side, by its number (down, up, north, south, west, east). */
	private val AXIS = intArrayOf(1, 1, 2, 2, 0, 0)
	private val SIDE = intArrayOf(-1, 1, -1, 1, -1, 1)

	/**
	 * [voxels] (Voxy's longs) made into quads. [kind] of each block id; [neighbour]: for a face (0–5), the voxel past the
	 * section's border at the in-plane place (a, b) (as [faceUV] lays them), or [LodFormat.OPEN_AIR] if none's known;
	 * [level] its own, and [high]: how high a column just past its sides or corners stands (at x, z from −1 to [SIZE]; 32nds of a voxel up the section), −1 if not known;
	 * [beside]: the biome of the column past a side face at a place along it, −1 if that's not known.
	 */
	fun mesh(voxels: LongArray, kind: (Int) -> Kind, tint: (block: Int, biome: Int) -> Int, blend: Int, widest: Int, level: Int, high: (x: Int, z: Int) -> Int,
			beside: (face: Int, along: Int) -> Int, neighbour: (face: Int, a: Int, b: Int) -> Long): Mesh {
		val kinds = HashMap<Int, Kind>()
		fun kindOf(v: Long): Kind { val b = LodFormat.block(v); return if (b == 0) Kind.AIR else kinds.getOrPut(b) { kind(b) } }
		val buckets = Array(8) { LongArrayList() }
		val extras = Array(8) { IntList() }
		val payload = LongArray(SIZE * SIZE)
		val tints = IntArray(SIZE * SIZE)
		// (Each column's biome: its top's in the section, what's seen of it.)
		val columnBiome = IntArray(SIZE * SIZE) { n ->
			var biome = -1
			for (y in SIZE - 1 downTo 0) { val v = voxels[LodFormat.index(n % SIZE, y, n / SIZE)]; if (LodFormat.block(v) != 0) { biome = LodFormat.biome(v); break } }
			biome
		}
		// (How high each column stands, its water with it, for its ground's lie.)
		val tops = if (level < SLOPED) null else IntArray(SIZE * SIZE) { n -> top { y -> voxels[LodFormat.index(n % SIZE, y, n / SIZE)].let { v -> if (kindOf(v).stands) height(v) else 0 } } }
		var lies = false
		val blended = HashMap<Long, Int>()
		/** [block]'s tint at column (x, z), blended (0: not tinted by biome). */
		fun blendedTint(block: Int, x: Int, z: Int, own: Int): Int = blended.getOrPut((block.toLong() shl 10) or (z * SIZE + x).toLong()) {
			if (tint(block, own) == -1) return@getOrPut 0
			var r = 0; var g = 0; var bl = 0; var n = 0
			for (dz in -blend..blend) for (dx in -blend..blend) {
				val cx = (x + dx).coerceIn(0, SIZE - 1); val cz = (z + dz).coerceIn(0, SIZE - 1)
				// (Past a side, the column just over it: the neighbour blends the same two there, so they meet. Past a corner, the side's further past.)
				val over = when {
					x + dx != cx && (z + dz == cz || abs(x + dx - cx) >= abs(z + dz - cz)) -> beside(if (dx < 0) 4 else 5, cz)
					z + dz != cz -> beside(if (dz < 0) 2 else 3, cx)
					else -> -1
				}
				val biome = if (over >= 0) over else columnBiome[cz * SIZE + cx].let { if (it < 0) own else it }
				val c = tint(block, biome)
				if (c == -1) continue
				r += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; bl += c and 0xFF; n++
			}
			if (n == 0) 0 else (((r / n) shr 2) shl 8) or (((g / n) shr 2) shl 14) or ((((bl / n) shr 2) or 1) shl 20)
		}
		val p = IntArray(3)
		for (face in 0 until 6) {
			val axis = AXIS[face]; val side = SIDE[face]
			val bucket = 2 + face
			for (slice in 0 until SIZE) {
				var any = false
				for (b in 0 until SIZE) for (a in 0 until SIZE) {
					place(axis, slice, a, b, p)
					val v = voxels[LodFormat.index(p[0], p[1], p[2])]
					val k = kindOf(v)
					val inside = slice + side in 0 until SIZE
					val n = if (inside) { p[axis] += side; voxels[LodFormat.index(p[0], p[1], p[2])] } else neighbour(face, a, b)
					val nk = kindOf(n)
					var shown = when (k) {
						Kind.AIR -> false
						Kind.OPAQUE -> nk != Kind.OPAQUE
						Kind.FLUID -> nk != Kind.OPAQUE && nk != Kind.FLUID
						Kind.CLEAR_FLUID -> nk != Kind.OPAQUE && !nk.wet
						Kind.LEAVES, Kind.PLANT -> nk != Kind.OPAQUE
						Kind.CLEAR, Kind.SEE_THROUGH, Kind.WATERLOGGED -> nk != Kind.OPAQUE && LodFormat.block(n) != LodFormat.block(v)
					}
					val fill = LodFormat.fill(v)
					// (Beside a neighbour that would hide it but is lower; or its top short of the voxel's.)
					var byHeight = false
					if (!shown && k != Kind.AIR && nk != Kind.AIR) {
						if (axis != 1) shown = height(n) < height(v)
						else if (side > 0) shown = fill != 0
						byHeight = shown
					}
					// (Over a lower fluid's surface beside it, the same: the shore stands in the air, not in the water, dark
					// as a coarse voxel of it is so deep.)
					else if (shown && axis != 1 && k == Kind.OPAQUE && nk.wet) byHeight = height(n) < height(v)
					if (!shown) { payload[b * SIZE + a] = 0; continue }
					place(axis, slice, a, b, p)
					tints[b * SIZE + a] = blendedTint(LodFormat.block(v), p[0], p[2], LodFormat.biome(v)) or
						(if (axis == 1 && side < 0) 0 else fill shl FILL_SHIFT)
					// (Shown over a lower neighbour: what it looks into is that neighbour's solid, dark and hiding every corner;
					// lit by the air over the neighbour instead (where it's seen from), full daylight if that's past the
					// section or not air, and unshaded.)
					val lit = when {
						byHeight -> {
							val ox = p[0] + if (axis == 0) side else 0; val oz = p[2] + if (axis == 2) side else 0; val oy = p[1] + 1
							val over = if (ox in 0 until SIZE && oz in 0 until SIZE && oy < SIZE) voxels[LodFormat.index(ox, oy, oz)] else LodFormat.OPEN_AIR
							if (LodFormat.block(over) == 0) over else LodFormat.OPEN_AIR
						}
						k == Kind.OPAQUE || k == Kind.FLUID || k == Kind.CLEAR_FLUID ||
							// (Ice on a sea, one voxel with the water under it: by the air over it, not as deep water.)
							((k == Kind.LEAVES || k == Kind.CLEAR) && nk == Kind.AIR) -> n
						else -> v
					}
					val sloped = tops != null && face == 1 && k == Kind.OPAQUE
					val ao = when {
						sloped -> if (tops!![p[2] * SIZE + p[0]] == p[1] * 32 + height(v)) 1.also { lies = true } else 0
						(k == Kind.OPAQUE || k == Kind.LEAVES) && !byHeight -> shadeOf(voxels, ::kindOf, neighbour, face, axis, side, slice, a, b, p)
						// (A fluid's side, nothing of it over it: up to its surface.)
						axis != 1 && (k == Kind.FLUID || k == Kind.CLEAR_FLUID) -> {
							val over = if (p[1] + 1 < SIZE) voxels[LodFormat.index(p[0], p[1] + 1, p[2])] else neighbour(1, p[0], p[2])
							if (kindOf(over).wet) 0 else 0x55
						}
						else -> 0
					}
					val light = ((LodFormat.light(lit) shl 4) or LodFormat.sky(lit)).toLong()
					// (Its shading in bits 1–8; shaded unevenly, its place too (bits 9–18), so it's merged with none.)
					val uneven = !sloped && ao != 0 && (ao and 3) * 0x55 != ao
					payload[b * SIZE + a] = (LodFormat.block(v).toLong() shl 26) or ((LodFormat.biome(v).toLong() and 0x1FF) shl 46) or
						(light shl 55) or (if (k.translucent) 1L shl 63 else 0L) or 1L or (ao.toLong() shl 1) or
						(if (uneven) ((b * SIZE + a).toLong() shl 9) else 0L)
					any = true
				}
				if (any) merge(payload, tints, face, axis, slice, buckets, extras, bucket, widest)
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
		return Mesh(out, extra, counts, if (lies) lie(tops!!, high) else null)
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
			val v = if (front in 0 until SIZE) { place(axis, front, ca, cb, p); voxels[LodFormat.index(p[0], p[1], p[2])] } else neighbour(face, ca, cb)
			return kindOf(v).let { it == Kind.OPAQUE || it == Kind.LEAVES }
		}
		var out = 0
		for ((corner, d) in CORNERS.withIndex()) {
			val s1 = hides(d.first, 0); val s2 = hides(0, d.second); val across = hides(d.first, d.second)
			val n = if (s1 && s2) 3 else (if (s1) 1 else 0) + (if (s2) 1 else 0) + (if (across) 1 else 0)
			out = out or (n shl (corner * 2))
		}
		return out
	}

	/** Where a quad's height is in [Mesh.extra] (5 bits: 32nds of its voxel, 0 the whole of it). */
	private const val FILL_SHIFT = 26

	/** How high [v]'s filled, in 32nds (a whole voxel, or nothing there, 32). */
	fun height(v: Long): Int = LodFormat.fill(v).let { if (it == 0) 32 else it }

	/** The level from which a top's lit by its ground's lie (the shader's the same). */
	const val SLOPED = 4

	/** How high a column stands (32nds of a voxel up the section), [filled] its voxels' own heights there (0: not its ground); 0 for none. */
	inline fun top(filled: (Int) -> Int): Int {
		for (y in SIZE - 1 downTo 0) { val f = filled(y); if (f > 0) return y * 32 + f }
		return 0
	}

	/** How many places a side a section's lie ([Mesh.lie]) is known at: its columns' corners. The shader's the same. */
	const val LIE = SIZE + 1

	/** The steepest ground's kept as (blocks a block). */
	private const val STEEPEST = 2f

	/** The lie of ground whose columns stand at [tops], those just past its sides at [high] ([Mesh.lie]). */
	private fun lie(tops: IntArray, high: (x: Int, z: Int) -> Int): IntArray {
		val wide = SIZE + 2
		val all = IntArray(wide * wide)
		fun at(x: Int, z: Int) = all[(z + 1) * wide + x + 1]
		fun put(x: Int, z: Int, h: Int) { all[(z + 1) * wide + x + 1] = h }
		for (z in 0 until SIZE) for (x in 0 until SIZE) put(x, z, tops[z * SIZE + x])
		// (Past a side that's not known, the ground going on as it was.)
		fun past(x: Int, z: Int, on: () -> Int) = put(x, z, high(x, z).let { if (it >= 0) it else on() })
		for (n in 0 until SIZE) {
			past(-1, n) { 2 * at(0, n) - at(1, n) }; past(SIZE, n) { 2 * at(SIZE - 1, n) - at(SIZE - 2, n) }
			past(n, -1) { 2 * at(n, 0) - at(n, 1) }; past(n, SIZE) { 2 * at(n, SIZE - 1) - at(n, SIZE - 2) }
		}
		for (x in intArrayOf(-1, SIZE)) for (z in intArrayOf(-1, SIZE)) {
			val ix = x.coerceIn(0, SIZE - 1); val iz = z.coerceIn(0, SIZE - 1)
			past(x, z) { at(x, iz) + at(ix, z) - at(ix, iz) }
		}
		fun half(by: Int): Int = floatToFloat16((by / 64f).coerceIn(-STEEPEST, STEEPEST)).toInt() and 0xFFFF
		return IntArray(LIE * LIE) { n ->
			val x = n % LIE; val z = n / LIE
			val nw = at(x - 1, z - 1); val ne = at(x, z - 1); val sw = at(x - 1, z); val se = at(x, z)
			half(ne + se - nw - sw) or (half(sw + se - nw - ne) shl 16)
		}
	}

	/** The corners round a face, as the shader numbers them: which way each is along a and b. */
	private val CORNERS = arrayOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1)

	/** A slice's shown faces ([payload], by b then a) merged greedily into rectangles of one kind, at most [widest] a side (16 the most a quad has room for). */
	private fun merge(payload: LongArray, tints: IntArray, face: Int, axis: Int, slice: Int, buckets: Array<LongArrayList>, extras: Array<IntList>, bucket: Int, widest: Int) {
		val p = IntArray(3)
		for (b in 0 until SIZE) {
			var a = 0
			while (a < SIZE) {
				val c = payload[b * SIZE + a]
				if (c == 0L) { a++; continue }
				val t = tints[b * SIZE + a]
				var w = 1
				while (a + w < SIZE && w < widest && payload[b * SIZE + a + w] == c && tints[b * SIZE + a + w] == t) w++
				var h = 1
				// (A side face short of its voxel's top never merged upward: its top's at its own voxel's height.)
				val short = axis != 1 && ((t ushr FILL_SHIFT) and 31) != 0
				grow@ while (!short && b + h < SIZE && h < widest) {
					for (k in 0 until w) if (payload[(b + h) * SIZE + a + k] != c || tints[(b + h) * SIZE + a + k] != t) break@grow
					h++
				}
				for (i in 0 until h) for (k in 0 until w) payload[(b + i) * SIZE + a + k] = 0
				place(axis, slice, a, b, p)
				val q = face.toLong() or ((w - 1).toLong() shl 3) or ((h - 1).toLong() shl 7) or
					(p[2].toLong() shl 11) or (p[1].toLong() shl 16) or (p[0].toLong() shl 21) or (c and 0x7FFF_FFFF_FC00_0000L)
				// (Translucent ones (the mark's top bit) into their own bucket.)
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
