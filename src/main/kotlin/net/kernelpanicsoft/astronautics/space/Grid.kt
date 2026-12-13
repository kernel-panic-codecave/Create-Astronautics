package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.Level

/**
 * Each level's grid (docs/space.md: grids, frames): how many true blocks (metres) one of its blocks spans. Everything
 * physical's at true size (1): a planet's surface, a rocky body's sphere of influence, a ship's frame; a giant's sphere
 * coarser (its own scale: SphereFrames.gridScale); a star system's and the space between the stars coarser still (the
 * system's: SphereFrames.SYSTEM_GRID), maps that hold rails, nothing physical in them.
 */
object Grid {
	/** How many true blocks one of [key]'s blocks spans, by [galaxy] (a sphere of influence's body's). */
	fun scale(galaxy: Galaxy, key: ResourceKey<Level>): Double {
		SphereFrames.body(galaxy, key)?.let { (_, body) -> return SphereFrames.gridScale(body) }
		if (SystemDimensions.starOf(key) != null || SpaceDimensions.cellOf(key) != null) return SphereFrames.SYSTEM_GRID
		return 1.0
	}

	/** How many of [inner]'s blocks make one of [outer]'s (the dimension it's in). */
	fun ratio(galaxy: Galaxy, inner: ResourceKey<Level>, outer: ResourceKey<Level>): Double = scale(galaxy, outer) / scale(galaxy, inner)
}
