package net.kernelpanicsoft.astronautics.world

import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.levelgen.Heightmap

/**
 * What there is to killing the dragon for (docs/space.md: what opens what): its heart, which holds a warp core's field. One each time it's killed, on the
 * ground by the portal its death opens; brought back with end crystals it has another.
 */
object DragonHearts {
	/** How far from the portal's middle it's left (blocks): clear of its rim, so it's not gone through it before it's found. */
	private const val ASIDE = 6

	fun leave(level: ServerLevel, portal: BlockPos) {
		val at = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, portal.east(ASIDE))
		val heart = ItemEntity(level, at.x + 0.5, at.y + 0.5, at.z + 0.5, ItemStack(AstronauticsBlocks.DRAGON_HEART.get()), 0.0, 0.2, 0.0)
		// (Seen through what's between, and there till it's taken.)
		heart.setUnlimitedLifetime()
		heart.setGlowingTag(true)
		level.addFreshEntity(heart)
	}
}
