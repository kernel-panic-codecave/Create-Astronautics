package net.kernelpanicsoft.astronautics.content.flight.panel

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import net.kernelpanicsoft.astronautics.content.flight.Flight
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level

/**
 * A ship's panels as one: they all show, and set, the same controls ([ShipSettings]), whichever's used. Panels on the
 * ground, on no ship yet, are one where they touch.
 */
object ShipPanels {
	/** The most panels that are one on the ground. */
	private const val MOST = 256

	/** The panels that are one with the one at [pos], itself among them if it's a panel. */
	fun panels(level: Level, pos: BlockPos): List<ControlPanelBlockEntity> {
		val container = SubLevelContainer.getContainer(level)
		val ship = if (container != null && container.inBounds(pos)) container.getPlot(ChunkPos(pos))?.subLevel else null
		if (ship != null) return Flight.loaded(level).filter { container!!.inBounds(it) && container.getPlot(ChunkPos(it))?.subLevel === ship }
			.mapNotNull { level.getBlockEntity(it) as? ControlPanelBlockEntity }
		val found = LinkedHashMap<BlockPos, ControlPanelBlockEntity>()
		val next = ArrayDeque(listOf(pos))
		while (next.isNotEmpty() && found.size < MOST) {
			val at = next.removeFirst()
			if (at in found || !level.isLoaded(at)) continue
			found[at] = level.getBlockEntity(at) as? ControlPanelBlockEntity ?: continue
			for (way in Direction.entries) next += at.relative(way)
		}
		return found.values.toList()
	}

	/** The latest of [panels]' settings: the ship's. The others are brought up to it (panels joined from two ships, or put aboard since). */
	fun agree(panels: List<ControlPanelBlockEntity>): ShipSettings {
		val latest = panels.maxByOrNull { it.settings.revision }?.settings ?: return ShipSettings()
		for (panel in panels) if (panel.settings !== latest && !panel.settings.same(latest)) panel.adopt(latest)
		return latest
	}

	/** How the controls are set, on the panel at [pos] and all that are one with it. */
	fun of(level: Level, pos: BlockPos): ShipSettings = agree(panels(level, pos))

	/** Sets [channel] to [value] on all of them. */
	fun set(level: Level, pos: BlockPos, channel: ControlChannel, value: Float) {
		if (channel.kind == ControlChannel.Kind.READING) return
		val panels = panels(level, pos)
		val now = agree(panels)
		if (now[channel] == channel.fit(value)) return
		val next = now.with(channel, value)
		for (panel in panels) panel.adopt(next)
	}
}
