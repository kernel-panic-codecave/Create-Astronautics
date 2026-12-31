package net.kernelpanicsoft.astronautics.content.synchrotron

import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The accelerator (docs/space.md: exotic matter): a far wider ring than a synchrotron's, its pipe held by containment rings that touch nothing. It has no
 * push of its own: beams are led into it ([BeamLineItem]) from synchrotrons, and from smaller accelerators, and it takes them on faster still, the more
 * so with impulse engines' coils round it (its boosters). For the same push it makes far more degenerate matter than what feeds it would, and one wide enough
 * makes that into exotic matter, which nothing else does.
 *
 * It's laid as a synchrotron is, from its chamber to a place straight across the ring from that, and its chamber's all there is to it
 * ([AcceleratorChamberBlockEntity]); the frame where its beams meet stands up round the chamber as it's laid. The blocks it passes through are
 * [AcceleratorRingBlock]s, and any of them broken, it's all taken down again.
 */
object Accelerator : RingKind {
	const val LEAST = 12
	const val MOST = 96

	override val key get() = "accelerator"
	override val least get() = LEAST
	override val most get() = MOST
	override val piece: Item get() = AstronauticsBlocks.CONTAINMENT_RING.get()
	override fun chamber(level: Level, pos: BlockPos): AcceleratorChamberBlockEntity? = level.getBlockEntity(pos) as? AcceleratorChamberBlockEntity

	/** How long a piece of the ring is, about (blocks): a set of containment rings, or a booster, and the pipe to the next. */
	private const val PIECE = 3.25

	/** How far off its line a block's middle is at the most for the ring to pass through it, and how many blocks high it is. */
	private const val THICK = 0.71
	private const val HIGH = 3

	/** How far the frame where its beams meet reaches from its chamber (blocks), and how high its posts are. */
	const val FRAME = 2
	private const val POSTS = 4

	/** How many places round it boosters go: all but its chamber's, evenly. */
	const val PLACES = 6

	/** How many times the push it's sent goes to its beam; and how much more so with each booster. */
	const val GAIN = 1.5f
	const val BOOST = 0.2f

	/** How far a beam's led from ring to ring at the most (blocks), and how much of that each beam line does. */
	const val REACH = 24.0
	private const val LINE = 2.0

	/** How many pieces a ring [radius] wide is made of, its chamber among them: a sixth of them to each of its [PLACES]. */
	fun pieces(radius: Int): Int = PLACES * (2.0 * PI * radius / (PLACES * PIECE)).roundToInt()

	private val rings = ConcurrentHashMap<Int, Set<BlockPos>>()
	private val laid = ConcurrentHashMap<Triple<BlockPos, Direction, Int>, Map<BlockPos, Int>>()

	/** The blocks a ring takes but its chamber's, from that, each with which part of it it's of ([AcceleratorRingBlock.PART]). */
	fun parts(chamber: BlockPos, towards: Direction, radius: Int): Map<BlockPos, Int> {
		val at = chamber.immutable()
		if (laid.size > KEPT) laid.clear()
		return laid.computeIfAbsent(Triple(at, towards, radius)) {
			val ring = rings.computeIfAbsent(radius) { r ->
				buildSet { for (x in -r - 1..r + 1) for (z in -r - 1..r + 1) if (abs(hypot(x.toDouble(), z.toDouble()) - r) < THICK) add(BlockPos(x, 0, z)) }
			}
			val middle = at.relative(towards, radius)
			buildMap {
				for (cell in ring) middle.offset(cell).let { if (abs(it.x - at.x) > FRAME || abs(it.z - at.z) > FRAME) for (y in 0 until HIGH) put(it.above(y), AcceleratorRingBlock.RING) }
				for (x in -FRAME..FRAME) for (z in -FRAME..FRAME) {
					if (x != 0 || z != 0) put(at.offset(x, 0, z), AcceleratorRingBlock.FLOOR)
					val edge = (if (abs(x) == FRAME) 1 else 0) + (if (abs(z) == FRAME) 1 else 0)
					if (edge == 2) for (y in 1 until POSTS) put(at.offset(x, y, z), AcceleratorRingBlock.POST)
					if (edge == 1) put(at.offset(x, POSTS - 1, z), AcceleratorRingBlock.BEAM)
				}
			}
		}
	}

	/** How many rings' blocks are kept worked out. */
	private const val KEPT = 256

	override fun cells(chamber: BlockPos, towards: Direction, radius: Int): Set<BlockPos> = parts(chamber, towards, radius).keys

