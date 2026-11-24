package net.kernelpanicsoft.relativity.client

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.kernelpanicsoft.relativity.config.RelativityConfig
import net.kernelpanicsoft.relativity.spacetime.BlackHole
import net.kernelpanicsoft.relativity.spacetime.FieldSource
import net.kernelpanicsoft.relativity.spacetime.SpacetimeField
import net.minecraft.client.Minecraft
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.ClientTickEvent
import org.joml.Vector3d
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * F3 + Z: a block-aligned 3D grid showing the flow of space (the river picture, [SpacetimeField.flow]): faint through
 * the world round the camera (every block corner in its chunk section, every fourth out to [WORLD_REACH]), brighter where
 * space flows, pulls or slows clocks, and a finer lattice round every source (its spacing a power of two of a block).
 * Drawn in [GridFrame]'s frame (the player's, or a clicked source's rest frame, the lattices then riding along with
 * it): each node is moved along the flow as that observer measures it (its velocity relative to them, relativistically:
 * [relative]), round holes inward and twisted by frame dragging, in a warp bubble or tube along its push, along a
 * Krasnikov tube; and a little toward what pulls (round a mass, which has no flow). Coloured by how fast a clock moving
 * with the observer would run there, and drawn contracted along their motion by 1/γ (about the camera). Rebuilt
 * continually near the camera; drawn with the other gizmos (true positions, over the lensed frame).
 */
object SpacetimeGrid {
	@Volatile
	var shown = false
		private set

	@JvmStatic
	fun toggle(): Boolean {
		shown = !shown
		if (!shown) {
			lattices = emptyList()
			job = null
			GridFrame.reset()
		}
		return shown
	}

	/** Cells across each source's lattice (along its longest side). */
	private const val CELLS = 16

	/** Sources this far from the camera (blocks) get no lattice; long ones are cut to it. */
	private const val REACH = 64.0

	/** How far a node moves along the flow and toward a pull, at most (of the spacing). */
	private const val FLOW_SHIFT = 0.45
	private const val PULL_SHIFT = 0.35

	/** Nodes worked out each tick: a rebuild is spread over several, to keep the tick short. */
	private const val NODES_PER_TICK = 4000

	/** How far round the camera the world's coarse grid reaches (blocks). */
	private const val WORLD_REACH = 32

	/** The world's coarse grid's spacing (blocks). */
	private const val WORLD_SPACING = 4

	/** The player's velocity (units of c, game axes) the grid is drawn for: its length contraction. */
	@Volatile
	private var observing = Vector3d()

	/**
	 * Velocity [u] (units of c) as an observer moving at [v] measures it: relativistic velocity subtraction,
	 * u'_∥ = (u_∥ − v) / (1 − u·v), u'_⊥ = u_⊥ / (γ (1 − u·v)).
	 */
	private fun relative(u: Vector3d, v: Vector3d): Vector3d {
		val v2 = v.lengthSquared()
		if (v2 < 1e-18) return u
		val beta2 = minOf(v2, 0.999999)
		val gamma = 1.0 / sqrt(1.0 - beta2)
		val n = Vector3d(v).normalize()
		val along = u.dot(n)
		val denominator = 1.0 - u.dot(v)
		if (kotlin.math.abs(denominator) < 1e-9) return u
		val parallel = Vector3d(n).mul((along - sqrt(v2)) / denominator)
		val perpendicular = Vector3d(u).sub(Vector3d(n).mul(along)).div(gamma * denominator)
		return u.set(parallel).add(perpendicular)
	}

	/**
	 * One source's lattice: [n] nodes a side from [origin] at [spacing], each drawn at [points] (xyz) with clock rate
	 * [rates]; [centre] for the fade toward its edge.
	 */
	private class Lattice(
		val origin: Vector3d, val spacing: Double, val n: IntArray, val centre: Vector3d, val half: Double,
		/** The world's grid: faint, brighter only where something happens; its edges inside [skip] left out. */
		val faint: Boolean = false, val skip: List<AABB> = emptyList(),
		/** Where the frame's origin was when it was built (a source's frame: the lattice rides along with it). */
		val frameAt: Vector3d? = null,
	) {
		val points = DoubleArray(3 * n[0] * n[1] * n[2])
		val rates = DoubleArray(n[0] * n[1] * n[2])
		/** How much is happening at each node (0 flat, 1 strongly): the world grid's brightness. */
		val strength = FloatArray(n[0] * n[1] * n[2])
		fun index(i: Int, j: Int, k: Int) = (i * n[1] + j) * n[2] + k
	}

