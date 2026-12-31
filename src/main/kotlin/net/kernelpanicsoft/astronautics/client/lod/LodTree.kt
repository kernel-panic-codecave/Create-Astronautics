package net.kernelpanicsoft.astronautics.client.lod

import net.kernelpanicsoft.astronautics.lod.LodFormat
import net.minecraft.client.Minecraft
import org.joml.FrustumIntersection
import org.joml.Matrix4f
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** A voxel section's name: its level, its place in sections of its level, the level (dimension) it's of. */
data class LodKey(val dimension: String, val level: Int, val x: Int, val y: Int, val z: Int) {
	val id: Long get() = LodFormat.sectionId(level, x, y, z)
	val span: Int get() = LodFormat.SIZE shl level
	fun parent() = LodKey(dimension, level + 1, x shr 1, y shr 1, z shr 1)
	fun child(slot: Int) = LodKey(dimension, level - 1, 2 * x + (slot and 1), 2 * y + ((slot shr 2) and 1), 2 * z + ((slot shr 1) and 1))
}

/**
 * A level's voxel LOD as a tree of sections, chosen each frame Voxy's way (its design, our own code): roots the [top]
 * level's sections (its planet's cap: [capFor]) in a ring round the camera as far as it sees (moved as the camera goes
 * [RECENTRE] blocks, or sees further or nearer by a section), none coarser however far; a
 * section split into its children (those its child mask says are something) once it's more than [SPLIT] pixels across
 * on screen; children asked for together and swapped in together only once every one's meshed, the parent drawn till
 * then; out of view or too far, skipped; meshes made off the render thread from the sections ([Source]), and made again
 * as they change. Past the GPU's budget, subtrees not seen lately folded back into their parents.
 *
 * Walked on the GPU where it can be ([walk]: the tree mirrored there, a node eight ints, children in runs side by side),
 * else on the CPU (the fallback).
 */
