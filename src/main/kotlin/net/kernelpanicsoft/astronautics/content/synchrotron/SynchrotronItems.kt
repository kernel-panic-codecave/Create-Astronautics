package net.kernelpanicsoft.astronautics.content.synchrotron

import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.Level
import net.minecraft.world.phys.BlockHitResult
import java.util.WeakHashMap

/**
 * A synchrotron's magnet: what its ring's laid with ([Synchrotron]). Used on a chamber, it's laid from there; then on any place across from that, the
 * ring's laid to come round through it. Used in the air, crouching, it's let be.
 */
class SynchrotronMagnetItem(properties: Properties) : Item(properties) {
	override fun useOn(context: UseOnContext): InteractionResult {
		val level = context.level
		val player = context.player ?: return InteractionResult.PASS
		val clicked = context.clickedPos
		val chamber = level.getBlockEntity(clicked) as? SynchrotronChamberBlockEntity
		if (chamber != null) {
			if (chamber.radius > 0) return told(level, player, Component.translatable("message.astronautics.synchrotron.laid"))
			from[player] = clicked.immutable()
			if (!level.isClientSide) player.displayClientMessage(Component.translatable("message.astronautics.synchrotron.across"), true)
			return InteractionResult.sidedSuccess(level.isClientSide)
		}
		val start = from(player) ?: return told(level, player, Component.translatable("message.astronautics.synchrotron.first"))
		val (towards, radius) = Synchrotron.reach(start, across(level, clicked, clicked.relative(context.clickedFace)))
		if (level.isClientSide) return if (Synchrotron.why(level, player, start, towards, radius) == null) InteractionResult.SUCCESS else InteractionResult.CONSUME
		Synchrotron.lay(level, player, start, towards, radius)?.let { return told(level, player, it) }
		from.remove(player)
		level.playSound(null, start, SoundEvents.NETHERITE_BLOCK_PLACE, SoundSource.BLOCKS, 1f, 0.8f)
		return InteractionResult.SUCCESS
	}

	override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
		if (!player.isShiftKeyDown || from.remove(player) == null) return super.use(level, player, hand)
		return InteractionResultHolder.success(player.getItemInHand(hand))
	}

	override fun appendHoverText(stack: ItemStack, context: TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) {
		tooltip.add(Component.translatable("item.astronautics.synchrotron_magnet.tooltip").withStyle(ChatFormatting.GRAY))
	}

	companion object {
		/** The chamber each player's laying a ring from (each side its own: both see each use). */
		private val from = WeakHashMap<Player, BlockPos>()

		/** The chamber [player]'s laying a ring from, if it's still there to be. */
		fun from(player: Player): BlockPos? = from[player]?.takeIf { (player.level().getBlockEntity(it) as? SynchrotronChamberBlockEntity)?.radius == 0 }

		/** Where [hit]'s for the ring to come round through. */
		fun across(level: Level, hit: BlockHitResult): BlockPos = across(level, hit.blockPos, hit.blockPos.relative(hit.direction))

		private fun across(level: Level, clicked: BlockPos, beside: BlockPos): BlockPos = if (level.getBlockState(clicked).canBeReplaced()) clicked else beside
	}
}

/** A synchrotron's cavity, to be laid with its ring, or put in it after where it goes. */
class SynchrotronCavityItem(properties: Properties) : Item(properties) {
	override fun useOn(context: UseOnContext): InteractionResult {
		val player = context.player ?: return InteractionResult.PASS
		Synchrotron.add(context.level, player, context.clickedPos)?.let { return told(context.level, player, it) }
		if (!context.level.isClientSide) context.level.playSound(null, context.clickedPos, SoundEvents.NETHERITE_BLOCK_PLACE, SoundSource.BLOCKS, 1f, 1f)
		return InteractionResult.sidedSuccess(context.level.isClientSide)
	}

	override fun appendHoverText(stack: ItemStack, context: TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) {
		tooltip.add(Component.translatable("item.astronautics.synchrotron_cavity.tooltip").withStyle(ChatFormatting.GRAY))
	}
}

private fun told(level: Level, player: Player, what: Component): InteractionResult {
	if (!level.isClientSide) player.displayClientMessage(what, true)
	return InteractionResult.CONSUME
}
