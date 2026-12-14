package net.kernelpanicsoft.astronautics.client.lod

import net.kernelpanicsoft.astronautics.lod.VoxyFormat
import org.joml.FrustumIntersection
import org.joml.Matrix4f
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sqrt

/** A voxel section's name: its level, its place in sections of its level, the level (dimension) it's of. */
data class LodKey(val dimension: String, val level: Int, val x: Int, val y: Int, val z: Int) {
	val id: Long get() = VoxyFormat.sectionId(level, x, y, z)
	val span: Int get() = VoxyFormat.SIZE shl level
	fun parent() = LodKey(dimension, level + 1, x shr 1, y shr 1, z shr 1)
	fun child(slot: Int) = LodKey(dimension, level - 1, 2 * x + (slot and 1), 2 * y + ((slot shr 2) and 1), 2 * z + ((slot shr 1) and 1))
}

/**
 * A level's voxel LOD as a tree of sections, chosen each frame Voxy's way (its design, our own code; walked on the CPU
 * here, the fallback's way): roots the top level's sections in a ring round the camera ([ROOTS] columns out, moved as
 * the camera goes [RECENTRE] blocks); a section split into its children (those its child mask says are something) once
 * it's more than [SPLIT] pixels across on screen; children asked for together and swapped in together only once every
 * one's meshed, the parent drawn till then; out of view or too far, skipped; meshes made off the render thread from the
 * sections ([Source]), and made again as they change. Past the GPU's budget, subtrees not seen lately folded back into
 * their parents.
 */
class LodTree(private val dimension: String, private val gpu: LodGpu, private val source: Source, private val workers: ExecutorService) {
	/** Where sections come from: their voxels and child masks (null if there's none), their neighbours' borders, how blocks hide. */
	interface Source {
		fun section(key: LodKey): Pair<LongArray, Int>?
		fun border(key: LodKey, face: Int): LongArray?
		fun kind(dimension: String, block: Int): LodMesher.Kind
	}

	private class Placed(val span: LodGpu.Span, val slot: Int, val counts: IntArray)

	private inner class Node(val key: LodKey) {
		var mesh: Placed? = null
		var meshed = false
		var childMask = 0
		var children: List<Node>? = null
		var meshing = false
		var asking = false
		var stale = false
		var seen = 0L
	}

	/** A section meshed: its quads (null if there's no section) and child mask. */
	private class Built(val key: LodKey, val mesh: LodMesher.Mesh?, val childMask: Int)

	private val nodes = HashMap<LodKey, Node>()
	private val roots = HashMap<LodKey, Node>()
	private val meshesIn = ConcurrentLinkedQueue<Built>()
	private val childrenIn = ConcurrentLinkedQueue<Pair<LodKey, List<Built>>>()
	private val changes = ConcurrentLinkedQueue<LodKey>()
	private var centre: Pair<Double, Double>? = null
	private var frame = 0L
	private var firsts = IntArray(1024)
	private var sizes = IntArray(1024)
	private var runs = 0

	/** Sections drawn last frame (for tests), and by level; nodes in the tree, and asks out. */
	var drawn = 0
		private set
	val drawnByLevel = IntArray(VoxyFormat.LEVELS)
	val size: Int get() = nodes.size
	private val asking = AtomicInteger()
	val asksOut: Int get() = asking.get()

	/** [key] changed (any thread): it and its neighbours meshed again. */
	fun changed(key: LodKey) { changes += key }