	/** The lattices drawn, and the rebuild under way (its lattices, and how many nodes are done). */
	@Volatile
	private var lattices: List<Lattice> = emptyList()
	private var job: Pair<List<Lattice>, IntArray>? = null

	/** The box round [source] its lattice covers. */
	private fun regionOf(source: FieldSource): AABB = when (source) {
		is BlackHole -> AABB(source.center, source.center).inflate(max(8.0 * source.schwarzschildRadius, 6.0))
		is FieldSource.Mass -> Vec3(source.center.x(), source.center.y(), source.center.z()).let { AABB(it, it).inflate(max(6.0 * source.softening, 6.0)) }
		is FieldSource.Ellipsoid -> Vec3(source.center.x(), source.center.y(), source.center.z()).let { AABB(it, it).inflate(1.6 * source.axes.maxOf { a -> a.length() }) }
		is FieldSource.Tube -> spineBox(source.spine, source.radius)
		is FieldSource.Krasnikov -> spineBox(source.spine, source.radius)
		is FieldSource.WormholeMouth -> Vec3(source.center.x(), source.center.y(), source.center.z()).let { AABB(it, it).inflate(max(6.0 * source.throat, 6.0)) }
	}

	private fun spineBox(spine: List<org.joml.Vector3dc>, radius: Double): AABB =
		AABB(spine.minOf { it.x() }, spine.minOf { it.y() }, spine.minOf { it.z() }, spine.maxOf { it.x() }, spine.maxOf { it.y() }, spine.maxOf { it.z() })
			.inflate(2.0 * radius)

	fun onClientTick(event: ClientTickEvent.Post) {
		if (!shown) return
		val minecraft = Minecraft.getInstance()
		val level = minecraft.level ?: return
		val player = minecraft.player ?: return
		val current = job ?: start(level, minecraft.gameRenderer.mainCamera.position)?.also { job = it } ?: run {
			lattices = emptyList()
			return
		}
		val (building, done) = current
		val c = RelativityConfig.speedOfLight(level.dimension())
		// The observer: the player, or the source whose frame it is (their motion, in units of c, is taken off the flow).
		GridFrame.tick(level)
		val observer = GridFrame.observerVelocity(player).div(c)
		observing = Vector3d(observer)
		val moving = Vector3d(observer).mul(c)
		val p = Vector3d()
		val flow = Vector3d()
		val pull = Vector3d()
		var budget = NODES_PER_TICK
		while (budget > 0 && done[0] < building.size) {
			val lattice = building[done[0]]
			val count = lattice.rates.size
			while (budget > 0 && done[1] < count) {
				val node = done[1]
				val k = node % lattice.n[2]
				val j = (node / lattice.n[2]) % lattice.n[1]
				val i = node / (lattice.n[1] * lattice.n[2])
				val s = lattice.spacing
				p.set(lattice.origin.x + i * s, lattice.origin.y + j * s, lattice.origin.z + k * s)
				relative(SpacetimeField.flow(level, p, flow), observer)
				val speed = flow.length()
				val shift = Vector3d()
				if (speed > 1e-9) shift.set(flow).mul(s * FLOW_SHIFT * tanh(speed) / speed)
				SpacetimeField.acceleration(level, p, Vector3d(), pull)
				// (The pull a body at rest feels, geometric (1/blocks), across a spacing.)
				val strength = pull.length() / (c * c) * s
				if (strength > 1e-12) shift.add(pull.mul(s * PULL_SHIFT * tanh(20.0 * strength) / pull.length()))
				lattice.points[3 * node] = p.x + shift.x
				lattice.points[3 * node + 1] = p.y + shift.y
				lattice.points[3 * node + 2] = p.z + shift.z
				lattice.rates[node] = SpacetimeField.properTimeRate(level, p, moving)
				lattice.strength[node] = (shift.length() / (s * FLOW_SHIFT) + 4.0 * (1.0 - lattice.rates[node]).coerceAtLeast(0.0)).coerceIn(0.0, 1.0).toFloat()
				done[1]++
				budget--
			}
			if (done[1] >= count) {
				done[0]++
				done[1] = 0
			}
		}
		if (done[0] >= building.size) {
			lattices = building
			job = null
		}
	}

