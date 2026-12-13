package net.kernelpanicsoft.astronautics.space

import net.minecraft.nbt.CompoundTag
import net.minecraft.world.entity.EntityType
import net.minecraft.world.level.Level
import qouteall.imm_ptl.core.portal.Portal

/**
 * One side of the view across a planet's boundary ([SurfacePortals]): its surface's ceiling, or its shell in its
 * sphere of influence. Its transform's set for whoever looks through it ([SurfacePortals.aim]); it keeps the heights of
 * its surface's top plane and sea ([plane], [sea]), so either side can aim it without the surface's level at hand.
 */
class SurfacePortal(type: EntityType<*>, level: Level) : Portal(type, level) {
	/** Its surface's top plane's height (SurfaceCrossing.top), and its sea's (the globe's: SurfaceCrossing.shellHeight). */
	var plane = 0.0
	var sea = 0.0

	// (Never Immersive Portals' gravity changing: a frame through a portal is PlayerOrientation's.)
	override fun getTeleportChangesGravity(): Boolean = false

	override fun isTeleportChangesGravity(): Boolean = false

	// (Unscaled: the ground at its true size, a block for a block.)
	override fun getTeleportChangesScale(): Boolean = false

	override fun isTeleportChangesScale(): Boolean = false

	// (Valid wherever it lies: its far side's set afresh for each viewer.)
	override fun isPortalValid(): Boolean =
		dimensionTo != null && width != 0.0 && height != 0.0 && axisW != null && axisH != null && destPos != null

	override fun readAdditionalSaveData(tag: CompoundTag) {
		super.readAdditionalSaveData(tag)
		plane = tag.getDouble(PLANE)
		sea = tag.getDouble(SEA)
	}

	override fun addAdditionalSaveData(tag: CompoundTag) {
		super.addAdditionalSaveData(tag)
		tag.putDouble(PLANE, plane)
		tag.putDouble(SEA, sea)
	}

	private companion object {
		const val PLANE = "astronauticsPlane"
		const val SEA = "astronauticsSea"
	}
}
