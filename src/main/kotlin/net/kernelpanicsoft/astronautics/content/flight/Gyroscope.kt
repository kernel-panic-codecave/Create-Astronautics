package net.kernelpanicsoft.astronautics.content.flight

import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.InteractionHand
import kotlin.math.abs
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.minecraft.core.BlockPos
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.BlockState

/**
 * A gyroscope's block entity: it counts toward its ship's torque; how hard it's giving it ([effort], −1..1, the sign
 * which way: its gimbal swings that way, GyroscopeEffect) is set each physics step and sent to clients as it changes.
 */
class GyroscopeBlockEntity(pos: BlockPos, state: BlockState) : FlightPartBlockEntity(AstronauticsBlocks.GYROSCOPE_ENTITY.get(), pos, state) {
	var effort = 0f
		private set
	private var sent = 0f

	override fun addTo(parts: ShipParts) {
		parts.gyroscopes += this
	}

	/** Set by the flight physics each step; clients told when it's moved a tenth. */
	fun drive(value: Float) {
		effort = value
		if (abs(value - sent) > 0.1f || (value == 0f && sent != 0f)) {
			sent = value
			level?.takeIf { !it.isClientSide }?.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
		}
	}

	override fun writeSynced(tag: CompoundTag) {
		super.writeSynced(tag)
		tag.putFloat("effort", sent)
	}

	override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
		super.loadAdditional(tag, registries)
		if (tag.contains("effort")) effort = tag.getFloat("effort")
	}
}

/**
 * A gyroscope (a control moment gyro): turns its ship toward its pilot's turn (or holds it still), with up to the
 * config's torque. Drawn whole by its Flare effect (GyroscopeEffect).
 */
class GyroscopeBlock(properties: BlockBehaviour.Properties) : Block(properties), EntityBlock {
	override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = GyroscopeBlockEntity(pos, state)

	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED

	override fun onRemove(state: BlockState, level: Level, pos: BlockPos, newState: BlockState, movedByPiston: Boolean) {
		if (!state.`is`(newState.block) && !level.isClientSide && !movedByPiston) Copycat.dropStyle(level, pos)
		super.onRemove(state, level, pos, newState, movedByPiston)
	}

	override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player, hand: InteractionHand, hit: BlockHitResult): ItemInteractionResult =
		Copycat.use(stack, level, pos, player, hand) ?: super.useItemOn(stack, state, level, pos, player, hand, hit)
}
