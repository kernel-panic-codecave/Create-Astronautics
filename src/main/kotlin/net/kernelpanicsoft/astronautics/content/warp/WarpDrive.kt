package net.kernelpanicsoft.astronautics.content.warp

import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.level.block.state.properties.IntegerProperty
import java.util.WeakHashMap

/**
 * The warp drive: a [WarpCoreBlock], and over and under it a stepped pyramid of [WarpCoilBlock]s each way, widening from it as a
 * beacon's base does from its beacon: the first tier 3 x 3 on both sides of it, the next 5 x 5 beyond, up to [TIERS]. It may lie along any
 * axis but the way it goes, so its core's front is always open, where its setting is (its value box: the highest warp it
 * runs at); redstone into the core or any coil throttles it from nothing to that. Aboard a ship, it carries the ship the way the core
 * faces. The compact drive's a core that needs no coils, for small ships at modest warp.
 */
object WarpDrive {
	/** The most tiers it's built of. */
	const val TIERS = 4

	/** The warp nothing gets to: how hard a drive's run is told against it. */
	const val TOP = 10f

	/** The most a compact drive's set to (tenths of a warp factor). */
	private const val COMPACT = 30

	/** How many tiers a core's drive has (0: none, it doesn't run). */
	val TIER: IntegerProperty = IntegerProperty.create("tier", 0, TIERS)

	/** Whether a coil's part of a drive (drawn by its core). */
	val FORMED: BooleanProperty = BooleanProperty.create("formed")

	/** The places the [tier]th tier's coils go, over and under [core] along [axis]. */
	fun layer(core: BlockPos, axis: Direction.Axis, tier: Int): List<BlockPos> {
		val along = Direction.get(Direction.AxisDirection.POSITIVE, axis)
		val (a, b) = Direction.Axis.entries.filter { it != axis }.map { Direction.get(Direction.AxisDirection.POSITIVE, it) }
		return listOf(-tier, tier).flatMap { up -> (-tier..tier).flatMap { x -> (-tier..tier).map { z -> core.relative(along, up).relative(a, x).relative(b, z) } } }
	}

	/** Every coil of a drive of [tiers]. */
	fun coils(core: BlockPos, axis: Direction.Axis, tiers: Int): List<BlockPos> = (1..tiers).flatMap { layer(core, axis, it) }

	/** The axes a drive that goes [facing]'s way may lie along, upright first. */
	fun axes(facing: Direction): List<Direction.Axis> = listOf(Direction.Axis.Y, Direction.Axis.X, Direction.Axis.Z).filter { it != facing.axis }

	/** How many tiers there are round [core], and along which axis: where there are most. */
	fun built(level: BlockGetter, core: BlockPos, facing: Direction): Pair<Direction.Axis, Int> = axes(facing).map { axis ->
		axis to ((1..TIERS).firstOrNull { tier -> layer(core, axis, tier).any { level.getBlockState(it).block !is WarpCoilBlock } } ?: (TIERS + 1)) - 1
	}.maxBy { it.second }

	/** Every loaded core, by level (for ships: theirs are found among them). */
	private val loaded = WeakHashMap<Level, MutableSet<BlockPos>>()

	@Synchronized
	fun loaded(level: Level): List<BlockPos> = loaded[level]?.toList() ?: emptyList()

	@Synchronized
	internal fun load(level: Level, pos: BlockPos) {
		loaded.getOrPut(level) { HashSet() } += pos.immutable()
	}

	@Synchronized
	internal fun unload(level: Level, pos: BlockPos) {
		loaded[level]?.remove(pos)
	}

	/** The highest warp factor a drive may be set to (the config's, kept below 10; a [compact] one's), in tenths. */
	fun maxTenths(compact: Boolean = false): Int = (AstronauticsConfig.Server.Trains.maxWarp.coerceIn(0.0, 9.99) * 10).toInt().let { if (compact) minOf(it, COMPACT) else it }
}
