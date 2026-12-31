package net.kernelpanicsoft.astronautics.content.synchrotron

import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.Vec3i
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
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.phys.BlockHitResult
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

/** A ring a beam goes round in, as its chamber has it: a synchrotron ([Synchrotron]) or an accelerator ([Accelerator]). */
interface BeamRing {
	/** Its chamber, how far its middle is from that (blocks; 0 with no ring laid), and which way. */
	val at: BlockPos
	val radius: Int
	val facing: Direction

	/** How far up its beam is, 0..1. */
	val beam: Float

	/** How hard its beam pushes what it's sent into: the wider the ring, the harder. */
	val push: Float get() = radius * beam

	/** Whether its beam's sent into another ring: it makes nothing itself then. */
	val feeds: Boolean

	/** Its beam's sent into another for now: told so again and again, or it's its own again. */
	fun sent()

	/** The blocks its ring passes through. */
	fun cells(): Set<BlockPos>
}

/** A kind of ring, as it's laid in one go from its chamber: how, of what, and what's said about it (`message.astronautics.<key>.…`). */
interface RingKind {
	val key: String

	/** How far its middle is from its chamber, at the least and the most (blocks). */
	val least: Int
	val most: Int

	/** What it's laid with. */
	val piece: Item

	/** Its chamber at [pos], if there's one. */
	fun chamber(level: Level, pos: BlockPos): BeamRing?

	/** The blocks a ring takes but its chamber's, from that; its middle's [radius] to [towards] of it. */
	fun cells(chamber: BlockPos, towards: Direction, radius: Int): Set<BlockPos>

	/** What [player]'d lay, of what they carry, against what it takes: more than that, it can't be laid. */
	fun short(player: Player, radius: Int): Component?

	/** What one that wide would be made of, told. */
	fun told(player: Player, radius: Int): Component

	/** Taken from [player] and built. */
	fun build(level: Level, player: Player, chamber: BlockPos, towards: Direction, radius: Int)

	/** What's in the way of a ring, of its [cells]. */
	fun blocked(level: BlockGetter, cells: Set<BlockPos>): List<BlockPos> = cells.filter { !level.getBlockState(it).canBeReplaced() }

	/** Why [player] can't lay a ring so, or null if they can. */
	fun why(level: Level, player: Player, chamber: BlockPos, towards: Direction, radius: Int): Component? {
		if (radius < least) return says("small", 2 * least)
		if (radius > most) return says("large", 2 * most)
		if (blocked(level, cells(chamber, towards, radius)).isNotEmpty()) return says("blocked")
		return short(player, radius)
	}

	/** [player] lays a ring from [chamber], if nothing's against it (what they're told, if there is). */
	fun lay(level: Level, player: Player, chamber: BlockPos, towards: Direction, radius: Int): Component? {
		why(level, player, chamber, towards, radius)?.let { return it }
		build(level, player, chamber, towards, radius)
		return null
	}

	fun says(what: String, vararg values: Any): Component = Component.translatable("message.astronautics.$key.$what", *values)

	/** The way and how far a ring's middle is from [chamber] for it to come round through [across], or as near as there is. */
	fun reach(chamber: BlockPos, across: BlockPos): Pair<Direction, Int> {
		val off: Vec3i = across.subtract(chamber)
		val towards = if (abs(off.x) >= abs(off.z)) (if (off.x >= 0) Direction.EAST else Direction.WEST) else if (off.z >= 0) Direction.SOUTH else Direction.NORTH
		return towards to (maxOf(abs(off.x), abs(off.z)) / 2.0).roundToInt()
	}
}

/** The chambers loaded, of one kind of ring, by level: whose ring a block's in is asked of them. */
class LoadedRings {
	private val loaded = WeakHashMap<Level, MutableSet<BlockPos>>()

	@Synchronized
	fun all(level: Level): List<BlockPos> = loaded[level]?.toList() ?: emptyList()

	@Synchronized
	fun load(level: Level, pos: BlockPos) {
		loaded.getOrPut(level) { HashSet() } += pos.immutable()
	}

	@Synchronized
	fun unload(level: Level, pos: BlockPos) {
		loaded[level]?.remove(pos)
	}

	/** The one of [kind] whose ring's in [pos]. */
	fun of(kind: RingKind, level: Level, pos: BlockPos): BeamRing? = all(level).firstNotNullOfOrNull { at ->
		kind.chamber(level, at)?.takeIf { it.radius > 0 && pos.y - at.y in 0..TALL && abs(at.x - pos.x) <= 2 * it.radius + ASIDE && abs(at.z - pos.z) <= 2 * it.radius + ASIDE && pos in it.cells() }
	}

	private companion object {
		/** How far out of its circle a ring's blocks may be, over it and round it. */
		const val TALL = 4
		const val ASIDE = 3
	}
}

/** What a player carries of something, and that taken from them. */
internal object Carried {
	fun of(player: Player, item: Item): Int = player.inventory.countItem(item)

	fun take(player: Player, item: Item, count: Int) {
		if (player.isCreative) return
		var left = count
		val inventory = player.inventory
		for (slot in 0 until inventory.containerSize) {
			if (left == 0) break
			val stack = inventory.getItem(slot)
			if (stack.item === item) left -= stack.count.coerceAtMost(left).also { stack.shrink(it) }
		}
	}
}

