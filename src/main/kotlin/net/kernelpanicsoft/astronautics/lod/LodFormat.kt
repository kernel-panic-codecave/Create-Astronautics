package net.kernelpanicsoft.astronautics.lod

import io.airlift.compress.zstd.ZstdCompressor
import io.airlift.compress.zstd.ZstdDecompressor
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The voxel LOD's data, our own format (its voxels laid out as Voxy lays its, so its renderer's design and shader
 * packs' expectations carry over; kept our own way, [LodStore]): a voxel a long, a section [SIZE]³ of them at a level
 * (a voxel 2^level blocks a side), named by a long, written as a header, a table of the voxels it has and an index
 * into it per voxel, then compressed (zstd).
 *
 * A voxel: block light (top 4 bits), sky light (4), biome (9 bits from bit 47), block state (20 bits from bit 27; 0 is
 * air, which carries its light alone); below them, ours: how high a top voxel's filled (5 bits from bit 0, in 32nds of
 * the voxel, 0 the whole of it: [fill]), flags (3 bits from bit 5), the rest kept 0 for what's to come. Ids are the
 * store's own ([LodMapper]).
 *
 * A section's name: its level (top 4 bits), y (8 bits from 52), z and x (24 bits each, from 28 and 4), each in sections
 * of its level (its blocks' coordinates shifted down by 5 + level), two's complement cut to its width.
 */
object LodFormat {
	const val SIZE = 32
	const val VOLUME = SIZE * SIZE * SIZE

	/** The levels kept of what's been seen (a voxel 1 to 16 blocks; past them, made from the generator). */
	const val LEVELS = 5

	/** The format sections are written in (in each's header, and the store's meta): newer than this, not read. */
	const val VERSION = 1

	/** The start of each section written: "ALOD" (little-endian). */
	private const val MAGIC = 0x444F4C41

	/** A voxel no section's been written for: air, in full daylight. */
	const val OPEN_AIR = 0x0F00_0000_0000_0000L

	// --- Voxels ---

	fun voxel(block: Int, biome: Int, sky: Int, light: Int): Long =
		(light.toLong() and 15 shl 60) or (sky.toLong() and 15 shl 56) or
			(if (block == 0) 0L else (biome.toLong() and 0x1FF shl 47) or (block.toLong() and 0xFFFFF shl 27))

	fun block(v: Long): Int = (v ushr 27).toInt() and 0xFFFFF
	/** [v] with [block] for its block. */
	fun withBlock(v: Long, block: Int): Long = (v and (0xFFFFFL shl 27).inv()) or (block.toLong() shl 27)
	fun biome(v: Long): Int = (v ushr 47).toInt() and 0x1FF
	fun sky(v: Long): Int = (v ushr 56).toInt() and 15
	fun light(v: Long): Int = (v ushr 60).toInt() and 15

	/** How high [v]'s filled, in 32nds of it from its bottom: 0 the whole of it (as every voxel is but a column's top). */
	fun fill(v: Long): Int = v.toInt() and 31

	/** [v] filled [fill] 32nds high (0 the whole of it). */
	fun withFill(v: Long, fill: Int): Long = (v and 31L.inv()) or (fill.toLong() and 31)

	/** [v]'s flags (3 bits; none used yet). */
	fun flags(v: Long): Int = (v.toInt() ushr 5) and 7

	/** A voxel's place in its section: y, then z, then x (x the fastest). */
	fun index(x: Int, y: Int, z: Int): Int = (y * SIZE + z) * SIZE + x

	/**
	 * The voxel a coarser one is made of eight finer ([eight] by `dx·4 + dy·2 + dz`, each 0 or 1), as it's seen from above:
	 * of its four columns, each's top (its upper voxel if it's something, else its lower), the block that tops the most
	 * of them (so the sea over its floor stays the sea, a coast where it is); of as many, the lower's (as the generator
	 * has it: hills and coasts don't grow level by level), then the most opaque ([opacity] of its block), then the last.
	 * Filled as high as those columns of it are, at most ([fill]: half a finer voxel's, over a whole one if it's the
	 * upper). All air: air lit by their light (block light the mean down, sky light the mean up).
	 */
	fun mip(eight: LongArray, opacity: (Int) -> Int): Long {
		val tops = LongArray(4)
		val heights = IntArray(4)
		var any = false
		for (c in 0 until 4) {
			val dx = c shr 1; val dz = c and 1
			val upper = eight[dx * 4 + 2 + dz]; val lower = eight[dx * 4 + dz]
			when {
				block(upper) != 0 -> { tops[c] = upper; heights[c] = 16 + (filled(upper) + 1) / 2; any = true }
				block(lower) != 0 -> { tops[c] = lower; heights[c] = (filled(lower) + 1) / 2; any = true }
				else -> { tops[c] = 0; heights[c] = 0 }
			}
		}
		if (any) {
			var best = -1
			var bestCount = 0; var bestLow = 0; var bestOpacity = 0
			for (c in 0 until 4) {
				val b = block(tops[c])
				if (b == 0) continue
				var count = 0; var low = 32
				for (o in 0 until 4) if (block(tops[o]) == b) { count++; low = minOf(low, heights[o]) }
				val op = opacity(b)
				val better = best < 0 || count > bestCount || (count == bestCount && (low < bestLow || (low == bestLow && op >= bestOpacity)))
				if (better) { best = c; bestCount = count; bestLow = low; bestOpacity = op }
			}
			val b = block(tops[best])
			var height = 0
			for (c in 0 until 4) if (block(tops[c]) == b) height = maxOf(height, heights[c])
			return withFill(tops[best], if (height >= 32) 0 else height)
		}
		var sky = 0
		var light = 0
		for (v in eight) { sky += sky(v); light += light(v) }
		return voxel(0, 0, (sky + 7) / 8, light / 8)
	}

	/** How high [v]'s filled, in 32nds (a whole voxel 32). */
	private fun filled(v: Long): Int = fill(v).let { if (it == 0) 32 else it }

	/** Which child of its parent a section is (by its own coordinates' low bits): `dx | dz·2 | dy·4`. */
	fun childSlot(x: Int, y: Int, z: Int): Int = (x and 1) or ((z and 1) shl 1) or ((y and 1) shl 2)

	// --- Section names ---

	fun sectionId(level: Int, x: Int, y: Int, z: Int): Long =
		(level.toLong() shl 60) or ((y.toLong() and 0xFF) shl 52) or ((z.toLong() and 0xFFFFFF) shl 28) or ((x.toLong() and 0xFFFFFF) shl 4)

	fun levelOf(id: Long): Int = (id ushr 60).toInt()
	fun xOf(id: Long): Int = ((id shl 36) shr 40).toInt()
	fun yOf(id: Long): Int = ((id shl 4) shr 56).toInt()
	fun zOf(id: Long): Int = ((id shl 12) shr 40).toInt()

	// --- Sections written ---

	/**
	 * A section written (before compression; little-endian): [MAGIC], the [VERSION] (16 bits) and 16 spare, its name,
	 * which of its children aren't empty (32 bits: the low 8), its table's length (32), an index into the table per
	 * voxel (16 bits), then the table. [voxels] by [index]; the table's in the order they're first met.
	 */
	fun serialize(id: Long, childMask: Int, voxels: LongArray): ByteArray {
		val table = it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap().apply { defaultReturnValue(-1) }
		val entries = LongArray(VOLUME)
		val indices = ShortArray(VOLUME)
		for (i in 0 until VOLUME) {
			val v = voxels[i]
			var at = table.get(v)
			if (at < 0) { at = table.size; table.put(v, at); entries[at] = v }
			indices[i] = at.toShort()
		}
		val n = table.size
		val out = ByteBuffer.allocate(HEADER + VOLUME * 2 + n * 8).order(ByteOrder.LITTLE_ENDIAN)
		out.putInt(MAGIC)
		out.putShort(VERSION.toShort())
		out.putShort(0)
		out.putLong(id)
		out.putInt(childMask and 0xFF)
		out.putInt(n)
		for (s in indices) out.putShort(s)
		for (i in 0 until n) out.putLong(entries[i])
		return out.array()
	}

	/** A section read back: its name, child mask and voxels. */
	class Read(val id: Long, val childMask: Int, val voxels: LongArray)

	/** A section as [serialize] wrote it; null if it isn't one (too short, not ours, a newer format, or its table's off). */
	fun deserialize(bytes: ByteArray): Read? {
		if (bytes.size < HEADER + VOLUME * 2) return null
		val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
		if (b.getInt() != MAGIC) return null
		val version = b.getShort().toInt() and 0xFFFF
		if (version > VERSION) return null
		b.getShort()
		val id = b.getLong()
		val mask = b.getInt() and 0xFF
		val n = b.getInt()
		val tableAt = HEADER + VOLUME * 2
		if (n !in 0..VOLUME || bytes.size < tableAt + n * 8) return null
		val entries = LongArray(n) { b.getLong(tableAt + it * 8) }
		val voxels = LongArray(VOLUME)
		for (i in 0 until VOLUME) {
			val at = b.getShort(HEADER + i * 2).toInt() and 0xFFFF
			if (at >= n) return null
			voxels[i] = entries[at]
		}
		return Read(id, mask, voxels)
	}

	// --- Compression ---

	/** [raw] as a zstd frame. */
	fun compress(raw: ByteArray): ByteArray {
		val c = ZstdCompressor()
		val out = ByteArray(c.maxCompressedLength(raw.size))
		return out.copyOf(c.compress(raw, 0, raw.size, out, 0, out.size))
	}

	/** A zstd frame [compress] made, back. */
	fun decompress(stored: ByteArray): ByteArray {
		val size = ZstdDecompressor.getDecompressedSize(stored, 0, stored.size)
		val out = ByteArray(if (size in 1..MAX_RAW) size.toInt() else MAX_RAW)
		return out.copyOf(ZstdDecompressor().decompress(stored, 0, stored.size, out, 0, out.size))
	}

	/** A zstd frame of [size] bytes, back. */
	fun decompress(stored: ByteArray, size: Int): ByteArray = ByteArray(size).also { ZstdDecompressor().decompress(stored, 0, stored.size, it, 0, size) }

	/** A section's header's length: magic, version and spare, name, child mask, table's length. */
	private const val HEADER = 4 + 4 + 8 + 4 + 4

	/** The most a section takes written (every voxel its own). */
	private const val MAX_RAW = HEADER + VOLUME * 2 + VOLUME * 8
}
