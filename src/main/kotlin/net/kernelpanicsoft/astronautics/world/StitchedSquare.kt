package net.kernelpanicsoft.astronautics.world

import net.minecraft.server.level.ServerLevel
import net.minecraft.world.phys.Vec3
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage
import qouteall.imm_ptl.core.portal.Portal
import qouteall.q_misc_util.my_util.DQuaternion
import kotlin.math.abs
import kotlin.math.sign

/**
 * A rectangle of a level, [half] east and west of its centre ([centreX], [centreZ]) and [halfZ] north and south (a
 * square, the same: a fold's must be), its edges stitched so what goes out over
 * one comes back in ([stitch]): [Stitch.WRAP] through the opposite edge, shifted across (a torus: a planet's level, its
 * borders joined), or [Stitch.FOLD] through the same edge, mirrored about its middle and turned half round about the
 * upright line through it (the pillowcase sphere: a wormhole's throat); or [Stitch.GLOBE], twice as wide as high, its
 * east and west edges as a wrap's and each half of its north and south ones as a fold's (GuyouMap: a planet's ground).
 * Whichever, upright stays upright.
 *
 * Things are brought back by whoever moves them ([bringBack], on their own crossing path), or by the edges' portals
 * ([portals]: Immersive Portals global portals that draw what's across them, so the seams can't be seen; and, if they
 * teleport, carry across what goes through them, as a planet's do).
 */
class StitchedSquare(val centreX: Double, val centreZ: Double, val half: Double, val stitch: Stitch, val halfZ: Double = half) {
	enum class Stitch { WRAP, FOLD, GLOBE }

	init {
		require(stitch != Stitch.FOLD || halfZ == half) { "a fold's stitched square must be square" }
		require(stitch != Stitch.GLOBE || half == 2.0 * halfZ) { "a globe's ground is twice as wide as high" }
	}

	/** Its width east-west, and north-south. */
	val side: Double get() = 2.0 * half
	val sideZ: Double get() = 2.0 * halfZ

	/** Where a thing is brought back to, how it moves, and how far it's turned (degrees of yaw: 0, or 180 per fold). */
	data class Crossed(val position: Vec3, val velocity: Vec3, val turn: Float)

	/** Whether [at] has gone over an edge. */
	fun over(at: Vec3): Boolean = abs(at.x - centreX) > half || abs(at.z - centreZ) > halfZ

	/** [at] moving at [velocity] brought back over the edges it's gone over (a corner: both), or null if it hasn't. */
	fun bringBack(at: Vec3, velocity: Vec3): Crossed? {
		if (!over(at)) return null
		var x = at.x - centreX
		var z = at.z - centreZ
		var v = velocity
		var turn = 0f
		repeat(2) {
			if (abs(z) > halfZ) {
				when (stitch) {
					Stitch.WRAP -> z -= sign(z) * sideZ
					Stitch.FOLD -> { x = -x; z = sign(z) * side - z; v = Vec3(-v.x, v.y, -v.z); turn += 180f }
					// (About the middle of the half of the edge it's gone over.)
					Stitch.GLOBE -> { x = (if (x < 0.0) -half else half) - x; z = sign(z) * sideZ - z; v = Vec3(-v.x, v.y, -v.z); turn += 180f }
				}
			}
			if (abs(x) > half) {
				when (stitch) {
					Stitch.WRAP, Stitch.GLOBE -> x -= sign(x) * side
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
		// Each edge: its middle, the way in (toward the centre), its length, and how far across it is to the other.
		val turned = stitch == Stitch.FOLD
		val edges = listOf(
			Edge(Vec3(centreX + half, middle, centreZ), Vec3(-1.0, 0.0, 0.0), sideZ, side, turned),
			Edge(Vec3(centreX - half, middle, centreZ), Vec3(1.0, 0.0, 0.0), sideZ, side, turned),
		) + listOf(1.0, -1.0).flatMap { way ->
			// (A globe's ground's, a half at a time, each turning about its own middle.)
			val middles = if (stitch == Stitch.GLOBE) listOf(centreX - half / 2.0, centreX + half / 2.0) else listOf(centreX)
			middles.map { Edge(Vec3(it, middle, centreZ + way * halfZ), Vec3(0.0, 0.0, -way), side / middles.size, sideZ, turned || stitch == Stitch.GLOBE) }
		}
		val up = Vec3(0.0, 1.0, 0.0)
		return edges.mapNotNull { (at, inward, length, across, turned) ->
			val portal = Portal.ENTITY_TYPE.create(level) ?: return@mapNotNull null
			portal.setOriginPos(at)
			portal.setDestinationDimension(level.dimension())
			// (Its plane spanned along the edge and up, its normal (width × height) in: seen from inside the square.)
			portal.setOrientationAndSize(up.cross(inward), up, length, height)
			// (The opposite edge, the same way round; or the same edge, turned half round about the upright line through its middle.)
			if (turned) {
				portal.setDestination(at)
				portal.setRotation(DQuaternion.rotationByDegrees(Vec3(0.0, 1.0, 0.0), 180.0))
			} else portal.setDestination(at.add(inward.scale(across)))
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

	private data class Edge(val at: Vec3, val inward: Vec3, val length: Double, val across: Double, val turned: Boolean)
}