/**
 * What a ring's laid with ([RingKind]). Used on its chamber, it's laid from there; then on any place across from that, the ring's laid to come round
 * through it. Used in the air, crouching, it's let be.
 */
class RingItem(private val kind: RingKind, properties: Properties) : Item(properties) {
	override fun useOn(context: UseOnContext): InteractionResult {
		val level = context.level
		val player = context.player ?: return InteractionResult.PASS
		val clicked = context.clickedPos
		val chamber = kind.chamber(level, clicked)
		if (chamber != null) {
			if (chamber.radius > 0) return told(level, player, kind.says("laid"))
			from[player] = kind to clicked.immutable()
			if (!level.isClientSide) player.displayClientMessage(kind.says("across"), true)
			return InteractionResult.sidedSuccess(level.isClientSide)
		}
		val start = from(player, kind) ?: return told(level, player, kind.says("first"))
		val (towards, radius) = kind.reach(start, across(level, clicked, clicked.relative(context.clickedFace)))
		if (level.isClientSide) return if (kind.why(level, player, start, towards, radius) == null) InteractionResult.SUCCESS else InteractionResult.CONSUME
		kind.lay(level, player, start, towards, radius)?.let { return told(level, player, it) }
		from.remove(player)
		level.playSound(null, start, SoundEvents.NETHERITE_BLOCK_PLACE, SoundSource.BLOCKS, 1f, 0.8f)
		return InteractionResult.SUCCESS
	}

	override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
		if (!player.isShiftKeyDown || from.remove(player) == null) return super.use(level, player, hand)
		return InteractionResultHolder.success(player.getItemInHand(hand))
	}

	override fun appendHoverText(stack: ItemStack, context: TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) {
		tooltip.add(Component.translatable("$descriptionId.tooltip").withStyle(ChatFormatting.GRAY))
	}

	companion object {
		/** The chamber each player's laying a ring from (each side its own: both see each use). */
		private val from = WeakHashMap<Player, Pair<RingKind, BlockPos>>()

		/** The chamber [player]'s laying a ring of [kind] from, if it's still there to be. */
		fun from(player: Player, kind: RingKind): BlockPos? = from[player]?.takeIf { it.first === kind }?.second?.takeIf { kind.chamber(player.level(), it)?.radius == 0 }

		/** Where [hit]'s for the ring to come round through. */
		fun across(level: Level, hit: BlockHitResult): BlockPos = across(level, hit.blockPos, hit.blockPos.relative(hit.direction))

		private fun across(level: Level, clicked: BlockPos, beside: BlockPos): BlockPos = if (level.getBlockState(clicked).canBeReplaced()) clicked else beside
	}
}

/** What's put in a ring already laid ([adds]: what the player's told if it can't be, by the block clicked). */
class RingPartItem(private val adds: (Level, Player, BlockPos) -> Component?, properties: Properties) : Item(properties) {
	override fun useOn(context: UseOnContext): InteractionResult {
		val player = context.player ?: return InteractionResult.PASS
		adds(context.level, player, context.clickedPos)?.let { return told(context.level, player, it) }
		if (!context.level.isClientSide) context.level.playSound(null, context.clickedPos, SoundEvents.NETHERITE_BLOCK_PLACE, SoundSource.BLOCKS, 1f, 1f)
		return InteractionResult.sidedSuccess(context.level.isClientSide)
	}

	override fun appendHoverText(stack: ItemStack, context: TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) {
		tooltip.add(Component.translatable("$descriptionId.tooltip").withStyle(ChatFormatting.GRAY))
	}
}

/** What a ring's beam's led into an accelerator by: used on the ring that's to feed it, then on the accelerator's. */
class BeamLineItem(properties: Properties) : Item(properties) {
	override fun useOn(context: UseOnContext): InteractionResult {
		val level = context.level
		val player = context.player ?: return InteractionResult.PASS
		val clicked = Accelerator.ring(level, context.clickedPos) ?: return told(level, player, Accelerator.says("line_first"))
		val start = from[player]?.let { Accelerator.ring(level, it) }
		if (start == null || start.at == clicked.at) {
			if (clicked.feeds) return told(level, player, Accelerator.says("line_feeds"))
			from[player] = clicked.at.immutable()
			if (!level.isClientSide) player.displayClientMessage(Accelerator.says("line_into"), true)
			return InteractionResult.sidedSuccess(level.isClientSide)
		}
		if (level.isClientSide) return InteractionResult.SUCCESS
		Accelerator.join(level, player, start, clicked)?.let { return told(level, player, it) }
		from.remove(player)
		level.playSound(null, context.clickedPos, SoundEvents.NETHERITE_BLOCK_PLACE, SoundSource.BLOCKS, 1f, 1.2f)
		return InteractionResult.SUCCESS
	}

	override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
		if (!player.isShiftKeyDown || from.remove(player) == null) return super.use(level, player, hand)
		return InteractionResultHolder.success(player.getItemInHand(hand))
	}

	override fun appendHoverText(stack: ItemStack, context: TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) {
		tooltip.add(Component.translatable("$descriptionId.tooltip").withStyle(ChatFormatting.GRAY))
	}

	private companion object {
		/** The chamber of the ring each player's leading a line from (each side its own). */
		val from = WeakHashMap<Player, BlockPos>()
	}
}

private fun told(level: Level, player: Player, what: Component): InteractionResult {
	if (!level.isClientSide) player.displayClientMessage(what, true)
	return InteractionResult.CONSUME
}
