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
import net.minecraft.core.Direction
import net.minecraft.world.level.BlockAndTintGetter
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.FloatTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.BlockState
import org.joml.Vector3f
import org.joml.Vector3fc

/**
 * A gyroscope's block entity: it counts toward its ship's torque; how hard it's giving it about each of
 * its ship's axes ([effort], −1..1: its wheels on that axis spin by it, GyroscopeEffect) is set each physics step and
 * sent to clients as it changes.
 */
class GyroscopeBlockEntity(pos: BlockPos, state: BlockState) : FlightPartBlockEntity(AstronauticsBlocks.GYROSCOPE_ENTITY.get(), pos, state) {
	val effort: Vector3fc get() = given
	private val given = Vector3f()
	private val sent = Vector3f()

	override fun addTo(parts: ShipParts) {
		parts.gyroscopes += this
	}

	/** Set by the flight physics each step; clients told when it's moved a tenth. */
	fun drive(x: Float = 0f, y: Float = 0f, z: Float = 0f) {
		given.set(x, y, z)
		val stopped = given.lengthSquared() == 0f && sent.lengthSquared() != 0f
		if (stopped || (0..2).any { abs(given[it] - sent[it]) > 0.1f }) {
			sent.set(given)
			level?.takeIf { !it.isClientSide }?.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
		}
	}

	override fun writeSynced(tag: CompoundTag) {
		super.writeSynced(tag)
		tag.put("effort", ListTag().apply { for (i in 0..2) add(FloatTag.valueOf(sent[i])) })
	}

	override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
		super.loadAdditional(tag, registries)
		if (tag.contains("effort")) tag.getList("effort", Tag.TAG_FLOAT.toInt()).let { given.set(it.getFloat(0), it.getFloat(1), it.getFloat(2)) }
	}
}

/**
 * A gyroscope (in game, a reaction wheel): turns its ship toward its pilot's turn (or holds it still), with up to the
 * config's torque. Drawn by its look (GyroscopeLook), its wheels turning.
 */
class GyroscopeBlock(properties: BlockBehaviour.Properties) : Block(properties), EntityBlock {
	override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = GyroscopeBlockEntity(pos, state)

	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED

	override fun getAppearance(state: BlockState, level: BlockAndTintGetter, pos: BlockPos, side: Direction, queryState: BlockState?, queryPos: BlockPos?): BlockState =
		Copycat.appearance(state, level, pos, pos, side, queryPos)

	override fun onRemove(state: BlockState, level: Level, pos: BlockPos, newState: BlockState, movedByPiston: Boolean) {
		if (!state.`is`(newState.block) && !level.isClientSide && !movedByPiston) Copycat.dropStyle(level, pos)
		super.onRemove(state, level, pos, newState, movedByPiston)
	}

	override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player, hand: InteractionHand, hit: BlockHitResult): ItemInteractionResult =
		Copycat.use(stack, level, pos, player, hand) ?: super.useItemOn(stack, state, level, pos, player, hand, hit)
}
