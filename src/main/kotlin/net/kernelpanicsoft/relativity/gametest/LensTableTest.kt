package net.kernelpanicsoft.relativity.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.relativity.CreateRelativity
import net.kernelpanicsoft.relativity.client.SpacetimeDebugRenderer
import net.kernelpanicsoft.relativity.client.lens.LensTable
import net.kernelpanicsoft.relativity.physics.integrate.LightPath
import net.kernelpanicsoft.relativity.spacetime.SpacetimeField
import org.joml.Quaternionf
import org.joml.Vector3d
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * The v2 lens table (LensTable, the cube of world-axis rays) against the CPU's light (LightTruth: physics-core's
 * LightPath through the scene's own sources), in each scene: for a sample of its rays (spread over the cube, and packed
 * round each hole), every sphere's crossing (its direction from the camera, in screen pixels), its state (reached, or
 * where captured light was last), the escape's heading; and its stored derivatives against its neighbours' crossings.
 * Logged, not gated yet (the gate is the whole lens's: LensGateTest).
 */
@Suppress("unused")
class LensTableTest {
	private class Scene(val name: String, val setup: List<String>, val pose: String)

	private val scenes = listOf(
		Scene("lone hole", listOf("relativity bh create 0.5 -54 0.5 2 0"), "-14.5 -54 0.5 -90 10"),
		Scene("spin 0.9", listOf("relativity bh create 0.5 -54 0.5 2 0.9"), "-14.5 -54 0.5 -90 10"),
	)

	private val only = System.getProperty("relativity.gate")?.split(",")?.map { it.trim() }?.toSet()

	@ClientGameTest
	fun ClientGameTestContext.lensTable() {
		if (!ClientTestInput.selected("lensTable")) return
		runOnClient { minecraft ->
			minecraft.options.renderDistance().set(8)
			minecraft.options.hideGui = true
			SpacetimeDebugRenderer.hidden = true
			minecraft.options.bobView().set(false)
		}
		withTestWorld {
			try {
				waitTicks(60)
				for (command in listOf("gamemode spectator @a", "difficulty peaceful", "gamerule doMobSpawning false",
					"gamerule relativityBlackHoleGrowth false")) command(command)
				for (scene in scenes.filter { only == null || it.name.replace(" ", "_") in only }) {
					command("relativity bh clear")
					command("relativity wormhole clear")
					scene.setup.forEach { command(it) }
					command("tp @a ${scene.pose}")
					waitTicks(40)
					try {
						check(scene)
					} catch (e: Throwable) {
						CreateRelativity.LOGGER.error("Lens table, {}: failed", scene.name, e)
					}
				}
			} catch (e: Throwable) {
				CreateRelativity.LOGGER.error("Lens table: failed", e)
			}
		}
	}

	private fun check(scene: Scene) {
		val label = "Lens table, ${scene.name}"
		val far = 192f
		class Snapshot(val eye: Vector3d, val sources: List<net.kernelpanicsoft.relativity.spacetime.FieldSource<*>>, val table: FloatArray,
			val derivs: FloatArray, val millis: Double, val pixel: Double, val built: Boolean, val inverse: IntArray, val folds: IntArray)
		val snap = atLength { minecraft ->
			val camera = minecraft.gameRenderer.mainCamera.position
			val eye = Vector3d(camera.x, camera.y, camera.z)
			val sources = SpacetimeField.sources(minecraft.level!!)
			LensTable.traceStages = true
			CreateRelativity.LOGGER.info("Lens table, {}: preparing", scene.name)
			val built = LensTable.prepare(sources, eye, far)
			org.lwjgl.opengl.GL11.glFinish()
			CreateRelativity.LOGGER.info("Lens table, {}: prepared ({})", scene.name, built)
			LensTable.timeStages = true
			val millis = if (built) (0 until 3).map { LensTable.rebuildTimed() }.min() else Double.NaN
			LensTable.timeStages = false
			LensTable.traceStages = false
			CreateRelativity.LOGGER.info("Lens table, {}: rebuilt", scene.name)
			CreateRelativity.LOGGER.info("Lens table, {}: passes (ms, last build, each waited for) table {}, mark {}, detail rays {}, inverse {}, inverse detail {}",
				scene.name, *LensTable.stageMillis.map { "%.1f".format(it) }.toTypedArray())
			val pixel = Math.toRadians(minecraft.options.fov().get().toDouble()) / minecraft.window.height
			Snapshot(eye, sources, if (built) LensTable.readBack() else FloatArray(0), if (built) LensTable.readDerivs() else FloatArray(0), millis, pixel, built,
				if (built) LensTable.readInverse() else IntArray(0), if (built) LensTable.readFolds() else IntArray(0))
		}
		if (!snap.built) {
			CreateRelativity.LOGGER.error("{}: the table couldn't be built (see the log for its compile)", label)
			return
		}
		val wanted = atLength { LensTable.tilesWanted() }
		CreateRelativity.LOGGER.info("{}: blocks: {}", label, atLength { LensTable.blockSummary() })
		CreateRelativity.LOGGER.info("{}: built in {} ms (best of 3), detail tiles wanted {} ({} for spanning too much sky; {} available), sources {}", label, "%.1f".format(snap.millis),
			wanted[0], wanted[1], LensTable.TILES, snap.sources)
		val truth = LightTruth(snap.sources, snap.eye, Quaternionf())
		val grid = LensTable.GRID
		val width = 6 * grid
		val layer = width * grid
		val shells = LensTable.SHELLS
		fun index(face: Int, gx: Int, gy: Int) = gy * width + face * grid + gx
		fun direction(face: Int, gx: Int, gy: Int) = LensTable.gridDirection(face, gx + 0.5, gy + 0.5)
		// The sample: rays spread over the cube, and rays within 25 degrees of each hole.
		val random = java.util.Random(11)
		val rays = ArrayList<IntArray>()
		repeat(300) { rays += intArrayOf(random.nextInt(6), LensTable.APRON + random.nextInt(LensTable.FACE), LensTable.APRON + random.nextInt(LensTable.FACE)) }
		for (source in snap.sources.filterIsInstance<net.kernelpanicsoft.relativity.spacetime.BlackHole>()) {
			val toward = doubleArrayOf(source.x - snap.eye.x, source.y - snap.eye.y, source.z - snap.eye.z).let { v -> val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); DoubleArray(3) { v[it] / l } }
			val near = ArrayList<IntArray>()
			for (face in 0 until 6) for (gy in LensTable.APRON until LensTable.APRON + LensTable.FACE) for (gx in LensTable.APRON until LensTable.APRON + LensTable.FACE) {
				val d = direction(face, gx, gy)
				if (d[0] * toward[0] + d[1] * toward[1] + d[2] * toward[2] > Math.cos(Math.toRadians(25.0))) near += intArrayOf(face, gx, gy)
			}
			near.shuffle(random)
			rays += near.take(500)
		}
		fun angle(a: DoubleArray, b: DoubleArray): Double {
			val la = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])
			val lb = sqrt(b[0] * b[0] + b[1] * b[1] + b[2] * b[2])
			return acos(((a[0] * b[0] + a[1] * b[1] + a[2] * b[2]) / (la * lb)).coerceIn(-1.0, 1.0))
		}
		class RayResult(val boundary: Int, val errors: List<Double>, val imageErrors: List<Double>, val stateWrong: Int, val escapeError: Double, val compared: Int, val worst: String, val states: String)
		// (A grid texel's angle at the face's middle: the face spans 90 degrees.)
		val texel = Math.toRadians(90.0) / LensTable.FACE
		val results = rays.parallelStream().map { ray ->
			val (face, gx, gy) = Triple(ray[0], ray[1], ray[2])
			val d = direction(face, gx, gy)
			val path = truth.path(d, 1.3 * far + 40.0)
			val a = DoubleArray(3)
			val b = DoubleArray(3)
			// The truth's first crossing of each sphere going out (on its path's chord), and its heading there.
			val crossings = arrayOfNulls<DoubleArray>(shells + 1)
			val headings = arrayOfNulls<DoubleArray>(shells + 1)
			var k = 0
			for (i in 1 until path.size) {
				path.point(i - 1, a)
				path.point(i, b)
				while (k < shells) {
					val r = LensTable.shellRadius(k)
					if (b[0] * b[0] + b[1] * b[1] + b[2] * b[2] < r * r) break
					val seg = DoubleArray(3) { b[it] - a[it] }
					val len = sqrt(seg[0] * seg[0] + seg[1] * seg[1] + seg[2] * seg[2])
					val u = DoubleArray(3) { seg[it] / len }
					val bb = a[0] * u[0] + a[1] * u[1] + a[2] * u[2]
					val t = -bb + sqrt((bb * bb - (a[0] * a[0] + a[1] * a[1] + a[2] * a[2] - r * r)).coerceAtLeast(0.0))
					crossings[k] = DoubleArray(3) { a[it] + u[it] * t }
					headings[k] = u
					k++
				}
				if (k >= shells) break
			}
			val captured = path.end == LightPath.End.CAPTURED
			val errors = ArrayList<Double>()
			val imageErrors = ArrayList<Double>()
			var wrong = 0
			var boundary = 0
			var worst = ""
			var worstError = -1.0
			for (s in 0 until shells) {
				val at = (s * layer + index(face, gx, gy)) * 4
				val state = snap.table[at + 3]
				val want = crossings[s]
				when {
					want != null && state == 1f -> {
						val e = angle(want, doubleArrayOf(snap.table[at].toDouble(), snap.table[at + 1].toDouble(), snap.table[at + 2].toDouble())) / snap.pixel
						errors += e
						// (On screen: the crossing's miss in the grid, by its derivatives (a miss along a direction the light
						// barely moves with is a tiny one on screen), times a grid texel's angle.)
						val c = doubleArrayOf(snap.table[at].toDouble(), snap.table[at + 1].toDouble(), snap.table[at + 2].toDouble())
						val miss = DoubleArray(3) { want[it] - c[it] }
						val n = c.let { v -> val len = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); DoubleArray(3) { v[it] / len } }
						val helper = if (kotlin.math.abs(n[1]) > 0.9) doubleArrayOf(1.0, 0.0, 0.0) else doubleArrayOf(0.0, 1.0, 0.0)
						val e1 = doubleArrayOf(helper[1] * n[2] - helper[2] * n[1], helper[2] * n[0] - helper[0] * n[2], helper[0] * n[1] - helper[1] * n[0]).let { v -> val len = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); DoubleArray(3) { v[it] / len } }
						val e2 = doubleArrayOf(n[1] * e1[2] - n[2] * e1[1], n[2] * e1[0] - n[0] * e1[2], n[0] * e1[1] - n[1] * e1[0])
						val m1 = miss[0] * e1[0] + miss[1] * e1[1] + miss[2] * e1[2]
						val m2 = miss[0] * e2[0] + miss[1] * e2[1] + miss[2] * e2[2]
						val (a11, a21, a12, a22) = listOf(snap.derivs[at].toDouble(), snap.derivs[at + 1].toDouble(), snap.derivs[at + 2].toDouble(), snap.derivs[at + 3].toDouble())
						val det = a11 * a22 - a12 * a21
						if (kotlin.math.abs(det) > 1e-12) {
							val du = (a22 * m1 - a12 * m2) / det
							val dv = (-a21 * m1 + a11 * m2) / det
							imageErrors += sqrt(du * du + dv * dv) * texel / snap.pixel
						}
						if (e > worstError) { worstError = e; worst = "face $face ($gx, $gy) sphere $s: %.2f px".format(e) }
					}
					want == null && state != 1f -> {}
					// (Where the light's doomed: the table and the truth decide it to within a step, one sphere either way,
					// inside the shadow. Not a miss.)
					want == null && captured && s == k -> boundary++
					want != null && state == 0.5f && s == k - 1 -> boundary++
					else -> {
						wrong++
						if (worstError < 1e9) { worstError = 1e9; worst = "face $face ($gx, $gy) sphere $s: table state $state, truth ${if (want == null) "unreached" else "reached"} (captured $captured)" }
					}
				}
			}
			val esc = (shells * layer + index(face, gx, gy)) * 4
			var escapeError = Double.NaN
			val escaped = snap.table[esc + 3] == 1f
			if (escaped != !captured) wrong++
			else if (escaped && headings[shells - 1] != null) escapeError = angle(headings[shells - 1]!!, doubleArrayOf(snap.table[esc].toDouble(), snap.table[esc + 1].toDouble(), snap.table[esc + 2].toDouble())) / snap.pixel
			// (Its states, table against truth, sphere by sphere: 1 whole, p partial, . none; truth R reached, . not.)
			val states = (0 until shells).joinToString("") { s -> when (snap.table[(s * layer + index(face, gx, gy)) * 4 + 3]) { 1f -> "1"; 0.5f -> "p"; else -> "." } } +
				" / " + (0 until shells).joinToString("") { s -> if (crossings[s] != null) "R" else "." } +
				" truth ${path.end}, table escaped $escaped, dir (%.3f, %.3f, %.3f)".format(d[0], d[1], d[2])
			RayResult(boundary, errors, imageErrors, wrong, escapeError, errors.size, worst, states)
		}.toList()
		val errors = results.flatMap { it.errors }.sorted()
		fun q(list: List<Double>, p: Double) = list.getOrNull(((list.size - 1) * p).toInt())?.let { "%.3f".format(it) } ?: "-"
		val escapes = results.map { it.escapeError }.filter { it.isFinite() }.sorted()
		CreateRelativity.LOGGER.info("{}: {} rays, {} crossings compared; direction error (px) median {}, 90% {}, 99% {}, max {}; over 1 px {}; state wrong {} (and {} at the doom boundary); escape heading (px) median {}, 90% {}, max {}",
			label, rays.size, errors.size, q(errors, 0.5), q(errors, 0.9), q(errors, 0.99), q(errors, 1.0), errors.count { it > 1.0 },
			results.sumOf { it.stateWrong }, results.sumOf { it.boundary }, q(escapes, 0.5), q(escapes, 0.9), q(escapes, 1.0))
		val images = results.flatMap { it.imageErrors }.sorted()
		CreateRelativity.LOGGER.info("{}: on screen (the miss by its derivatives, px) median {}, 90% {}, 99% {}, max {}; over 1 px {} of {}",
			label, q(images, 0.5), q(images, 0.9), q(images, 0.99), q(images, 1.0), images.count { it > 1.0 }, images.size)
		results.filter { it.worst.isNotEmpty() }.sortedByDescending { r -> r.errors.maxOrNull() ?: (if (r.stateWrong > 0) 1e9 else 0.0) }.take(5).forEach {
			CreateRelativity.LOGGER.info("{}: worst: {}", label, it.worst)
		}
		results.filter { it.stateWrong > 0 }.take(6).forEach { CreateRelativity.LOGGER.info("{}: state wrong: {}", label, it.states) }
		// The derivatives against the neighbours' crossings (central difference across the grid), where all three are
		// whole and agree on their label (the same image).
		val flagsUnknown = 0
		val derivErrors = ArrayList<Double>()
		for (ray in rays) {
			val (face, gx, gy) = Triple(ray[0], ray[1], ray[2])
			if (gx < 1 || gy < 1 || gx >= grid - 1 || gy >= grid - 1) continue
			for (s in 0 until shells) {
				fun p(x: Int, y: Int): DoubleArray? {
					val at = (s * layer + index(face, x, y)) * 4
					if (snap.table[at + 3] != 1f) return null
					return doubleArrayOf(snap.table[at].toDouble(), snap.table[at + 1].toDouble(), snap.table[at + 2].toDouble())
				}
				val c = p(gx, gy) ?: continue
				val l = p(gx - 1, gy) ?: continue
				val r = p(gx + 1, gy) ?: continue
				val dn = p(gx, gy - 1) ?: continue
				val up = p(gx, gy + 1) ?: continue
				val fu = DoubleArray(3) { (r[it] - l[it]) / 2.0 }
				val fv = DoubleArray(3) { (up[it] - dn[it]) / 2.0 }
				val n = c.let { v -> val len = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); DoubleArray(3) { v[it] / len } }
				val helper = if (kotlin.math.abs(n[1]) > 0.9) doubleArrayOf(1.0, 0.0, 0.0) else doubleArrayOf(0.0, 1.0, 0.0)
				val e1 = doubleArrayOf(helper[1] * n[2] - helper[2] * n[1], helper[2] * n[0] - helper[0] * n[2], helper[0] * n[1] - helper[1] * n[0]).let { v -> val len = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); DoubleArray(3) { v[it] / len } }
				val e2 = doubleArrayOf(n[1] * e1[2] - n[2] * e1[1], n[2] * e1[0] - n[0] * e1[2], n[0] * e1[1] - n[1] * e1[0])
				fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
				val at = (s * layer + index(face, gx, gy)) * 4
				val stored = doubleArrayOf(snap.derivs[at].toDouble(), snap.derivs[at + 1].toDouble(), snap.derivs[at + 2].toDouble(), snap.derivs[at + 3].toDouble())
				val diff = doubleArrayOf(dot(fu, e1), dot(fu, e2), dot(fv, e1), dot(fv, e2))
				val size = sqrt(diff.sumOf { it * it })
				if (size < 1e-6) continue
				derivErrors += sqrt((0..3).sumOf { (stored[it] - diff[it]) * (stored[it] - diff[it]) }) / size
			}
		}
		derivErrors.sort()
		CreateRelativity.LOGGER.info("{}: derivatives vs neighbours' difference (relative) median {}, 90% {}, 99% {} over {} crossings{}",
			label, q(derivErrors, 0.5), q(derivErrors, 0.9), q(derivErrors, 0.99), derivErrors.size, if (flagsUnknown > 0) "" else "")
		checkInverse(label, snap.sources, snap.eye, snap.table, snap.derivs, snap.inverse, snap.folds, truth, snap.pixel, far)
		checkLookup(label, snap.sources, snap.eye, truth, snap.pixel, snap.inverse)
		checkCamera(label, snap.sources, snap.eye, snap.table, snap.derivs, snap.pixel, far)
		// The lookup from a moved camera: the crossings only corrected by their camera derivatives (nothing re-marched),
		// then with the partial rebuild (stale blocks re-marched).
		for (move in listOf(0.1, 0.25, 0.5)) for (partial in listOf(false, true)) {
			val moved = Vector3d(snap.eye).add(move * 0.6, move * 0.4, -move * 0.69)
			val remarched = atLength {
				LensTable.invalidate()
				LensTable.prepare(snap.sources, snap.eye, far)
				val stale = LensTable.stalePixels
				if (!partial) LensTable.stalePixels = 1e9
				LensTable.traceExits = partial
				val budget = LensTable.blockBudget
				LensTable.blockBudget = 1000
				org.lwjgl.opengl.GL11.glFinish()
				val t0 = System.nanoTime()
				// (With a view that takes in every block, so the frame's budgeted (the per-block inverse), not a reset.)
				LensTable.prepare(snap.sources, moved, far, org.joml.Vector3f(1f, 0f, 0f), -2f, snap.pixel.toFloat())
				org.lwjgl.opengl.GL11.glFinish()
				val millis = (System.nanoTime() - t0) / 1e6
				LensTable.traceExits = false
				LensTable.blockBudget = budget
				if (partial) CreateRelativity.LOGGER.info("Lens table: inverse exits (entered, list, grid, detail, unmarched, not whole, labels, slot, wrote) {}",
					LensTable.exitCounts().take(9).joinToString())
				LensTable.stalePixels = stale
				LensTable.blocksWanted() to millis
			}
			checkLookup("$label, moved %.2f blocks, %s (%d blocks re-marched, %.1f ms)".format(moved.distance(snap.eye),
				if (partial) "partial rebuild" else "corrected only", remarched.first, remarched.second), snap.sources, moved,
				LightTruth(snap.sources, moved, Quaternionf()), snap.pixel, snap.inverse)
		}
		// The lazy cube from the player's own view: reset, only blocks in view marched (timed), the lookup judged in view.
		val (viewNote, cone) = atLength { minecraft ->
			val look = minecraft.gameRenderer.mainCamera.lookVector
			val view = org.joml.Vector3f(look.x(), look.y(), look.z()).normalize()
			val half = Math.toRadians(minecraft.options.fov().get().toDouble()) / 2
			val aspect = minecraft.window.width.toDouble() / minecraft.window.height
			val diagonal = kotlin.math.atan(kotlin.math.tan(half) * sqrt(1 + aspect * aspect))
			val cos = kotlin.math.cos(diagonal + Math.toRadians(15.0)).toFloat()
			LensTable.invalidate()
			org.lwjgl.opengl.GL11.glFinish()
			val t0 = System.nanoTime()
			LensTable.prepare(snap.sources, snap.eye, far, view, cos, snap.pixel.toFloat())
			org.lwjgl.opengl.GL11.glFinish()
			"reset in view: %d blocks of %d marched, %.1f ms".format(LensTable.blocksWanted(), LensTable.blocksWide * LensTable.blocksHigh, (System.nanoTime() - t0) / 1e6) to
				(floatArrayOf(view.x, view.y, view.z) to kotlin.math.cos(diagonal).toFloat())
		}
		CreateRelativity.LOGGER.info("{}: {}", label, viewNote)
		checkLookup("$label, in view", snap.sources, snap.eye, truth, snap.pixel, snap.inverse, cone)
		atLength {
			LensTable.invalidate()
			LensTable.prepare(snap.sources, snap.eye, far)
		}
	}

	/**
	 * The inverse map: how much of each slot it covers; for a sample of its texels (spread, and round each hole), where
	 * the light at its solved grid position truly crosses its sphere against the texel's own direction (on screen, by the
	 * table's derivatives there), and whether the light's true image order is its slot; its folds.
	 */
	private fun checkInverse(label: String, sources: List<net.kernelpanicsoft.relativity.spacetime.FieldSource<*>>, eye: Vector3d, table: FloatArray,
		derivs: FloatArray, inverse: IntArray, folds: IntArray, truth: LightTruth, pixel: Double, far: Float) {
		val n = LensTable.INVERSE
		val perLayer = 6 * n * n
		val grid = LensTable.GRID
		val width = 6 * grid
		val tableLayer = width * grid
		val slots = LensTable.SLOTS
		val coverage = (0 until slots).map { slot ->
			var filled = 0
			for (k in 0 until LensTable.SHELLS) for (i in 0 until perLayer) if (inverse[(k * slots + slot) * perLayer + i] and 1 != 0) filled++
			"%.1f%%".format(100.0 * filled / (LensTable.SHELLS * perLayer))
		}
		// Every crossing's own direction must be covered in its slot (it's a corner of its own cells): how often it is, by
		// slot, and why not for a few (its cell's corners, the sky it spans, the cut the inverse pass gives it).
		run {
			val flagBits = atLength { LensTable.readFlags() }
			val seen = IntArray(slots)
			val covered = IntArray(slots)
			val why = ArrayList<String>()
			for (k in 0 until LensTable.SHELLS) for (y in 1 until grid - 1) for (x in 0 until width) {
				val gx = x % grid
				if (gx < 1 || gx >= grid - 1) continue
				val bits = flagBits[k * tableLayer + y * width + x]
				if (bits and 3 != 1) continue
				val lab = (bits ushr 3) and 255
				var slot = 0
				for (i in 0 until 4) slot = maxOf(slot, (lab shr (2 * i)) and 3)
				if (slot >= slots) continue
				val at = (k * tableLayer + y * width + x) * 4
				val r = sqrt((table[at] * table[at] + table[at + 1] * table[at + 1] + table[at + 2] * table[at + 2]).toDouble())
				val d = doubleArrayOf(table[at] / r, table[at + 1] / r, table[at + 2] / r)
				val (fi, ax, ay) = LensTable.gridOf(d)
				val ix = ((ax - LensTable.APRON) / LensTable.FACE * n).toInt().coerceIn(0, n - 1)
				val iy = ((ay - LensTable.APRON) / LensTable.FACE * n).toInt().coerceIn(0, n - 1)
				seen[slot]++
				if (inverse[(k * slots + slot) * perLayer + iy * 6 * n + fi * n + ix] and 1 != 0) covered[slot]++
				else if (slot == 1 && why.size < 4) {
					val corners = listOf(0 to 0, 1 to 0, 1 to 1, 0 to 1).map { (ox, oy) ->
						val a2 = (k * tableLayer + (y + oy) * width + x + ox) * 4
						val rr = sqrt((table[a2] * table[a2] + table[a2 + 1] * table[a2 + 1] + table[a2 + 2] * table[a2 + 2]).toDouble()).coerceAtLeast(1e-9)
						val b2 = flagBits[k * tableLayer + (y + oy) * width + x + ox]
						Triple(doubleArrayOf(table[a2] / rr, table[a2 + 1] / rr, table[a2 + 2] / rr), b2 and 3, (b2 ushr 3) and 255)
					}
					var span = 0.0
					for (i in 0 until 4) for (j in i + 1 until 4) span = maxOf(span, kotlin.math.acos((corners[i].first[0] * corners[j].first[0] + corners[i].first[1] * corners[j].first[1] + corners[i].first[2] * corners[j].first[2]).coerceIn(-1.0, 1.0)))
					val da = derivs[at].toDouble(); val db = derivs[at + 1].toDouble(); val dc = derivs[at + 2].toDouble(); val dd = derivs[at + 3].toDouble()
					val slope = maxOf(sqrt(da * da + db * db), sqrt(dc * dc + dd * dd)) / r
					why += "sphere $k ray ($x, $y) dir (%.3f, %.3f, %.3f) on inverse face $fi; cell corners states/labels %s; span %.1f deg, slope %.1f deg/texel, cut %d".format(
						d[0], d[1], d[2], corners.joinToString { "${it.second}/${it.third}" }, Math.toDegrees(span), Math.toDegrees(slope),
						kotlin.math.ceil(maxOf(span, slope) / (3.0 * Math.PI / 2 / n)).toInt().coerceIn(1, 16))
				}
			}
			CreateRelativity.LOGGER.info("{}: crossings covered at their own direction (by slot) {}", label, (0 until slots).joinToString { "${covered[it]}/${seen[it]}" })
			why.forEach { CreateRelativity.LOGGER.info("{}: uncovered: {}", label, it) }
		}
		val foldCounts = (0 until slots).map { slot -> folds.count { (it shr (2 * slot)) and 3 == 3 } }
		CreateRelativity.LOGGER.info("{}: inverse covers (by slot) {}; folded texels (by slot) {}", label, coverage.joinToString(), foldCounts.joinToString())
		// The sample: valid texels, a third anywhere, two thirds within 25 degrees of a hole; slots 0 and 1.
		val holes = sources.filterIsInstance<net.kernelpanicsoft.relativity.spacetime.BlackHole>().map {
			doubleArrayOf(it.x - eye.x, it.y - eye.y, it.z - eye.z).let { v -> val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); DoubleArray(3) { c -> v[c] / l } }
		}
		val centres = sources.filterIsInstance<net.kernelpanicsoft.relativity.spacetime.BlackHole>().map { doubleArrayOf(it.x - eye.x, it.y - eye.y, it.z - eye.z) }
		val random = java.util.Random(5)
		val near = ArrayList<IntArray>()
		val anywhere = ArrayList<IntArray>()
		for (slot in 0 until 2) for (k in 0 until LensTable.SHELLS) for (i in 0 until perLayer) {
			if (inverse[(k * slots + slot) * perLayer + i] and 1 == 0) continue
			val f = (i % (6 * n)) / n
			val d = LensTable.inverseDirection(f, i % (6 * n) - f * n, i / (6 * n))
			val entry = intArrayOf(slot, k, i)
			if (holes.any { h -> h[0] * d[0] + h[1] * d[1] + h[2] * d[2] > Math.cos(Math.toRadians(25.0)) }) near += entry else anywhere += entry
		}
		near.shuffle(random)
		anywhere.shuffle(random)
		val sample = anywhere.take(200) + near.take(400)
		val texel = Math.toRadians(90.0) / LensTable.FACE
		class Seed(val screen: Double, val slotRight: Boolean, val reached: Boolean, val note: String)
		val seeds = sample.parallelStream().map { (slot, k, i) ->
			val f = (i % (6 * n)) / n
			val want = LensTable.inverseDirection(f, i % (6 * n) - f * n, i / (6 * n))
			val g = (inverse[(k * slots + slot) * perLayer + i] ushr 1 and 32767).toDouble() / 32.0 to (inverse[(k * slots + slot) * perLayer + i] ushr 16 and 8191).toDouble() / 32.0
			val face = (g.first / grid).toInt().coerceIn(0, 5)
			val d = LensTable.gridDirection(face, g.first - face * grid, g.second)
			val r = LensTable.shellRadius(k)
			val path = truth.path(d, 3.0 * r + 30.0)
			val a = DoubleArray(3)
			val b = DoubleArray(3)
			var crossing: DoubleArray? = null
			val swept = DoubleArray(centres.size)
			for (j in 1 until path.size) {
				path.point(j, b)
				path.point(j - 1, a)
				for ((h, centre) in centres.withIndex()) {
					val from = DoubleArray(3) { a[it] - centre[it] }
					val to = DoubleArray(3) { b[it] - centre[it] }
					val lf = sqrt(from[0] * from[0] + from[1] * from[1] + from[2] * from[2])
					val lt = sqrt(to[0] * to[0] + to[1] * to[1] + to[2] * to[2])
					if (lf > 1e-6 && lt > 1e-6) swept[h] += kotlin.math.acos(((from[0] * to[0] + from[1] * to[1] + from[2] * to[2]) / (lf * lt)).coerceIn(-1.0, 1.0))
				}
				if (b[0] * b[0] + b[1] * b[1] + b[2] * b[2] < r * r) continue
				val seg = DoubleArray(3) { b[it] - a[it] }
				val len = sqrt(seg[0] * seg[0] + seg[1] * seg[1] + seg[2] * seg[2])
				val u = DoubleArray(3) { seg[it] / len }
				val bb = a[0] * u[0] + a[1] * u[1] + a[2] * u[2]
				val t = -bb + sqrt((bb * bb - (a[0] * a[0] + a[1] * a[1] + a[2] * a[2] - r * r)).coerceAtLeast(0.0))
				crossing = DoubleArray(3) { a[it] + u[it] * t }
				break
			}
			// (Its true image order there: how far round the hole it had wound by then, as the table counts it.)
			val order = swept.maxOfOrNull { it / Math.PI }?.toInt() ?: 0
			if (crossing == null) return@map Seed(Double.NaN, true, false, "slot $slot sphere $k: the light never reaches it")
			// On screen: the miss in the grid (by the derivatives at the nearest grid ray), times a grid texel's angle.
			val gx = (g.first - 0.5).toInt().coerceIn(0, width - 1)
			val gy = (g.second - 0.5).toInt().coerceIn(0, grid - 1)
			val at = (k * tableLayer + gy * width + gx) * 4
			val c = DoubleArray(3) { crossing[it] / r }
			val miss = DoubleArray(3) { want[it] - c[it] }
			val helper = if (kotlin.math.abs(c[1]) > 0.9) doubleArrayOf(1.0, 0.0, 0.0) else doubleArrayOf(0.0, 1.0, 0.0)
			val e1 = doubleArrayOf(helper[1] * c[2] - helper[2] * c[1], helper[2] * c[0] - helper[0] * c[2], helper[0] * c[1] - helper[1] * c[0]).let { v -> val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); DoubleArray(3) { v[it] / l } }
			val e2 = doubleArrayOf(c[1] * e1[2] - c[2] * e1[1], c[2] * e1[0] - c[0] * e1[2], c[0] * e1[1] - c[1] * e1[0])
			val m1 = r * (miss[0] * e1[0] + miss[1] * e1[1] + miss[2] * e1[2])
			val m2 = r * (miss[0] * e2[0] + miss[1] * e2[1] + miss[2] * e2[2])
			val a11 = derivs[at].toDouble(); val a21 = derivs[at + 1].toDouble(); val a12 = derivs[at + 2].toDouble(); val a22 = derivs[at + 3].toDouble()
			val det = a11 * a22 - a12 * a21
			val screen = if (kotlin.math.abs(det) > 1e-12) {
				val du = (a22 * m1 - a12 * m2) / det
				val dv = (-a21 * m1 + a11 * m2) / det
				sqrt(du * du + dv * dv) * texel / pixel
			} else Double.NaN
			Seed(screen, minOf(order, slots - 1) == slot, true, "slot $slot sphere $k grid (%.2f, %.2f): %.2f px on screen, true order $order".format(g.first, g.second, screen))
		}.toList()
		val screens = seeds.map { it.screen }.filter { it.isFinite() }.sorted()
		fun q(list: List<Double>, p: Double) = list.getOrNull(((list.size - 1) * p).toInt())?.let { "%.3f".format(it) } ?: "-"
		CreateRelativity.LOGGER.info("{}: inverse seeds on screen (px) median {}, 90% {}, 99% {}, max {}; over 1 px {} of {}; wrong slot {}; never reached {}",
			label, q(screens, 0.5), q(screens, 0.9), q(screens, 0.99), q(screens, 1.0), screens.count { it > 1.0 }, screens.size,
			seeds.count { !it.slotRight }, seeds.count { !it.reached })
		seeds.filter { !it.slotRight || !it.reached || it.screen > 1.0 }.sortedByDescending { if (it.screen.isFinite()) it.screen else 1e9 }.take(6).forEach {
			CreateRelativity.LOGGER.info("{}: inverse seed: {}", label, it.note)
		}
	}

	/**
	 * The lookup (LensTable.probe: lens_lookup.glsl on the GPU) for points spread round the camera and packed round each
	 * hole, every slot: each image it gives against the true one nearest it (LightTruth, on screen), images it gives
	 * where there's none, and true images it misses.
	 */
	private fun checkLookup(label: String, sources: List<net.kernelpanicsoft.relativity.spacetime.FieldSource<*>>, eye: Vector3d, truth: LightTruth, pixel: Double, inverse: IntArray,
		cone: Pair<FloatArray, Float>? = null) {
		val flags = atLength { LensTable.readFlags() }
		val table = atLength { LensTable.readBack() }
		val grid = LensTable.GRID
		val width = 6 * grid
		// (A missed image explained: the table's nearest ray to it, sphere by sphere (state 1 whole, p partial, . none, and
		// its label's slot), and whether the inverse map seeds the point in that slot on the spheres round it.)
		// (How far, in degrees, the table ray nearest image's direction crosses the point's sphere from the point.)
		fun offOfNearest(pt: FloatArray, image: FloatArray): Double {
			val (f, gx, gy) = LensTable.gridOf(doubleArrayOf(image[0].toDouble(), image[1].toDouble(), image[2].toDouble()))
			val x = f * grid + (gx - 0.5).roundToIntSafe().coerceIn(0, grid - 1)
			val y = (gy - 0.5).roundToIntSafe().coerceIn(0, grid - 1)
			val r = sqrt((pt[0] * pt[0] + pt[1] * pt[1] + pt[2] * pt[2]).toDouble())
			val k = ((LensTable.SHELLS - 1) * Math.log(r / LensTable.NEAR) / Math.log((LensTable.far / LensTable.NEAR).toDouble())).toInt().coerceIn(0, LensTable.SHELLS - 1)
			val at = (k * width * grid + y * width + x) * 4
			val l = sqrt((table[at] * table[at] + table[at + 1] * table[at + 1] + table[at + 2] * table[at + 2]).toDouble()).coerceAtLeast(1e-9)
			return Math.toDegrees(kotlin.math.acos(((table[at] * pt[0] + table[at + 1] * pt[1] + table[at + 2] * pt[2]) / (l * r)).coerceIn(-1.0, 1.0)))
		}
		fun explain(pt: FloatArray, image: FloatArray): String {
			val (f, gx, gy) = LensTable.gridOf(doubleArrayOf(image[0].toDouble(), image[1].toDouble(), image[2].toDouble()))
			val x = f * grid + (gx - 0.5).roundToIntSafe().coerceIn(0, grid - 1)
			val y = (gy - 0.5).roundToIntSafe().coerceIn(0, grid - 1)
			val states = (0 until LensTable.SHELLS).joinToString("") { k ->
				val bits = flags[k * width * grid + y * width + x]
				when (bits and 3) { 1 -> { val label = (bits ushr 3) and 255; var order = 0; for (i in 0 until 4) order = maxOf(order, (label shr (2 * i)) and 3); order.toString() }; 2 -> "p"; else -> "." }
			}
			val r = sqrt((pt[0] * pt[0] + pt[1] * pt[1] + pt[2] * pt[2]).toDouble())
			val kf = (LensTable.SHELLS - 1) * Math.log(r / LensTable.NEAR) / Math.log((LensTable.far / LensTable.NEAR).toDouble())
			val k = kf.toInt().coerceIn(0, LensTable.SHELLS - 2)
			val d = doubleArrayOf(pt[0] / r, pt[1] / r, pt[2] / r)
			val n = LensTable.INVERSE
			val (fi, ix, iy) = LensTable.gridOf(d).let { (ff, a, b) -> Triple(ff, ((a - LensTable.APRON) / LensTable.FACE * n).toInt().coerceIn(0, n - 1), ((b - LensTable.APRON) / LensTable.FACE * n).toInt().coerceIn(0, n - 1)) }
			fun seeded(kk: Int, slot: Int) = inverse[((kk * LensTable.SLOTS + slot) * 6 * n * n) + iy * 6 * n + fi * n + ix] and 1 != 0
			// (How far the ray's crossings on the spheres round the point are from the point's own direction.)
			fun off(kk: Int): Double {
				val at = (kk * width * grid + y * width + x) * 4
				val l = sqrt((table[at] * table[at] + table[at + 1] * table[at + 1] + table[at + 2] * table[at + 2]).toDouble()).coerceAtLeast(1e-9)
				return Math.toDegrees(kotlin.math.acos(((table[at] * d[0] + table[at + 1] * d[1] + table[at + 2] * d[2]) / l).coerceIn(-1.0, 1.0)))
			}
			return "ray face $f (%.1f, %.1f) by sphere [$states]; point at sphere %.2f; seeds slot 0/1 at k: ${seeded(k, 0)}/${seeded(k, 1)}, k+1: ${seeded(k + 1, 0)}/${seeded(k + 1, 1)}; ray's crossings off the point's direction at k %.1f deg, k+1 %.1f deg".format(gx, gy, kf, off(k), off(k + 1))
		}
		val random = java.util.Random(3)
		val holes = sources.filterIsInstance<net.kernelpanicsoft.relativity.spacetime.BlackHole>()
		val points = ArrayList<DoubleArray>()
		while (points.size < 250) {
			val v = DoubleArray(3) { random.nextGaussian() }
			val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
			val r = 1.0 + 60.0 * random.nextDouble()
			points += DoubleArray(3) { v[it] / l * r }
		}
		for (hole in holes) {
			val c = doubleArrayOf(hole.x - eye.x, hole.y - eye.y, hole.z - eye.z)
			var placed = 0
			while (placed < 350) {
				val v = DoubleArray(3) { random.nextGaussian() }
				val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
				val r = 1.6 * hole.schwarzschildRadius + 12.0 * random.nextDouble()
				points += DoubleArray(3) { c[it] + v[it] / l * r }
				placed++
			}
		}
		val slots = LensTable.SLOTS
		val query = FloatArray(points.size * slots * 4)
		for ((i, pt) in points.withIndex()) for (slot in 0 until slots) {
			val at = (i * slots + slot) * 4
			query[at] = pt[0].toFloat(); query[at + 1] = pt[1].toFloat(); query[at + 2] = pt[2].toFloat(); query[at + 3] = slot.toFloat()
		}
		val answer = atLength { LensTable.probe(query) }
		fun angle(a: FloatArray, b: FloatArray): Double {
			val la = sqrt((a[0] * a[0] + a[1] * a[1] + a[2] * a[2]).toDouble())
			val lb = sqrt((b[0] * b[0] + b[1] * b[1] + b[2] * b[2]).toDouble())
			return kotlin.math.acos(((a[0] * b[0] + a[1] * b[1] + a[2] * b[2]) / (la * lb)).coerceIn(-1.0, 1.0))
		}
		class Point(val errors: List<Double>, val residuals: List<Double>, val wrong: Int, val truths: Int, val missed: Int, val unresolved: Int, val notes: List<String>)
		val results = points.indices.toList().parallelStream().map { i ->
			val pt = floatArrayOf(points[i][0].toFloat(), points[i][1].toFloat(), points[i][2].toFloat())
			val drawn = ArrayList<FloatArray>()
			val errors = ArrayList<Double>()
			val residuals = ArrayList<Double>()
			val notes = ArrayList<String>()
			var wrong = 0
			for (slot in 0 until slots) {
				val at = (i * slots + slot) * 4
				if (answer[at + 3] < 0f) continue
				val image = floatArrayOf(answer[at], answer[at + 1], answer[at + 2])
				residuals += answer[at + 3].toDouble() / pixel
				val real = truth.image(pt, image, pixel)
				if (real == null) {
					wrong++
					notes += "slot $slot of (%.1f, %.1f, %.1f): drawn with no true image near (residual %.2f px)".format(pt[0], pt[1], pt[2], answer[at + 3] / pixel)
					continue
				}
				val e = angle(real, image) / pixel
				errors += e
				drawn += image
				if (e > 1.0) notes += "slot $slot of (%.1f, %.1f, %.1f): %.2f px off (residual %.2f px)".format(pt[0], pt[1], pt[2], e, answer[at + 3] / pixel)
			}
			// The true images: from the drawn ones, straight, and round each hole's shadow.
			val seeds = ArrayList<FloatArray>(drawn)
			for (hole in holes) {
				val c = doubleArrayOf(hole.x - eye.x, hole.y - eye.y, hole.z - eye.z)
				val l = sqrt(c[0] * c[0] + c[1] * c[1] + c[2] * c[2])
				val n = DoubleArray(3) { c[it] / l }
				val helper = if (kotlin.math.abs(n[1]) > 0.9) doubleArrayOf(1.0, 0.0, 0.0) else doubleArrayOf(0.0, 1.0, 0.0)
				val e1 = doubleArrayOf(helper[1] * n[2] - helper[2] * n[1], helper[2] * n[0] - helper[0] * n[2], helper[0] * n[1] - helper[1] * n[0]).let { v -> val m = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); DoubleArray(3) { v[it] / m } }
				val e2 = doubleArrayOf(n[1] * e1[2] - n[2] * e1[1], n[2] * e1[0] - n[0] * e1[2], n[0] * e1[1] - n[1] * e1[0])
				val ring = 2.6 * hole.schwarzschildRadius / l
				for (j in 0 until 8) {
					val t = Math.PI * 2 * j / 8
					for (scale in doubleArrayOf(1.05, 1.4)) {
						seeds += FloatArray(3) { (n[it] + ring * scale * (Math.cos(t) * e1[it] + Math.sin(t) * e2[it])).toFloat() }
					}
				}
			}
			// (In a view cone: only the true images in it count.)
			val real = truth.images(pt, seeds, pixel, distinct = 2.0 * pixel, skipNear = 1.0 * pixel).filter { image ->
				cone == null || (image[0] * cone.first[0] + image[1] * cone.first[1] + image[2] * cone.first[2]) /
					sqrt((image[0] * image[0] + image[1] * image[1] + image[2] * image[2]).toDouble()) >= cone.second
			}
			var missed = 0
			var unresolved = 0
			for (image in real) {
				if (drawn.none { angle(it, image) / pixel <= 1.0 }) {
					// (Unresolved: the table too coarse there to place its light: its nearest ray crosses the point's
					// sphere more than 2 degrees from the point. A strongly demagnified image, counted apart.)
					if (offOfNearest(pt, image) > 2.0) {
						unresolved++
						continue
					}
					missed++
					notes += "(%.1f, %.1f, %.1f): true image (%.3f, %.3f, %.3f) missed: %s".format(pt[0], pt[1], pt[2], image[0], image[1], image[2], explain(pt, image))
				}
			}
			Point(errors, residuals, wrong, real.size, missed, unresolved, notes)
		}.toList()
		val errors = results.flatMap { it.errors }.sorted()
		val residuals = results.flatMap { it.residuals }.sorted()
		fun q(list: List<Double>, p: Double) = list.getOrNull(((list.size - 1) * p).toInt())?.let { "%.3f".format(it) } ?: "-"
		CreateRelativity.LOGGER.info("{}: lookup: {} points, {} images drawn; error (px) median {}, 90% {}, 99% {}, max {}; over 1 px {}; drawn with no image {}; true images {}, missed {} (and {} unresolved: the table too coarse there); residual (px) median {}, 99% {}",
			label, points.size, errors.size + results.sumOf { it.wrong }, q(errors, 0.5), q(errors, 0.9), q(errors, 0.99), q(errors, 1.0), errors.count { it > 1.0 },
			results.sumOf { it.wrong }, results.sumOf { it.truths }, results.sumOf { it.missed }, results.sumOf { it.unresolved }, q(residuals, 0.5), q(residuals, 0.99))
		results.flatMap { it.notes }.take(10).forEach { CreateRelativity.LOGGER.info("{}: lookup: {}", label, it) }
	}
}

