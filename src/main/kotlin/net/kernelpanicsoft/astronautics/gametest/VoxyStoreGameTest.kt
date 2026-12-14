package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.lod.VoxyFormat
import net.kernelpanicsoft.astronautics.lod.VoxyStore
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.SlabBlock
import net.minecraft.world.level.block.state.properties.SlabType
import java.nio.file.Files
import java.nio.file.Path

/** The voxel LOD store in Voxy's format (lod/: VoxyFormat, VoxyMapper, VoxyBackend, VoxyStore). */
@Suppress("unused")
class VoxyStoreGameTest {
	/**
	 * The format on its own: section names (negative places too) read back; a section written and read back is the same
	 * (zstd and LZ4); the mip keeps the most opaque of eight (the last of equals), or for all air their light (block light
	 * the mean down, sky light up); a level's folder name as Voxy makes it.
	 */
	@GameTest(template = SMALL, batch = "voxy_store_format", timeoutTicks = 20)
	fun GameTestHelper.formatReadsBack() {
		val problems = ArrayList<String>()
		for ((l, x, y, z) in listOf(listOf(0, 0, 0, 0), listOf(4, -1, -2, -3), listOf(2, 123456, 127, -8388608), listOf(1, -77, -128, 5))) {
			val id = VoxyFormat.sectionId(l, x, y, z)
			val back = listOf(VoxyFormat.levelOf(id), VoxyFormat.xOf(id), VoxyFormat.yOf(id), VoxyFormat.zOf(id))
			if (back != listOf(l, x, y, z)) problems += "section ($l, $x, $y, $z) read back $back"
		}
		val voxels = LongArray(VoxyFormat.VOLUME) { i -> if (i % 7 == 0) VoxyFormat.voxel(1 + i % 5, i % 3, 15, i % 4) else VoxyFormat.OPEN_AIR }
		val id = VoxyFormat.sectionId(1, -3, 2, 9)
		for (codec in VoxyFormat.Codec.entries) {
			val read = VoxyFormat.deserialize(codec.decompress(codec.compress(VoxyFormat.serialize(id, 0xA5, voxels))))
			if (read == null || read.id != id || read.childMask != 0xA5 || !read.voxels.contentEquals(voxels)) problems += "$codec: not read back"
		}
		// (Of eight: two opaque (opacity 15) at 2 and 5, glass-like (0) at 7: the last opaque, 5.)
		val opacity = { b: Int -> if (b == 9) 0 else 15 }
		val eight = LongArray(8) { VoxyFormat.voxel(0, 0, it, it) }
		eight[2] = VoxyFormat.voxel(3, 1, 10, 0); eight[5] = VoxyFormat.voxel(4, 2, 11, 1); eight[7] = VoxyFormat.voxel(9, 0, 15, 0)
		if (VoxyFormat.mip(eight, opacity) != eight[5]) problems += "mip kept ${VoxyFormat.block(VoxyFormat.mip(eight, opacity))}, not 4"
		val air = LongArray(8) { VoxyFormat.voxel(0, 0, it, it) }
		val a = VoxyFormat.mip(air, opacity)
		// (0..7: mean 3.5, sky up to 4, block light down to 3.)
		if (VoxyFormat.block(a) != 0 || VoxyFormat.sky(a) != 4 || VoxyFormat.light(a) != 3) problems += "air mipped to sky ${VoxyFormat.sky(a)}, light ${VoxyFormat.light(a)}"
		val world = VoxyStore.worldId(0, "ResourceKey[minecraft:dimension / minecraft:overworld]")
		if (world != "1649b5d2ccbe735ca969eedc7f3ef39e") problems += "overworld of seed 0 in $world"
		assertTrue(problems.isEmpty()) { problems.joinToString("; ") }
		succeed()
	}

