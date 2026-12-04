package net.kernelpanicsoft.astronautics.content

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.tags.FluidTags
import net.minecraft.world.InteractionHand
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemUtils
import net.minecraft.world.item.Items
import net.minecraft.world.item.alchemy.Potions
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.BlockHitResult

/**
 * Dry clay: clay long dried out (a rust world's old seabeds are thick with it, PlanetStyles), cracked and hard but not
 * fired. Wetted, it's clay again: touching water (as concrete powder sets: placed against it, or water flowing to
 * it), or a water bottle poured on it. Fired, it's terracotta (its smelting recipe).
 */
class DryClayBlock(properties: Properties) : Block(properties) {
	override fun getStateForPlacement(context: BlockPlaceContext): BlockState =
		if (wet(context.level, context.clickedPos)) Blocks.CLAY.defaultBlockState() else defaultBlockState()

	override fun updateShape(state: BlockState, direction: Direction, neighbour: BlockState, level: LevelAccessor, pos: BlockPos, neighbourPos: BlockPos): BlockState =
		if (neighbour.fluidState.`is`(FluidTags.WATER)) Blocks.CLAY.defaultBlockState() else super.updateShape(state, direction, neighbour, level, pos, neighbourPos)

	override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player, hand: InteractionHand, hit: BlockHitResult): ItemInteractionResult {
		val water = stack.`is`(Items.POTION) && stack.get(DataComponents.POTION_CONTENTS)?.`is`(Potions.WATER) == true
		if (!water) return super.useItemOn(stack, state, level, pos, player, hand, hit)
		if (!level.isClientSide) {
			level.setBlockAndUpdate(pos, Blocks.CLAY.defaultBlockState())
			level.playSound(null, pos, SoundEvents.GENERIC_SPLASH, SoundSource.BLOCKS, 1f, 1f)
			player.setItemInHand(hand, ItemUtils.createFilledResult(stack, player, ItemStack(Items.GLASS_BOTTLE)))
		}
		return ItemInteractionResult.sidedSuccess(level.isClientSide)
	}

	/** Whether water touches [pos] on any side. */
	private fun wet(level: BlockGetter, pos: BlockPos): Boolean = Direction.entries.any { level.getFluidState(pos.relative(it)).`is`(FluidTags.WATER) }
}
