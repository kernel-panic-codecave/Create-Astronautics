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
 * One side of a sphere of influence's edge ([SphereEdges]): a sphere portal, scaled by the two grids' ratio, moving with
 * its body. What goes through keeps its size (each grid's in true units, a thing's size its own); its place and
 * velocity are scaled by the portal (the same motion in the other grid), with no cap on how fast (Immersive Portals'
 * own keeps a thing under 15 blocks a tick), and its body's velocity in the outer grid taken off going in and put
 * back going out ([SphereEdges.frameVelocity]): inside, the sphere falls with its body.
 */
class SphereEdgePortal(type: EntityType<*>, level: Level) : Portal(type, level) {
	// (Never Immersive Portals' gravity changing: a frame through a portal is PlayerOrientation's.)
	override fun getTeleportChangesGravity(): Boolean = false

	override fun isTeleportChangesGravity(): Boolean = false

	// (Nothing resized going through: true units, a thing as big in either grid.)
	override fun getTeleportChangesScale(): Boolean = false

	override fun isTeleportChangesScale(): Boolean = false

	// (A thing's motion as it's given is its own frame's (a player's turned by PlayerOrientation): the body's velocity is
	// along the level's axes, so it's taken off or put back there; the portal turns nothing, so its frame's the same after.)
	override fun transformVelocityRelativeToPortal(velocity: Vec3, entity: Entity, oldEntityPos: Vec3): Vec3 {
		val frame = SphereEdges.frameVelocity(this)?.scale(1.0 / 20.0) ?: return transformLocalVec(velocity)
		val v = PlayerOrientation.toLevel(entity, velocity)
		val out = if (SphereEdges.goesIn(this)) transformLocalVec(v.subtract(frame)) else transformLocalVec(v).add(frame)
		return PlayerOrientation.toOwn(entity, out)
	}

	// (Valid wherever it lies: a sphere's edge reaches millions of blocks above and below the build height.)
	override fun isPortalValid(): Boolean {
		val there = dimensionTo ?: return false
		if (width == 0.0 || height == 0.0 || axisW == null || axisH == null || destPos == null) return false
		val server = (level() as? ServerLevel)?.server ?: return true
		val dest = server.getLevel(there) ?: return false
		return dest.worldBorder.isWithinBounds(BlockPos.containing(destPos))
	}
}
