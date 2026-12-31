package net.kernelpanicsoft.astronautics.content.warp

import com.mojang.blaze3d.vertex.PoseStack
import com.simibubi.create.foundation.block.IBE
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour
import com.simibubi.create.foundation.blockEntity.behaviour.ValueBoxTransform
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour
import net.createmod.catnip.math.VecHelper
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.physics.WarpScale
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.phys.Vec3

/** A warp drive's core ([WarpDrive]), or a [compact] drive, whole in one block. */
class WarpCoreBlock(properties: Properties, val compact: Boolean) : Block(properties), IBE<WarpCoreBlockEntity> {
	init {
		registerDefaultState(stateDefinition.any().setValue(BlockStateProperties.FACING, Direction.NORTH).setValue(BlockStateProperties.AXIS, Direction.Axis.Y).setValue(WarpDrive.TIER, 0))
	}

	override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
		builder.add(BlockStateProperties.FACING, BlockStateProperties.AXIS, WarpDrive.TIER)
	}

	/** Facing away from the one placing it: its front where they look. */
	override fun getStateForPlacement(context: BlockPlaceContext): BlockState = context.nearestLookingDirection.let {
		defaultBlockState().setValue(BlockStateProperties.FACING, it).setValue(BlockStateProperties.AXIS, WarpDrive.axes(it).first())
	}

	// (Drawn whole by its renderer, coils and all: WarpLook.)
	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED

	override fun onRemove(state: BlockState, level: Level, pos: BlockPos, newState: BlockState, movedByPiston: Boolean) {
		// (Its coils are blocks again; not when it's moved whole: Sable assembling a ship moves its blocks as a piston would.)
		if (!state.`is`(newState.block) && !level.isClientSide && !movedByPiston)
			form(level, WarpDrive.coils(pos, state.getValue(BlockStateProperties.AXIS), state.getValue(WarpDrive.TIER)), false)
		super.onRemove(state, level, pos, newState, movedByPiston)
	}

	override fun getBlockEntityClass(): Class<WarpCoreBlockEntity> = WarpCoreBlockEntity::class.java
	override fun getBlockEntityType(): BlockEntityType<out WarpCoreBlockEntity> = AstronauticsBlocks.WARP_CORE_ENTITY.get()

	internal companion object {
		/** The coils at [places] part of a drive, or not. */
		fun form(level: Level, places: List<BlockPos>, formed: Boolean) {
			for (pos in places) {
				val state = level.getBlockState(pos)
				if (state.block is WarpCoilBlock && state.getValue(WarpDrive.FORMED) != formed) level.setBlock(pos, state.setValue(WarpDrive.FORMED, formed), UPDATE_ALL)
			}
		}
	}
}

class WarpCoreBlockEntity(type: BlockEntityType<*>, pos: BlockPos, state: BlockState) : SmartBlockEntity(type, pos, state) {
	/** The strongest redstone signal into it or any of its coils (0 to 15). */
	var signal = 0
		private set

	/** The highest warp it's set to run at. */
	lateinit var setting: ScrollValueBehaviour
		private set

	override fun addBehaviours(behaviours: MutableList<BlockEntityBehaviour>) {
		setLazyTickRate(10)
		setting = WarpSetting(Component.translatable("astronautics.warp_drive.max_warp"), this, Front()).between(0, WarpDrive.maxTenths(compact))
		setting.value = 10
		behaviours += setting
	}

	/** Whether it's a drive in itself. */
	val compact: Boolean get() = (blockState.block as? WarpCoreBlock)?.compact == true
	val facing: Direction get() = blockState.getValue(BlockStateProperties.FACING)

	/** Which way its column lies, and how many tiers it has each way. */
	val axis: Direction.Axis get() = blockState.getValue(BlockStateProperties.AXIS)
	val tier: Int get() = blockState.getValue(WarpDrive.TIER)

	/** Whether there's a drive to run. */
	val formed: Boolean get() = compact || tier > 0

	/** The highest warp it runs at ([setting]), 0 with no drive. */
	val maxWarp: Double get() = if (formed) setting.value / 10.0 else 0.0

	/** The warp it runs at now, by redstone: from nothing to [maxWarp]. */
	val warp: Double get() = maxWarp * signal / 15.0

	/** [warp] as a multiple of c. */
	val speed: Double get() = WarpScale.speed(warp)

	// (Known as soon as it's loaded: on a ship just made, its first tick can be a while coming.)
	override fun onLoad() {
		super.onLoad()
		level?.let { WarpDrive.load(it, worldPosition) }
	}

	override fun initialize() {
		super.initialize()
		level?.let { WarpDrive.load(it, worldPosition) }
	}

	override fun remove() {
		super.remove()
		level?.let { WarpDrive.unload(it, worldPosition) }
	}

	override fun lazyTick() {
		super.lazyTick()
		val level = level ?: return
		if (level.isClientSide) return
		if (!compact) {
			val (lies, tiers) = WarpDrive.built(level, worldPosition, facing)
			val coils = WarpDrive.coils(worldPosition, lies, tiers)
			if (tiers != tier || tiers > 0 && lies != axis) {
				WarpCoreBlock.form(level, WarpDrive.coils(worldPosition, axis, tier) - coils.toSet(), false)
				level.setBlock(worldPosition, blockState.setValue(WarpDrive.TIER, tiers).setValue(BlockStateProperties.AXIS, if (tiers > 0) lies else axis), Block.UPDATE_ALL)
			}
			WarpCoreBlock.form(level, coils, true)
		}
		val strongest = if (formed) (WarpDrive.coils(worldPosition, axis, tier) + worldPosition).maxOf { level.getBestNeighborSignal(it) } else 0
		if (strongest != signal) {
			signal = strongest
			sendData()
		}
	}

	override fun write(tag: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
		super.write(tag, registries, clientPacket)
		tag.putInt("Signal", signal)
	}

	override fun read(tag: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
		super.read(tag, registries, clientPacket)
		signal = tag.getInt("Signal")
	}

	/** Its setting's value box, in the frame on its front. */
	private inner class Front : ValueBoxTransform.Sided() {
		override fun getSouthLocation(): Vec3 = VecHelper.voxelSpace(8.0, 8.0, 15.5)

		override fun isSideActive(state: BlockState, direction: Direction): Boolean = direction == state.getValue(BlockStateProperties.FACING)

		override fun getLocalOffset(level: LevelAccessor, pos: BlockPos, state: BlockState): Vec3 {
			fromSide(state.getValue(BlockStateProperties.FACING))
			return super.getLocalOffset(level, pos, state)
		}

		override fun rotate(level: LevelAccessor, pos: BlockPos, state: BlockState, ms: PoseStack) {
			fromSide(state.getValue(BlockStateProperties.FACING))
			super.rotate(level, pos, state, ms)
		}
	}
}
