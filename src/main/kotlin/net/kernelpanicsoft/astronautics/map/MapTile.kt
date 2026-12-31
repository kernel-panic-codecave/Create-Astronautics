package net.kernelpanicsoft.astronautics.map

import net.kernelpanicsoft.astronautics.lod.LodFormat
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtAccounter
import net.minecraft.nbt.NbtIo
import net.minecraft.nbt.NbtUtils
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path

/**
 * A piece of the ground's map (docs/space.md: The ground's map), [SIZE] blocks square: each column's top block, the biome and height it's
 * at, and the water (or lava) over it and how deep. Its blocks and biomes by its own table, so a tile stands alone: kept in
 * a file, sent, or merged with another's. Not thread safe: the map's own thread's.
 */
class MapTile {
	private val states = ArrayList<BlockState>().apply { add(AIR) }
	private val stateIds = HashMap<BlockState, Int>().apply { put(AIR, 0) }
	private val biomes = ArrayList<String>()
	private val biomeIds = HashMap<String, Int>()
	private val block = ShortArray(AREA)
	private val fluid = ShortArray(AREA)
	private val biome = ShortArray(AREA)
	private val depth = ByteArray(AREA)
	private val height = ShortArray(AREA) { UNSEEN }
	/** When each of its chunks was last seen to be other than it was (the world's time, seconds; 0 never): of two looks at one the later's kept. */
	private val times = IntArray(CHUNKS * CHUNKS)

	/** What's in it, by when: the same as another's if they've the same looks. */
	val mark: Long get() = times.fold(1125899906842597L) { all, t -> all * 31 + t }

	/** The chunk at ([cx], [cz]) of it is as it was at [time]. */
	fun seen(cx: Int, cz: Int, time: Int) { times[cz * CHUNKS + cx] = time }

	/** Each chunk [other]'s seen later than this has as it is there; whether there were any. */
	fun merge(other: MapTile): Boolean {
		var news = false
		for (c in times.indices) {
			if (other.times[c] <= times[c]) continue
			news = true
			times[c] = other.times[c]
			for (n in 0 until 256) {
				val i = (c / CHUNKS * 16 + n / 16) * SIZE + c % CHUNKS * 16 + n % 16
				if (!other.seen(i)) height[i] = UNSEEN else set(i, other.block(i), other.fluid(i), other.depth(i), other.height(i).toInt(), other.biome(i))
			}
		}
		return news
	}

	fun seen(i: Int): Boolean = height[i] != UNSEEN

	/** The top of what's at column [i]: its water's, if it's under some. [UNSEEN] if nobody's seen it. */
	fun height(i: Int): Short = height[i]
	fun block(i: Int): BlockState = states[block[i].toInt() and 0xFFFF]

	/** What's over the block (air: nothing), and how many blocks of it. */
	fun fluid(i: Int): BlockState = states[fluid[i].toInt() and 0xFFFF]
	fun depth(i: Int): Int = depth[i].toInt() and 0xFF
	fun biome(i: Int): String = biomes[biome[i].toInt() and 0xFFFF]

	/** Column [i] as it's now seen; whether that's news. */
	fun set(i: Int, top: BlockState, over: BlockState, deep: Int, at: Int, where: String): Boolean {
		val b = idOf(top).toShort(); val f = idOf(over).toShort(); val w = biomeOf(where).toShort()
		val d = deep.coerceIn(0, 255).toByte(); val h = at.coerceIn(UNSEEN + 1, Short.MAX_VALUE.toInt()).toShort()
		if (height[i] == h && block[i] == b && fluid[i] == f && biome[i] == w && depth[i] == d) return false
		height[i] = h; block[i] = b; fluid[i] = f; biome[i] = w; depth[i] = d
		return true
	}

	private fun idOf(state: BlockState): Int = stateIds.getOrPut(state) { states += state; states.size - 1 }
	private fun biomeOf(name: String): Int = biomeIds.getOrPut(name) { biomes += name; biomes.size - 1 }

	/** As it's kept: its [mark], its length unpacked, then its tables and planes, packed. */
	fun write(): ByteArray {
		val raw = ByteArrayOutputStream(AREA * 9 + 4096)
		DataOutputStream(raw).use { out ->
			out.writeInt(FORMAT)
			out.writeShort(states.size)
			for (state in states) NbtIo.write(NbtUtils.writeBlockState(state), out)
			out.writeShort(biomes.size)
			for (name in biomes) out.writeUTF(name)
			for (plane in listOf(block, fluid, biome, height)) out.write(ByteBuffer.allocate(AREA * 2).also { it.asShortBuffer().put(plane) }.array())
			out.write(depth)
			for (t in times) out.writeInt(t)
		}
		val bytes = raw.toByteArray()
		val packed = LodFormat.compress(bytes)
		return ByteBuffer.allocate(HEAD + packed.size).putLong(mark).putInt(bytes.size).put(packed).array()
	}

