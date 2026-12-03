package net.kernelpanicsoft.astronautics.content.warp

import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.minecraft.core.BlockPos
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.properties.BooleanProperty
import java.util.WeakHashMap

/**
 * The warp drive: a 3 x 3 x 3 of a [WarpCoreBlock] wrapped in 26 [WarpCoilBlock]s, formed once it's complete. The coil
 * on the middle of the core's front face carries the drive's setting (its value box: the highest warp it runs at);
 * redstone into any coil throttles it from nothing to that. Aboard a maglev train, the train's controls throttle it
 * instead; aboard a ship, it carries the ship the way the core faces.
 */
object WarpDrive {
	val FORMED: BooleanProperty = BooleanProperty.create("formed")

	/** The 26 places round [core] its coils go. */
	fun shell(core: BlockPos): List<BlockPos> =
		BlockPos.betweenClosed(core.offset(-1, -1, -1), core.offset(1, 1, 1)).map { it.immutable() }.filter { it != core }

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

	/** The highest warp factor a drive may be set to (the config's, kept below 10), in tenths. */
	fun maxTenths(): Int = (AstronauticsConfig.Server.Trains.maxWarp.coerceIn(0.0, 9.99) * 10).toInt()
}

/** The warp drive aboard [level] at [core], if there's a formed one there. */
fun warpCoreAt(level: Level, core: BlockPos): WarpCoreBlockEntity? =
	(level.getBlockEntity(core) as? WarpCoreBlockEntity)?.takeIf { it.formed }