	/**
	 * A store made and opened again, each way: with no config (made LMDB under zstd, as the config written says), and
	 * RocksDB (its config Voxy's default, LZ4 for a change): block states and biomes given ids from 1 and 0, sections at
	 * each level written; closed, opened again, the ids and sections the same.
	 */
	@GameTest(template = SMALL, batch = "voxy_store_backends", timeoutTicks = 200)
	fun GameTestHelper.storeReopens() {
		val root = level.server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("voxy-test")
		val problems = ArrayList<String>()
		val rocks = """{"version":1,"disabled":false,"sectionStorageConfig":{"TYPE":"Serializer","storage":{"TYPE":"CompressionAdaptor","compressor":{"TYPE":"LZ4"},"delegate":{"TYPE":"RocksDB"}}}}"""
		for ((name, config) in listOf("lmdb" to null, "rocksdb" to rocks)) {
			val base = root.resolve(name)
			wipe(base)
			if (config != null) { Files.createDirectories(base); Files.writeString(base.resolve("config.json"), config) }
			val world = VoxyStore.worldId(42, "ResourceKey[minecraft:dimension / minecraft:overworld]")
			val states = listOf(Blocks.STONE.defaultBlockState(), Blocks.OAK_LOG.defaultBlockState(), Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP), Blocks.WATER.defaultBlockState())
			val written = HashMap<Long, LongArray>()
			val store = VoxyStore.open(base, world) ?: run { problems += "$name: not opened"; null }
			if (store != null) {
				val ids = states.map { store.mapper.block(it) }
				if (ids != listOf(1, 2, 3, 4)) problems += "$name: block ids $ids"
				if (store.mapper.block(Blocks.CAVE_AIR.defaultBlockState()) != 0) problems += "$name: cave air not 0"
				val plains = store.mapper.biome("minecraft:plains"); val ocean = store.mapper.biome("minecraft:ocean")
				if (plains != 0 || ocean != 1) problems += "$name: biome ids $plains, $ocean"
				for (l in 0 until VoxyFormat.LEVELS) {
					val id = VoxyFormat.sectionId(l, -l, l - 2, 3 * l)
					val voxels = LongArray(VoxyFormat.VOLUME) { i -> if ((i + l) % 3 == 0) VoxyFormat.voxel(1 + (i + l) % 4, i % 2, 15, 0) else VoxyFormat.OPEN_AIR }
					store.write(id, if (l == 0) 0xFF else 1 shl l, voxels)
					written[id] = voxels
				}
				store.close()
			}
			val again = VoxyStore.open(base, world)
			if (again == null) { problems += "$name: not opened again"; continue }
			try {
				if (states.any { again.mapper.state(again.mapper.block(it)) != it } || again.mapper.blockCount != 4) problems += "$name: block ids not kept (${again.mapper.blockCount})"
				if (again.mapper.biomeName(1) != "minecraft:ocean") problems += "$name: biome 1 ${again.mapper.biomeName(1)}"
				for ((id, voxels) in written) {
					val read = again.read(id)
					val l = VoxyFormat.levelOf(id)
					if (read == null || !read.voxels.contentEquals(voxels) || read.childMask != (if (l == 0) 0xFF else 1 shl l)) problems += "$name: section at level $l not kept"
				}
				if (again.read(VoxyFormat.sectionId(0, 99, 0, 99)) != null) problems += "$name: a section never written read"
			} finally {
				again.close()
			}
			val files = Files.list(base.resolve(world).resolve("storage")).use { s -> s.map { it.fileName.toString() }.toList() }
			CreateAstronautics.LOGGER.info("Voxy store: {} kept as {}", name, files)
			if (name == "lmdb" && ("data.mdb" !in files || !Files.readString(base.resolve("config.json")).contains("\"LMDB\""))) problems += "lmdb: $files, config ${Files.readString(base.resolve("config.json"))}"
			if (name == "rocksdb" && "CURRENT" !in files) problems += "rocksdb: $files"
		}
		wipe(root)
		assertTrue(problems.isEmpty()) { problems.joinToString("; ") }
		succeed()
	}

	private fun wipe(dir: Path) {
		if (!Files.exists(dir)) return
		Files.walk(dir).use { s -> s.sorted(Comparator.reverseOrder()).forEach { Files.delete(it) } }
	}
}
