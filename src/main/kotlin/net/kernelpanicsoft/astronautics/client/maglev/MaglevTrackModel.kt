package net.kernelpanicsoft.astronautics.client.maglev

import com.simibubi.create.content.trains.track.TrackBlock
import com.simibubi.create.content.trains.track.TrackShape
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.block.BlockModelShaper
import net.minecraft.client.renderer.block.model.BakedQuad
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.client.resources.model.BakedModel
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.util.RandomSource
import net.minecraft.world.level.BlockAndTintGetter
import net.minecraft.world.level.block.state.BlockState
import net.neoforged.neoforge.client.ChunkRenderTypeSet
import net.neoforged.neoforge.client.event.ModelEvent
import net.neoforged.neoforge.client.model.IDynamicBakedModel
import net.neoforged.neoforge.client.model.data.ModelData
import net.neoforged.neoforge.client.model.data.ModelProperty
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Maglev track's block model: the guideway ([MaglevGuideway]) along the block's path, built per block from what
 * runs through it, at any angle: the maglev blocks around (up to [REACH] out: it's wider than a block) and the
 * maglev curves near ([MaglevCurves]).
 */
class MaglevTrackModel(private val delegate: BakedModel, private val shape: TrackShape, private val krasnikov: Boolean) : IDynamicBakedModel {
	override fun getModelData(level: BlockAndTintGetter, pos: BlockPos, state: BlockState, modelData: ModelData): ModelData {
		val others = LinkedHashSet<MaglevGuideway.Line>()
		// Every maglev block's paths around, every maglev curve near: those that cut this one's.
		for (dx in -REACH..REACH) for (dz in -REACH..REACH) others += centreLines(level.getBlockState(pos.offset(dx, 0, dz)), dx, dz)
		for (curve in MaglevCurves.near(intArrayOf(pos.x - 1, pos.z - 1, pos.x + 1, pos.z + 1))) others += MaglevCurves.centreLine(curve, pos, MaglevCurves.RANK)
		val paths = PATHS[shape] ?: emptyList()
		others.removeIf { line -> paths.none { it.cutBy(line) } }
		return if (others.isEmpty()) modelData else modelData.derive().with(OTHERS, others.toList()).build()
	}

	override fun getQuads(state: BlockState?, side: Direction?, rand: RandomSource, data: ModelData, renderType: RenderType?): List<BakedQuad> {
		if (side != null) return emptyList()
		val others = data.get(OTHERS) ?: emptyList()
		return cache.getOrPut(others) {
			val quads = ArrayList<BakedQuad>()
			for (path in PATHS[shape] ?: emptyList()) MaglevGuideway.build(path.frames, true, others, path.rank, krasnikov, quads)
			quads
		}
	}

	private val cache = ConcurrentHashMap<List<MaglevGuideway.Line>, List<BakedQuad>>()

	override fun useAmbientOcclusion(): Boolean = false
	override fun isGui3d(): Boolean = delegate.isGui3d
	override fun usesBlockLight(): Boolean = delegate.usesBlockLight()
	override fun isCustomRenderer(): Boolean = false
	@Deprecated("Deprecated in Java")
	override fun getParticleIcon(): TextureAtlasSprite = PartSkin.STEEL.sprite
	override fun getTransforms() = delegate.transforms
	override fun getOverrides() = delegate.overrides
	override fun getRenderTypes(state: BlockState, rand: RandomSource, data: ModelData): ChunkRenderTypeSet = ChunkRenderTypeSet.of(RenderType.solid())

	/** A straight stretch of the track's path in the block (blocks, block-local). */
	private class Path(val x0: Double, val y0: Double, val z0: Double, val x1: Double, val y1: Double, val z1: Double) {
		val dx get() = x1 - x0
		val dz get() = z1 - z0

		/** Its rank ([MaglevGuideway.Line]): one per direction. */
		val rank: Int
			get() = when {
				abs(dx) < 1e-9 -> 0
				abs(dz) < 1e-9 -> 1
				dx * dz > 0 -> 2
				else -> 3
			}

		/** Its ends, kept upright (sheared up slopes); the pattern once along it, however long. */
		val frames: List<MaglevGuideway.Frame> = run {
			val h = hypot(dx, dz)
			listOf(MaglevGuideway.Frame(x0, y0, z0, dz / h, 0.0, -dx / h, 0.0, 1.0, 0.0, 0.0), MaglevGuideway.Frame(x1, y1, z1, dz / h, 0.0, -dx / h, 0.0, 1.0, 0.0, 1.0))
		}

		/** Whether [line] can cut it: it comes near enough, and doesn't just run along it. */
		fun cutBy(line: MaglevGuideway.Line): Boolean {
			val h = hypot(dx, dz)
			val x = (x0 + x1) / 2
			val z = (z0 + z1) / 2
			// (A point kept is nearer its own line than the other: the two are within twice the track's half-width.)
			return line.nearest(x, z) < 2 * MaglevGuideway.HALF_WIDTH + h / 2 && line.leaves(x, z, dx / h, dz / h)
		}
	}

	companion object {
		private val OTHERS = ModelProperty<List<MaglevGuideway.Line>>()

		/**
		 * How far (blocks) a block looks for other maglev blocks: where two lines cross at 45° (the sharpest blocks
		 * meet at), the rails in the acute corners meet a track's half-width / tan 22.5° (3.5 blocks) out.
		 */
		private const val REACH = 4

		/** [state]'s centre lines, seen from above, offset by ([dx], [dz]) (none if it isn't maglev track). */
		fun centreLines(state: BlockState, dx: Int, dz: Int): List<MaglevGuideway.Line> {
			if (!isGuideway(state)) return emptyList()
			return PATHS[state.getValue(TrackBlock.SHAPE)]?.map { MaglevGuideway.Line(listOf(it.x0 + dx, it.z0 + dz, it.x1 + dx, it.z1 + dz), it.rank) } ?: emptyList()
		}

		private val ZO = Path(0.5, 0.0, 0.0, 0.5, 0.0, 1.0)
		private val XO = Path(0.0, 0.0, 0.5, 1.0, 0.0, 0.5)
		private val PD = Path(0.0, 0.0, 0.0, 1.0, 0.0, 1.0)
		private val ND = Path(1.0, 0.0, 0.0, 0.0, 0.0, 1.0)

		private val PATHS: Map<TrackShape, List<Path>> = mapOf(
			TrackShape.ZO to listOf(ZO), TrackShape.XO to listOf(XO), TrackShape.PD to listOf(PD), TrackShape.ND to listOf(ND),
			TrackShape.AS to listOf(Path(0.5, 0.0, 0.0, 0.5, 1.0, 1.0)), TrackShape.AN to listOf(Path(0.5, 1.0, 0.0, 0.5, 0.0, 1.0)),
			TrackShape.AE to listOf(Path(0.0, 0.0, 0.5, 1.0, 1.0, 0.5)), TrackShape.AW to listOf(Path(0.0, 1.0, 0.5, 1.0, 0.0, 0.5)),
			TrackShape.CR_O to listOf(ZO, XO), TrackShape.CR_D to listOf(PD, ND),
			TrackShape.CR_PDX to listOf(PD, XO), TrackShape.CR_PDZ to listOf(PD, ZO),
			TrackShape.CR_NDX to listOf(ND, XO), TrackShape.CR_NDZ to listOf(ND, ZO),
			TrackShape.TN to listOf(ZO), TrackShape.TS to listOf(ZO), TrackShape.TE to listOf(XO), TrackShape.TW to listOf(XO),
		)

		/** Whether [state] is guideway track (maglev or Krasnikov): its rails and others' meet. */
		fun isGuideway(state: BlockState): Boolean = state.`is`(AstronauticsBlocks.MAGLEV_TRACK.get()) || state.`is`(AstronauticsBlocks.KRASNIKOV_TRACK.get())

		/** Swaps the guideway tracks' block models for this one (keeping theirs for what's round it). */
		fun onModifyBakingResult(event: ModelEvent.ModifyBakingResult) {
			PartSkin.load(event)
			for ((block, krasnikov) in listOf(AstronauticsBlocks.MAGLEV_TRACK.get() to false, AstronauticsBlocks.KRASNIKOV_TRACK.get() to true)) {
				for (state in block.stateDefinition.possibleStates) {
					val shape = state.getValue(TrackBlock.SHAPE)
					if (shape !in PATHS) continue
					val key = BlockModelShaper.stateToModelLocation(state)
					val delegate = event.models[key] ?: continue
					event.models[key] = MaglevTrackModel(delegate, shape, krasnikov)
				}
			}
		}
	}
}
