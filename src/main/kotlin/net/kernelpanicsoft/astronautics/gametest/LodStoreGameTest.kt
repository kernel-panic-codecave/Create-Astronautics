package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.lod.LodMesher
import net.kernelpanicsoft.astronautics.lod.LodFormat
import net.kernelpanicsoft.astronautics.lod.LodLight
import net.kernelpanicsoft.astronautics.lod.LodStore
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.SlabBlock
import net.minecraft.world.level.block.state.properties.SlabType
import net.minecraft.world.level.storage.LevelResource
import java.lang.Float.float16ToFloat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.abs

/** The voxel LOD's own format and store (lod/: LodFormat, LodMapper, LodStore). */
@Suppress("unused")
class LodStoreGameTest {
	/**
	 * The format on its own: section names (negative places too) read back; a section written and read back is the same
	 * (fill heights too), and one of a newer format, or not ours, isn't read; the mip keeps what tops most of its columns
	 * (the sea over its floor), as high as they're filled, or for all air their light (block light the mean down, sky light up).
	 */
	@GameTest(template = SMALL, batch = "lod_store_format", timeoutTicks = 20)
	fun GameTestHelper.formatReadsBack() {
		val problems = ArrayList<String>()
		for ((l, x, y, z) in listOf(listOf(0, 0, 0, 0), listOf(4, -1, -2, -3), listOf(2, 123456, 127, -8388608), listOf(1, -77, -128, 5))) {
			val id = LodFormat.sectionId(l, x, y, z)
			val back = listOf(LodFormat.levelOf(id), LodFormat.xOf(id), LodFormat.yOf(id), LodFormat.zOf(id))
			if (back != listOf(l, x, y, z)) problems += "section ($l, $x, $y, $z) read back $back"
		}
		val voxels = LongArray(LodFormat.VOLUME) { i ->
			if (i % 7 == 0) LodFormat.withFill(LodFormat.voxel(1 + i % 5, i % 3, 15, i % 4), i % 32) else LodFormat.OPEN_AIR
		}
		if (LodFormat.fill(voxels[7 * 9]) != 63 % 32 || LodFormat.block(voxels[7 * 9]) != 1 + 63 % 5) problems += "fill not kept beside the block"
		val id = LodFormat.sectionId(1, -3, 2, 9)
		val written = LodFormat.serialize(id, 0xA5, voxels)
		val read = LodFormat.deserialize(LodFormat.decompress(LodFormat.compress(written)))
		if (read == null || read.id != id || read.childMask != 0xA5 || !read.voxels.contentEquals(voxels)) problems += "a section not read back"
		val newer = written.copyOf().also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putShort(4, (LodFormat.VERSION + 1).toShort()) }
		if (LodFormat.deserialize(newer) != null) problems += "a newer format's section read"
		val other = written.copyOf().also { it[0] = 0 }
		if (LodFormat.deserialize(other) != null) problems += "a section not ours read"
		// (Of eight (dx·4 + dy·2 + dz): opaque 3 over the column (0, 0), opaque 4 under glass-like 9 in (1, 1): the
		// columns' tops 3 and 9, one each, at the same height: the more opaque, 3, whole.)
		val opacity = { b: Int -> if (b == 9) 0 else 15 }
		val eight = LongArray(8) { LodFormat.voxel(0, 0, it, it) }
		eight[2] = LodFormat.voxel(3, 1, 10, 0); eight[5] = LodFormat.voxel(4, 2, 11, 1); eight[7] = LodFormat.voxel(9, 0, 15, 0)
		if (LodFormat.mip(eight, opacity) != eight[2]) problems += "mip kept ${LodFormat.block(LodFormat.mip(eight, opacity))}, not 3"
		// (The sea over its floor: water (5) atop three columns, half full, over sand (6); the fourth sand only, a quarter
		// up: the water's, half full (16 + 8 of 32: 24 32nds).)
		val sea = LongArray(8) { LodFormat.OPEN_AIR }
		for (c in 0 until 4) { val dx = c shr 1; val dz = c and 1; sea[dx * 4 + dz] = LodFormat.voxel(6, 0, 0, 0) }
		for (c in 0 until 3) { val dx = c shr 1; val dz = c and 1; sea[dx * 4 + 2 + dz] = LodFormat.withFill(LodFormat.voxel(5, 0, 15, 0), 16) }
		sea[1 * 4 + 1] = LodFormat.withFill(LodFormat.voxel(6, 0, 0, 0), 16)
		val m = LodFormat.mip(sea, opacity)
		if (LodFormat.block(m) != 5 || LodFormat.fill(m) != 24) problems += "the sea mipped to block ${LodFormat.block(m)}, fill ${LodFormat.fill(m)}"
		val air = LongArray(8) { LodFormat.voxel(0, 0, it, it) }
		val a = LodFormat.mip(air, opacity)
		// (0..7: mean 3.5, sky up to 4, block light down to 3.)
		if (LodFormat.block(a) != 0 || LodFormat.sky(a) != 4 || LodFormat.light(a) != 3) problems += "air mipped to sky ${LodFormat.sky(a)}, light ${LodFormat.light(a)}"
		assertTrue(problems.isEmpty()) { problems.joinToString("; ") }
		succeed()
	}

	/**
	 * The sky light a chunk's blocks are given till its own is known (LodLight): all of it in the open, a level less a block in under a
	 * ledge from its side, none shut in, less through leaves.
	 */
	@GameTest(template = SMALL, batch = "lod_store_format", timeoutTicks = 20)
	fun GameTestHelper.lightComesInFromBeside() {
		fun at(x: Int, y: Int, z: Int) = (y * 16 + z) * 16 + x
		// (Ground at 0; over it a roof at 5 over all with x under 8; a leaf at (12, 5, 8); a shut box round (12, 2, 3).)
		val dims = ByteArray(16 * 256)
		for (z in 0 until 16) for (x in 0 until 16) { dims[at(x, 0, z)] = 15; if (x < 8) dims[at(x, 5, z)] = 15 }
		dims[at(12, 5, 8)] = 1
		for ((dx, dy, dz) in listOf(Triple(1, 0, 0), Triple(-1, 0, 0), Triple(0, 1, 0), Triple(0, -1, 0), Triple(0, 0, 1), Triple(0, 0, -1))) dims[at(12 + dx, 2 + dy, 3 + dz)] = 15
		val light = LodLight.sky(dims, 16)
		val wrong = listOf(Triple(12, 1, 12) to 15, Triple(8, 1, 8) to 15, Triple(7, 1, 8) to 14, Triple(4, 3, 8) to 11, Triple(0, 1, 8) to 7, Triple(3, 6, 8) to 15,
			Triple(12, 5, 8) to 14, Triple(12, 4, 8) to 14, Triple(12, 2, 3) to 0, Triple(5, 0, 5) to 0)
			.filter { (p, l) -> light[at(p.first, p.second, p.third)].toInt() != l }.map { (p, l) -> "$p lit ${light[at(p.first, p.second, p.third)]}, not $l" }
		assertTrue(wrong.isEmpty()) { wrong.joinToString("; ") }
		succeed()
	}

	/** Far ground by water's lit as a shore, no cliff: a column of water stands as high as its surface, whatever voxels it's all in. */
	@GameTest(template = SMALL, batch = "lod_store_format", timeoutTicks = 20)
	fun GameTestHelper.shoresAreNoCliffs() {
		val size = LodFormat.SIZE
		val voxels = LongArray(LodFormat.VOLUME)
		// (Voxels so tall that land and sea are both in the lowest: the sea eight 32nds up it, the land nine.)
		for (z in 0 until size) for (x in 0 until size) {
			val land = x < 10 || z < 7
			voxels[LodFormat.index(x, 0, z)] = LodFormat.withFill(LodFormat.voxel(if (land) 1 else 2, 0, 15, 0), if (land) 9 else 8)
		}
		val mesh = LodMesher.mesh(voxels, { if (it == 1) LodMesher.Kind.OPAQUE else LodMesher.Kind.CLEAR_FLUID }, { _, _ -> -1 }, 0, 16, 8, { _, _ -> -1 }, { _, _ -> -1 }) { _, _, _ -> LodFormat.OPEN_AIR }
		val lie = mesh.lie
		assertTrue(lie != null) { "the land's lit by its lie" }
		val steepest = lie!!.maxOf { maxOf(abs(float16ToFloat(it.toShort())), abs(float16ToFloat((it shr 16).toShort()))) }
		assertTrue(steepest in 0.001f..0.04f) { "a shore a 32nd high rises $steepest a block" }
		succeed()
	}

	/**
	 * A store made and opened again: block states and biomes given ids from 1 and 0, sections at each level written;
	 * closed, opened again, the ids and sections the same. Opened for another seed: a world's kept as it is, a server's
	 * (a cache) emptied.
	 */
	@GameTest(template = SMALL, batch = "lod_store_reopens", timeoutTicks = 200)
	fun GameTestHelper.storeReopens() {
		val dir = level.server.getWorldPath(LevelResource.ROOT).resolve("lod-test")
		val problems = ArrayList<String>()
		wipe(dir)
		val states = listOf(Blocks.STONE.defaultBlockState(), Blocks.OAK_LOG.defaultBlockState(), Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP), Blocks.WATER.defaultBlockState())
		val written = HashMap<Long, LongArray>()
		LodStore.open(dir, 42, cache = false)?.use { store ->
			val ids = states.map { store.mapper.block(it) }
			if (ids != listOf(1, 2, 3, 4)) problems += "block ids $ids"
			if (store.mapper.block(Blocks.CAVE_AIR.defaultBlockState()) != 0) problems += "cave air not 0"
			val plains = store.mapper.biome("minecraft:plains"); val ocean = store.mapper.biome("minecraft:ocean")
			if (plains != 0 || ocean != 1) problems += "biome ids $plains, $ocean"
			for (l in 0 until LodFormat.LEVELS) {
				val id = LodFormat.sectionId(l, -l, l - 2, 3 * l)
				val voxels = LongArray(LodFormat.VOLUME) { i -> if ((i + l) % 3 == 0) LodFormat.voxel(1 + (i + l) % 4, i % 2, 15, 0) else LodFormat.OPEN_AIR }
				store.write(id, if (l == 0) 0xFF else 1 shl l, voxels)
				written[id] = voxels
			}
		} ?: run { problems += "not opened" }
		// (The same seed, then another as a world's own: kept either way.)
		for (seed in listOf(42L, 7L)) {
			val again = LodStore.open(dir, seed, cache = false)
			if (again == null) { problems += "not opened again (seed $seed)"; continue }
			again.use {
				if (states.any { s -> it.mapper.state(it.mapper.block(s)) != s } || it.mapper.blockCount != 4) problems += "seed $seed: block ids not kept (${it.mapper.blockCount})"
				if (it.mapper.biomeName(1) != "minecraft:ocean") problems += "seed $seed: biome 1 ${it.mapper.biomeName(1)}"
				for ((id, voxels) in written) {
					val read = it.read(id)
					val l = LodFormat.levelOf(id)
					if (read == null || !read.voxels.contentEquals(voxels) || read.childMask != (if (l == 0) 0xFF else 1 shl l)) problems += "seed $seed: section at level $l not kept"
				}
				if (it.read(LodFormat.sectionId(0, 99, 0, 99)) != null) problems += "seed $seed: a section never written read"
			}
		}
		// (Kept as seed 7's now; as a server's cache for seed 9, emptied.)
		LodStore.open(dir, 9, cache = true)?.use {
			if (written.keys.any { id -> it.read(id) != null } || it.mapper.blockCount != 0) problems += "another world's cache not emptied"
		} ?: run { problems += "the cache not opened" }
		val files = Files.list(dir).use { s -> s.map { it.fileName.toString() }.toList() }
		CreateAstronautics.LOGGER.info("LOD store: kept as {}", files)
		if ("data.mdb" !in files) problems += "kept as $files"
		wipe(dir)
		assertTrue(problems.isEmpty()) { problems.joinToString("; ") }
		succeed()
	}

	private fun wipe(dir: Path) {
		if (!Files.exists(dir)) return
		Files.walk(dir).use { s -> s.sorted(Comparator.reverseOrder()).forEach { Files.delete(it) } }
	}
}
