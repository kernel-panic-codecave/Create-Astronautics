package net.kernelpanicsoft.astronautics.content.warp

import com.simibubi.create.foundation.block.IBE
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour
import net.kernelpanicsoft.astronautics.physics.WarpScale
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks

class WarpCoreBlock(properties: Properties) : Block(properties), IBE<WarpCoreBlockEntity> {
	init {
		registerDefaultState(stateDefinition.any().setValue(BlockStateProperties.FACING, Direction.NORTH).setValue(WarpDrive.FORMED, false))
	}

	override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
		builder.add(BlockStateProperties.FACING, WarpDrive.FORMED)
	}

	/** Facing away from the one placing it: its front where they look. */
	override fun getStateForPlacement(context: BlockPlaceContext): BlockState =
		defaultBlockState().setValue(BlockStateProperties.FACING, context.nearestLookingDirection)

	override fun getBlockEntityClass(): Class<WarpCoreBlockEntity> = WarpCoreBlockEntity::class.java
	override fun getBlockEntityType(): BlockEntityType<out WarpCoreBlockEntity> = AstronauticsBlocks.WARP_CORE_ENTITY.get()
}

class WarpCoreBlockEntity(type: BlockEntityType<*>, pos: BlockPos, state: BlockState) : SmartBlockEntity(type, pos, state) {
	/** The strongest redstone signal into any of its coils (0 to 15). */
	var signal = 0
		private set

	override fun addBehaviours(behaviours: MutableList<BlockEntityBehaviour>) {
		setLazyTickRate(10)
	}

	val facing: Direction get() = blockState.getValue(BlockStateProperties.FACING)
	val formed: Boolean get() = blockState.getValue(WarpDrive.FORMED)

	/** The coil carrying the setting: the middle of the front face. */
	val controlPos: BlockPos get() = worldPosition.relative(facing)

	/** The highest warp it runs at (the control coil's setting), 0 unformed. */
	val maxWarp: Double
		get() {
			if (!formed) return 0.0
			val coil = level?.getBlockEntity(controlPos) as? WarpCoilBlockEntity ?: return 0.0
			return coil.setting.value / 10.0
		}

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
		val shell = WarpDrive.shell(worldPosition)
		val complete = shell.all { level.getBlockState(it).block is WarpCoilBlock }
		if (complete != formed) {
			level.setBlock(worldPosition, blockState.setValue(WarpDrive.FORMED, complete), 3)
			for (pos in shell) {
				val state = level.getBlockState(pos)
				if (state.block is WarpCoilBlock && state.getValue(WarpDrive.FORMED) != complete) level.setBlock(pos, state.setValue(WarpDrive.FORMED, complete), 3)
			}
		}
		val strongest = if (complete) shell.maxOf { level.getBestNeighborSignal(it) } else 0
		if (strongest != signal) {
			signal = strongest
			sendData()
		}
		// (The control coil learns which face its value box is on.)
		(level.getBlockEntity(controlPos) as? WarpCoilBlockEntity)?.control(if (complete) facing else null)
	}

	override fun write(tag: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
		super.write(tag, registries, clientPacket)
		tag.putInt("Signal", signal)
	}

	override fun read(tag: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
		super.read(tag, registries, clientPacket)
		signal = tag.getInt("Signal")
	}
}
