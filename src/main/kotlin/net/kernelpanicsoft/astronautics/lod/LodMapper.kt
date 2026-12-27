package net.kernelpanicsoft.astronautics.lod

import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtAccounter
import net.minecraft.nbt.NbtIo
import net.minecraft.nbt.NbtUtils
import net.minecraft.world.level.EmptyBlockGetter
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LeavesBlock
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.state.BlockState
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/**
 * A store's ids for block states and biomes: block states numbered from 1 in the order first
 * met (0 is air, every kind of it, never written), biomes from 0; each entry kept under its id tagged by kind (block
 * states with bit 30 set, biomes bit 31) as gzipped NBT: the id, and the block state (as the game writes one) or the
 * biome's name. Entries are only added, written as they are; ones this game can't read (blocks it hasn't got) keep their
 * ids, drawn as air.
 */
class LodMapper(private val write: (key: Int, value: ByteArray) -> Unit) {
	private val states = ArrayList<BlockState>().apply { add(AIR) }
	private val opacities = ArrayList<Int>().apply { add(0) }
	private val stateIds = HashMap<BlockState, Int>()
	private val biomes = ArrayList<String>()
	private val biomeIds = HashMap<String, Int>()

	/** [entries] as kept (tagged id, value), in any order: the table they make. */
	@Synchronized
	fun load(entries: List<Pair<Int, ByteArray>>) {
		val blocks = sortedMapOf<Int, CompoundTag>()
		val named = sortedMapOf<Int, CompoundTag>()
		for ((key, value) in entries) {
			val tag = NbtIo.readCompressed(ByteArrayInputStream(value), NbtAccounter.unlimitedHeap())
			when (key ushr 30) {
				1 -> blocks[key and ID] = tag
				2 -> named[key and ID] = tag
				else -> error("an id of no kind: ${Integer.toHexString(key)}")
			}
		}
		check(blocks.keys.withIndex().all { (i, id) -> id == i + 1 }) { "block ids not 1 to ${blocks.size}" }
		check(named.keys.withIndex().all { (i, id) -> id == i }) { "biome ids not 0 to ${named.size - 1}" }
		states.subList(1, states.size).clear(); opacities.subList(1, opacities.size).clear(); stateIds.clear()
		biomes.clear(); biomeIds.clear()
		for ((id, tag) in blocks) {
			val state = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), tag.getCompound("block_state"))
			states += state
			opacities += opacityOf(state)
			if (!state.isAir) stateIds.putIfAbsent(state, id)
		}
		for ((id, tag) in named) {
			val name = tag.getString("biome_id")
			biomes += name
			biomeIds.putIfAbsent(name, id)
		}
	}

	/** [state]'s id (0 for air), given one (and written) if it's new. */
	fun block(state: BlockState): Int {
		if (state.isAir) return 0
		synchronized(this) {
			stateIds[state]?.let { return it }
			val id = states.size
			states += state
			opacities += opacityOf(state)
			stateIds[state] = id
			write(id or BLOCK_TAG, gzip(CompoundTag().apply { putInt("id", id); put("block_state", NbtUtils.writeBlockState(state)) }))
			return id
		}
	}

	/** [id]'s block as it is turned half round (stairs climbing the other way), itself if it's the same. */
	fun turned(id: Int): Int {
		val was = state(id)
		val now = was.rotate(Rotation.CLOCKWISE_180)
		return if (now === was) id else block(now)
	}

	/** The biome named [name]'s id, given one (and written) if it's new. */
	fun biome(name: String): Int {
		synchronized(this) {
			biomeIds[name]?.let { return it }
			val id = biomes.size
			if (id > 0x1FF) return 0
			biomes += name
			biomeIds[name] = id
			write(id or BIOME_TAG, gzip(CompoundTag().apply { putInt("id", id); putString("biome_id", name) }))
			return id
		}
	}

	/** The block state of [id] (air if none, or one this game hasn't got). */
	@Synchronized
	fun state(id: Int): BlockState = states.getOrNull(id) ?: AIR

	/** How much light [id]'s block stops (leaves all of it): which voxel a coarser one keeps. */
	@Synchronized
	fun opacity(id: Int): Int = opacities.getOrNull(id) ?: 0

	fun biomeName(id: Int): String? = synchronized(this) { biomes.getOrNull(id) }

	val blockCount: Int get() = synchronized(this) { states.size - 1 }
	val biomeCount: Int get() = synchronized(this) { biomes.size }

	companion object {
		const val BLOCK_TAG = 0x4000_0000
		const val BIOME_TAG = 0x8000_0000.toInt()
		private const val ID = 0x3FFF_FFFF
		private val AIR: BlockState = Blocks.AIR.defaultBlockState()

		private fun opacityOf(state: BlockState): Int =
			if (state.block is LeavesBlock) 15 else state.getLightBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)

		private fun gzip(tag: CompoundTag): ByteArray = ByteArrayOutputStream().also { NbtIo.writeCompressed(tag, it) }.toByteArray()
	}
}