	/** The ring's middle, and where it is [turns] of the way round from its chamber (east and south of that, blocks), as its look has it. */
	fun round(towards: Direction, radius: Int, turns: Double): Pair<Double, Double> {
		val a = 2.0 * PI * turns
		val on = radius * (1.0 - cos(a))
		val side = radius * sin(a)
		val aside = towards.clockWise
		return towards.stepX * on + aside.stepX * side to towards.stepZ * on + aside.stepZ * side
	}

	/** Where its boosters go: the block of its ring there. */
	fun places(chamber: BlockPos, towards: Direction, radius: Int): List<BlockPos> = (1 until PLACES).map { k ->
		round(towards, radius, k / PLACES.toDouble()).let { (x, z) -> chamber.offset(x.roundToInt(), 0, z.roundToInt()) }
	}

	/** What a ring laid by [player] would be made of: how many containment rings, how many boosters (as many as they carry of those there's room for). */
	fun made(player: Player, radius: Int): Pair<Int, Int> {
		val boosters = Carried.of(player, AstronauticsBlocks.ACCELERATOR_BOOSTER.get()).let { if (player.isCreative && it > 0) PLACES - 1 else minOf(it, PLACES - 1) }
		return pieces(radius) - 1 - boosters to boosters
	}

	override fun short(player: Player, radius: Int): Component? {
		val (takes, _) = made(player, radius)
		val has = Carried.of(player, piece)
		return if (!player.isCreative && has < takes) says("rings", takes, has) else null
	}

	override fun told(player: Player, radius: Int): Component = made(player, radius).let { (takes, boosters) -> says("lays", 2 * radius, takes, boosters) }

	override fun build(level: Level, player: Player, chamber: BlockPos, towards: Direction, radius: Int) {
		val (takes, boosters) = made(player, radius)
		Carried.take(player, piece, takes)
		Carried.take(player, AstronauticsBlocks.ACCELERATOR_BOOSTER.get(), boosters)
		build(level, chamber, towards, radius, boosters)
	}

	/** A ring built from [chamber], with [boosters] of those there's room for. */
	fun build(level: Level, chamber: BlockPos, towards: Direction, radius: Int, boosters: Int) {
		val entity = chamber(level, chamber) ?: return
		for ((cell, part) in parts(chamber, towards, radius)) level.setBlock(cell, AstronauticsBlocks.ACCELERATOR_RING.get().defaultBlockState().setValue(AcceleratorRingBlock.PART, part), Block.UPDATE_ALL)
		level.setBlock(chamber, entity.blockState.setValue(BlockStateProperties.HORIZONTAL_FACING, towards).setValue(AcceleratorChamberBlock.LAID, true), Block.UPDATE_ALL)
		entity.laid(radius)
		for (k in 0 until boosters) entity.boosted(k)
	}

	/** A booster put in a ring already laid, by [clicked]: in the place of the containment rings there; what [player]'s told if it can't be. */
	fun add(level: Level, player: Player, clicked: BlockPos): Component? {
		val chamber = of(level, clicked) ?: return says("booster")
		val places = chamber.places()
		val k = places.indices.filter { !chamber.boosted(it, false) }.minByOrNull { places[it].distSqr(clicked) }?.takeIf { places[it].closerThan(clicked, NEAR) } ?: return says("booster")
		if (level.isClientSide) return null
		if (!player.isCreative) {
			Carried.take(player, AstronauticsBlocks.ACCELERATOR_BOOSTER.get(), 1)
			player.inventory.placeItemBackInInventory(ItemStack(piece))
		}
		chamber.boosted(k)
		return null
	}

	/** How near a booster's place is to be clicked for it to go there. */
	private const val NEAR = 4.0

	/** The synchrotron or accelerator [pos] is a block of. */
	fun ring(level: Level, pos: BlockPos): BeamRing? =
		(chamber(level, pos) ?: Synchrotron.chamber(level, pos))?.takeIf { it.radius > 0 } ?: of(level, pos) ?: Synchrotron.of(level, pos)

