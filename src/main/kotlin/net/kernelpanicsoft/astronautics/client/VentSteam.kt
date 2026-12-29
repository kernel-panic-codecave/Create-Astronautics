package net.kernelpanicsoft.astronautics.client

import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.content.ThermalVentBlock
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.chunk.LevelChunk
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.level.ChunkEvent

/** Thermal vents' steam seen from afar: the game moves only blocks within some 30 blocks of whoever's looking, and those seldom, and springs steam from much farther off. */
object VentSteam {
	/** How far off there's steam (blocks). */
	private const val FAR = 160.0
	/** How often (one tick in so many) each steams. */
	private const val EVERY = 8

	private val vents = HashMap<Long, List<BlockPos>>()

	fun init() {
		NeoForge.EVENT_BUS.addListener<ChunkEvent.Load> { event ->
			val chunk = event.chunk as? LevelChunk
			if (chunk != null && event.level.isClientSide) {
				val found = of(chunk)
				if (found.isEmpty()) vents.remove(chunk.pos.toLong()) else vents[chunk.pos.toLong()] = found
			}
		}
		NeoForge.EVENT_BUS.addListener<ChunkEvent.Unload> { event -> if (event.level.isClientSide) vents.remove(event.chunk.pos.toLong()) }
		NeoForge.EVENT_BUS.addListener<ClientPlayerNetworkEvent.LoggingOut> { vents.clear() }
		NeoForge.EVENT_BUS.addListener<ClientTickEvent.Post> { tick() }
	}

	private fun of(chunk: LevelChunk): List<BlockPos> {
		val found = ArrayList<BlockPos>()
		for ((n, section) in chunk.sections.withIndex()) {
			if (section.hasOnlyAir() || !section.maybeHas { it.`is`(AstronauticsBlocks.THERMAL_VENT.get()) }) continue
			val y0 = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(n))
			for (y in 0 until 16) for (z in 0 until 16) for (x in 0 until 16)
				if (section.getBlockState(x, y, z).`is`(AstronauticsBlocks.THERMAL_VENT.get())) found += BlockPos(chunk.pos.getBlockX(x), y0 + y, chunk.pos.getBlockZ(z))
		}
		return found
	}

	private fun tick() {
		if (vents.isEmpty()) return
		val game = Minecraft.getInstance()
		val level = game.level ?: return
		if (game.isPaused) return
		val eye = game.gameRenderer.mainCamera.position
		for ((key, all) in vents) {
			val dx = ChunkPos.getX(key) * 16 + 8 - eye.x; val dz = ChunkPos.getZ(key) * 16 + 8 - eye.z
			if (dx * dx + dz * dz > (FAR + 12) * (FAR + 12)) continue
			for (at in all) {
				if (level.random.nextInt(EVERY) != 0) continue
				if (at.distToCenterSqr(eye.x, eye.y, eye.z) > FAR * FAR) continue
				val state = level.getBlockState(at)
				(state.block as? ThermalVentBlock)?.animateTick(state, level, at, level.random)
			}
		}
	}
}