class LodTree(private val dimension: String, val top: Int, private val gpu: LodGpu, private val source: Source, private val workers: ExecutorService,
		private val walk: LodGpuWalk?) {
	/**
	 * Where sections come from: their voxels and child masks ([Got.NONE] if there's none, [Got.WAITING] if it's to come:
	 * asked again later), how blocks hide.
	 */
	interface Source {
		/** [key]'s section; [ask]ing for what it's made of if it isn't here (else [Got.WAITING] without asking). */
		fun section(key: LodKey, ask: Boolean = true): Got
		fun kind(dimension: String, block: Int): LodMesher.Kind
		/** Whether what there's none of is open air, the ground beside it cut down to its foot (else it isn't known, and nothing's walled off by it). */
		val cut: Boolean get() = false
	}

	/** A section from its source: its voxels and child mask, and whether any of it's been seen (not only made); or none; or not yet. */
	class Got(val voxels: LongArray?, val mask: Int, val waiting: Boolean = false, val seen: Boolean = false) {
		companion object {
			val NONE = Got(null, 0)
			val WAITING = Got(null, 0, true)
		}
	}

	private class Placed(val span: LodGpu.Span, val slot: Int, val counts: IntArray)

	private inner class Node(val key: LodKey, val id: Int) {
		var mesh: Placed? = null
		var meshed = false
		var childMask = 0
		var children: List<Node>? = null
		var meshing = false
		var asking = false
		/** Whether any of its children changed while they were being made. */
		var touched = false
		var stale = false
		/** Whether any of it's been seen (split at [SPLIT]; one only made from the generator at [SPLIT_MADE]). */
		var known = false
		var seen = 0L
		/** Whether it's been let go of (what's being made for it isn't wanted). */
		@Volatile var gone = false
	}

	/** A section meshed: its quads (null if there's no section) and child mask; or not yet ([waiting]). */
	private class Built(val key: LodKey, val mesh: LodMesher.Mesh?, val childMask: Int, val waiting: Boolean = false, val seen: Boolean = false)

	private val nodes = HashMap<LodKey, Node>()
	private val byId = HashMap<Int, Node>()
	private val roots = HashMap<LodKey, Node>()
	private val level0 = HashSet<Node>()
	private val stale = HashSet<Node>()
	/** Nodes waiting on their sections (their mesh, or their children's), and the frame they're asked again. */
	private val retryMesh = HashMap<Node, Long>()
	private val retryChildren = HashMap<Node, Long>()
	private val meshesIn = ConcurrentLinkedQueue<Built>()
	private val childrenIn = ConcurrentLinkedQueue<Pair<LodKey, List<Built>>>()
	private val changes = ConcurrentLinkedQueue<LodKey>()
	private var centre: Pair<Double, Double>? = null
	private var frame = 0L
	/** Runs of quads to draw (each its first and how many), those that meet joined: the CPU's walk's, opaque and translucent. */
	private class Runs {
		var firsts = IntArray(1024)
		var sizes = IntArray(1024)
		var count = 0
		fun add(first: Int, n: Int) {
			if (count > 0 && firsts[count - 1] + sizes[count - 1] == first) { sizes[count - 1] += n; return }
			if (count == firsts.size) { firsts = firsts.copyOf(count * 2); sizes = sizes.copyOf(count * 2) }
			firsts[count] = first; sizes[count] = n; count++
		}
	}
	private val opaque = Runs()
	private val clear = Runs()

	/** The GPU's copy: the nodes (eight ints each), the roots' ids; node ids handed out (runs of 1 to 8, freed to their own lists). */
	private val nodeTable = GpuTable(8)
	private val rootTable = GpuTable(1)
	private var nextId = 0
	private val freeIds = Array(9) { ArrayDeque<Int>() }

	/** Sections drawn last frame (for tests), and by level (the CPU's walk); nodes in the tree, and asks out. */
	var drawn = 0
		private set
	val drawnByLevel = IntArray(TOP + 1)
	val size: Int get() = nodes.size
	private val asking = AtomicInteger()
	val asksOut: Int get() = asking.get()
	/** Quads on the GPU (for tests). */
	val quads: Int get() = gpu.used
	/** Nodes waiting on what they're made of (their tiles), to be asked again. */
	val waiting: Int get() = retryMesh.size + retryChildren.size

	/**
	 * What the tree has over block ([x], [y], [z]), level by level from the top (for tests): each node there, meshed or
	 * not, its quads, child mask, children, whether it's seen, asking or waiting.
	 */
	fun describe(x: Int, y: Int, z: Int): String {
		// (On the GPU's walk: when it last reached each node, and what it listed to draw, read back.)
		val walk = walk
		val reached = walk?.lastSeen(nextId)
		val listed = walk?.listedSlots()?.toHashSet()
		return (top downTo 0).joinToString("; ") { level ->
			val key = LodKey(dimension, level, x shr (5 + level), y shr (5 + level), z shr (5 + level))
			val n = nodes[key] ?: return@joinToString "$level: none"
			val gpu = if (reached == null || listed == null) "" else
				" reached ${if (n.id < reached.size) frame - reached[n.id].toLong() else -1} ago${if (n.mesh?.let { it.slot in listed } == true) " listed" else ""}"
			"$level: ${if (n.meshed) "meshed" else "not meshed"} ${n.mesh?.span?.room ?: 0}q mask ${Integer.toBinaryString(n.childMask)} " +
				"children ${n.children?.size ?: "-"}${if (n.known) " seen" else ""}${if (n.asking) " asking" else ""}${if (n in retryMesh || n in retryChildren) " waiting" else ""}" +
				if (walk == null) " seenAt ${frame - n.seen}" else gpu
		}
	}

	/** [key] changed (any thread): it and its neighbours meshed again. */
	fun changed(key: LodKey) { changes += key }

	/**
	 * What's come taken in, and the roots kept round the camera ([view]) as far as it sees ([reach]); [minY], [maxY] the
	 * level's. Before [draw], or alone (nothing drawn yet: [covered]).
	 */
	fun prepare(view: LodGpu.View, minY: Int, maxY: Int, reach: Double) {
		frame++
		this.reach = reach
		applyChanges()
		retry()
		take()
		recentre(view.cx, view.cz, minY, maxY)
	}

	/** Whether every root in sight round the planet ([view]'s a sphere) is meshed: all of it can be drawn, if only coarsely. */
	fun covered(view: LodGpu.View): Boolean = roots.isNotEmpty() && roots.values.all { it.meshed || around(it.key, view, view.round!!, null) < 0.0 }

	/**
	 * How far [key]'s section's nearest ground is from the camera, laid on the sphere (traverse.comp's own reckoning);
	 * less than nothing if it's past the horizon or out of [frustum].
	 */
	private fun around(key: LodKey, view: LodGpu.View, round: LodGpu.Round, frustum: FrustumIntersection?): Double {
		val span = key.span.toDouble()
		val side = 0.5 * span
		val radius = view.radius.toDouble()
		val lambda = (key.x * span + side - view.cx) / radius
		val phi = -(key.z * span + side - view.cz) / radius
		val spread = side / radius
		view.globe?.let { return onGlobe(key, view, it, round, frustum) }
		if (abs(phi) - spread > PI / 2 || abs(lambda) - spread > PI) return -1.0
		val up = cos(phi) * cos(lambda)
		if (acos(up.coerceIn(-1.0, 1.0)) > round.horizon + sqrt(2.0) * spread) return -1.0
		val low = max(key.y * span, round.bottom.toDouble())
		val high = max(minOf((key.y + 1) * span, round.top.toDouble()), low)
		val r = radius + 0.5 * (low + high) - view.sea
		val x = r * cos(phi) * sin(lambda); val y = r * up - (radius + view.cy - view.sea); val z = -r * sin(phi)
		val ball = sqrt(2.0) * side + 0.5 * (high - low) + span / 16.0
		if (frustum != null && !frustum.testSphere(x.toFloat(), y.toFloat(), z.toFloat(), ball.toFloat())) return -1.0
		return max(sqrt(x * x + y * y + z * z) - ball, max(view.cy - round.top, 1.0))
	}

	/** [around] where the ground's a map of its globe ([globe]). */
	private fun onGlobe(key: LodKey, view: LodGpu.View, globe: LodGpu.OnGlobe, round: LodGpu.Round, frustum: FrustumIntersection?): Double {
		val span = key.span.toDouble()
		val side = 0.5 * span
		val radius = view.radius.toDouble()
		val dx = key.x * span + side - view.cx; val dz = key.z * span + side - view.cz
		if (globe.elsewhere(dx, dz, side)) return -1.0
		val off = DoubleArray(3).also { globe.laid(dx, dz, radius, it) }
		val c = DoubleArray(3)
		var across = 0.0
		for (i in -1..1 step 2) for (j in -1..1 step 2) {
			globe.laid(dx + i * side, dz + j * side, radius, c)
			across = max(across, sqrt((0..2).sumOf { (c[it] - off[it]) * (c[it] - off[it]) }))
		}
		across *= 1.25
		if (acos((1.0 + off[1]).coerceIn(-1.0, 1.0)) > round.horizon + 1.1 * across) return -1.0
		val low = max(key.y * span, round.bottom.toDouble())
		val high = max(minOf((key.y + 1) * span, round.top.toDouble()), low)
		val r = radius + 0.5 * (low + high) - view.sea
		val x = r * off[0]; val y = r * off[1] + 0.5 * (low + high) - view.cy; val z = r * off[2]
		val ball = r * across + 0.5 * (high - low) + span / 16.0
		if (frustum != null && !frustum.testSphere(x.toFloat(), y.toFloat(), z.toFloat(), ball.toFloat())) return -1.0
		// (By a folded map's corners it's much less wide on the globe than on the map: split by how wide it's seen, so as if so much farther.)
		return max(sqrt(x * x + y * y + z * z) - ball, max(view.cy - round.top, 1.0)) * max(1.0, span / max(1.1313708 * r * across, 1.0e-3))
	}

	/**
	 * Chooses, and draws what's opaque ([drawTranslucent] the rest), round the camera ([view]: its place; [focal] pixels a
	 * unit at a distance of one). (Where the game's drawing its own chunks, the shader leaves them be: LodGpu's chunk mask.)
	 */
	fun draw(view: LodGpu.View, focal: Double) {
		val walk = walk
		if (walk != null) {
			walk.frame(nodeTable, nextId, rootTable, roots.size, frame, view, focal.toFloat(), SPLIT.toFloat(), SPLIT_MADE.toFloat(), standIn(view).toFloat(), this.reach.toFloat(), top + 1) { id ->
				val n = byId[id] ?: return@frame
				if (n.children == null && n.childMask != 0) askChildren(n)
				write(n)
			}
			drawn = walk.listed
		} else walkCpu(view, focal)
		if (frame % 60 == 0L && gpu.used > BUDGET) fold()
	}

	/**
	 * What's translucent of what [draw] chose this frame drawn for [view], over all that's opaque: a pass of its own, so
	 * whatever's to come between them (a shader pack's own passes) can.
	 */
	fun drawTranslucent(view: LodGpu.View) {
		val walk = walk
		if (walk != null) { walk.drawTranslucent(view); return }
		if (clear.count > 0) gpu.translucent(view) { gpu.drawRuns(clear.firsts, clear.sizes, clear.count) }
	}

	/**
	 * What [draw] chose this frame (what's opaque of it) drawn again for [view] (another view of the same frame, as
	 * through a portal): nothing chosen, asked for or moved.
	 */
	fun redraw(view: LodGpu.View) {
		val walk = walk
		if (walk != null) { walk.redraw(view); return }
		gpu.begin(view)
		gpu.drawRuns(opaque.firsts, opaque.sizes, opaque.count)
		gpu.end()
	}

	/** How far across the ground sections are drawn: the horizon's (and peaks past it), within the roots' ring. */
	private var reach = 0.0

	/** Those waiting on their sections asked again, once it's time. */
	private fun retry() {
		if (retryMesh.isNotEmpty()) {
			val due = retryMesh.filterValues { it <= frame }.keys
			for (n in due) { retryMesh.remove(n); if (n.key in nodes) ask(n) }
		}
		if (retryChildren.isNotEmpty()) {
			val due = retryChildren.filterValues { it <= frame }.keys
			for (n in due) { retryChildren.remove(n); if (n.key in nodes) { n.asking = false; write(n) } }
		}
	}

	/** The CPU's walk (the fallback): the nodes to draw chosen here, their facing buckets drawn in runs. */
	private fun walkCpu(view: LodGpu.View, focal: Double) {
		val frustum = FrustumIntersection(Matrix4f(view.projection).mul(view.modelView))
		opaque.count = 0
		clear.count = 0
		drawn = 0
		drawnByLevel.fill(0)
		val stack = ArrayDeque<Node>(roots.values)
		while (stack.isNotEmpty()) {
			val node = stack.removeLast()
			val key = node.key
			if (!node.meshed) continue
			node.seen = frame
			val span = key.span.toDouble()
			val x0 = key.x * span - view.cx; val y0 = key.y * span - view.cy; val z0 = key.z * span - view.cz
			val dx = max(0.0, max(x0, -(x0 + span))); val dy = max(0.0, max(y0, -(y0 + span))); val dz = max(0.0, max(z0, -(z0 + span)))
			val round = view.round
			if (round == null && dx * dx + dz * dz > reach * reach) continue
			var d = sqrt(dx * dx + dy * dy + dz * dz)
			// (Its box in view, let down by how far the sphere's curved away at its far side.)
			val far = sqrt((dx + span) * (dx + span) + (dz + span) * (dz + span))
			val sag = far * far / (2.0 * view.radius)
			if (round != null) { d = around(key, view, round, frustum); if (d < 0.0) continue }
			else if (!frustum.testAab(x0.toFloat(), (y0 - sag).toFloat(), z0.toFloat(), (x0 + span).toFloat(), (y0 + span).toFloat(), (z0 + span).toFloat())) continue
			val split = if (node.known) SPLIT else SPLIT_MADE
			if (key.level > 0 && span * focal > split * max(d, 1e-3)) {
				val children = node.children
				if (children != null) { stack.addAll(children); continue }
				if (node.childMask != 0) askChildren(node)
				// (Standing in for its children while they come only if its voxels aren't too big on screen.)
				if (span / LodFormat.SIZE * focal > standIn(view) * max(d, 1e-3)) continue
			}
			emit(node, view.bx.toLong(), view.by.toLong(), view.bz.toLong(), view.globe != null)
		}
		gpu.begin(view)
		gpu.drawRuns(opaque.firsts, opaque.sizes, opaque.count)
		gpu.end()
	}

	/** [node]'s buckets that can face the camera (at its section's place against the camera's at its level; [allSides], every side: on a globe, turned past its folds) to be drawn. */
	private fun emit(node: Node, bx: Long, by: Long, bz: Long, allSides: Boolean) {
		val m = node.mesh ?: return
		val key = node.key
		val shift = 5 + key.level
		val rx = key.x - (bx shr shift); val ry = key.y - (by shr shift); val rz = key.z - (bz shr shift)
		var at = m.span.first
		for (bucket in 0 until 8) {
			val n = m.counts[bucket]
			val facing = when (bucket) {
				2 -> ry >= 0; 3 -> ry <= 0; 4 -> allSides || rz >= 0; 5 -> allSides || rz <= 0; 6 -> allSides || rx >= 0; 7 -> allSides || rx <= 0
				else -> true
			}
			if (n > 0 && facing) (if (bucket == 0) clear else opaque).add(at, n)
			at += n
		}
		drawn++
		drawnByLevel[key.level]++
	}

	/**
	 * The roots: the [top] level's sections in a ring round the camera out past what it sees ([reach], and a section
	 * more), as it's moved far enough or sees a section further or nearer.
	 */
	private fun recentre(cx: Double, cz: Double, minY: Int, maxY: Int) {
		val span = LodFormat.SIZE.toLong() shl top
		val ring = ceil(reach / span).toInt() + 1
		val c = centre
		// (Within the section more there is of them: a low cap's are small.)
		val far = minOf(RECENTRE, span.toDouble())
		if (c != null && ring == ringLast && (c.first - cx) * (c.first - cx) + (c.second - cz) * (c.second - cz) < far * far) return
		centre = cx to cz
		ringLast = ring
		val sx = floor(cx / span).toInt(); val sz = floor(cz / span).toInt()
		val wanted = HashSet<LodKey>()
		for (x in sx - ring..sx + ring) for (z in sz - ring..sz + ring) {
			if ((x - sx) * (x - sx) + (z - sz) * (z - sz) > ring * ring) continue
			for (y in minY.toLong().floorDiv(span)..(maxY - 1L).floorDiv(span)) wanted += LodKey(dimension, top, x, y.toInt(), z)
		}
		for (key in roots.keys - wanted) roots.remove(key)?.let { drop(it); freeRun(it.id, 1) }
		for (key in wanted) if (key !in roots) {
			val n = newNode(key, takeRun(1))
			roots[key] = n
			ask(n)
		}
		for ((i, n) in roots.values.withIndex()) rootTable[i, 0] = n.id
	}

	private fun newNode(key: LodKey, id: Int): Node {
		val n = Node(key, id)
		nodes[key] = n
		byId[id] = n
		if (key.level == 0) level0 += n
		write(n)
		return n
	}

	/** [node] as the GPU's to see it. */
	private fun write(n: Node) {
		val k = n.key
		nodeTable[n.id, 0] = k.x; nodeTable[n.id, 1] = k.y; nodeTable[n.id, 2] = k.z
		nodeTable[n.id, 3] = k.level or ((if (n.asking) 1 else 0) or (if (n.known) 4 else 0) shl 8)
		nodeTable[n.id, 4] = n.mesh?.slot ?: -1
		val c = n.children
		nodeTable[n.id, 5] = if (c.isNullOrEmpty()) -1 else c[0].id
		nodeTable[n.id, 6] = c?.size ?: 0
		nodeTable[n.id, 7] = n.childMask
	}

	/** A run of [n] node ids side by side. */
	private fun takeRun(n: Int): Int = freeIds[n].removeFirstOrNull() ?: nextId.also { nextId += n; nodeTable.ensure(nextId) }

	private fun freeRun(first: Int, n: Int) { if (n > 0) freeIds[n].addLast(first) }

	/** [node]'s mesh made (again), off the thread. */
	private fun ask(node: Node) {
		if (node.meshing) return
		node.meshing = true
		node.stale = false
		val key = node.key
		asking.incrementAndGet()
		// (Not if it's been let go of since: from where the camera was, there may be thousands before what's by it now.)
		workers.execute { try { if (!node.gone) meshesIn += build(key) } finally { asking.decrementAndGet() } }
	}

	/** [node]'s children made, off the thread, to come in together. */
	private fun askChildren(node: Node) {
		if (node.asking) return
		node.asking = true
		val key = node.key
		val mask = node.childMask
		val slots = (0 until 8).filter { mask and (1 shl it) != 0 }
		val results = arrayOfNulls<Built>(slots.size)
		val left = AtomicInteger(slots.size)
		asking.addAndGet(slots.size)
		for ((i, slot) in slots.withIndex()) workers.execute {
			try { if (!node.gone) results[i] = build(key.child(slot)) } finally { asking.decrementAndGet() }
			if (left.decrementAndGet() == 0 && results.all { it != null }) childrenIn += key to results.map { it!! }
		}
	}

	private fun build(key: LodKey): Built {
		val got = source.section(key)
		if (got.waiting) return Built(key, null, 0, waiting = true)
		val voxels = got.voxels ?: return Built(key, null, 0)
		// (Each neighbour's slice against it; one that isn't there, its own edge's (nothing's walled off where it's not
		// known). Round its sides, a skirt besides: where its edge's voxel is its column's top (air over it), its side's face
		// made whatever's past it (lit as the air over it, dark in a cave), so where a neighbour's drawn finer or coarser (its ground lower or higher) there's no
		// gap between them, and nothing's walled off below the ground. The same for a sea's floor (seen through it), lit as
		// it is under there, and some voxels further down ([FLOOR_SKIRT]): it's steeper than land, and nothing's past it but sky. Not a clear fluid's: its surface is at one height at every level, and its side would be seen
		// through the water beside it.)
		val besides = arrayOfNulls<IntArray>(4)
		val sloped = key.level >= LodMesher.SLOPED
		val highs = arrayOfNulls<IntArray>(4)
		val borders = Array(6) { f ->
			val there = border(key, f)
			if (f >= 2 && there != null) besides[f - 2] = topBiomes(there)
			if (f >= 2 && there != null && sloped) highs[f - 2] = topHeights(there)
			val past = there ?: if (source.cut && f > 0) LongArray(LodFormat.SIZE * LodFormat.SIZE) { LodFormat.OPEN_AIR } else slice(voxels, f, own = true)
			if (f >= 2) {
				val edge = slice(voxels, f, own = true)
				val n = LodFormat.SIZE
				for (b in 0 until n - 1) for (a in 0 until n) {
					val i = b * n + a
					val over = LodFormat.block(edge[i + n])
					if (LodFormat.block(edge[i]) == 0) continue
					val kind = source.kind(dimension, LodFormat.block(edge[i]))
					if (over == 0) { if (kind != LodMesher.Kind.CLEAR_FLUID && LodFormat.block(past[i]) != 0) past[i] = edge[i + n] }
					else if ((kind == LodMesher.Kind.OPAQUE || kind == LodMesher.Kind.LEAVES) && source.kind(dimension, over) == LodMesher.Kind.CLEAR_FLUID)
						for (d in 0 until minOf(FLOOR_SKIRT, b + 1)) past[i - d * n] = edge[i + n]
				}
			}
			past
		}
		// (Tints blended as wide as the game's setting has them, in blocks, at every level: so no wider where tiles are coarser,
		// a biome's edge crisp in one and a smear in the next. A few levels out that's less than a voxel: not at all.)
		val setting = Minecraft.getInstance().options.biomeBlendRadius().get()
		val blend = setting shr key.level
		val mesh = LodMesher.mesh(voxels, { source.kind(dimension, it).let { k ->
			if (k == LodMesher.Kind.LEAVES && key.level > 0) LodMesher.Kind.OPAQUE else if (k == LodMesher.Kind.PLANT && key.level > 1) LodMesher.Kind.SEE_THROUGH else k } }, gpu.models::tintOf, blend, minOf(widest(key.level, top), byCorner(key)), key.level,
			{ x, z ->
				val n = LodFormat.SIZE
				if (z in 0 until n) highs[if (x < 0) 2 else 3]?.get(z) ?: -1
				else if (x in 0 until n) highs[if (z < 0) 0 else 1]?.get(x) ?: -1
				else cornerHeight(key, if (x < 0) -1 else 1, if (z < 0) -1 else 1)
			},
			{ face, along -> besides[face - 2]?.get(along) ?: -1 }) { face, a, b -> borders[face][b * LodFormat.SIZE + a] }
		return Built(key, mesh, if (key.level == 0) 0 else got.mask, seen = got.seen)
	}

	/** Each column's biome along a side's [slice]: its top's, −1 where there's nothing in it. */
	private fun topBiomes(slice: LongArray): IntArray = IntArray(LodFormat.SIZE) { a ->
		(LodFormat.SIZE - 1 downTo 0).firstOrNull { b -> LodFormat.block(slice[b * LodFormat.SIZE + a]) != 0 }?.let { b -> LodFormat.biome(slice[b * LodFormat.SIZE + a]) } ?: -1
	}

	/** How high each column along a side's [slice] stands (LodMesher.top). */
	private fun topHeights(slice: LongArray): IntArray = IntArray(LodFormat.SIZE) { a -> LodMesher.top { b -> filled(slice[b * LodFormat.SIZE + a]) } }

	/** How high the column just past [key]'s corner ([dx], [dz]: which) stands, in the section across it; −1 if that's not there. */
	private fun cornerHeight(key: LodKey, dx: Int, dz: Int): Int {
		val voxels = source.section(LodKey(key.dimension, key.level, key.x + dx, key.y, key.z + dz), ask = false).voxels ?: return -1
		val last = LodFormat.SIZE - 1
		return LodMesher.top { y -> filled(voxels[LodFormat.index(if (dx < 0) last else 0, y, if (dz < 0) last else 0)]) }
	}

	/** How much of voxel [v] its column stands in (32nds of it). */
	private fun filled(v: Long): Int {
		val block = LodFormat.block(v)
		return if (block != 0 && source.kind(dimension, block).stands) LodMesher.height(v) else 0
	}

	/** Half its ground's width, a planet's (GuyouMap; else 0). */
	@Volatile
	var foldedHalf = 0

	/**
	 * How many voxels wide a quad of [key]'s may be for how near a folding ground's corner it is: straight lines there are bent
	 * on the globe, round it, and a wide quad's side would stand off its neighbours' (by its square over four times how far).
	 */
	private fun byCorner(key: LodKey): Int {
		if (foldedHalf == 0) return 16
		val span = key.span.toDouble()
		fun off(at: Int): Double { val a = at * span / foldedHalf; val b = (at + 1) * span / foldedHalf; val c = floor((a + b) / 2.0) + 0.5; return if (c in a..b) 0.0 else minOf(abs(a - c), abs(b - c)) }
		val dx = off(key.x); val dz = off(key.z)
		return sqrt(sqrt(dx * dx + dz * dz) * foldedHalf / (span / LodFormat.SIZE)).toInt().coerceIn(1, 16)
	}

	/** The slice of [key]'s neighbour past [face] against it, if it's there. */
	private fun border(key: LodKey, face: Int): LongArray? {
		val axis = AXES[face]
		val side = if (face % 2 == 0) -1 else 1
		val n = LodKey(key.dimension, key.level, key.x + if (axis == 0) side else 0, key.y + if (axis == 1) side else 0, key.z + if (axis == 2) side else 0)
		// (Not asked for: a neighbour's only wanted for its edge; when it comes, this is meshed again.)
		val got = source.section(n, ask = false)
		return got.voxels?.let { slice(it, face, own = false) }
	}

	/** [voxels]' slice at [face]: its own edge there ([own]), or (a neighbour's) its edge against the face. */
	private fun slice(voxels: LongArray, face: Int, own: Boolean): LongArray {
		val axis = AXES[face]
		val positive = face % 2 == 1
		val at = if (positive == own) LodFormat.SIZE - 1 else 0
		val p = IntArray(3)
		return LongArray(LodFormat.SIZE * LodFormat.SIZE) { i -> LodMesher.place(axis, at, i % LodFormat.SIZE, i / LodFormat.SIZE, p); voxels[LodFormat.index(p[0], p[1], p[2])] }
	}

	/** Meshes come in onto the GPU, and children swapped in (a budget of quads a frame). */
	private fun take() {
		var budget = UPLOAD_A_FRAME
		while (budget > 0) {
			val b = meshesIn.poll() ?: break
			val node = nodes[b.key] ?: continue
			node.meshing = false
			if (b.waiting) { retryMesh[node] = frame + RETRY; continue }
			budget -= place(node, b)
			write(node)
		}
		while (budget > 0) {
			val (parentKey, built) = childrenIn.poll() ?: break
			val parent = nodes[parentKey] ?: continue
			// (Not all of them here yet: asked again later, the parent drawn meanwhile.)
			if (built.any { it.waiting }) { retryChildren[parent] = frame + RETRY; continue }
			parent.asking = false
			// (Others than it has now, it changed while they were made: let go, the right ones asked for.)
			if ((0 until 8).filter { parent.childMask and (1 shl it) != 0 }.map { parentKey.child(it) } != built.map { it.key }) {
				parent.touched = false
				if (parent.children == null && parent.childMask != 0) askChildren(parent)
				write(parent)
				continue
			}
			if (parent.children == null) {
				val first = takeRun(built.size)
				parent.children = built.mapIndexed { i, b -> newNode(b.key, first + i).also { budget -= place(it, b); write(it) } }
				// (One of them changed while they were made, not here yet to be told: all made again.)
				if (parent.touched) stale += parent.children!!
			}
			parent.touched = false
			write(parent)
		}
	}

	/** [b] as [node]'s mesh (its old one let go); its child mask (its children let go if it's changed). Its quads. */
	private fun place(node: Node, b: Built): Int {
		node.mesh?.let { release(it) }
		node.mesh = null
		node.meshed = true
		node.known = b.seen
		if (node.childMask != b.childMask) dropChildren(node)
		node.childMask = b.childMask
		val mesh = b.mesh ?: return 0
		if (mesh.size == 0) return 0
		val slot = gpu.slot(b.key.x, b.key.y, b.key.z, b.key.level, mesh.lie)
		val span = gpu.allocate(mesh.size, slot) ?: run { gpu.releaseSlot(slot); return 0 }
		gpu.upload(span, mesh.quads, mesh.extra)
		gpu.mesh(slot, span.first, mesh.counts)
		node.mesh = Placed(span, slot, mesh.counts)
		return mesh.size
	}

	private fun release(p: Placed) { gpu.release(p.span); gpu.releaseSlot(p.slot) }

	/** [node]'s children (and all under them) let go, their ids with them. */
	private fun dropChildren(node: Node) {
		val c = node.children ?: return
		c.forEach { drop(it) }
		if (c.isNotEmpty()) freeRun(c[0].id, c.size)
		node.children = null
		write(node)
	}

	/** [node] and all under it let go (its own id the caller's to free). */
	private fun drop(node: Node) {
		node.gone = true
		node.mesh?.let { release(it) }
		node.mesh = null
		nodes.remove(node.key)
		byId.remove(node.id)
		retryMesh.remove(node); retryChildren.remove(node)
		level0 -= node
		dropChildren(node)
		// (Nothing for the GPU to follow here, should it still be pointed at.)
		nodeTable[node.id, 4] = -1; nodeTable[node.id, 5] = -1; nodeTable[node.id, 6] = 0; nodeTable[node.id, 7] = 0
	}

	/** Section [key] to be meshed again; if it's only now being made, with its parent's other children, once they're in. */
	private fun touch(key: LodKey) {
		val n = nodes[key]
		if (n != null) { n.stale = true; stale += n; return }
		nodes[key.parent()]?.let { if (it.asking) it.touched = true }
	}

	/** Changed sections (and their neighbours at their levels) meshed again. */
	private fun applyChanges() {
		while (true) {
			val key = changes.poll() ?: break
			touch(key)
			for ((dx, dy, dz) in NEIGHBOURS) touch(LodKey(key.dimension, key.level, key.x + dx, key.y + dy, key.z + dz))
		}
		// (Those meshing now asked again once they're done.)
		val again = stale.filter { it.meshing || it.key !in nodes }
		for (n in stale) if (!n.meshing && n.key in nodes) ask(n)
		stale.clear()
		stale.addAll(again.filter { it.key in nodes })
	}

	/** Past the budget: subtrees unseen longest folded into their parents (each drawn by its own mesh again). */
	private fun fold() {
		walk?.lastSeen(nextId)?.let { seen -> for (n in nodes.values) if (n.id < seen.size) n.seen = seen[n.id].toLong() and 0xFFFFFFFFL }
		val folding = nodes.values.filter { it.children != null && it.mesh != null && frame - it.seen > 120 }.sortedBy { it.seen }
		for (n in folding) {
			if (gpu.used <= BUDGET * 3 / 4) break
			if (n.key in nodes) dropChildren(n)
		}
	}

	/** Everything let go (render thread). */
	fun close() {
		roots.values.toList().forEach { drop(it) }
		roots.clear(); nodes.clear(); byId.clear(); level0.clear()
		nodeTable.close(); rootTable.close()
	}

	/** The roots' ring last made: how many sections out. */
	private var ringLast = -1

	companion object {
		/** The most levels go to: 15 (a section some million blocks across), the most a section's name has room for. */
		const val TOP = 15

		/**
		 * How many voxels round its equator a planet has at the level that shows its globe seen whole from orbit about a
		 * voxel a pixel (finer reads no better there; coarser, blocky): for a planet of any size the same tiles to make
		 * (some two thousand) for all of it.
		 */
		const val AROUND = 2048.0

		/**
		 * The level a planet [side] blocks round (its map's width) is capped at: [FIRST] levels over [AROUND] voxels round it
		 * (Earth's some fifty sections for half of it, so there's soon something of all of it to see), the same from its
		 * surface and from space: one tree for both.
		 */
		fun capFor(side: Int): Int = (log2(side / AROUND).roundToInt() + FIRST).coerceIn(0, TOP)

		private const val FIRST = 3

		/**
		 * How many voxels wide a level-[level] quad may be on a planet capped at [top]: laid on its sphere it's still flat, so its
		 * corners stand over its middle; so wide, by no more than a 32nd of a voxel (its finest height), or a sea's surface
		 * would dip under its floor. (Two corners apart by n√2 voxels v: n² v² / 4R under a v/32; R from the level it's
		 * capped at ([capFor]), the least it can be.)
		 */
		fun widest(level: Int, top: Int): Int =
			sqrt((1 shl (top - level).coerceIn(0, 12)) * AROUND / (1 shl FIRST) / sqrt(2.0) / (2.0 * PI) / 8.0).toInt().coerceIn(1, 16)

		/** How far the camera goes before the roots are moved. */
		const val RECENTRE = 4096.0

		/** How many voxels down a sea's floor is walled at its section's sides. */
		private const val FLOOR_SKIRT = 4

		/** Frames before a section that's to come is asked for again. */
		const val RETRY = 20L

		/** Each face's axis (as a place's index: 0 x, 1 y, 2 z). */
		private val AXES = intArrayOf(1, 1, 2, 2, 0, 0)

		/**
		 * How many pixels across a section is drawn at before it's split: one with anything seen in it, Voxy's 64 (some two
		 * a voxel); one only made from the generator, 128 (some four: a quarter of the tiles to make for a view).
		 */
		const val SPLIT = 64.0
		const val SPLIT_MADE = 128.0

		/**
		 * How big on screen (pixels) a section's voxels may be for it to stand in for its children while they come: any size,
		 * from space (a globe seen whole but coarse) and on the ground alike, rough ground by the player's chunks sooner than a hole
		 * there. (Not over those chunks: the shader leaves them be.)
		 */
		@Volatile
		var standInMost = 1.0e9

		private fun standIn(view: LodGpu.View): Double = if (view.globe != null) 1.0e9 else standInMost

		/** Quads made on the GPU a frame, and the most kept before folding. */
		const val UPLOAD_A_FRAME = 300_000
		const val BUDGET = 32 shl 20

		private val NEIGHBOURS = listOf(Triple(1, 0, 0), Triple(-1, 0, 0), Triple(0, 1, 0), Triple(0, -1, 0), Triple(0, 0, 1), Triple(0, 0, -1))
	}
}
