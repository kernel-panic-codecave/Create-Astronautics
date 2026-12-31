package net.kernelpanicsoft.astronautics.content.flight

import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.Packet
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.InteractionResult
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.Item
import net.minecraft.world.item.BlockItem
import net.minecraft.world.phys.shapes.VoxelShape
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.entity.player.Player
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.BlockAndTintGetter
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.HitResult

/**
 * A multiblock's main block: it fills [footprint]'s spaces (bounding blocks) beside its own when placed ([build]), and
 * they go when it does.
 */
interface MultiblockMain {
	/** The spaces besides its own a block in [state] fills. */
	fun footprint(state: BlockState): Footprint

	/** The spaces besides [pos] a block in [state] there fills. */
	fun spaces(pos: BlockPos, state: BlockState): List<BlockPos> = footprint(state).at(pos, facing(state))

	/** Its facing (the footprint's back). */
	fun facing(state: BlockState): Direction

	/** Whether a block in [state] fits at [pos]: all its spaces free to take. */
	fun fits(level: LevelReader, pos: BlockPos, state: BlockState): Boolean = spaces(pos, state).all { !level.isOutsideBuildHeight(it) && level.getBlockState(it).canBeReplaced() }

	/** Fills its spaces with bounding blocks pointing at [pos]. */
	fun build(level: Level, pos: BlockPos, state: BlockState) {
		for ((space, solid) in spaces(pos, state).zip(footprint(state).solid)) {
			level.setBlock(space, AstronauticsBlocks.BOUNDING.get().defaultBlockState().setValue(BoundingBlock.SOLID, solid), Block.UPDATE_ALL)
			(level.getBlockEntity(space) as? BoundingBlockEntity)?.main = pos
		}
	}

	/** Clears its bounding blocks (those pointing at [pos]). */
	fun unbuild(level: Level, pos: BlockPos, state: BlockState) {
		for (space in spaces(pos, state)) {
			val bounding = level.getBlockEntity(space) as? BoundingBlockEntity ?: continue
			if (bounding.main == pos) level.setBlock(space, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)
		}
	}
}

/**
 * A space a multiblock fills besides its main block: invisible, solid or passable ([SOLID]: its footprint's), its main
 * block's offset kept ([BoundingBlockEntity]); breaking it breaks the whole, picking it picks the main block.
 */
class BoundingBlock(properties: BlockBehaviour.Properties) : Block(properties), EntityBlock {
	init {
		registerDefaultState(stateDefinition.any().setValue(SOLID, true))
	}

	override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
		builder.add(SOLID)
	}

	// (Passable: still there to point at and break, nothing to bump into.)
	override fun getCollisionShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape =
		if (state.getValue(SOLID)) super.getCollisionShape(state, level, pos, context) else Shapes.empty()

	override fun isCollisionShapeFullBlock(state: BlockState, level: BlockGetter, pos: BlockPos): Boolean = state.getValue(SOLID)

	// (Used, it's its main block used.)
	override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
		val main = main(level, pos) ?: return InteractionResult.PASS
		return level.getBlockState(main).useWithoutItem(level, player, BlockHitResult(hit.location, hit.direction, main, hit.isInside))
	}

	override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player, hand: InteractionHand, hit: BlockHitResult): ItemInteractionResult {
		val main = main(level, pos) ?: return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
		return level.getBlockState(main).useItemOn(stack, level, player, hand, BlockHitResult(hit.location, hit.direction, main, hit.isInside))
	}

	override fun getAppearance(state: BlockState, level: BlockAndTintGetter, pos: BlockPos, side: Direction, queryState: BlockState?, queryPos: BlockPos?): BlockState =
		main(level, pos)?.let { Copycat.appearance(state, level, pos, it, side, queryPos) } ?: state

	companion object {
		/** Whether it collides. */
		val SOLID: BooleanProperty = BooleanProperty.create("solid")
	}

	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.INVISIBLE

	// (Light through it as through air: it's the inside of its main block's model, lit as the faces round it are, and
	// those faces are lit from the blocks they face, it among them.)
	override fun propagatesSkylightDown(state: BlockState, level: BlockGetter, pos: BlockPos): Boolean = true

	override fun getLightBlock(state: BlockState, level: BlockGetter, pos: BlockPos): Int = 0

	override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = BoundingBlockEntity(pos, state)

	/** The main block [pos] belongs to, or null (not known yet, or itself: never forwarded to). */
	fun main(level: BlockGetter, pos: BlockPos): BlockPos? = (level.getBlockEntity(pos) as? BoundingBlockEntity)?.main?.takeIf { it != pos }

	override fun onRemove(state: BlockState, level: Level, pos: BlockPos, newState: BlockState, movedByPiston: Boolean) {
		// (Not when moved whole: Sable assembling a ship moves its blocks as a piston would.)
		if (!state.`is`(newState.block) && !level.isClientSide && !movedByPiston) {
			// (Its main block goes too, and so the rest: unless it's being taken down already.)
			main(level, pos)?.let { main -> if (level.getBlockState(main).block is MultiblockMain) level.destroyBlock(main, true) }
		}
		super.onRemove(state, level, pos, newState, movedByPiston)
	}

	override fun getCloneItemStack(level: LevelReader, pos: BlockPos, state: BlockState): ItemStack =
		main(level, pos)?.let { level.getBlockState(it).block.asItem().defaultInstance } ?: ItemStack.EMPTY

	override fun getCloneItemStack(state: BlockState, target: HitResult, level: LevelReader, pos: BlockPos, player: Player): ItemStack =
		getCloneItemStack(level, pos, state)
}

/**
 * A bounding block's state: its main block's offset from it (kept relative: it moves with a ship's blocks); sent to
 * clients too (their uses forward by it).
 */
class BoundingBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(AstronauticsBlocks.BOUNDING_ENTITY.get(), pos, state) {
	private var offset: BlockPos = BlockPos.ZERO

	/** Its main block's place. */
	var main: BlockPos
		get() = worldPosition.offset(offset)
		set(value) {
			offset = value.subtract(worldPosition)
			setChanged()
			level?.takeIf { !it.isClientSide }?.let { it.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS) }
		}

	override fun saveAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
		super.saveAdditional(tag, registries)
		tag.putInt("mx", offset.x); tag.putInt("my", offset.y); tag.putInt("mz", offset.z)
	}

	override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
		super.loadAdditional(tag, registries)
		offset = BlockPos(tag.getInt("mx"), tag.getInt("my"), tag.getInt("mz"))
	}

	override fun getUpdateTag(registries: HolderLookup.Provider): CompoundTag = saveCustomOnly(registries)

	override fun getUpdatePacket(): Packet<ClientGamePacketListener> = ClientboundBlockEntityDataPacket.create(this)
}

/**
 * A multiblock's item: placed with its main block [Footprint.standoff] out from the face clicked, so a footprint round
 * its main block (a large thruster's cube) sits against what was clicked instead of overlapping it.
 */
class MultiblockItem(private val main: Block, properties: Item.Properties) : BlockItem(main, properties) {
	override fun updatePlacementContext(context: BlockPlaceContext): BlockPlaceContext? {
		val multiblock = main as? MultiblockMain ?: return context
		val standoff = multiblock.footprint(main.defaultBlockState()).standoff
		if (standoff == 0) return context
		return BlockPlaceContext.at(context, context.clickedPos.relative(context.clickedFace, standoff), context.clickedFace)
	}
}
