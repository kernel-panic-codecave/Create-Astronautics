package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import qouteall.imm_ptl.core.portal.Portal

/**
 * One side of an old sphere of influence's edge (gone: spheres are maps, crossed by frames). Kept registered so old
 * worlds' load; nothing makes one now.
 */
class SphereEdgePortal(type: EntityType<*>, level: Level) : Portal(type, level) {
	// (Never Immersive Portals' gravity changing: a frame through a portal is PlayerOrientation's.)
	override fun getTeleportChangesGravity(): Boolean = false

	override fun isTeleportChangesGravity(): Boolean = false

	// (Nothing resized going through: true units, a thing as big in either grid.)
	override fun getTeleportChangesScale(): Boolean = false

	override fun isTeleportChangesScale(): Boolean = false

	// (Valid wherever it lies: a sphere's edge reaches millions of blocks above and below the build height.)
	override fun isPortalValid(): Boolean {
		val there = dimensionTo ?: return false
		if (width == 0.0 || height == 0.0 || axisW == null || axisH == null || destPos == null) return false
		val server = (level() as? ServerLevel)?.server ?: return true
		val dest = server.getLevel(there) ?: return false
		return dest.worldBorder.isWithinBounds(BlockPos.containing(destPos))
	}
}
