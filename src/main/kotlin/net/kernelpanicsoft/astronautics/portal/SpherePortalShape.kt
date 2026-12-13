package net.kernelpanicsoft.astronautics.portal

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
 * A sphere as an Immersive Portals portal shape, centred on the portal's position, its radius half the portal's width;
 * crossed going in ([outward] false: seen and crossed from outside) or going out ([outward]: from inside), at
 * [passMargin] of its radius beyond it. Three of them ([WORMHOLE], [INWARD], [OUTWARD]):
 * - a wormhole mouth (WormholePortal): seen from outside, the far mouth's surroundings from the camera moved by the
 *   portal's transform (a shift, B − A), clipped at the far mouth's centre square to the view ([clipsFar]: what lies
 *   between the moved camera and the far mouth isn't seen through it); what crosses its [passing radius][passRadius]
 *   heading in is carried across (WormholePortal.crossing);
 * - a star system's boundary (SystemDimensions): in its star's cell a sphere round the star going in, into the system's
 *   dimension; there, the same sphere going out.
 * It stops nothing.
 */
class SpherePortalShape private constructor(
	private val id: String,
	private val passMargin: Double,
	private val outward: Boolean,
	private val clipsFar: Boolean,
	private val cap: Boolean = false,
) : PortalShape {
	private fun radius(state: UnilateralPortalState) = state.width() / 2.0

	override fun isPlanar() = false

	override fun getBoundingBox(state: UnilateralPortalState, shrinkLarge: Boolean, expand: Double): AABB {
		val r = radius(state) + expand
		return AABB(state.position(), state.position()).inflate(r)
	}

	override fun roughDistanceToPortalShape(state: UnilateralPortalState, pos: Vec3): Double = abs(pos.distanceTo(state.position()) - radius(state))

	/**
	 * Where [from] → [to] crosses the sphere at [passMargin] beyond it (in the portal's local frame: its centre at 0), the
	 * way it's crossed: going in (from outside), or, [outward], going out (from inside).
	 */
	override fun raytracePortalShapeByLocalPos(state: UnilateralPortalState, from: Vec3, to: Vec3, leeway: Double): RayTraceResult? {
		val r = radius(state) * (1.0 + passMargin) + leeway
		val d = to.subtract(from)
		val a = d.lengthSqr()
		if (a < 1e-12) return null
		val b = from.dot(d)
		val c = from.lengthSqr() - r * r
		val disc = b * b - a * c
		if (disc < 0.0) return null
		if (outward != (from.lengthSqr() < r * r)) return null
		val t = if (outward) (-b + sqrt(disc)) / a else (-b - sqrt(disc)) / a
		if (t !in 0.0..1.0) return null
		val hit = from.add(d.scale(t))
		return RayTraceResult(t, hit, hit.normalize())
	}

	override fun getOuterClipping(state: UnilateralPortalState): Plane? = null

	override fun getInnerClipping(thisSide: UnilateralPortalState, otherSide: UnilateralPortalState, portal: Portal): Plane? {
		if (!clipsFar) return null
		val camera = viewer ?: return null
		val ahead = thisSide.position().subtract(camera)
		if (ahead.lengthSqr() < 1e-9) return null
		return Plane(otherSide.position(), ahead.normalize())
	}

	override fun getFlipped(): PortalShape = this

	// (A wormhole's twin is a wormhole mouth; a boundary's, the other side's boundary, crossed the other way.)
	override fun getReverse(): PortalShape = if (this === WORMHOLE) this else if (outward) INWARD else OUTWARD

	override fun roughTestVisibility(state: UnilateralPortalState, camera: Vec3, isGlobal: Boolean): Boolean =
		(camera.distanceTo(state.position()) > radius(state)) != outward

	/**
	 * An icosphere round the centre, its faces toward the side it's seen from (outward from outside, inward from inside),
	 * round [centre]: the portal's place relative to the camera (as Immersive Portals passes it).
	 */
	override fun renderViewAreaMesh(centre: Vec3, state: UnilateralPortalState, consumer: TriangleConsumer, isGlobal: Boolean) {
		val c = centre
		val r = radius(state)
		if (cap) return capMesh(c, r, consumer)
		for (t in MESH) {
			val (p, q) = if (outward) t[2] to t[1] else t[1] to t[2]
			consumer.accept(
				c.x + t[0].x * r, c.y + t[0].y * r, c.z + t[0].z * r,
				c.x + p.x * r, c.y + p.y * r, c.z + p.z * r,
				c.x + q.x * r, c.y + q.y * r, c.z + q.z * r,
			)
		}
	}

	/**
	 * A cap of the sphere under the camera (at the origin; the sphere's centre at [c]), seen from outside: rings out to
	 * [CAP_REACH] blocks round the point under it (or its horizon, nearer), fine enough that it sags a fraction of a
	 * block under the sphere (a planet's shell is too big for the whole sphere's mesh: it sags hundreds of blocks).
	 */
	private fun capMesh(c: Vec3, r: Double, consumer: TriangleConsumer) {
		val d = c.scale(-1.0).normalize()
		val h = c.length() - r
		val horizon = if (h > 0.0) Math.acos(r / (r + h)) else 0.0
		val angle = minOf(horizon, CAP_REACH / r).coerceIn(CAP_LEAST / r, Math.PI)
		val e1 = (if (abs(d.y) < 0.9) Vec3(0.0, 1.0, 0.0) else Vec3(1.0, 0.0, 0.0)).cross(d).normalize()
		val e2 = d.cross(e1)
		fun at(ring: Int, k: Int): Vec3 {
			val phi = angle * ring / CAP_RINGS
			val theta = 2.0 * Math.PI * k / CAP_SEGMENTS
			val w = d.scale(Math.cos(phi)).add(e1.scale(Math.sin(phi) * Math.cos(theta))).add(e2.scale(Math.sin(phi) * Math.sin(theta)))
			return c.add(w.scale(r))
		}
		// (Each wound outward: seen from outside.)
		fun tri(a: Vec3, b: Vec3, q: Vec3) {
			val out = b.subtract(a).cross(q.subtract(a)).dot(a.subtract(c)) > 0.0
			val (p1, p2) = if (out) b to q else q to b
			consumer.accept(a.x, a.y, a.z, p1.x, p1.y, p1.z, p2.x, p2.y, p2.z)
		}
		val middle = at(0, 0)
		for (k in 0 until CAP_SEGMENTS) tri(middle, at(1, k), at(1, k + 1))
		for (ring in 1 until CAP_RINGS) for (k in 0 until CAP_SEGMENTS) {
			tri(at(ring, k), at(ring + 1, k), at(ring + 1, k + 1))
			tri(at(ring, k), at(ring + 1, k + 1), at(ring, k + 1))
		}
	}

	override fun canCollideWith(portal: Portal, state: UnilateralPortalState, camera: Vec3, box: AABB) = false

	override fun isLocalBoxInPortalProjection(state: UnilateralPortalState, x0: Double, y0: Double, z0: Double, x1: Double, y1: Double, z1: Double) = true

	override fun getMovementForPushingEntityOutOfPortal(portal: Portal, state: UnilateralPortalState, entity: Entity, attempt: Vec3): Vec3 = Vec3.ZERO

	override fun cloneIfNecessary(): PortalShape = this

	override fun shouldRenderInside(portal: Portal, box: AABB) = true

	companion object {
	/** Where the camera is this frame (the level's own, before any portal view moves it), on the client; null elsewhere. */
	@JvmField
	@Volatile
	var viewer: Vec3? = null

	/**
	 * A wormhole mouth: crossed going in, at a margin out of the throat (the radial part of the metric goes to 0 at the
	 * throat, and anything crawls there, as the lens's light: lens_fields/wormhole.glsl's fieldPortalMargin).
	 */
	@JvmField
	val WORMHOLE = SpherePortalShape("astronautics:sphere", 0.05, outward = false, clipsFar = true)

	/** A star system's boundary in its cell: crossed going in. */
	@JvmField
	val INWARD = SpherePortalShape("astronautics:sphere_in", 0.0, outward = false, clipsFar = false)

	/** A star system's boundary in its own dimension: crossed going out. */
	@JvmField
	val OUTWARD = SpherePortalShape("astronautics:sphere_out", 0.0, outward = true, clipsFar = false)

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

	/**
	 * A planet's shell in its sphere of influence (SurfacePortals): crossed going in, drawn as a cap under the camera
	 * ([capMesh]).
	 */
	@JvmField
	val SHELL = SpherePortalShape("astronautics:sphere_shell", 0.0, outward = false, clipsFar = false, cap = true)

	/** How far round the point under the camera a [cap][capMesh] reaches (blocks): past any render distance. */
	private const val CAP_REACH = 4096.0
	private const val CAP_LEAST = 64.0
	private const val CAP_RINGS = 24
	private const val CAP_SEGMENTS = 64

	private val ALL = listOf(WORMHOLE, INWARD, OUTWARD, SHELL)

	/**
	 * Registered with Immersive Portals (portals saved with one read back as it): one serializer for the class (it keys them
	 * by class), the sphere it is in its tag; a tag without one (saved before there were others) a wormhole's.
	 */
	fun register() {
		PortalShapeSerialization.addSerializer(PortalShapeSerialization.Serializer("astronautics:sphere", SpherePortalShape::class.java,
			{ shape -> CompoundTag().apply { putString("sphere", shape.id) } },
			{ tag -> ALL.firstOrNull { it.id == tag.getString("sphere") } ?: WORMHOLE }))
	}
	}
}
