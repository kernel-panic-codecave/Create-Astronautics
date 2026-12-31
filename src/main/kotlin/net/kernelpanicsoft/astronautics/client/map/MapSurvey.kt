package net.kernelpanicsoft.astronautics.client.map

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.world.MapMove
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.block.BaseTorchBlock
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.BushBlock
import net.minecraft.world.level.block.LiquidBlock
import net.minecraft.world.level.block.VineBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.LevelChunk
import net.minecraft.world.level.levelgen.Heightmap
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.level.ChunkEvent
import kotlin.math.max

/**
 * What's loaded round the player read into their map ([GroundMap]), on the client's thread, a few chunks a tick: each as it comes in,
 * then in turn again and again while it's near, those round the player oftenest (what's built shows within a second or so).
 */
object MapSurvey {
	/** How many newly loaded chunks are read a tick, and how many again. */
	private const val FRESH = 16
	private const val AGAIN = 3

	/** The deepest water's measured (blocks): deeper looks the same. */
	private const val DEEPEST = 48

	private val fresh = LongLinkedOpenHashSet()
	private var turn = 0
	private var ring = 0
	private val AIR = Blocks.AIR.defaultBlockState()

	fun init() {
		NeoForge.EVENT_BUS.addListener<ChunkEvent.Load> { e ->
			val chunk = e.chunk as? LevelChunk ?: return@addListener
			if (chunk.level === Minecraft.getInstance().level) fresh.add(chunk.pos.toLong())
		}
	}

	fun forget() { fresh.clear(); ring = 0 }

	/** Every chunk loaded round the player, to be read (they've come into a level: some were here before its map was). */
	fun around() {
		val player = Minecraft.getInstance().player ?: return
		val at = player.chunkPosition()
		val reach = Minecraft.getInstance().options.effectiveRenderDistance
		ChunkPos.rangeClosed(at, reach).forEach { fresh.add(it.toLong()) }
	}

	/** How many loaded chunks are yet to be read (tests). */
	val waiting: Int get() = fresh.size

	fun tick(level: ClientLevel, map: GroundMap) {
		val player = Minecraft.getInstance().player ?: return
		val y = player.blockY
		var n = 0
		while (n < FRESH && !fresh.isEmpty()) {
			val at = ChunkPos(fresh.removeFirstLong())
			if (read(level, map, at.x, at.z, y)) n++
		}
		val cx = SectionPos.blockToSectionCoord(player.blockX); val cz = SectionPos.blockToSectionCoord(player.blockZ)
		read(level, map, cx + turn % 3 - 1, cz + turn / 3 - 1, y)
		turn = (turn + 1) % 9
		val reach = Minecraft.getInstance().options.effectiveRenderDistance
		val side = 2 * reach + 1
		repeat(AGAIN) {
			ring = (ring + 1) % (side * side)
			read(level, map, cx + ring % side - reach, cz + ring / side - reach, y)
		}
	}

	private fun read(level: ClientLevel, map: GroundMap, x: Int, z: Int, y: Int): Boolean {
		// (Ships' own chunks are far off in the same level: they're not ground.)
		if (SubLevelContainer.getContainer(level)?.inBounds(ChunkPos(x, z)) == true) return false
		val chunk = level.chunkSource.getChunk(x, z, false) ?: return false
		if (chunk.isEmpty) return false
		map.add(columns(level, chunk, y))
		return true
	}

	/** [chunk]'s columns, where they are on its planet's map (it may be past its edge); under a roof, what's at height [y]. */
	private fun columns(level: ClientLevel, chunk: LevelChunk, y: Int): ChunkColumns {
		val pos = chunk.pos
		val move = PlanetGravity.of(level)?.shape?.onto(pos.minBlockX.toLong(), pos.minBlockZ.toLong()) ?: MapMove.NONE
		val out = ChunkColumns((move.startX(pos.minBlockX.toLong(), 16) shr 4).toInt(), (move.startZ(pos.minBlockZ.toLong(), 16) shr 4).toInt(), (level.gameTime / 20).toInt() + 1)
		val at = BlockPos.MutableBlockPos()
		val roof = level.dimensionType().hasCeiling()
		val low = level.minBuildHeight
		for (i in 0 until 256) {
			val x = pos.minBlockX + (i and 15); val z = pos.minBlockZ + (i shr 4)
			fun state(h: Int): BlockState = chunk.getBlockState(at.set(x, h, z))
			var h = if (roof) floorAt(y, low, level.maxBuildHeight, ::state) else chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x and 15, z and 15)
			while (h >= low && isNothing(state(h))) h--
			if (h < low) continue
			val top = h
			var block = state(h)
			var fluid = AIR
			if (!block.fluidState.isEmpty && !block.blocksMotion()) {
				fluid = block.fluidState.createLegacyBlock()
				while (h > max(low, top - DEEPEST) && !block.fluidState.isEmpty && !block.blocksMotion()) block = state(--h)
				if (block.block is LiquidBlock) block = AIR
			}
			val to = if (move.turned) 255 - i else i
			out.tops[to] = if (block.isAir) fluid else block
			out.fluids[to] = fluid
			out.depths[to] = top - h
			out.heights[to] = top
			out.biomes[to] = chunk.getNoiseBiome(x shr 2, top shr 2, z shr 2).unwrapKey().map { it.location().toString() }.orElse("minecraft:plains")
		}
		return out
	}

	/** Under a roof, the floor of the hollow nearest over or at height [y] of a column. */
	private inline fun floorAt(y: Int, low: Int, high: Int, state: (Int) -> BlockState): Int {
		var h = (y + 1).coerceIn(low, high - 1)
		while (h < high - 1 && state(h).blocksMotion()) h++
		if (h == high - 1) h = (y + 1).coerceIn(low, high - 1)
		return h
	}

	/** Whether the map looks through [state]: air, and small plants and lights, which from above are nearly nothing. */
	private fun isNothing(state: BlockState): Boolean =
		state.isAir || state.fluidState.isEmpty && (state.block is BushBlock || state.block is VineBlock || state.block is BaseTorchBlock)
}
