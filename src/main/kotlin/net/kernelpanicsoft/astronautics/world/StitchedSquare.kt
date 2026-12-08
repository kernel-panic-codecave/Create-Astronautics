package net.kernelpanicsoft.astronautics.world

import net.minecraft.server.level.ServerLevel
import net.minecraft.world.phys.Vec3
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage
import qouteall.imm_ptl.core.portal.Portal
import qouteall.q_misc_util.my_util.DQuaternion
import kotlin.math.abs
import kotlin.math.sign

/**
 * A square of a level, [half] either way from its centre ([centreX], [centreZ]), its edges stitched so what goes out over
 * one comes back in ([stitch]): [Stitch.WRAP] through the opposite edge, shifted across (a torus: a planet's level, its
 * borders joined), or [Stitch.FOLD] through the same edge, mirrored about its middle and turned half round about the
 * upright line through it (the pillowcase sphere: a wormhole's throat). Either way upright stays upright.
 *
 * Things are brought back by whoever moves them ([bringBack], on their own crossing path), or by the edges' portals
 * ([portals]: Immersive Portals global portals that draw what's across them, so the seams can't be seen; and, if they
 * teleport, carry across what goes through them, as a planet's do).
 */
class StitchedSquare(val centreX: Double, val centreZ: Double, val half: Double, val stitch: Stitch) {
	enum class Stitch { WRAP, FOLD }

	/** The square's side. */
	val side: Double get() = 2.0 * half

	/** Where a thing is brought back to, how it moves, and how far it's turned (degrees of yaw: 0, or 180 per fold). */
	data class Crossed(val position: Vec3, val velocity: Vec3, val turn: Float)

	/** Whether [at] has gone over an edge. */
	fun over(at: Vec3): Boolean = abs(at.x - centreX) > half || abs(at.z - centreZ) > half

	/** [at] moving at [velocity] brought back over the edges it's gone over (a corner: both), or null if it hasn't. */
	fun bringBack(at: Vec3, velocity: Vec3): Crossed? {
		if (!over(at)) return null
		var x = at.x - centreX
		var z = at.z - centreZ
		var v = velocity
		var turn = 0f
		repeat(2) {
			if (abs(z) > half) {
				when (stitch) {
					Stitch.WRAP -> z -= sign(z) * side
					Stitch.FOLD -> { x = -x; z = sign(z) * side - z; v = Vec3(-v.x, v.y, -v.z); turn += 180f }
				}
			}
			if (abs(x) > half) {
				when (stitch) {
					Stitch.WRAP -> x -= sign(x) * side
					Stitch.FOLD -> { x = sign(x) * side - x; z = -z; v = Vec3(-v.x, v.y, -v.z); turn += 180f }
				}
			}
		}
		return Crossed(Vec3(centreX + x, at.y, centreZ + z), v, turn % 360f)
	}

	/**
	 * The edges' portals in [level], from height [bottom] to [top]: each facing in, showing what's across it as
	 * [bringBack] would bring a thing back, and carrying it there if they [teleport]. Added as the level's global portals
	 * (drawn from anywhere, however big), tagged [tag] to be found again; returned.
	 */
	fun portals(level: ServerLevel, bottom: Double, top: Double, tag: String, teleport: Boolean = false): List<Portal> {
		val height = top - bottom
		val middle = (bottom + top) / 2.0
		// Each edge: its middle, and the way in (toward the centre).
		val edges = listOf(
			Vec3(centreX + half, middle, centreZ) to Vec3(-1.0, 0.0, 0.0),
			Vec3(centreX - half, middle, centreZ) to Vec3(1.0, 0.0, 0.0),
			Vec3(centreX, middle, centreZ + half) to Vec3(0.0, 0.0, -1.0),
			Vec3(centreX, middle, centreZ - half) to Vec3(0.0, 0.0, 1.0),
		)
		val up = Vec3(0.0, 1.0, 0.0)
		return edges.mapNotNull { (at, inward) ->
			val portal = Portal.ENTITY_TYPE.create(level) ?: return@mapNotNull null
			portal.setOriginPos(at)
			portal.setDestinationDimension(level.dimension())
			// (Its plane spanned along the edge and up, its normal (width × height) in: seen from inside the square.)
			portal.setOrientationAndSize(up.cross(inward), up, side, height)
			when (stitch) {
				// (The opposite edge, the same way round.)
				Stitch.WRAP -> portal.setDestination(at.add(inward.scale(side)))
				// (The same edge, turned half round about the upright line through its middle.)
				Stitch.FOLD -> {
					portal.setDestination(at)
					portal.setRotation(DQuaternion.rotationByDegrees(Vec3(0.0, 1.0, 0.0), 180.0))
				}
			}
			portal.setTeleportable(teleport)
			// (Never Immersive Portals' gravity changing, whatever its config's default.)
			portal.setTeleportChangesGravity(false)
			// (Unscaled: never Immersive Portals' resizing of what goes through.)
			portal.setTeleportChangesScale(false)
			portal.portalTag = tag
			GlobalPortalStorage.get(level).addPortal(portal)
			portal
		}
	}
}
