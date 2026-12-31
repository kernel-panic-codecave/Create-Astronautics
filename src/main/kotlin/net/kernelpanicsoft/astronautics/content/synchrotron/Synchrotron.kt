package net.kernelpanicsoft.astronautics.content.synchrotron

import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.Vec3i
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.tags.TagKey
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.kernelpanicsoft.astronautics.CreateAstronautics
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * The synchrotron (docs/space.md: degenerate matter): a ring of magnets, any size, that a beam of metal's nuclei goes round and round in, faster each time
 * by its cavities, turned by shafts, till it's pressed into beads of degenerate matter in its chamber.
 *
 * It's laid in one go, as Create's track is: from its chamber to a place straight across the ring from it. Its chamber
 * ([SynchrotronChamberBlock]) is all there is to it: it knows how wide its ring is and which way, draws the whole of it and does its work. The
 * blocks the ring passes through are [SynchrotronRingBlock]s, there to be walked into and broken, but for its cavities
 * ([SynchrotronCavityBlock]), which shafts run into. Any of them broken, it's all taken down again.
 */
object Synchrotron {
	/** How far its middle is from its chamber, at the least and the most (blocks). */
	const val LEAST = 4
	const val MOST = 64

	/** How long a piece of the ring is, about (blocks): a magnet or a cavity, and the pipe to the next. */
	private const val PIECE = 2.1

	/** How far off the ring's own line a block's middle is at the most for the ring to pass through it: so that each has another face to face with it. */
	private const val THICK = 0.71

	/** What it's fed: ingots of heavy metals, and blocks of them, worth [BLOCK] each. */
	val METALS: TagKey<Item> = TagKey.create(Registries.ITEM, CreateAstronautics.id("heavy_metals"))
	val BLOCKS: TagKey<Item> = TagKey.create(Registries.ITEM, CreateAstronautics.id("heavy_metal_blocks"))
	const val BLOCK = 9

	/** How many ingots' worth of metal [stack]'s one of is, 0 for what it can't be fed. */
	fun worth(stack: ItemStack): Int = if (stack.`is`(METALS)) 1 else if (stack.`is`(BLOCKS)) BLOCK else 0

	/** How many pieces a ring [radius] wide is made of, its chamber among them: a quarter of them to each quarter of it, so its cavities' places are on the grid. */
	fun pieces(radius: Int): Int = 4 * (2.0 * PI * radius / (4.0 * PIECE)).roundToInt()

	private val rings = ConcurrentHashMap<Int, Set<BlockPos>>()

	/** The blocks a ring passes through but its chamber's, from that; its middle's [radius] to [towards] of it. */
	fun cells(chamber: BlockPos, towards: Direction, radius: Int): Set<BlockPos> = rings.computeIfAbsent(radius) { r ->
		// (About its middle: the same every way round.)
		buildSet { for (x in -r - 1..r + 1) for (z in -r - 1..r + 1) if (abs(hypot(x.toDouble(), z.toDouble()) - r) < THICK) add(BlockPos(x, 0, z)) }
	}.let { ring ->
		val middle = chamber.relative(towards, radius)
		ring.mapNotNullTo(HashSet()) { cell -> middle.offset(cell).takeIf { it != chamber } }
	}

	/** Where its cavities go: a quarter, half and three quarters of the way round, as its pieces are counted (SynchrotronLook). */
	fun quarters(chamber: BlockPos, towards: Direction, radius: Int): List<BlockPos> {
		val middle = chamber.relative(towards, radius)
		return listOf(middle.relative(towards.clockWise, radius), middle.relative(towards, radius), middle.relative(towards.counterClockWise, radius))
	}

	/** The way and how far a ring's middle is from [chamber] for it to come round through [across], or as near as there is. */
	fun reach(chamber: BlockPos, across: BlockPos): Pair<Direction, Int> {
		val off: Vec3i = across.subtract(chamber)
		val towards = if (abs(off.x) >= abs(off.z)) (if (off.x >= 0) Direction.EAST else Direction.WEST) else if (off.z >= 0) Direction.SOUTH else Direction.NORTH
		return towards to (maxOf(abs(off.x), abs(off.z)) / 2.0).roundToInt()
	}

	/** What [player] carries of [item]; as many as it takes, for who needs none. */
	private fun carried(player: Player, item: Item): Int = player.inventory.countItem(item)

	/** What's in the way of a ring, of its [cells]. */
	fun blocked(level: BlockGetter, cells: Set<BlockPos>): List<BlockPos> = cells.filter { !level.getBlockState(it).canBeReplaced() }

	/** What a ring laid by [player] would be made of: how many magnets, how many cavities (as many as they carry, of three). */
	fun made(player: Player, radius: Int): Pair<Int, Int> {
		val cavities = carried(player, AstronauticsBlocks.SYNCHROTRON_CAVITY_ITEM.get()).let { if (player.isCreative && it > 0) 3 else minOf(it, 3) }
		return pieces(radius) - 1 - cavities to cavities
	}

	/** Why [player] can't lay a ring so, or null if they can. */
	fun why(level: Level, player: Player, chamber: BlockPos, towards: Direction, radius: Int): Component? {
		if (radius < LEAST) return Component.translatable("message.astronautics.synchrotron.small", 2 * LEAST)
		if (radius > MOST) return Component.translatable("message.astronautics.synchrotron.large", 2 * MOST)
		if (blocked(level, cells(chamber, towards, radius)).isNotEmpty()) return Component.translatable("message.astronautics.synchrotron.blocked")
		val (magnets, _) = made(player, radius)
		val has = carried(player, AstronauticsBlocks.SYNCHROTRON_MAGNET.get())
		if (!player.isCreative && has < magnets) return Component.translatable("message.astronautics.synchrotron.magnets", magnets, has)
		return null
	}