	/**
	 * Chooses and draws round the camera ([view]: its place, [frustum] of its matrices, [focal] pixels a unit at a
	 * distance of one); [shownReal] whether a level-0 section's drawn by the game itself; [minY], [maxY] the level's.
	 */
	fun draw(view: LodGpu.View, focal: Double, minY: Int, maxY: Int, shownReal: (LodKey) -> Boolean) {
		frame++
		applyChanges()
		take()
		recentre(view.cx, view.cz, minY, maxY)
		val frustum = FrustumIntersection(Matrix4f(view.projection).mul(view.modelView))
		runs = 0
		drawn = 0
		drawnByLevel.fill(0)
		val bx = floor(view.cx).toLong(); val by = floor(view.cy).toLong(); val bz = floor(view.cz).toLong()
		val stack = ArrayDeque<Node>(roots.values)
		while (stack.isNotEmpty()) {
			val node = stack.removeLast()
			val key = node.key
			if (!node.meshed) { ask(node); continue }
			node.seen = frame
			val span = key.span.toDouble()
			val x0 = key.x * span - view.cx; val y0 = key.y * span - view.cy; val z0 = key.z * span - view.cz
			val dx = max(0.0, max(x0, -(x0 + span))); val dy = max(0.0, max(y0, -(y0 + span))); val dz = max(0.0, max(z0, -(z0 + span)))
			val d = sqrt(dx * dx + dy * dy + dz * dz)
			// (Its box in view, let down by how far the sphere's curved away at its far side.)
			val far = sqrt((dx + span) * (dx + span) + (dz + span) * (dz + span))
			val sag = far * far / (2.0 * view.radius)
			if (!frustum.testAab(x0.toFloat(), (y0 - sag).toFloat(), z0.toFloat(), (x0 + span).toFloat(), (y0 + span).toFloat(), (z0 + span).toFloat())) continue
			if (key.level > 0 && span * focal > SPLIT * max(d, 1e-3)) {
				val children = node.children
				if (children != null) { stack.addAll(children); continue }
				if (node.childMask != 0) askChildren(node)
			}
			if (node.stale) ask(node)
			if (key.level == 0 && shownReal(key)) continue
			emit(node, bx, by, bz)
		}
		gpu.draw(view, firsts, sizes, runs)
		if (frame % 60 == 0L && gpu.used > BUDGET) fold()
	}

	/** [node]'s buckets that can face the camera (at its section's place against the camera's at its level) to be drawn. */
	private fun emit(node: Node, bx: Long, by: Long, bz: Long) {
		val m = node.mesh ?: return
		val key = node.key
		val shift = 5 + key.level
		val rx = key.x - (bx shr shift); val ry = key.y - (by shr shift); val rz = key.z - (bz shr shift)
		var at = m.span.first
		for (bucket in 0 until 8) {
			val n = m.counts[bucket]
			val facing = when (bucket) {
				2 -> ry >= 0; 3 -> ry <= 0; 4 -> rz >= 0; 5 -> rz <= 0; 6 -> rx >= 0; 7 -> rx <= 0
				else -> true
			}
			if (n > 0 && facing) {
				// (Joined to the last run where they meet.)
				if (runs > 0 && firsts[runs - 1] + sizes[runs - 1] == at) sizes[runs - 1] += n
				else {
					if (runs == firsts.size) { firsts = firsts.copyOf(runs * 2); sizes = sizes.copyOf(runs * 2) }
					firsts[runs] = at; sizes[runs] = n; runs++
				}
			}
			at += n
		}
		drawn++
		drawnByLevel[key.level]++
	}

	/** The roots: the top level's sections in a ring round the camera, as it's moved far enough. */
	private fun recentre(cx: Double, cz: Double, minY: Int, maxY: Int) {
		val c = centre
		if (c != null && (c.first - cx) * (c.first - cx) + (c.second - cz) * (c.second - cz) < RECENTRE * RECENTRE) return
		centre = cx to cz
		val top = VoxyFormat.LEVELS - 1
		val span = VoxyFormat.SIZE shl top
		val sx = floor(cx / span).toInt(); val sz = floor(cz / span).toInt()
		val wanted = HashSet<LodKey>()
		for (x in sx - ROOTS..sx + ROOTS) for (z in sz - ROOTS..sz + ROOTS) {
			if ((x - sx) * (x - sx) + (z - sz) * (z - sz) > ROOTS * ROOTS) continue
			for (y in Math.floorDiv(minY, span)..Math.floorDiv(maxY - 1, span)) wanted += LodKey(dimension, top, x, y, z)
		}
		for (key in roots.keys - wanted) roots.remove(key)?.let { drop(it) }
		for (key in wanted) if (key !in roots) Node(key).also { roots[key] = it; nodes[key] = it }
	}