	/**
	 * A rebuild's lattices: the world's round the camera (every block corner in its chunk section, every
	 * [WORLD_SPACING]th out to [WORLD_REACH]), and one round each source near it (cut to [REACH] of it), all on block
	 * corners.
	 */
	private fun start(level: net.minecraft.world.level.Level, camera: Vec3): Pair<List<Lattice>, IntArray>? {
		val near = AABB(camera, camera).inflate(REACH)
		val frameAt = GridFrame.origin()?.let { Vector3d(it) }
		val built = ArrayList<Lattice>()
		val boxes = ArrayList<AABB>()
		for (source in SpacetimeField.sources(level)) {
			val box = regionOf(source).intersect(near).takeIf { it.xsize > 0 && it.ysize > 0 && it.zsize > 0 } ?: continue
			// (Its spacing a power of two of a block, its corners on multiples of it: block-aligned.)
			val size = max(box.xsize, max(box.ysize, box.zsize))
			val s = Math.pow(2.0, kotlin.math.round(kotlin.math.log2(size / CELLS))).coerceIn(0.25, 8.0)
			val lo = Vector3d(kotlin.math.floor(box.minX / s) * s, kotlin.math.floor(box.minY / s) * s, kotlin.math.floor(box.minZ / s) * s)
			val n = intArrayOf(((box.maxX - lo.x) / s).toInt() + 2, ((box.maxY - lo.y) / s).toInt() + 2, ((box.maxZ - lo.z) / s).toInt() + 2)
			val aligned = AABB(lo.x, lo.y, lo.z, lo.x + (n[0] - 1) * s, lo.y + (n[1] - 1) * s, lo.z + (n[2] - 1) * s)
			boxes += aligned
			built += Lattice(lo, s, n, Vector3d(aligned.center.x, aligned.center.y, aligned.center.z), 0.5 * size, frameAt = frameAt)
		}
		// The world's: the camera's chunk section at every block corner, then every fourth corner out to WORLD_REACH.
		val sx = Math.floorDiv(kotlin.math.floor(camera.x).toInt(), 16) * 16
		val sy = Math.floorDiv(kotlin.math.floor(camera.y).toInt(), 16) * 16
		val sz = Math.floorDiv(kotlin.math.floor(camera.z).toInt(), 16) * 16
		val section = AABB(sx.toDouble(), sy.toDouble(), sz.toDouble(), sx + 16.0, sy + 16.0, sz + 16.0)
		val fine = intArrayOf(17, 17, 17)
		built += Lattice(Vector3d(sx.toDouble(), sy.toDouble(), sz.toDouble()), 1.0, fine, Vector3d(section.center.x, section.center.y, section.center.z), 8.0, faint = true, skip = boxes, frameAt = frameAt)
		val w = WORLD_SPACING
		fun snap(v: Double) = Math.floorDiv(kotlin.math.floor(v).toInt(), w) * w
		val cx = snap(camera.x - WORLD_REACH)
		val cy = snap(camera.y - WORLD_REACH)
		val cz = snap(camera.z - WORLD_REACH)
		val count = 2 * WORLD_REACH / w + 2
		built += Lattice(Vector3d(cx.toDouble(), cy.toDouble(), cz.toDouble()), w.toDouble(), intArrayOf(count, count, count),
			Vector3d(camera.x, camera.y, camera.z), WORLD_REACH.toDouble(), faint = true, skip = boxes + section, frameAt = frameAt)
		return built to IntArray(2)
	}

	/** Whether there's anything to draw. */
	val visible: Boolean get() = shown && lattices.isNotEmpty()

	/** This draw's lattice: how far it's carried along with the frame's source since it was built. */
	private val carried = Vector3d()

