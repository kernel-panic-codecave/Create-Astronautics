package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.Level

/**
 * Each place's grid (docs/space.md: grids, frames): how many true blocks one of its blocks spans. Everything physical's
 * at true size (1), in real levels: a planet's surface, a rocky body's sphere of influence, a ship's frame. The rest are
 * maps, not levels (data: where rails and frames' orbits are reckoned), named by a level's key: a body's sphere of
 * influence too big for the room at true size (its own scale: SphereFrames.reachScale), a star system
 * (SphereFrames.SYSTEM_GRID), the space between the stars (one for the whole galaxy, at true scale: a light year its
 * cells' [SpaceDimensions.blocksPerLy]).
 *
 * True units are the game's: Earth's radius its surface's width over 2π, the rest of the universe in real proportion
 * to it ([AU], [LIGHT_YEAR]).
 */
object Grid {
	/** Earth's radius (true blocks): its surface's width round. */
	val EARTH_RADIUS: Double = GlobeMaps.EARTH_SIDE / (2.0 * Math.PI)

	/** An astronomical unit (true blocks): 23 481 Earth radii, as real. */
	val AU: Double = 23_481.0 * EARTH_RADIUS

	/** A light year (true blocks): 63 241 astronomical units. */
	val LIGHT_YEAR: Double = 63_241.077 * AU

	/** How many true blocks one of [key]'s blocks spans, by [galaxy] (a sphere of influence's body's). */
	fun scale(galaxy: Galaxy, key: ResourceKey<Level>): Double {
		if (SphereFrames.anchorOf(key) != null) return 1.0
		if (SphereFrames.mapOf(key) != null) return SphereFrames.body(galaxy, key)?.let { SphereFrames.reachScale(it.second) } ?: 1.0
		if (SystemDimensions.starOf(key) != null) return SphereFrames.SYSTEM_GRID
		if (SpaceDimensions.cellOf(key) != null) return LIGHT_YEAR / SpaceDimensions.blocksPerLy(galaxy)
		return 1.0
	}

	/** How many of [inner]'s blocks make one of [outer]'s (the dimension it's in). */
	fun ratio(galaxy: Galaxy, inner: ResourceKey<Level>, outer: ResourceKey<Level>): Double = scale(galaxy, outer) / scale(galaxy, inner)
}