	/** [node]'s mesh made (again), off the thread. */
	private fun ask(node: Node) {
		if (node.meshing) return
		node.meshing = true
		node.stale = false
		val key = node.key
		asking.incrementAndGet()
		workers.execute { meshesIn += build(key); asking.decrementAndGet() }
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
			results[i] = build(key.child(slot))
			asking.decrementAndGet()
			if (left.decrementAndGet() == 0) childrenIn += key to results.map { it!! }
		}
	}

	private fun build(key: LodKey): Built {
		val (voxels, mask) = source.section(key) ?: return Built(key, null, 0)
		val borders = arrayOfNulls<LongArray>(6)
		for (f in 0 until 6) borders[f] = source.border(key, f)
		val mesh = LodMesher.mesh(voxels, { source.kind(dimension, it) }) { face, a, b -> borders[face]?.get(b * VoxyFormat.SIZE + a) ?: VoxyFormat.OPEN_AIR }
		return Built(key, mesh, if (key.level == 0) 0 else mask)
	}

	/** Meshes come in onto the GPU, and children swapped in (a budget of quads a frame). */
	private fun take() {
		var budget = UPLOAD_A_FRAME
		while (budget > 0) {
			val b = meshesIn.poll() ?: break
			val node = nodes[b.key] ?: continue
			node.meshing = false
			budget -= place(node, b)
		}
		while (budget > 0) {
			val (parentKey, built) = childrenIn.poll() ?: break
			val parent = nodes[parentKey] ?: continue
			parent.asking = false
			if (parent.children != null) continue
			val children = built.map { b -> Node(b.key).also { budget -= place(it, b); nodes[b.key] = it } }
			parent.children = children
		}
	}

	/** [b] as [node]'s mesh (its old one let go); its child mask (its children let go if it's changed). Its quads. */
	private fun place(node: Node, b: Built): Int {
		node.mesh?.let { release(it) }
		node.mesh = null
		node.meshed = true
		if (node.childMask != b.childMask) { node.children?.forEach { drop(it) }; node.children = null }
		node.childMask = b.childMask
		val mesh = b.mesh ?: return 0
		if (mesh.size == 0) return 0
		val slot = gpu.slot(b.key.x, b.key.y, b.key.z, b.key.level)
		val span = gpu.allocate(mesh.size, slot) ?: run { gpu.releaseSlot(slot); return 0 }
		gpu.upload(span, mesh.quads)
		node.mesh = Placed(span, slot, mesh.counts)
		return mesh.size
	}

	private fun release(p: Placed) { gpu.release(p.span); gpu.releaseSlot(p.slot) }

	/** [node] and all under it let go. */
	private fun drop(node: Node) {
		node.mesh?.let { release(it) }
		node.mesh = null
		nodes.remove(node.key)
		node.children?.forEach { drop(it) }
		node.children = null
	}

	/** Changed sections (and their neighbours at their levels) marked to be meshed again. */
	private fun applyChanges() {
		while (true) {
			val key = changes.poll() ?: break
			nodes[key]?.stale = true
			for ((dx, dy, dz) in NEIGHBOURS) nodes[LodKey(key.dimension, key.level, key.x + dx, key.y + dy, key.z + dz)]?.stale = true
		}
	}

	/** Past the budget: subtrees unseen longest folded into their parents (each drawn by its own mesh again). */
	private fun fold() {
		val folding = nodes.values.filter { it.children != null && it.mesh != null && frame - it.seen > 120 }.sortedBy { it.seen }
		for (n in folding) {
			if (gpu.used <= BUDGET * 3 / 4) break
			n.children?.forEach { drop(it) }
			n.children = null
		}
	}

	/** Everything let go (render thread). */
	fun close() {
		roots.values.toList().forEach { drop(it) }
		roots.clear(); nodes.clear()
	}

	companion object {
		/** How far out the roots go (top-level columns, 512 blocks each), and how far the camera goes before they're moved. */
		const val ROOTS = 12
		const val RECENTRE = 128.0

		/** How many pixels across a section is drawn at before it's split (Voxy's 64: some two a voxel). */
		const val SPLIT = 64.0

		/** Quads made on the GPU a frame, and the most kept before folding. */
		const val UPLOAD_A_FRAME = 300_000
		const val BUDGET = 32 shl 20

		private val NEIGHBOURS = listOf(Triple(1, 0, 0), Triple(-1, 0, 0), Triple(0, 1, 0), Triple(0, -1, 0), Triple(0, 0, 1), Triple(0, 0, -1))
	}
}