	companion object {
		const val SIZE = 256
		private const val CHUNKS = SIZE / 16
		/** How many bytes there are before what's packed; and the [mark] in those. */
		const val HEAD = 12
		fun mark(stored: ByteArray): Long = ByteBuffer.wrap(stored).getLong()
		const val AREA = SIZE * SIZE
		const val UNSEEN: Short = Short.MIN_VALUE
		private const val FORMAT = 2
		private const val MOST = 1 shl 26
		private val AIR: BlockState = Blocks.AIR.defaultBlockState()

		/** The tiles kept in [dir], each a file `<x>_<z>.map`, and their marks. */
		fun marks(dir: Path): Map<MapKey, Long> {
			if (!Files.isDirectory(dir)) return emptyMap()
			val out = HashMap<MapKey, Long>()
			Files.newDirectoryStream(dir, "*.map").use { files ->
				for (file in files) {
					val (x, z) = file.fileName.toString().removeSuffix(".map").split('_').map { it.toIntOrNull() }.takeIf { it.size == 2 } ?: continue
					val head = Files.newInputStream(file).use { it.readNBytes(HEAD) }
					if (x != null && z != null && head.size == HEAD) out[MapKey(0, x, z)] = mark(head)
				}
			}
			return out
		}

		/** A tile [write] wrote, back. Blocks this game hasn't got are air. */
		fun read(stored: ByteArray): MapTile {
			val size = ByteBuffer.wrap(stored).getInt(8)
			require(size in 1..MOST) { "a map tile of $size bytes" }
			val tile = MapTile()
			DataInputStream(ByteArrayInputStream(LodFormat.decompress(stored.copyOfRange(HEAD, stored.size), size))).use { input ->
				require(input.readInt() == FORMAT) { "a map tile of another format" }
				tile.states.clear(); tile.stateIds.clear()
				repeat(input.readUnsignedShort()) {
					val tag = NbtIo.read(input, NbtAccounter.unlimitedHeap()) as CompoundTag
					val state = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), tag)
					tile.stateIds.putIfAbsent(state, tile.states.size)
					tile.states += state
				}
				repeat(input.readUnsignedShort()) {
					val name = input.readUTF()
					tile.biomeIds.putIfAbsent(name, tile.biomes.size)
					tile.biomes += name
				}
				for (plane in listOf(tile.block, tile.fluid, tile.biome, tile.height)) {
					ByteBuffer.wrap(input.readNBytes(AREA * 2)).asShortBuffer().get(plane)
				}
				input.readFully(tile.depth)
				for (c in tile.times.indices) tile.times[c] = input.readInt()
			}
			return tile
		}
	}
}

/** Tile ([x], [z]) of [level]: [MapTile.SIZE] pixels a side, each 2^[level] blocks. */
data class MapKey(val level: Int, val x: Int, val z: Int) {
	/** How many blocks it is across, and where its first is. */
	val span: Long get() = MapTile.SIZE.toLong() shl level
	val blockX: Long get() = x * span
	val blockZ: Long get() = z * span

	/** The one over it. */
	val parent: MapKey get() = MapKey(level + 1, x shr 1, z shr 1)
}

/** A tile painted: its colours (RGB, opaque; 0 where nobody's been) and heights, no light on them yet. */
class MapPicture(val colours: IntArray = IntArray(MapTile.AREA), val heights: ShortArray = ShortArray(MapTile.AREA)) {
	/** [child], the one of its four at ([qx], [qz]), drawn into it at half its size: each pixel the mean of the seen of its four. */
	fun shrink(child: MapPicture, qx: Int, qz: Int) {
		val half = MapTile.SIZE / 2
		for (z in 0 until half) for (x in 0 until half) {
			var r = 0; var g = 0; var b = 0; var h = 0; var n = 0
			for (k in 0 until 4) {
				val i = (z * 2 + (k shr 1)) * MapTile.SIZE + x * 2 + (k and 1)
				val c = child.colours[i]
				if (c == 0) continue
				r += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; b += c and 0xFF; h += child.heights[i]; n++
			}
			val i = (qz * half + z) * MapTile.SIZE + qx * half + x
			colours[i] = if (n == 0) 0 else (0xFF shl 24) or (r / n shl 16) or (g / n shl 8) or (b / n)
			heights[i] = if (n == 0) 0 else (h / n).toShort()
		}
	}

	fun write(): ByteArray {
		val raw = ByteBuffer.allocate(BYTES)
		raw.asIntBuffer().put(colours)
		raw.position(MapTile.AREA * 4)
		raw.asShortBuffer().put(heights)
		return LodFormat.compress(raw.array())
	}

	companion object {
		private const val BYTES = MapTile.AREA * 6

		fun read(stored: ByteArray): MapPicture {
			val raw = ByteBuffer.wrap(LodFormat.decompress(stored, BYTES))
			val picture = MapPicture()
			raw.asIntBuffer().get(picture.colours)
			raw.position(MapTile.AREA * 4)
			raw.asShortBuffer().get(picture.heights)
			return picture
		}
	}
}