/**
 * The table's derivatives by the camera's place (what a partial rebuild reprojects by): the table built again with the
 * camera [move]d, against the first table corrected by them (on screen, by its grid derivatives), and uncorrected.
 */
private fun checkCamera(label: String, sources: List<net.kernelpanicsoft.relativity.spacetime.FieldSource<*>>, eye: Vector3d, table: FloatArray,
	derivs: FloatArray, pixel: Double, far: Float) {
	val move = doubleArrayOf(0.3, 0.2, -0.25)
	val (camera, moved) = atLength {
		val camera = LensTable.readCameraDerivs()
		LensTable.invalidate()
		LensTable.prepare(sources, Vector3d(eye).add(move[0], move[1], move[2]), far)
		val moved = LensTable.readBack()
		CreateRelativity.LOGGER.info("{}: moved build: anchor ({}) against eye ({}), builds {}, blocks: {}", label, LensTable.anchor, eye, LensTable.builds, LensTable.blockSummary())
		LensTable.invalidate()
		LensTable.prepare(sources, eye, far)
		camera to moved
	}
	val grid = LensTable.GRID
	val layer = 6 * grid * grid
	val texel = Math.toRadians(90.0) / LensTable.FACE
	val corrected = ArrayList<Double>()
	val plain = ArrayList<Double>()
	var shown = 0
	for (k in 0 until LensTable.SHELLS) for (i in 0 until layer step 5) {
		val at = (k * layer + i) * 4
		if (table[at + 3] != 1f || moved[at + 3] != 1f) continue
		val c = DoubleArray(3) { table[at + it].toDouble() }
		val r = sqrt(c[0] * c[0] + c[1] * c[1] + c[2] * c[2])
		val n = DoubleArray(3) { c[it] / r }
		val helper = if (kotlin.math.abs(n[1]) > 0.9) doubleArrayOf(1.0, 0.0, 0.0) else doubleArrayOf(0.0, 1.0, 0.0)
		val e1 = doubleArrayOf(helper[1] * n[2] - helper[2] * n[1], helper[2] * n[0] - helper[0] * n[2], helper[0] * n[1] - helper[1] * n[0]).let { v -> val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); DoubleArray(3) { v[it] / l } }
		val e2 = doubleArrayOf(n[1] * e1[2] - n[2] * e1[1], n[2] * e1[0] - n[0] * e1[2], n[0] * e1[1] - n[1] * e1[0])
		val a = (2 * k * layer + i) * 4
		val b = ((2 * k + 1) * layer + i) * 4
		val t1 = camera[a] * move[0] + camera[a + 2] * move[1] + camera[b] * move[2]
		val t2 = camera[a + 1] * move[0] + camera[a + 3] * move[1] + camera[b + 1] * move[2]
		val predicted = DoubleArray(3) { c[it] + t1 * e1[it] + t2 * e2[it] }
		val truth = DoubleArray(3) { moved[at + it].toDouble() }
		// On screen: a miss on the sphere, through the grid derivatives, in grid texels, times a texel's angle.
		fun screen(p: DoubleArray): Double {
			val m = DoubleArray(3) { truth[it] - p[it] * (r / sqrt(p[0] * p[0] + p[1] * p[1] + p[2] * p[2])) }
			val m1 = m[0] * e1[0] + m[1] * e1[1] + m[2] * e1[2]
			val m2 = m[0] * e2[0] + m[1] * e2[1] + m[2] * e2[2]
			val a11 = derivs[at].toDouble(); val a21 = derivs[at + 1].toDouble(); val a12 = derivs[at + 2].toDouble(); val a22 = derivs[at + 3].toDouble()
			val det = a11 * a22 - a12 * a21
			if (kotlin.math.abs(det) < 1e-12) return Double.NaN
			val du = (a22 * m1 - a12 * m2) / det
			val dv = (-a21 * m1 + a11 * m2) / det
			return sqrt(du * du + dv * dv) * texel / pixel
		}
		val e = screen(predicted)
		val p0 = screen(c)
		if (e.isFinite()) corrected += e
		if (p0.isFinite()) plain += p0
		if (e > 2.0 && shown < 4) {
			shown++
			CreateRelativity.LOGGER.info("{}: camera derivative miss: sphere {} ray {}: corrected {} px, uncorrected {} px", label, k, i, "%.2f".format(e), "%.2f".format(p0))
		}
	}
	corrected.sort()
	plain.sort()
	// The truth: the CPU's light from both cameras along the same directions (a sample of the table's whole crossings),
	// how far each crossing moves (on screen, by the table's grid derivatives), and what the stored derivatives say.
	run {
		val here = LightTruth(sources, eye, Quaternionf())
		val there = LightTruth(sources, Vector3d(eye).add(move[0], move[1], move[2]), Quaternionf())
		val random = java.util.Random(9)
		val picks = ArrayList<IntArray>()
		while (picks.size < 300) {
			val k = random.nextInt(LensTable.SHELLS)
			val i = random.nextInt(layer)
			if (table[(k * layer + i) * 4 + 3] == 1f && (i % (6 * grid)) % grid in 1 until grid - 1 && i / (6 * grid) in 1 until grid - 1) picks += intArrayOf(k, i)
		}
		fun crossing(t: LightTruth, d: DoubleArray, r: Double): DoubleArray? {
			val path = t.path(d, 3.0 * r + 30.0)
			val a = DoubleArray(3)
			val b = DoubleArray(3)
			for (j in 1 until path.size) {
				path.point(j, b)
				if (b[0] * b[0] + b[1] * b[1] + b[2] * b[2] < r * r) continue
				path.point(j - 1, a)
				val seg = DoubleArray(3) { b[it] - a[it] }
				val len = sqrt(seg[0] * seg[0] + seg[1] * seg[1] + seg[2] * seg[2])
				val u = DoubleArray(3) { seg[it] / len }
				val bb = a[0] * u[0] + a[1] * u[1] + a[2] * u[2]
				val t2 = -bb + sqrt((bb * bb - (a[0] * a[0] + a[1] * a[1] + a[2] * a[2] - r * r)).coerceAtLeast(0.0))
				return DoubleArray(3) { a[it] + u[it] * t2 }
			}
			return null
		}
		val truthMoves = ArrayList<Double>()
		val storedMoves = ArrayList<Double>()
		val movedVsTruth = ArrayList<Double>()
		val movedVsBase = ArrayList<Double>()
		for ((k, i) in picks) {
			val x = i % (6 * grid)
			val face = x / grid
			val d = LensTable.gridDirection(face, (x % grid) + 0.5, (i / (6 * grid)) + 0.5)
			val r = LensTable.shellRadius(k)
			val p0 = crossing(here, d, r) ?: continue
			val p1 = crossing(there, d, r) ?: continue
			val at = (k * layer + i) * 4
			val n = DoubleArray(3) { p0[it] / r }
			val helper = if (kotlin.math.abs(n[1]) > 0.9) doubleArrayOf(1.0, 0.0, 0.0) else doubleArrayOf(0.0, 1.0, 0.0)
			val e1 = doubleArrayOf(helper[1] * n[2] - helper[2] * n[1], helper[2] * n[0] - helper[0] * n[2], helper[0] * n[1] - helper[1] * n[0]).let { v -> val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); DoubleArray(3) { v[it] / l } }
			val e2 = doubleArrayOf(n[1] * e1[2] - n[2] * e1[1], n[2] * e1[0] - n[0] * e1[2], n[0] * e1[1] - n[1] * e1[0])
			val a11 = derivs[at].toDouble(); val a21 = derivs[at + 1].toDouble(); val a12 = derivs[at + 2].toDouble(); val a22 = derivs[at + 3].toDouble()
			val det = a11 * a22 - a12 * a21
			if (kotlin.math.abs(det) < 1e-12) continue
			fun px(m1: Double, m2: Double): Double {
				val du = (a22 * m1 - a12 * m2) / det
				val dv = (-a21 * m1 + a11 * m2) / det
				return sqrt(du * du + dv * dv) * texel / pixel
			}
			val m = DoubleArray(3) { p1[it] - p0[it] }
			truthMoves += px(m[0] * e1[0] + m[1] * e1[1] + m[2] * e1[2], m[0] * e2[0] + m[1] * e2[1] + m[2] * e2[2])
			// (The moved build's own crossing against the truth from the moved camera, and against the first build's.)
			val mv = DoubleArray(3) { moved[at + it].toDouble() }
			if (moved[at + 3] == 1f) {
				val q1 = DoubleArray(3) { p1[it] - mv[it] }
				movedVsTruth += px(q1[0] * e1[0] + q1[1] * e1[1] + q1[2] * e1[2], q1[0] * e2[0] + q1[1] * e2[1] + q1[2] * e2[2])
				val q2 = DoubleArray(3) { mv[it] - table[at + it] }
				movedVsBase += px(q2[0] * e1[0] + q2[1] * e1[1] + q2[2] * e1[2], q2[0] * e2[0] + q2[1] * e2[1] + q2[2] * e2[2])
			}
			val ca = (2 * k * layer + i) * 4
			val cb = ((2 * k + 1) * layer + i) * 4
			storedMoves += px(camera[ca] * move[0] + camera[ca + 2] * move[1] + camera[cb] * move[2], camera[ca + 1] * move[0] + camera[ca + 3] * move[1] + camera[cb + 1] * move[2])
		}
		truthMoves.sort()
		storedMoves.sort()
		movedVsTruth.sort()
		movedVsBase.sort()
		fun q2(list: List<Double>, p: Double) = list.getOrNull(((list.size - 1) * p).toInt())?.let { "%.3f".format(it) } ?: "-"
		CreateRelativity.LOGGER.info("{}: camera moved: crossings truly move (CPU, px) median {}, 90% {}, 99% {}; the stored derivatives say median {}, 90% {}, 99% {} ({} crossings)",
			label, q2(truthMoves, 0.5), q2(truthMoves, 0.9), q2(truthMoves, 0.99), q2(storedMoves, 0.5), q2(storedMoves, 0.9), q2(storedMoves, 0.99), truthMoves.size)
		CreateRelativity.LOGGER.info("{}: camera moved: the moved build against the truth from there (px) median {}, 90% {}; against the first build median {}, 90% {} ({} crossings)",
			label, q2(movedVsTruth, 0.5), q2(movedVsTruth, 0.9), q2(movedVsBase, 0.5), q2(movedVsBase, 0.9), movedVsTruth.size)
	}
	fun q(list: List<Double>, p: Double) = list.getOrNull(((list.size - 1) * p).toInt())?.let { "%.3f".format(it) } ?: "-"
	CreateRelativity.LOGGER.info("{}: camera moved {} blocks: corrected by its derivatives (px) median {}, 90% {}, 99% {}, max {}, over 0.5 px {} of {}; uncorrected median {}, 90% {}, 99% {}, over 0.5 px {}",
		label, "%.2f".format(sqrt(move.sumOf { it * it })), q(corrected, 0.5), q(corrected, 0.9), q(corrected, 0.99), q(corrected, 1.0),
		corrected.count { it > 0.5 }, corrected.size, q(plain, 0.5), q(plain, 0.9), q(plain, 0.99), plain.count { it > 0.5 })
}

private fun Double.roundToIntSafe(): Int = if (isFinite()) Math.round(this).toInt() else 0