	/** The grid's lines into [lines], camera-relative at [camera] through [pose]. */
	fun draw(lines: VertexConsumer, pose: PoseStack.Pose, camera: Vec3) {
		val v = observing
		val speed2 = minOf(v.lengthSquared(), 0.999999)
		contraction = if (speed2 > 1e-12) 1.0 - sqrt(1.0 - speed2) else 0.0
		if (contraction > 0.0) direction.set(v).normalize()
		val origin = GridFrame.origin()
		for (lattice in lattices) {
			val n = lattice.n
			val from = lattice.frameAt
			if (from != null && origin != null) carried.set(origin).sub(from) else carried.set(0.0)
			val s = lattice.spacing
			for (i in 0 until n[0]) for (j in 0 until n[1]) for (k in 0 until n[2]) {
				// (The world's grid leaves the finer lattices' boxes to them.)
				if (lattice.skip.isNotEmpty()) {
					val x = lattice.origin.x + (i + 0.5) * s
					val y = lattice.origin.y + (j + 0.5) * s
					val z = lattice.origin.z + (k + 0.5) * s
					if (lattice.skip.any { it.contains(x, y, z) }) continue
				}
				val a = lattice.index(i, j, k)
				if (i + 1 < n[0]) line(lines, pose, lattice, a, lattice.index(i + 1, j, k), camera)
				if (j + 1 < n[1]) line(lines, pose, lattice, a, lattice.index(i, j + 1, k), camera)
				if (k + 1 < n[2]) line(lines, pose, lattice, a, lattice.index(i, j, k + 1), camera)
			}
		}
	}

	/** This draw's length contraction: 1 − 1/γ along [direction] (0 at rest). */
	private var contraction = 0.0
	private val direction = Vector3d()
	private val placed = Vector3d()

	/** Node [node] relative to [camera], contracted along the player's motion. */
	private fun place(lattice: Lattice, node: Int, camera: Vec3): Vector3d {
		val pts = lattice.points
		placed.set(pts[3 * node] + carried.x - camera.x, pts[3 * node + 1] + carried.y - camera.y, pts[3 * node + 2] + carried.z - camera.z)
		if (contraction > 0.0) {
			val along = contraction * placed.dot(direction)
			placed.sub(direction.x * along, direction.y * along, direction.z * along)
		}
		return placed
	}

	private fun line(lines: VertexConsumer, pose: PoseStack.Pose, lattice: Lattice, a: Int, b: Int, camera: Vec3) {
		val pa = place(lattice, a, camera)
		val ax = pa.x.toFloat()
		val ay = pa.y.toFloat()
		val az = pa.z.toFloat()
		val pb = place(lattice, b, camera)
		val bx = pb.x.toFloat()
		val by = pb.y.toFloat()
		val bz = pb.z.toFloat()
		val nx = bx - ax
		val ny = by - ay
		val nz = bz - az
		val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
		lines.addVertex(pose, ax, ay, az).setColor(color(lattice, a)).setNormal(pose, nx / len, ny / len, nz / len)
		lines.addVertex(pose, bx, by, bz).setColor(color(lattice, b)).setNormal(pose, nx / len, ny / len, nz / len)
	}

	/** Green where clocks run at world time, through yellow to red where they stop; fading toward the lattice's edge. */
	private fun color(lattice: Lattice, node: Int): Int {
		val t = sqrt(1.0 - lattice.rates[node].coerceIn(0.0, 1.0))
		val r = if (t < 0.5) (60 + 390 * t).toInt() else 255
		val g = if (t < 0.5) 255 else (255 - 430 * (t - 0.5)).toInt()
		val b = (90 * (1 - t)).toInt()
		val pts = lattice.points
		val dx = pts[3 * node] - lattice.centre.x
		val dy = pts[3 * node + 1] - lattice.centre.y
		val dz = pts[3 * node + 2] - lattice.centre.z
		val edge = (sqrt(dx * dx + dy * dy + dz * dz) / (lattice.half * sqrt(3.0))).coerceIn(0.0, 1.0)
		// (The world's grid faint, brighter only where something happens; a source's fading toward its edge.)
		val alpha = if (lattice.faint) (28 + 150 * lattice.strength[node] * (1.0 - 0.5 * edge)).toInt()
			else (255 * (1.0 - 0.6 * edge)).toInt()
		return (alpha shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b
	}
}