	/** [from]'s beam led into [into]; what [player]'s told if it can't be. */
	fun join(level: Level, player: Player, from: BeamRing, into: BeamRing): Component? {
		if (into !is AcceleratorChamberBlockEntity) return says("line_not_into")
		if (from.radius >= into.radius) return says("line_smaller")
		if (from.at.y != into.at.y) return says("line_level")
		if (from.feeds || into.fed.any { into.at.offset(it.off) == from.at }) return says("line_feeds")
		val feed = Feed(from.at.subtract(into.at), from.facing, from.radius, from is AcceleratorChamberBlockEntity)
		val line = line(feed, into.facing, into.radius) ?: return says("line_far", REACH.toInt())
		val takes = lines(line)
		val has = Carried.of(player, AstronauticsBlocks.BEAM_LINE.get())
		if (!player.isCreative && has < takes) return says("line_short", takes, has)
		Carried.take(player, AstronauticsBlocks.BEAM_LINE.get(), takes)
		into.fed(feed)
		return null
	}

	/** A ring that feeds an accelerator: where its chamber is from that's ([off]), and its own. */
	data class Feed(val off: BlockPos, val facing: Direction, val radius: Int, val accelerator: Boolean)

	/** A beam's line from a ring that feeds one: from where to where (east and south of the accelerator's chamber's middle, blocks). */
	class Line(val fromX: Double, val fromZ: Double, val toX: Double, val toZ: Double) {
		val long: Double get() = hypot(toX - fromX, toZ - fromZ)
	}

	/** How many beam lines [line] takes. */
	fun lines(line: Line): Int = ceil(line.long / LINE).toInt().coerceAtLeast(1)

	/** [feed]'s line into a ring [radius] wide [towards] its chamber, coming in along it as it goes round; null if they cross, or are too far apart. */
	fun line(feed: Feed, towards: Direction, radius: Int): Line? {
		val x = towards.stepX * radius.toDouble()
		val z = towards.stepZ * radius.toDouble()
		val dx = feed.off.x + feed.facing.stepX * feed.radius - x
		val dz = feed.off.z + feed.facing.stepZ * feed.radius - z
		val far = hypot(dx, dz)
		val gap = abs(far - radius) - feed.radius
		if (gap < CLEAR || gap > REACH) return null
		// (One about the same middle has no nearest place: any.)
		val ux = if (far < 1e-3) 1.0 else dx / far
		val uz = if (far < 1e-3) 0.0 else dz / far
		val out = if (far > radius) -1.0 else 1.0
		val lean = (SLANT * gap / radius).coerceAtMost(0.5)
		val c = cos(lean)
		val s = sin(lean)
		return Line(x + dx + out * ux * feed.radius, z + dz + out * uz * feed.radius, x + radius * (ux * c - uz * s), z + radius * (ux * s + uz * c))
	}

	/** How near one ring may be to another it feeds, line to line (blocks); how far round a line comes in for each block of the way there. */
	private const val CLEAR = 3.0
	private const val SLANT = 0.8

	/** [chamber]'s ring taken down, and what it was made of dropped at [at] unless it's not to be. */
	fun undo(level: Level, chamber: AcceleratorChamberBlockEntity, at: BlockPos, drops: Boolean) {
		val radius = chamber.radius.takeIf { it > 0 } ?: return
		val cells = chamber.cells()
		val boosters = chamber.boosters
		val lines = chamber.fed.sumOf { feed -> line(feed, chamber.facing, radius)?.let(::lines) ?: 0 }
		// (Nothing of it's its any longer: each block going, it isn't asked to again.)
		chamber.laid(0)
		for (cell in cells) if (level.isLoaded(cell) && its(level, cell)) level.setBlock(cell, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)
		level.getBlockState(chamber.at).let { if (it.block is AcceleratorChamberBlock) level.setBlock(chamber.at, it.setValue(AcceleratorChamberBlock.LAID, false), Block.UPDATE_ALL) }
		if (!drops) return
		drop(level, at, piece, pieces(radius) - 1 - boosters)
		drop(level, at, AstronauticsBlocks.ACCELERATOR_BOOSTER.get(), boosters)
		drop(level, at, AstronauticsBlocks.BEAM_LINE.get(), lines)
	}

	internal fun drop(level: Level, at: BlockPos, item: Item, count: Int) {
		var left = count
		while (left > 0) ItemStack(item, left.coerceAtMost(item.defaultMaxStackSize)).let { left -= it.count; Block.popResource(level, at, it) }
	}

	/** Whether what's at [pos] is a block of a ring. */
	fun its(level: BlockGetter, pos: BlockPos): Boolean = level.getBlockState(pos).block is AcceleratorRingBlock

	/** The chamber whose ring passes through [pos], if it's loaded. */
	fun of(level: Level, pos: BlockPos): AcceleratorChamberBlockEntity? = loaded.of(this, level, pos) as? AcceleratorChamberBlockEntity

	/** Every loaded chamber, by level. */
	internal val loaded = LoadedRings()
}
