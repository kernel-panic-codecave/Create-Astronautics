package net.kernelpanicsoft.relativity.throat

import net.kernelpanicsoft.relativity.physics.wormhole.Throat
import net.kernelpanicsoft.relativity.world.StitchedSquare
import net.minecraft.world.phys.Vec3
import org.joml.Quaterniond
import org.joml.Vector3d
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * A wormhole's throat laid out in its own dimension ([Throats]): a slab between two square planes, mouth A's at y = 0
 * and mouth B's at y = [length] (2H, the throat's proper length mouth to mouth), each [side] across (2√π R: the area of
 * a mouth's sphere), centred on the y axis. Height is distance along the throat, l = y − H. A place across the slab is a
 * direction round the throat: the mouth's sphere laid on the square by the octahedral map, whose edges fold at their
 * midpoints (the pillowcase sphere): what goes out over an edge comes back in through the same edge, mirrored about its
 * midpoint and turned round ([edges]: a half turn about the upright line through the edge's middle, so things stay
 * upright and only face about).
 *
 * Going in at mouth A at direction ω from its centre puts a thing on A's plane at the place of −ω (so a straight run
 * comes out of B's far side, B − R ω, as straight on through the wormhole should); at B at direction u, on B's plane at
 * u. Its motion: along the throat, its part toward the mouth's centre; across it, its part along the sphere carried by
 * the map's differential, kept its speed. The axes are chosen so handedness is kept both ways. Motion across the slab
 * is warped ([warp]) so turning round the throat takes what it would in the throat itself: a step across scaled by
 * R / r(l) (1 at the mouths, where the planes are the spheres' size).
 */
class ThroatSpace(val throat: Throat) {
	/** The mouths' radius R. */
	val mouth: Double = throat.mouth

	/** The planes' distance apart: the throat's length mouth to mouth, 2H. */
	val length: Double = 2.0 * throat.halfLength

	/** A plane's side: 2√π R, the area of a mouth's sphere. */
	val side: Double = 2.0 * sqrt(PI) * mouth

	private val half = side / 2.0

	/** The planes' edges, folded: the pillowcase sphere (what goes out over one comes back in, turned half round). */
	val edges = StitchedSquare(0.0, 0.0, half, StitchedSquare.Stitch.FOLD)

	/** Where a thing is and how it moves: in a mouth's level (from its centre) or in the throat's. */
	data class State(val position: Vec3, val velocity: Vec3)

	/** Which mouth a thing in the throat has come out of, and where it is from that mouth's centre. */
	data class Exit(val side: Side, val state: State)

	enum class Side { A, B }

	/**
	 * Into the throat through mouth [side]: [at] from that mouth's centre (within R: it's crossed its sphere) moving at
	 * [velocity]; where it is in the throat's level, and how it moves there. Also used for directions (a look): pass
	 * [at] and the direction as [velocity].
	 */
	fun enter(side: Side, at: Vec3, velocity: Vec3): State {
		val r = at.length().coerceIn(1e-6, mouth)
		val omega = unit(at)
		val radial = velocity.dot(omega)
		val across = velocity.subtract(omega.scale(radial))
		return when (side) {
			Side.A -> {
				val d = omega.scale(-1.0)
				val p = place(d)
				val t = carry(d, across.scale(-1.0))
				State(Vec3(p.x, mouth - r, p.z), Vec3(t.x, -radial, t.z))
			}
			Side.B -> {
				val p = place(omega)
				val t = carry(omega, across)
				State(Vec3(p.x, length - (mouth - r), p.z), Vec3(t.x, radial, t.z))
			}
		}
	}

	/**
	 * Out of the throat, if [at] (in the throat's level) is past either plane: which mouth, and where from its centre
	 * (just outside its sphere, as far out as it went past) and how it moves; null while it's between them.
	 */
	fun leave(at: Vec3, velocity: Vec3): Exit? {
		val past = when {
			at.y < 0.0 -> -at.y
			at.y > length -> at.y - length
			else -> return null
		}
		val d = direction(at.x, at.z)
		val across = uncarry(at.x, at.z, Vec3(velocity.x, 0.0, velocity.z))
		return if (at.y < 0.0) {
			val omega = d.scale(-1.0)
			Exit(Side.A, State(omega.scale(mouth + past), omega.scale(-velocity.y).add(across.scale(-1.0))))
		} else {
			Exit(Side.B, State(d.scale(mouth + past), d.scale(velocity.y).add(across)))
		}
	}

	/** How far along the throat [at] (in the throat's level) is: l, −H at A's plane to +H at B's. */
	fun along(at: Vec3): Double = (at.y - throat.halfLength).coerceIn(-throat.halfLength, throat.halfLength)

	/** The throat's radius r(l) at [at]. */
	fun radiusAt(at: Vec3): Double = throat.r(along(at))

	/** The direction round the throat at [at] (in the throat's level), as B's level has them (A's: −that). */
	fun around(at: Vec3): Vec3 = direction(at.x.coerceIn(-half, half), at.z.coerceIn(-half, half))

	/** Where direction [n] round the throat lies on a plane (x, z; y 0): [around] undone. */
	fun placeOf(n: Vec3): Vec3 = place(n)

	/**
	 * The turn from the throat as it is at direction [n] round it (B's level's axes: along it toward B is n, round it
	 * n's tangents) to the slab's (along it +y, round it x and z): a smooth one, but for [n] at [SINGULAR], an oblique
	 * direction (no field of tangents on a sphere is smooth everywhere). A player's own axes are held against the
	 * throat itself (PlayerOrientation), not the slab, whose directions round it are stretched (most of all at its
	 * corners and its edges' middles): this is only how the slab sees them.
	 */
	fun chart(n: Vec3): Quaterniond {
		val m = PRE.transform(Vector3d(n.x, n.y, n.z))
		return Quaterniond().rotationTo(m, Vector3d(0.0, 1.0, 0.0)).mul(PRE)
	}

	/**
	 * Seen from in the throat at [at] (stylized_lens.fsh's throatLook): the direction round it, and where the slab's
	 * +x and +z lead round it there ([chart] undone).
	 */
	fun frame(at: Vec3): Triple<Vec3, Vec3, Vec3> {
		val n = around(at)
		val back = chart(n).conjugate()
		fun of(x: Double, z: Double) = back.transform(Vector3d(x, 0.0, z)).let { Vec3(it.x, it.y, it.z) }
		return Triple(n, of(1.0, 0.0), of(0.0, 1.0))
	}

	/** [step] (a displacement at [at]) warped: its part across the slab scaled by R / r(l); along it, as it is. */
	fun warp(at: Vec3, step: Vec3): Vec3 {
		val k = mouth / radiusAt(at)
		return Vec3(step.x * k, step.y, step.z * k)
	}

	/** Where direction [d] lies on a plane (x, z; y unused): the octahedral map's (u, v) as (z, x), scaled to [half]. */
	private fun place(d: Vec3): Vec3 {
		val n = abs(d.x) + abs(d.y) + abs(d.z)
		val px = d.x / n
		val py = d.y / n
		val pz = d.z / n
		val u: Double
		val v: Double
		if (pz >= 0.0) { u = px; v = py } else { u = (1.0 - abs(py)) * signum(px); v = (1.0 - abs(px)) * signum(py) }
		return Vec3(v * half, 0.0, u * half)
	}

	/** The direction at plane place [x], [z]: [place] undone. */
	private fun direction(x: Double, z: Double): Vec3 {
		val u = (z / half).coerceIn(-1.0, 1.0)
		val v = (x / half).coerceIn(-1.0, 1.0)
		val w = 1.0 - abs(u) - abs(v)
		val dx: Double
		val dy: Double
		if (w >= 0.0) { dx = u; dy = v } else { dx = (1.0 - abs(v)) * signum(u); dy = (1.0 - abs(u)) * signum(v) }
		return unit(Vec3(dx, dy, w))
	}

	/** [t] (along the sphere at [d]) carried onto the plane by the map's differential, its length kept. */
	private fun carry(d: Vec3, t: Vec3): Vec3 {
		val speed = t.length()
		if (speed < 1e-12) return Vec3.ZERO
		val e = 1e-5
		val from = place(d)
		val to = place(unit(d.add(t.scale(e / speed))))
		val step = Vec3(to.x - from.x, 0.0, to.z - from.z)
		// (Across a fold the step jumps the plane: then it's taken the other way, from the far side.)
		val back = place(unit(d.subtract(t.scale(e / speed))))
		val stepBack = Vec3(from.x - back.x, 0.0, from.z - back.z)
		val chosen = if (step.length() <= stepBack.length()) step else stepBack
		return if (chosen.length() < 1e-15) Vec3.ZERO else chosen.scale(speed / chosen.length())
	}

	/** [t] (across the plane at [x], [z]) carried onto the sphere by the map's inverse differential, its length kept. */
	private fun uncarry(x: Double, z: Double, t: Vec3): Vec3 {
		val speed = t.length()
		if (speed < 1e-12) return Vec3.ZERO
		val e = 1e-5 * half
		val from = direction(x, z)
		val to = direction(x + t.x * e / speed, z + t.z * e / speed)
		val back = direction(x - t.x * e / speed, z - t.z * e / speed)
		val step = to.subtract(from)
		val stepBack = from.subtract(back)
		val chosen = if (step.length() <= stepBack.length()) step else stepBack
		val along = chosen.subtract(from.scale(chosen.dot(from)))
		return if (along.length() < 1e-15) Vec3.ZERO else along.scale(speed / along.length())
	}

	companion object {
		/** Where [chart] isn't smooth: an oblique direction, seldom gone through straight. */
		val SINGULAR: Vec3 = Vec3(0.37, -0.53, 0.76).normalize()

		private val PRE: Quaterniond = Quaterniond().rotationTo(Vector3d(SINGULAR.x, SINGULAR.y, SINGULAR.z), Vector3d(0.0, -1.0, 0.0))
	}

	private fun unit(v: Vec3): Vec3 = v.length().let { if (it < 1e-12) Vec3(0.0, 1.0, 0.0) else v.scale(1.0 / it) }

	private fun signum(x: Double): Double = if (x >= 0.0) 1.0 else -1.0
}