	/** [player] lays a ring from [chamber], if nothing's against it ([why]: what they're told). */
	fun lay(level: Level, player: Player, chamber: BlockPos, towards: Direction, radius: Int): Component? {
		why(level, player, chamber, towards, radius)?.let { return it }
		val (magnets, cavities) = made(player, radius)
		if (!player.isCreative) {
			take(player, AstronauticsBlocks.SYNCHROTRON_MAGNET.get(), magnets)
			take(player, AstronauticsBlocks.SYNCHROTRON_CAVITY_ITEM.get(), cavities)
		}
		build(level, chamber, towards, radius, cavities)
		return null
	}

	/** A ring built from [chamber], with [cavities] of its three: across from it first. */
	fun build(level: Level, chamber: BlockPos, towards: Direction, radius: Int, cavities: Int) {
		val entity = level.getBlockEntity(chamber) as? SynchrotronChamberBlockEntity ?: return
		val quarters = quarters(chamber, towards, radius)
		val driven = listOf(quarters[1], quarters[0], quarters[2]).take(cavities)
		for (cell in cells(chamber, towards, radius) - driven.toSet()) level.setBlock(cell, AstronauticsBlocks.SYNCHROTRON_RING.get().defaultBlockState(), Block.UPDATE_ALL)
		level.setBlock(chamber, entity.blockState.setValue(BlockStateProperties.HORIZONTAL_FACING, towards), Block.UPDATE_ALL)
		entity.laid(radius)
		for (at in driven) cavity(level, entity, at)
	}

	private fun cavity(level: Level, chamber: SynchrotronChamberBlockEntity, at: BlockPos) {
		level.setBlock(at, AstronauticsBlocks.SYNCHROTRON_CAVITY.get().defaultBlockState(), Block.UPDATE_ALL)
		(level.getBlockEntity(at) as? SynchrotronCavityBlockEntity)?.drives(chamber.radius)
		chamber.given(at)
	}

	/** A cavity put in a ring already laid, by [clicked]: in the magnet's place there; what [player]'s told if it can't be. */
	fun add(level: Level, player: Player, clicked: BlockPos): Component? {
		val chamber = of(level, clicked) ?: return Component.translatable("message.astronautics.synchrotron.cavity")
		val at = chamber.quarters().filter { level.getBlockState(it).block is SynchrotronRingBlock }.minByOrNull { it.distSqr(clicked) }?.takeIf { it.closerThan(clicked, NEAR) }
			?: return Component.translatable("message.astronautics.synchrotron.cavity")
		if (level.isClientSide) return null
		if (!player.isCreative) {
			take(player, AstronauticsBlocks.SYNCHROTRON_CAVITY_ITEM.get(), 1)
			player.inventory.placeItemBackInInventory(ItemStack(AstronauticsBlocks.SYNCHROTRON_MAGNET.get()))
		}
		cavity(level, chamber, at)
		return null
	}

	/** How near a cavity's place is to be clicked for it to go there. */
	private const val NEAR = 2.5

	private fun take(player: Player, item: Item, count: Int) {
		var left = count
		val inventory = player.inventory
		for (slot in 0 until inventory.containerSize) {
			if (left == 0) break
			val stack = inventory.getItem(slot)
			if (stack.item === item) left -= stack.count.coerceAtMost(left).also { stack.shrink(it) }
		}
	}

	/** [chamber]'s ring taken down, and what it was made of dropped at [at] unless it's not to be. */
	fun undo(level: Level, chamber: SynchrotronChamberBlockEntity, at: BlockPos, drops: Boolean) {
		val radius = chamber.radius.takeIf { it > 0 } ?: return
		val cells = chamber.cells()
		val cavities = chamber.cavities().size
		// (Nothing of it's its any longer: each block going, it isn't asked to again.)
		chamber.laid(0)
		for (cell in cells) if (level.isLoaded(cell) && its(level, cell)) level.setBlock(cell, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)
		if (!drops) return
		var magnets = pieces(radius) - 1 - cavities
		while (magnets > 0) {
			val stack = ItemStack(AstronauticsBlocks.SYNCHROTRON_MAGNET.get(), magnets.coerceAtMost(64))
			magnets -= stack.count
			Block.popResource(level, at, stack)
		}
		if (cavities > 0) Block.popResource(level, at, ItemStack(AstronauticsBlocks.SYNCHROTRON_CAVITY_ITEM.get(), cavities))
	}

	/** Whether what's at [pos] is a block of a ring. */
	fun its(level: BlockGetter, pos: BlockPos): Boolean = level.getBlockState(pos).block.let { it is SynchrotronRingBlock || it is SynchrotronCavityBlock }

	/** The chamber whose ring passes through [pos], if it's loaded. */
	fun of(level: Level, pos: BlockPos): SynchrotronChamberBlockEntity? = loaded(level).firstNotNullOfOrNull { at ->
		(level.getBlockEntity(at) as? SynchrotronChamberBlockEntity)?.takeIf { it.radius > 0 && at.y == pos.y && abs(at.x - pos.x) <= 2 * it.radius + 1 && abs(at.z - pos.z) <= 2 * it.radius + 1 && pos in it.cells() }
	}

	/** Every loaded chamber, by level. */
	private val loaded = WeakHashMap<Level, MutableSet<BlockPos>>()

	@Synchronized
	private fun loaded(level: Level): List<BlockPos> = loaded[level]?.toList() ?: emptyList()

	@Synchronized
	internal fun load(level: Level, pos: BlockPos) {
		loaded.getOrPut(level) { HashSet() } += pos.immutable()
	}

	@Synchronized
	internal fun unload(level: Level, pos: BlockPos) {
		loaded[level]?.remove(pos)
	}
}
