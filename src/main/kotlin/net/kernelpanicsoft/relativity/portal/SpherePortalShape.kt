package net.kernelpanicsoft.relativity.portal

import net.minecraft.nbt.CompoundTag
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import qouteall.imm_ptl.core.portal.Portal
import qouteall.imm_ptl.core.portal.animation.UnilateralPortalState
import qouteall.imm_ptl.core.portal.shape.PortalShape
import qouteall.imm_ptl.core.portal.shape.PortalShapeSerialization
import qouteall.q_misc_util.my_util.Plane
import qouteall.q_misc_util.my_util.RayTraceResult
import qouteall.q_misc_util.my_util.TriangleConsumer
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * A sphere as an Immersive Portals portal shape: a wormhole mouth (WormholePortal). Centred on the portal's position, its
 * radius half the portal's width. Seen from outside, what's across shows on it: the far mouth's surroundings from the
 * camera moved by the portal's transform (a shift, B − A), clipped at the far mouth's centre square to the view (what lies
 * between the moved camera and the far mouth isn't seen through it). What crosses its [passing radius][passRadius] heading
 * in is carried across (WormholePortal.crossing); it stops nothing.
 */
object SpherePortalShape : PortalShape {
	/** Where the camera is this frame (the level's own, before any portal view moves it), on the client; null elsewhere. */
	@JvmField
	@Volatile
	var viewer: Vec3? = null

	private fun radius(state: UnilateralPortalState) = state.width() / 2.0

	/**
	 * How far out of the throat something goes through, of it: the radial part of the metric goes to 0 at the throat, and
	 * anything crawls there (as the lens's light: lens_fields/wormhole.glsl's fieldPortalMargin).
	 */
	private const val PASS_MARGIN = 0.05

	/** Where something goes through a mouth [width] across (the throat's diameter): just outside the throat. */
	@JvmStatic
	fun passRadius(width: Double) = width / 2.0 * (1.0 + PASS_MARGIN)

	override fun isPlanar() = false

	override fun getBoundingBox(state: UnilateralPortalState, shrinkLarge: Boolean, expand: Double): AABB {
		val r = radius(state) + expand
		return AABB(state.position(), state.position()).inflate(r)
	}

	override fun roughDistanceToPortalShape(state: UnilateralPortalState, pos: Vec3): Double = abs(pos.distanceTo(state.position()) - radius(state))

	/**
	 * Where [from] → [to] goes in through the [passing radius][passRadius] (in the portal's local frame: its centre at 0);
	 * only heading in (a path from inside finds nothing: what's leaving isn't carried).
	 */
	override fun raytracePortalShapeByLocalPos(state: UnilateralPortalState, from: Vec3, to: Vec3, leeway: Double): RayTraceResult? {
		val r = passRadius(state.width()) + leeway
		val d = to.subtract(from)
		val a = d.lengthSqr()
		if (a < 1e-12) return null
		val b = from.dot(d)
		val c = from.lengthSqr() - r * r
		val disc = b * b - a * c
		if (disc < 0.0) return null
		val t = (-b - sqrt(disc)) / a
		if (t !in 0.0..1.0) return null
		val hit = from.add(d.scale(t))
		return RayTraceResult(t, hit, hit.normalize())
	}

	override fun getOuterClipping(state: UnilateralPortalState): Plane? = null

	override fun getInnerClipping(thisSide: UnilateralPortalState, otherSide: UnilateralPortalState, portal: Portal): Plane? {
		val camera = viewer ?: return null
		val ahead = thisSide.position().subtract(camera)
		if (ahead.lengthSqr() < 1e-9) return null
		return Plane(otherSide.position(), ahead.normalize())
	}

	override fun getFlipped(): PortalShape = this

	override fun getReverse(): PortalShape = this

	override fun roughTestVisibility(state: UnilateralPortalState, camera: Vec3, isGlobal: Boolean): Boolean =
		camera.distanceTo(state.position()) > radius(state)

	/** An icosphere round the centre, its faces outward (only the near half draws), round [centre]: the portal's place relative
	 * to the camera (as Immersive Portals passes it). */
	override fun renderViewAreaMesh(centre: Vec3, state: UnilateralPortalState, consumer: TriangleConsumer, isGlobal: Boolean) {
		val c = centre
		val r = radius(state)
		for (t in MESH) {
			consumer.accept(
				c.x + t[0].x * r, c.y + t[0].y * r, c.z + t[0].z * r,
				c.x + t[1].x * r, c.y + t[1].y * r, c.z + t[1].z * r,
				c.x + t[2].x * r, c.y + t[2].y * r, c.z + t[2].z * r,
			)
		}
	}

	override fun canCollideWith(portal: Portal, state: UnilateralPortalState, camera: Vec3, box: AABB) = false

	override fun isLocalBoxInPortalProjection(state: UnilateralPortalState, x0: Double, y0: Double, z0: Double, x1: Double, y1: Double, z1: Double) = true

	override fun getMovementForPushingEntityOutOfPortal(portal: Portal, state: UnilateralPortalState, entity: Entity, attempt: Vec3): Vec3 = Vec3.ZERO

	override fun cloneIfNecessary(): PortalShape = this

	override fun shouldRenderInside(portal: Portal, box: AABB) = true

	/** The unit icosphere's triangles (an icosahedron split three times), each wound outward. */
	private val MESH: List<Array<Vec3>> = run {
		val p = (1.0 + sqrt(5.0)) / 2.0
		val v = listOf(
			Vec3(-1.0, p, 0.0), Vec3(1.0, p, 0.0), Vec3(-1.0, -p, 0.0), Vec3(1.0, -p, 0.0),
			Vec3(0.0, -1.0, p), Vec3(0.0, 1.0, p), Vec3(0.0, -1.0, -p), Vec3(0.0, 1.0, -p),
			Vec3(p, 0.0, -1.0), Vec3(p, 0.0, 1.0), Vec3(-p, 0.0, -1.0), Vec3(-p, 0.0, 1.0),
		).map { it.normalize() }
		val faces = listOf(
			intArrayOf(0, 11, 5), intArrayOf(0, 5, 1), intArrayOf(0, 1, 7), intArrayOf(0, 7, 10), intArrayOf(0, 10, 11),
			intArrayOf(1, 5, 9), intArrayOf(5, 11, 4), intArrayOf(11, 10, 2), intArrayOf(10, 7, 6), intArrayOf(7, 1, 8),
			intArrayOf(3, 9, 4), intArrayOf(3, 4, 2), intArrayOf(3, 2, 6), intArrayOf(3, 6, 8), intArrayOf(3, 8, 9),
			intArrayOf(4, 9, 5), intArrayOf(2, 4, 11), intArrayOf(6, 2, 10), intArrayOf(8, 6, 7), intArrayOf(9, 8, 1),
		)
		var tris = faces.map { f -> arrayOf(v[f[0]], v[f[1]], v[f[2]]) }
		repeat(3) {
			tris = tris.flatMap { (a, b, c) ->
				val ab = a.add(b).normalize()
				val bc = b.add(c).normalize()
				val ca = c.add(a).normalize()
				listOf(arrayOf(a, ab, ca), arrayOf(b, bc, ab), arrayOf(c, ca, bc), arrayOf(ab, bc, ca))
			}
		}
		tris
	}

	/** Registered with Immersive Portals (portals saved with it read back as it). */
	fun register() {
		PortalShapeSerialization.addSerializer(PortalShapeSerialization.Serializer("create_relativity:sphere", SpherePortalShape::class.java, { CompoundTag() }, { SpherePortalShape }))
	}
}
