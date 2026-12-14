package net.kernelpanicsoft.astronautics.lod

import io.airlift.compress.lz4.Lz4Compressor
import io.airlift.compress.lz4.Lz4Decompressor
import io.airlift.compress.zstd.ZstdCompressor
import io.airlift.compress.zstd.ZstdDecompressor
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Voxy's LOD data as it keeps it (written from a description of the format, for a store Voxy can open; none of its
 * code): a voxel a long, a section [SIZE]³ of them at a level (a voxel 2^level blocks a side), named by a long, written
 * as a table of the voxels it has and an index into it per voxel, then compressed.
 *
 * A voxel: block light (top 4 bits), sky light (4), biome (9 bits from bit 47), block state (20 bits from bit 27; 0 is
 * air, which carries its light alone), the rest 0; ids are the store's own ([VoxyMapper]).
 *
 * A section's name: its level (top 4 bits), y (8 bits from 52), z and x (24 bits each, from 28 and 4), each in sections
 * of its level (its blocks' coordinates shifted down by 5 + level), two's complement cut to its width.
 */
object VoxyFormat {
	const val SIZE = 32
	const val VOLUME = SIZE * SIZE * SIZE

	/** The levels kept (Voxy's five: a voxel 1 to 16 blocks). */
	const val LEVELS = 5

	/** A voxel no section's been written for: air, in full daylight. */
	const val OPEN_AIR = 0x0F00_0000_0000_0000L

	// --- Voxels ---

	fun voxel(block: Int, biome: Int, sky: Int, light: Int): Long =
		(light.toLong() and 15 shl 60) or (sky.toLong() and 15 shl 56) or
			(if (block == 0) 0L else (biome.toLong() and 0x1FF shl 47) or (block.toLong() and 0xFFFFF shl 27))

	fun block(v: Long): Int = (v ushr 27).toInt() and 0xFFFFF
	fun biome(v: Long): Int = (v ushr 47).toInt() and 0x1FF
	fun sky(v: Long): Int = (v ushr 56).toInt() and 15
	fun light(v: Long): Int = (v ushr 60).toInt() and 15

	/** A voxel's place in its section: y, then z, then x (x the fastest). */
	fun index(x: Int, y: Int, z: Int): Int = (y * SIZE + z) * SIZE + x

	/**
	 * The voxel a coarser one is made of eight finer ([eight] by `dx·4 + dy·2 + dz`, each 0 or 1): the most opaque that
	 * isn't air ([opacity] of its block; of equals, the last), whole; or, all air, air lit by their light (block light the
	 * mean down, sky light the mean up).
	 */
	fun mip(eight: LongArray, opacity: (Int) -> Int): Long {
		var best = -1
		var most = -1
		for (i in 0 until 8) {
			val b = block(eight[i])
			if (b == 0) continue
			val o = opacity(b)
			if (o >= most) { most = o; best = i }
		}
		if (best >= 0) return eight[best]
		var sky = 0
		var light = 0
		for (v in eight) { sky += sky(v); light += light(v) }
		return voxel(0, 0, (sky + 7) / 8, light / 8)
	}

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
	 * A section as Voxy writes it (before compression; little-endian): its name, a long of its table's length (low 16
	 * bits) and which of its children aren't empty (the next 8), an index into the table per voxel (16 bits), then the
	 * table. [voxels] by [index]; the table's in the order they're first met.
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
		val out = ByteBuffer.allocate(16 + VOLUME * 2 + n * 8).order(ByteOrder.LITTLE_ENDIAN)
		out.putLong(id)
		out.putLong(n.toLong() or ((childMask.toLong() and 0xFF) shl 16))
		for (s in indices) out.putShort(s)
		for (i in 0 until n) out.putLong(entries[i])
		return out.array()
	}

	/** A section read back: its name, child mask and voxels; null if it isn't one (too short, or its table's off). */
	class Read(val id: Long, val childMask: Int, val voxels: LongArray)

	fun deserialize(bytes: ByteArray): Read? {
		if (bytes.size < 16 + VOLUME * 2) return null
		val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
		val id = b.getLong()
		val meta = b.getLong()
		val n = (meta and 0xFFFF).toInt()
		val mask = ((meta ushr 16) and 0xFF).toInt()
		val tableAt = 16 + VOLUME * 2
		if (bytes.size < tableAt + n * 8) return null
		val entries = LongArray(n) { b.getLong(tableAt + it * 8) }
		val voxels = LongArray(VOLUME)
		for (i in 0 until VOLUME) {
			val at = b.getShort(16 + i * 2).toInt() and 0xFFFF
			if (at >= n) return null
			voxels[i] = entries[at]
		}
		return Read(id, mask, voxels)
	}

	// --- Compression ---

	/** How sections are compressed in a store (its config's choice): a zstd frame, or an LZ4 block after its length. */
	enum class Codec {
		ZSTD {
			override fun compress(raw: ByteArray): ByteArray {
				val c = ZstdCompressor()
				val out = ByteArray(c.maxCompressedLength(raw.size))
				return out.copyOf(c.compress(raw, 0, raw.size, out, 0, out.size))
			}

			override fun decompress(stored: ByteArray): ByteArray {
				val size = ZstdDecompressor.getDecompressedSize(stored, 0, stored.size)
				val out = ByteArray(if (size in 1..MAX_RAW) size.toInt() else MAX_RAW)
				return out.copyOf(ZstdDecompressor().decompress(stored, 0, stored.size, out, 0, out.size))
			}
		},
		LZ4 {
			override fun compress(raw: ByteArray): ByteArray {
				val c = Lz4Compressor()
				val out = ByteArray(4 + c.maxCompressedLength(raw.size))
				ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN).putInt(0, raw.size)
				return out.copyOf(4 + c.compress(raw, 0, raw.size, out, 4, out.size - 4))
			}

			override fun decompress(stored: ByteArray): ByteArray {
				val size = ByteBuffer.wrap(stored).order(ByteOrder.LITTLE_ENDIAN).getInt(0)
				require(size in 0..MAX_RAW) { "an LZ4 section of $size bytes" }
				val out = ByteArray(size)
				Lz4Decompressor().decompress(stored, 4, stored.size - 4, out, 0, size)
				return out
			}
		};

		abstract fun compress(raw: ByteArray): ByteArray
		abstract fun decompress(stored: ByteArray): ByteArray
	}

	/** The most a section takes written (every voxel its own). */
	private const val MAX_RAW = 16 + VOLUME * 2 + VOLUME * 8
}
