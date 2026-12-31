package net.kernelpanicsoft.astronautics.content.flight

import net.minecraft.world.item.BlockItem
import net.minecraft.world.entity.player.Player
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.InteractionHand
import net.minecraft.sounds.SoundSource
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.BlockAndTintGetter
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.state.BlockState

/**
 * Styling flight parts as other blocks, as Create's copycats: a full solid block used on one (any of its spaces) is
 * taken in and its casing drawn in that block's texture; used again sneaking with an empty hand, the block's given
 * back. If that block's textures join (Create's casings), so do the part's, with each other and with those round it. A part keeps its own look otherwise (thruster bells, flames, glass...); an engine is closed by it, its machinery
 * in a casing of that block (ThrusterLook).
 */
object Copycat {
	/** [stack] used on the part at [pos] by [player]: styled or unstyled, or null if it's not for this. */
	fun use(stack: ItemStack, level: Level, pos: BlockPos, player: Player, hand: InteractionHand): ItemInteractionResult? {
		val part = level.getBlockEntity(pos) as? FlightPartBlockEntity ?: return null
		if (stack.isEmpty && player.isShiftKeyDown) {
			val old = part.material ?: return null
			if (!level.isClientSide) {
				if (!player.isCreative) player.inventory.placeItemBackInInventory(ItemStack(old.block))
				part.style(null)
				level.playSound(null, pos, old.soundType.breakSound, SoundSource.BLOCKS, 1f, 1f)
			}
			return ItemInteractionResult.sidedSuccess(level.isClientSide)
		}
		val state = ((stack.item as? BlockItem)?.block ?: return null).defaultBlockState()
		if (!fits(state, level, pos) || state == part.material) return null
		if (!level.isClientSide) {
			if (!player.isCreative) {
				stack.shrink(1)
				part.material?.let { player.inventory.placeItemBackInInventory(ItemStack(it.block)) }
			}
			part.style(state)
			level.playSound(null, pos, state.soundType.placeSound, SoundSource.BLOCKS, 1f, 1f)
		}
		return ItemInteractionResult.sidedSuccess(level.isClientSide)
	}

	/** Whether [state] can style a part: a plain full solid block (no block entity, drawn as a model). */
	private fun fits(state: BlockState, level: Level, pos: BlockPos): Boolean =
		state.isCollisionShapeFullBlock(level, pos) && !state.hasBlockEntity() && state.renderShape == RenderShape.MODEL

	/** Whether a styled part's casing covers a face of one of its blocks where that meets another's: the client's to say, by how it's drawn (JoinedStyle). */
	@Volatile
	var covers: ((part: FlightPartBlockEntity, pos: BlockPos, side: Direction, query: BlockPos) -> Boolean)? = null

	/** What [state] at [pos], a block of the part at [main], looks like to [query] beside it from [side]: the block it's styled as, where that's what's there, so the two join. */
	fun appearance(state: BlockState, level: BlockAndTintGetter, pos: BlockPos, main: BlockPos, side: Direction, query: BlockPos?): BlockState {
		val part = level.getBlockEntity(main) as? FlightPartBlockEntity ?: return state
		val material = part.material ?: return state
		return if (query != null && covers?.invoke(part, pos, side, query) == true) material else state
	}

	/** Drops the block the part at [pos] is styled as (it's being broken). */
	fun dropStyle(level: Level, pos: BlockPos) {
		val old = (level.getBlockEntity(pos) as? FlightPartBlockEntity)?.material ?: return
		Block.popResource(level, pos, ItemStack(old.block))
	}
}
