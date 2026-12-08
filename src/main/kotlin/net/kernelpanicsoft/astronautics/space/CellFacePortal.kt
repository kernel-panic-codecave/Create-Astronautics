package net.kernelpanicsoft.astronautics.space

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.level.Level
import qouteall.imm_ptl.core.portal.Portal

/**
 * A portal in space, a cell's face (SpaceDimensions.facePortal) or a star system's boundary (SystemDimensions):
 * Immersive Portals' plain portal, but valid wherever it lies. A cell's faces reach millions of blocks above and below the build height, where Immersive Portals would call a
 * portal invalid ("below the world"); every other check of its kept.
 */
class CellFacePortal(type: EntityType<*>, level: Level) : Portal(type, level) {
	// (Never Immersive Portals' gravity changing, whatever its config's default or what was saved: it wants Gravity API,
	// and a frame through a portal is PlayerOrientation's.)
	override fun getTeleportChangesGravity(): Boolean = false

	override fun isTeleportChangesGravity(): Boolean = false

	// (Unscaled, as it is: never Immersive Portals' resizing of what goes through (nor its Pym compat's), whatever was
	// saved.)
	override fun getTeleportChangesScale(): Boolean = false

	override fun isTeleportChangesScale(): Boolean = false

	// (A system's boundary carries nothing over a patch (BoundaryPatches): there the patch does, so Aeronautics hands a
	// ship's riders over with it.)
	override fun canTeleportEntity(entity: Entity): Boolean =
		super.canTeleportEntity(entity) && (portalShape?.isPlanar != false || !BoundaryPatches.covers(level(), entity.position()))

	override fun isPortalValid(): Boolean {
		val there = dimensionTo ?: return false
		if (width == 0.0 || height == 0.0 || axisW == null || axisH == null || destPos == null) return false
		if (axisW.lengthSqr() <= 0.9 || axisH.lengthSqr() <= 0.9) return false
		val server = (level() as? ServerLevel)?.server ?: return true
		val dest = server.getLevel(there) ?: return false
		return dest.worldBorder.isWithinBounds(BlockPos.containing(destPos))
	}
}
