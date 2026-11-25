package net.kernelpanicsoft.relativity.gametest

import net.kernelpanicsoft.relativity.spacetime.ofKind

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.relativity.CreateRelativity
import net.kernelpanicsoft.relativity.client.SpacetimeDebugRenderer
import net.kernelpanicsoft.relativity.client.lens.LensWavefront
import net.kernelpanicsoft.relativity.spacetime.BlackHole
import net.kernelpanicsoft.relativity.spacetime.SpacetimeField
import org.joml.Quaternionf
import org.joml.Vector3d
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The GPU wavefront (LensWavefront) against the CPU's light (LightTruth), in each scene: built (timed), read back, and
 * a world point's images found in its tubes (physics-core's WavefrontPrototypeTest's lookup), for points along true
 * light paths packed round the hole: launch error in pixels per image order, and points with no image found. Logged.
 */
@Suppress("unused")
class LensWavefrontTest {
	private class Scene(val name: String, val setup: List<String>, val pose: String)

	private val scenes = listOf(
		Scene("lone hole", listOf("relativity bh create 0.5 -54 0.5 2 0"), "-14.5 -54 0.5 -90 10"),
		Scene("spin 0.9", listOf("relativity bh create 0.5 -54 0.5 2 0.9"), "-14.5 -54 0.5 -90 10"),
	)

	private val only = System.getProperty("relativity.gate")?.split(",")?.map { it.trim() }?.toSet()

	@ClientGameTest
	fun ClientGameTestContext.lensWavefront() {
		if (!ClientTestInput.selected("lensWavefront")) return
		runOnClient { minecraft ->
			minecraft.options.renderDistance().set(8)
			minecraft.options.hideGui = true
			SpacetimeDebugRenderer.hidden = true
		}
		withTestWorld {
			try {
				waitTicks(60)
				for (command in listOf("gamemode spectator @a", "difficulty peaceful", "gamerule doMobSpawning false",
					"gamerule relativityBlackHoleGrowth false")) command(command)
				for (scene in scenes.filter { only == null || it.name.replace(" ", "_") in only }) {
					command("relativity bh clear")
					scene.setup.forEach { command(it) }
					command("tp @a ${scene.pose}")
					waitTicks(40)
					try {
						check(scene)
					} catch (e: Throwable) {
						CreateRelativity.LOGGER.error("Lens wavefront, {}: failed", scene.name, e)
					}
				}
			} catch (e: Throwable) {
				CreateRelativity.LOGGER.error("Lens wavefront: failed", e)
			}
		}
	}

	private class Built(val eye: Vector3d, val sources: List<net.kernelpanicsoft.relativity.spacetime.FieldSource<*>>, val pixel: Double, val millis: List<Double>)

	private fun check(scene: Scene) {
		val label = "Lens wavefront, ${scene.name}"
		val reach = System.getProperty("relativity.waveTestReach", "60").toFloat()
		val built = atLength { minecraft ->
			val camera = minecraft.gameRenderer.mainCamera.position
			val eye = Vector3d(camera.x, camera.y, camera.z)
			val sources = SpacetimeField.sources(minecraft.level!!)
			val pixel = Math.toRadians(70.0) / 1080.0
			// (Built three times, the best kept: the first after a cold compile.)
			val millis = ArrayList<Double>()
			repeat(3) {
				if (!LensWavefront.build(sources, eye, reach, pixel.toFloat())) return@atLength null
				millis += LensWavefront.buildMillis
			}
			LensWavefront.waveLog.forEach { CreateRelativity.LOGGER.info("{}: {}", "Lens wavefront, ${scene.name}", it) }
			Built(eye, sources, pixel, millis)
		}
		if (built == null) {
			CreateRelativity.LOGGER.error("{}: couldn't be built (see the log for its compile)", label)
			return
		}
		val leaves = atLength { LensWavefront.readLeaves() }
		val levels = (0 until leaves.size / 4).groupingBy { 12 - Integer.numberOfTrailingZeros(leaves[4 * it + 3]) }.eachCount().toSortedMap()
		val st = LensWavefront.indexStats
		CreateRelativity.LOGGER.info("{}: built in {} ms (best of {}), {} rays, {} leaves {}, unresolved {}, refused {}; index in {} ms: {} entries ({} refused), {} patches, {} unmatched, {} torn",
			label, "%.1f".format(built.millis.min()), built.millis.size, LensWavefront.rayCount, LensWavefront.leafCount, levels, LensWavefront.unresolved,
			LensWavefront.overflow, "%.1f".format(LensWavefront.indexMillis), st[0], st[1], st[2], st[3], st[4])
		score(label, built, reach.toDouble(), leaves)
	}

	private fun faceOf(d: DoubleArray): Triple<Int, Double, Double> {
		val ab = doubleArrayOf(abs(d[0]), abs(d[1]), abs(d[2]))
		val axis = if (ab[0] >= ab[1] && ab[0] >= ab[2]) 0 else if (ab[1] >= ab[2]) 1 else 2
		val f = 2 * axis + if (d[axis] < 0) 1 else 0
		val t = 1.0 / ab[axis]
		return Triple(f, (d[(axis + 1) % 3] * t + 1.0) / 2.0, (d[(axis + 2) % 3] * t + 1.0) / 2.0)
	}

	private fun unit(v: DoubleArray): DoubleArray { val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); return doubleArrayOf(v[0] / l, v[1] / l, v[2] / l) }

	private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
	private fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])

	/** Points along true light paths packed round the hole (each with its true launch and order), looked up on the GPU. */
	private fun score(label: String, built: Built, reach: Double, leaves: IntArray) {
		val hole = built.sources.ofKind(net.kernelpanicsoft.relativity.spacetime.BlackHoleKind).first()
		val centre = doubleArrayOf(hole.x - built.eye.x, hole.y - built.eye.y, hole.z - built.eye.z)
		val axis = centre.let { v -> val l = sqrt(dot(v, v)); DoubleArray(3) { v[it] / l } }
		val e1 = cross(axis, doubleArrayOf(0.0, 1.0, 0.0)).let { v -> val l = sqrt(dot(v, v)); DoubleArray(3) { v[it] / l } }
		val e2 = cross(axis, e1)
		val truth = LightTruth(built.sources, built.eye, Quaternionf())
		val random = java.util.Random(4)
		val launches = List(1500) { n -> (if (n < 1100) 0.45 * random.nextDouble() else PI * random.nextDouble()) to 2.0 * PI * random.nextDouble() }
		val probes = java.util.Collections.synchronizedList(ArrayList<DoubleArray>())
		launches.parallelStream().forEach { (a, b) ->
			val d = DoubleArray(3) { k -> cos(a) * axis[k] + sin(a) * (cos(b) * e1[k] + sin(b) * e2[k]) }
			val path = truth.path(d, 3.0 * reach)
			val point = DoubleArray(3)
			val prev = DoubleArray(3)
			var swept = 0.0
			path.point(0, prev)
			for (p in 1 until path.size) {
				path.point(p, point)
				val from = DoubleArray(3) { prev[it] - centre[it] }
				val to = DoubleArray(3) { point[it] - centre[it] }
				swept += acos((dot(from, to) / sqrt(dot(from, from) * dot(to, to))).coerceIn(-1.0, 1.0))
				System.arraycopy(point, 0, prev, 0, 3)
				val order = (swept / PI).toInt()
				if (order > 2) break
				val rho = sqrt(dot(point, point))
				if (rho < 1.0 || rho > reach - 2.0 || p % 15 != 0) continue
				probes += doubleArrayOf(point[0], point[1], point[2], d[0], d[1], d[2], order.toDouble())
			}
		}
		val images = LensWavefront.IMAGES
		val flat = FloatArray(4 * probes.size) { i -> if (i % 4 == 3) 0f else probes[i / 4][i % 4].toFloat() }
		val out = atLength { LensWavefront.probe(flat, (2.0 * built.pixel).toFloat()) }
		val errors = Array(3) { ArrayList<Double>() }
		val misses = IntArray(3)
		val wrongOrder = IntArray(3)
		val counts = IntArray(images + 1)
		for ((i, probe) in probes.withIndex()) {
			val base = i * (images + 1) * 4
			val n = out[base].toInt().coerceIn(0, images)
			counts[n]++
			val order = probe[6].toInt()
			var best = Double.POSITIVE_INFINITY
			var bestOrder = -1
			for (m in 0 until n) {
				val at = base + 4 * (1 + m)
				val g = doubleArrayOf(out[at].toDouble(), out[at + 1].toDouble(), out[at + 2].toDouble())
				val e = acos((dot(g, doubleArrayOf(probe[3], probe[4], probe[5])) / sqrt(dot(g, g))).coerceIn(-1.0, 1.0)) / built.pixel
				if (e < best) { best = e; bestOrder = out[at + 3].toInt() % 4 }
			}
			if (best < 20.0) {
				errors[order] += best
				if (bestOrder != order) wrongOrder[order]++
			} else misses[order]++
		}
		fun stat(which: Int): String {
			val v = probes.indices.map { out[it * (images + 1) * 4 + which].toDouble() }.sorted()
			return "median %.0f, 90%% %.0f, max %.0f".format(v[v.size / 2], v[v.size * 9 / 10], v.last())
		}
		// (Are the many images real? For points with 5 or more, each image's light traced on the CPU: how near it passes.)
		run {
			val many = probes.indices.filter { out[it * (images + 1) * 4].toInt() >= 5 }.take(200)
			val nearest = java.util.Collections.synchronizedList(ArrayList<Double>())
			many.parallelStream().forEach { i ->
				val probe = probes[i]
				val base = i * (images + 1) * 4
				val x = doubleArrayOf(probe[0], probe[1], probe[2])
				for (m in 0 until out[base].toInt().coerceIn(0, images)) {
					val at = base + 4 * (1 + m)
					val g = doubleArrayOf(out[at].toDouble(), out[at + 1].toDouble(), out[at + 2].toDouble()).let { v -> val l = sqrt(dot(v, v)); DoubleArray(3) { v[it] / l } }
					val path = truth.path(g, 3.0 * reach)
					val q = DoubleArray(3)
					var best = Double.POSITIVE_INFINITY
					for (k in 0 until path.size) { path.point(k, q); best = minOf(best, sqrt((0..2).sumOf { (q[it] - x[it]) * (q[it] - x[it]) })) }
					// (As an angle seen from the camera: a miss of d at the point's distance.)
					nearest += best / sqrt(dot(x, x)) / built.pixel
				}
			}
			val v = nearest.sorted()
			if (v.isNotEmpty()) CreateRelativity.LOGGER.info("{}: GPU images at points with 5+ images ({} points, {} images): their light passes the point within (px) median {}, 75% {}, 90% {}; over 5 px {}",
				label, many.size, v.size, "%.2f".format(v[v.size / 2]), "%.2f".format(v[v.size * 3 / 4]), "%.2f".format(v[v.size * 9 / 10]), v.count { it > 5.0 })
		}
		CreateRelativity.LOGGER.info("{}: GPU probe: {} points in {} ms; images per point {}; entries walked {}; patches inverted {}", label, probes.size,
			"%.1f".format(LensWavefront.probeMillis), counts.withIndex().joinToString { "${it.index}: ${it.value}" }, stat(1), stat(2))
		// (Order 0's bad points: misses and over 1 px, where they are.)
		run {
			val bad = ArrayList<String>()
			val missR = ArrayList<Double>(); val missOff = ArrayList<Double>(); val wideR = ArrayList<Double>(); val wideOff = ArrayList<Double>()
			val missImages = IntArray(images + 1)
			val missWalked = ArrayList<Double>(); val missInverted = ArrayList<Double>()
			val missLevels = java.util.TreeMap<Int, Int>()
			val missNotes = ArrayList<String>()
			var missDetail: Pair<DoubleArray, Int>? = null
			var missImagesText = ""
			val missLeaves = ArrayList<Pair<DoubleArray, Int>>()
			for ((i, probe) in probes.withIndex()) {
				if (probe[6].toInt() != (System.getProperty("relativity.missOrder") ?: "0").toInt()) continue
				val base = i * (images + 1) * 4
				val n = out[base].toInt().coerceIn(0, images)
				var best = Double.POSITIVE_INFINITY
				for (m in 0 until n) {
					val at = base + 4 * (1 + m)
					val g = doubleArrayOf(out[at].toDouble(), out[at + 1].toDouble(), out[at + 2].toDouble())
					best = minOf(best, acos((dot(g, doubleArrayOf(probe[3], probe[4], probe[5])) / sqrt(dot(g, g))).coerceIn(-1.0, 1.0)) / built.pixel)
				}
				val r = sqrt(probe[0] * probe[0] + probe[1] * probe[1] + probe[2] * probe[2])
				val off = acos(dot(doubleArrayOf(probe[3], probe[4], probe[5]), axis).coerceIn(-1.0, 1.0))
				if (best >= 20.0) {
					missR += r; missOff += off; missImages[n]++
					missWalked += out[base + 1].toDouble(); missInverted += out[base + 2].toDouble()
					// (The leaf holding its true launch: its level.)
					val (f, fa, fb) = faceOf(doubleArrayOf(probe[3], probe[4], probe[5]))
					val unit = LensWavefront.UNIT
					val l = (0 until leaves.size / 4).firstOrNull { k -> leaves[4 * k] == f && fa * unit >= leaves[4 * k + 1] && fa * unit <= leaves[4 * k + 1] + leaves[4 * k + 3] &&
						fb * unit >= leaves[4 * k + 2] && fb * unit <= leaves[4 * k + 2] + leaves[4 * k + 3] }
					val level = if (l == null) -1 else 12 - Integer.numberOfTrailingZeros(leaves[4 * l + 3])
					missLevels[level] = (missLevels[level] ?: 0) + 1
					if (missDetail == null && n >= 2 && l != null && off > 0.33 && off < 0.45) {
						missDetail = probe to l
						missImagesText = (0 until n).joinToString { m -> val at = base + 4 * (1 + m)
							val g = doubleArrayOf(out[at].toDouble(), out[at + 1].toDouble(), out[at + 2].toDouble())
							"order ${out[at + 3].toInt()} at %.1f px".format(acos((dot(g, doubleArrayOf(probe[3], probe[4], probe[5])) / sqrt(dot(g, g))).coerceIn(-1.0, 1.0)) / built.pixel) }
					}
					if (l != null && missLeaves.size < 200) missLeaves += probe to l
					if (missNotes.size < 4 && n == 0) missNotes += "miss at r %.2f (sphere place %.2f), launch face %d (%.4f, %.4f), leaf %s, walked %.0f, inverted %.0f".format(r,
						Math.log(r / 0.5) / Math.log(reach / 0.5) * (LensWavefront.SPHERES - 1), f, fa, fb, l?.let { k -> (0..3).map { leaves[4 * k + it] } }, out[base + 1], out[base + 2])
				}
				else if (best > 1.0) { wideR += r; wideOff += off; if (bad.size < 6) bad += "%.1f px at r %.1f, launch %.3f rad off the hole, %d images".format(best, r, off, n) }
			}
			fun med(l: List<Double>) = l.sorted().let { if (it.isEmpty()) "-" else "%.2f (10%% %.2f, 90%% %.2f)".format(it[it.size / 2], it[it.size / 10], it[it.size * 9 / 10]) }
			CreateRelativity.LOGGER.info("{}: GPU order 0 misses: r {}, launch off the hole {}, images found {}; over 1 px: r {}, off {}", label, med(missR), med(missOff),
				missImages.withIndex().joinToString { "${it.index}: ${it.value}" }, med(wideR), med(wideOff))
			bad.forEach { CreateRelativity.LOGGER.info("{}:   {}", label, it) }
			CreateRelativity.LOGGER.info("{}: GPU order 0 misses: walked {}, inverted {}, by the level of the leaf holding the true launch {}", label, med(missWalked), med(missInverted), missLevels)
			missNotes.forEach { CreateRelativity.LOGGER.info("{}:   {}", label, it) }
			// (Debug: the first miss's leaf rebuilt on the CPU from the read-back crossings: its corners on the point's
			// spheres, and the point inverted in the patch there.)
			// (The GPU's capture against the CPU's, at the corners of the leaves holding the misses' true launches.)
			run {
				val heads = atLength { LensWavefront.readHeads() }
				val slotOf = HashMap<Int, Int>()
				for (k in 0 until heads.size / 4) slotOf[heads[4 * k]] = k
				val cpu = LightTruth(built.sources, built.eye, Quaternionf())
				var agree = 0; var gpuOnly = 0; var cpuOnly = 0; var trueEscapes = 0
				for ((probe, leaf) in missLeaves) {
					val c = IntArray(4) { leaves[4 * leaf + it] }
					if (cpu.path(doubleArrayOf(probe[3], probe[4], probe[5]), 3.0 * reach).end == net.kernelpanicsoft.relativity.physics.integrate.LightPath.End.LENGTH) trueEscapes++
					for ((a, b) in listOf(c[1] to c[2], c[1] + c[3] to c[2], c[1] to c[2] + c[3], c[1] + c[3] to c[2] + c[3])) {
						val sl = slotOf[(c[0] shl 26) or (a shl 13) or b] ?: continue
						val gpuCaught = (heads[4 * sl + 2] and 1) == 1
						val axisF = c[0] / 2
						val d = DoubleArray(3)
						d[axisF] = if (c[0] % 2 == 0) 1.0 else -1.0
						d[(axisF + 1) % 3] = 2.0 * a / LensWavefront.UNIT - 1.0
						d[(axisF + 2) % 3] = 2.0 * b / LensWavefront.UNIT - 1.0
						val l = sqrt(dot(d, d))
						val cpuCaught = cpu.path(DoubleArray(3) { d[it] / l }, 3.0 * reach).end != net.kernelpanicsoft.relativity.physics.integrate.LightPath.End.LENGTH
						if (gpuCaught == cpuCaught) agree++ else if (gpuCaught) gpuOnly++ else cpuOnly++
					}
				}
				CreateRelativity.LOGGER.info("{}: capture at the misses' leaves' corners ({} misses, {} of whose true light escapes): GPU and CPU agree {}, GPU only captured {}, CPU only captured {}",
					label, missLeaves.size, trueEscapes, agree, gpuOnly, cpuOnly)
			}
			missDetail?.let { (probe, leaf) ->
				val (heads, crossings) = atLength { LensWavefront.readHeads() to LensWavefront.readCrossings() }
				val slot = HashMap<Int, Int>()
				for (k in 0 until heads.size / 4) slot[heads[4 * k]] = k
				val c = IntArray(4) { leaves[4 * leaf + it] }
				val keys = listOf(intArrayOf(c[1], c[2]), intArrayOf(c[1] + c[3], c[2]), intArrayOf(c[1], c[2] + c[3]), intArrayOf(c[1] + c[3], c[2] + c[3])).map { (c[0] shl 26) or (it[0] shl 13) or it[1] }
				val r = sqrt(probe[0] * probe[0] + probe[1] * probe[1] + probe[2] * probe[2])
				val n = DoubleArray(3) { probe[it] / r }
				val place = Math.log(r / 0.5) / Math.log(reach / 0.5) * (LensWavefront.SPHERES - 1)
				fun oct(x: Float, y: Float): DoubleArray {
					val v = doubleArrayOf(x.toDouble(), y.toDouble(), 1.0 - abs(x.toDouble()) - abs(y.toDouble()))
					val t = maxOf(-v[2], 0.0)
					v[0] -= t * (if (v[0] >= 0) 1.0 else -1.0); v[1] -= t * (if (v[1] >= 0) 1.0 else -1.0)
					val l = sqrt(dot(v, v)); return DoubleArray(3) { v[it] / l }
				}
				for (sphere in listOf(Math.floor(place).toInt(), Math.floor(place).toInt() + 1)) {
					val text = StringBuilder("sphere $sphere:")
					for ((q, key) in keys.withIndex()) {
						val s0 = slot[key]
						if (s0 == null) { text.append(" corner $q: no ray;"); continue }
						val count = heads[4 * s0 + 1]
						val found = (0 until count).map { m -> m to crossings[LensWavefront.CROSS_STRIDE * (s0 * LensWavefront.CROSSINGS + m) + 4] }.filter { (it.second and 63) == sphere }
						text.append(" corner $q (${count} crossings, end ${heads[4 * s0 + 2] and 1}):")
						for ((m, meta) in found) {
							val at = LensWavefront.CROSS_STRIDE * (s0 * LensWavefront.CROSSINGS + m)
							val d = oct(java.lang.Float.intBitsToFloat(crossings[at]), java.lang.Float.intBitsToFloat(crossings[at + 1]))
							val ha = crossings[at + 2]; val hb = crossings[at + 3]
							fun half(w: Int, hi: Boolean) = java.lang.Float.float16ToFloat((if (hi) w ushr 16 else w and 0xFFFF).toShort())
							text.append(" #$m meta 0x%x dir (%.5f, %.5f, %.5f) da (%.3f, %.3f) db (%.3f, %.3f);".format(meta, d[0], d[1], d[2], half(ha, false), half(ha, true), half(hb, false), half(hb, true)))
						}
					}
					CreateRelativity.LOGGER.info("{}:   {}", label, text)
				}
				// (Where the index has this leaf: every entry of it, its bucket; against the point's own keys.)
				val (bucketTable, entryTable) = atLength { LensWavefront.readBuckets() to LensWavefront.readEntries() }
				val ofLeaf = ArrayList<String>()
				val pointKeys = HashSet<Int>()
				val pab = faceOf(n)
				for (sphere in listOf(Math.floor(place).toInt(), Math.floor(place).toInt() + 1)) for (level in 0..10) {
					val cells = 1 shl level
					val u = (pab.second * cells).toInt().coerceIn(0, cells - 1); val v = (pab.third * cells).toInt().coerceIn(0, cells - 1)
					pointKeys += (level shl 28) or (pab.first shl 25) or (sphere shl 20) or (v shl 10) or u
				}
				var listedForPoint = 0
				val listLength = HashMap<Int, Int>()
				for (h in 0 until bucketTable.size / 2) {
					val key = bucketTable[2 * h]
					if (key == -1) continue
					var e = bucketTable[2 * h + 1]
					var guard = 0
					if (key in pointKeys) listLength[key] = 0
					while (e != 0 && guard++ < 1_000_000) {
						if (key in pointKeys) listLength[key] = listLength[key]!! + 1
						val payload = entryTable[4 * (e - 1)]
						if (payload ushr 8 == leaf) {
							val z = entryTable[4 * (e - 1) + 2]
							val cx = (z and 0xFFFF).toShort() / 32767.0
							val cy = (z ushr 16).toShort() / 32767.0
							val centre = oct(cx.toFloat(), cy.toFloat())
							val capRadius = java.lang.Float.intBitsToFloat(entryTable[4 * (e - 1) + 3])
							ofLeaf += "L${key ushr 28} f${(key ushr 25) and 7} s${(key ushr 20) and 31} (${key and 1023}, ${(key ushr 10) and 1023}) #${payload and 63}" +
								" cap centre (%.5f, %.5f, %.5f) radius %.6f, the point's distance %.6f".format(centre[0], centre[1], centre[2], capRadius, sqrt((0..2).sumOf { (centre[it] - n[it]) * (centre[it] - n[it]) })) + if (key in pointKeys) " (the point's)" else ""
							if (key in pointKeys) listedForPoint++
						}
						e = entryTable[4 * (e - 1) + 1]
					}
				}
				CreateRelativity.LOGGER.info("{}:   the leaf's entries ({}, {} in the point's buckets): {}", label, ofLeaf.size, listedForPoint, ofLeaf.filter { it.contains(" s${Math.floor(place).toInt()} ") || it.contains(" s${Math.floor(place).toInt() + 1} ") })
				val one = atLength { LensWavefront.probe(floatArrayOf(probe[0].toFloat(), probe[1].toFloat(), probe[2].toFloat(), 0f), (2.0 * built.pixel).toFloat(), leaf) }
				val dbg = 4 * LensWavefront.IMAGES
				CreateRelativity.LOGGER.info("{}:   probed alone: {} images; the leaf's furthest stage {} (1 seen, 2 cap passed, 3 corners, 4 patch, 5 inversion failed, 6 inverted), last (u, v) ({}, {}), residual {}",
					label, one[0], one[dbg + 3], one[dbg], one[dbg + 1], one[dbg + 2])
				val mt = 4 * (LensWavefront.IMAGES - 1)
				val ex = 4 * (LensWavefront.IMAGES - 2)
				val exact = doubleArrayOf(one[ex].toDouble(), one[ex + 1].toDouble(), one[ex + 2].toDouble())
				CreateRelativity.LOGGER.info("{}:   its images in the full probe: {}; the watched leaf's patch: sphere {}, outward {}, order {}, side {}; solved between: {}", label, missImagesText,
					one[mt], one[mt + 1], one[mt + 2], one[mt + 3],
					if (one[ex + 3] == 1f) "yes, at %.1f px from the truth".format(acos((dot(exact, doubleArrayOf(probe[3], probe[4], probe[5])) / sqrt(dot(exact, exact))).coerceIn(-1.0, 1.0)) / built.pixel) else "no")
				CreateRelativity.LOGGER.info("{}:   probed alone it walked {} entries, inverted {}; the point's lists in the read-back index: {} (total {})", label, one[1], one[2],
					listLength.entries.sortedBy { it.key }.joinToString { "L${it.key ushr 28} s${(it.key ushr 20) and 31}: ${it.value}" }, listLength.values.sum())
				// (Its corners' light on the CPU: captured or not, how far it went.)
				val cpu = LightTruth(built.sources, built.eye, Quaternionf())
				val corners = listOf(intArrayOf(c[1], c[2]), intArrayOf(c[1] + c[3], c[2]), intArrayOf(c[1], c[2] + c[3]), intArrayOf(c[1] + c[3], c[2] + c[3])).map { (a, b) ->
					val axisF = c[0] / 2
					val d = DoubleArray(3)
					d[axisF] = if (c[0] % 2 == 0) 1.0 else -1.0
					d[(axisF + 1) % 3] = 2.0 * a / LensWavefront.UNIT - 1.0
					d[(axisF + 2) % 3] = 2.0 * b / LensWavefront.UNIT - 1.0
					val l = sqrt(dot(d, d)); DoubleArray(3) { d[it] / l }
				}
				CreateRelativity.LOGGER.info("{}:   the leaf's corners on the CPU: {}; the true launch: {}", label, corners.joinToString { d ->
					val path = cpu.path(d, 3.0 * reach)
					"${path.end} after %.1f blocks".format(path.length) }, cpu.path(doubleArrayOf(probe[3], probe[4], probe[5]), 3.0 * reach).let { "${it.end} after %.1f blocks".format(it.length) })
				CreateRelativity.LOGGER.info("{}:   point direction ({}, {}, {}), launch ({}, {}, {})", label, "%.5f".format(n[0]), "%.5f".format(n[1]), "%.5f".format(n[2]),
					"%.5f".format(probe[3]), "%.5f".format(probe[4]), "%.5f".format(probe[5]))
			}
		}
		// (Order 0's error by where the point sits between its two spheres: 0 on the inner, 1 on the outer.)
		run {
			val near = LensWavefront.NEAR.toDouble()
			val bins = Array(5) { ArrayList<Double>() }
			for ((i, probe) in probes.withIndex()) {
				if (probe[6].toInt() != 0) continue
				val base = i * (images + 1) * 4
				val n = out[base].toInt().coerceIn(0, images)
				var best = Double.POSITIVE_INFINITY
				for (m in 0 until n) {
					val at = base + 4 * (1 + m)
					val g = doubleArrayOf(out[at].toDouble(), out[at + 1].toDouble(), out[at + 2].toDouble())
					best = minOf(best, acos((dot(g, doubleArrayOf(probe[3], probe[4], probe[5])) / sqrt(dot(g, g))).coerceIn(-1.0, 1.0)) / built.pixel)
				}
				if (best >= 20.0) continue
				val r = sqrt(probe[0] * probe[0] + probe[1] * probe[1] + probe[2] * probe[2])
				val place = Math.log(r / near) / Math.log(reach / near) * (LensWavefront.SPHERES - 1)
				bins[((place - Math.floor(place)) * 5).toInt().coerceIn(0, 4)] += best
			}
			CreateRelativity.LOGGER.info("{}: GPU order 0 median/90% by place between spheres: {}", label, bins.withIndex().joinToString { (b, l) ->
				val s = l.sorted(); if (s.isEmpty()) "-" else "%.1f-%.1f: %.3f/%.3f".format(b / 5.0, (b + 1) / 5.0, s[s.size / 2], s[s.size * 9 / 10]) })
		}
		// The coherent lookup: the same points polished from the search's images (no move), then from a camera moved by
		// [move] (the wavefront built there, the points in its frame): images found against the search's, and how near
		// each polished image's light (traced on the CPU from where the camera is) passes its point.
		run {
			fun realness(points: List<DoubleArray>, result: FloatArray, from: Vector3d): String {
				val cpu = LightTruth(built.sources, from, Quaternionf())
				val near = java.util.Collections.synchronizedList(ArrayList<Double>())
				points.indices.filter { it % 40 == 0 }.parallelStream().forEach { i ->
					val base = i * (images + 1) * 4
					val x = points[i]
					for (image in LensWavefront.images(result, i)) {
						val g = doubleArrayOf(image[0].toDouble(), image[1].toDouble(), image[2].toDouble()).let { v -> val l = sqrt(dot(v, v)); DoubleArray(3) { v[it] / l } }
						val path = cpu.path(g, 3.0 * reach)
						val q = DoubleArray(3)
						var best = Double.POSITIVE_INFINITY
						for (k in 0 until path.size) { path.point(k, q); best = minOf(best, sqrt((0..2).sumOf { (q[it] - x[it]) * (q[it] - x[it]) })) }
						near += best / sqrt(dot(x, x)) / built.pixel
					}
				}
				val v = near.sorted()
				return if (v.isEmpty()) "-" else "their light passes the point within (px) median %.3f, 90%% %.3f, 99%% %.3f (%d images)".format(v[v.size / 2], v[v.size * 9 / 10], v[(v.size - 1) * 99 / 100], v.size)
			}
			fun total(result: FloatArray, n: Int) = (0 until n).sumOf { LensWavefront.images(result, it).size }
			// (Builds A/B, interleaved in one run (this machine's heat swings timings +-40% run to run): -Drelativity.waveAB
			// names a setting, A its default, B the value given, e.g. orders=99.)
			System.getProperty("relativity.waveAB")?.let { ab ->
				val (name, value) = ab.split("=")
				fun set(b: Boolean) {
					when (name) {
						"orders" -> LensWavefront.orders = if (b) value.toInt() else Integer.getInteger("relativity.waveOrders", 3)
						"stepTolerance" -> LensWavefront.stepTolerance = if (b) value.toFloat() else System.getProperty("relativity.waveStepTolerance", "1e-3").toFloat()
						"chunked" -> LensWavefront.chunked = b == value.toBoolean()
						"hessian" -> LensWavefront.hessian = if (b) value.toBoolean() else true
						else -> error("no such A/B setting: $name")
					}
				}
				val times = mapOf(false to ArrayList<Double>(), true to ArrayList<Double>())
				val index = mapOf(false to ArrayList<Double>(), true to ArrayList<Double>())
				val rays = mapOf(false to ArrayList<Int>(), true to ArrayList<Int>())
				atLength {
					repeat(7) { round ->
						for (b in listOf(round % 2 == 0, round % 2 != 0)) {
							set(b)
							LensWavefront.build(built.sources, built.eye, reach.toFloat(), built.pixel.toFloat())
							times[b]!! += LensWavefront.buildMillis
							index[b]!! += LensWavefront.indexMillis
							rays[b]!! += LensWavefront.rayCount
						}
					}
					set(false)
					LensWavefront.build(built.sources, built.eye, reach.toFloat(), built.pixel.toFloat())
				}
				for (b in listOf(false, true)) {
					val t = times[b]!!.sorted()
					val x = index[b]!!.sorted()
					CreateRelativity.LOGGER.info("{}: A/B {} {}: build median {} ms (min {}), index median {} ms, {} rays", label, name, if (b) value else "default",
						"%.1f".format(t[t.size / 2]), "%.1f".format(t.first()), "%.1f".format(x[x.size / 2]), rays[b]!!.last())
				}
			}
			// Rebuilt every frame: eight frames 0.15 blocks apart (walking at 30 fps), the wavefront built afresh at each
			// and every point polished from the last frame's images (their deflection carried); the frame's cost, and the
			// images against the search's at the start.
			// (Each point's neighbours: the 8 nearest within 2 blocks (a grid of 1-block cells), for propagation.)
			val neighbours = run {
				val cells = HashMap<Long, MutableList<Int>>()
				fun key(x: Int, y: Int, z: Int) = (x.toLong() and 0x1FFFFF) or ((y.toLong() and 0x1FFFFF) shl 21) or ((z.toLong() and 0x1FFFFF) shl 42)
				for ((i, q) in probes.withIndex()) cells.getOrPut(key(kotlin.math.floor(q[0]).toInt(), kotlin.math.floor(q[1]).toInt(), kotlin.math.floor(q[2]).toInt())) { ArrayList() } += i
				IntArray(8 * probes.size) { -1 }.also { list ->
					for ((i, q) in probes.withIndex()) {
						val cx = kotlin.math.floor(q[0]).toInt(); val cy = kotlin.math.floor(q[1]).toInt(); val cz = kotlin.math.floor(q[2]).toInt()
						val near = ArrayList<Pair<Double, Int>>()
						for (dx in -2..2) for (dy in -2..2) for (dz in -2..2) cells[key(cx + dx, cy + dy, cz + dz)]?.forEach { j ->
							if (j == i) return@forEach
							val o = probes[j]
							val d = sqrt((0..2).sumOf { (o[it] - q[it]) * (o[it] - q[it]) })
							if (d <= 2.0) near += d to j
						}
						near.sortBy { it.first }
						for ((k, n) in near.take(8).withIndex()) list[8 * i + k] = n.second
					}
				}
			}
			val useNeighbours = System.getProperty("relativity.waveNoPropagate") == null
			// (Against the truth (no move): per order, the points one of whose images is within 1 px of its true launch.)
			fun hits(result: FloatArray): String {
				val hit = IntArray(3)
				val of = IntArray(3)
				for ((i, probe) in probes.withIndex()) {
					val order = probe[6].toInt()
					of[order]++
					val truthLaunch = doubleArrayOf(probe[3], probe[4], probe[5])
					if (LensWavefront.images(result, i).any { g ->
							val v = doubleArrayOf(g[0].toDouble(), g[1].toDouble(), g[2].toDouble())
							acos((dot(v, truthLaunch) / sqrt(dot(v, v))).coerceIn(-1.0, 1.0)) / built.pixel < 1.0
						}) hit[order]++
				}
				return (0..2).joinToString(", ") { "order $it ${hit[it]}/${of[it]}" }
			}
			// (Propagation alone: 30% of the search's images knocked out (holes), then polished with the camera still,
			// three times: how many come back from the neighbours'.)
			if (useNeighbours) run {
				val knocked = out.copyOf()
				val random = java.util.Random(3)
				var removed = 0
				for (i in probes.indices) {
					val base = i * (images + 1) * 4
					for (m in 0 until knocked[base].toInt().coerceIn(0, images)) if (random.nextDouble() < 0.3) { knocked[base + 4 * (1 + m) + 3] = -1f; removed++ }
				}
				var now = knocked
				val text = StringBuilder()
				repeat(3) { round ->
					now = atLength { LensWavefront.polish(flat, now, flat, neighbours = neighbours, same = (2.0 * built.pixel).toFloat()) }
					val tried = (0 until probes.size).sumOf { now[it * (images + 1) * 4 + 2].toDouble() }
					val kept = (0 until probes.size).sumOf { now[it * (images + 1) * 4 + 3].toDouble() }
					text.append(" round ${round + 1}: ${total(now, probes.size)} images (propagation ${"%.1f".format(LensWavefront.propagateMillis)} ms of ${"%.1f".format(LensWavefront.polishMillis)}, ${tried.toInt()} tried, ${kept.toInt()} kept);")
				}
				CreateRelativity.LOGGER.info("{}: propagation: the search's {} images, {} knocked out:{} {}", label, total(out, probes.size), removed, text, realness(probes, now, built.eye))
				CreateRelativity.LOGGER.info("{}: propagation: hits within 1 px: the search {}; knocked out {}; propagated {}", label, hits(out), hits(knocked), hits(now))
				// (And from the search itself, nothing knocked out: what propagation adds to it.)
				var more = out
				repeat(2) { more = atLength { LensWavefront.polish(flat, more, flat, neighbours = neighbours, same = (2.0 * built.pixel).toFloat()) } }
				CreateRelativity.LOGGER.info("{}: propagation from the search: {} images, hits {}; {}", label, total(more, probes.size), hits(more), realness(probes, more, built.eye))
			}
			run {
				val step = doubleArrayOf(0.1, 0.07, -0.08)
				var previousImages = out
				var previousFlat = flat
				val startImages = total(out, probes.size)
				val costs = ArrayList<Double>()
				var lastImages = out
				var lastFlat = flat
				for (frame in 1..8) {
					val eyeNow = Vector3d(built.eye).add(frame * step[0], frame * step[1], frame * step[2])
					val pointsNow = probes.map { doubleArrayOf(it[0] - frame * step[0], it[1] - frame * step[1], it[2] - frame * step[2]) }
					val flatNow = FloatArray(4 * probes.size) { i -> if (i % 4 == 3) 0f else pointsNow[i / 4][i % 4].toFloat() }
					val (imagesNow, ms) = atLength {
						LensWavefront.build(built.sources, eyeNow, reach.toFloat(), built.pixel.toFloat())
						val buildMs = LensWavefront.buildMillis
						val indexMs = LensWavefront.indexMillis
						val polished = LensWavefront.polish(flatNow, previousImages, previousFlat, neighbours = if (useNeighbours) neighbours else null, same = (2.0 * built.pixel).toFloat())
						polished to listOf(buildMs, indexMs, LensWavefront.polishMillis)
					}
					if (frame > 1) costs += ms.sum()
					if (frame == 8) {
						val fresh = atLength { LensWavefront.probe(flatNow, (2.0 * built.pixel).toFloat()) }
						CreateRelativity.LOGGER.info("{}: every frame, frame 8: a fresh search finds {} images (the polish has {}; propagation {} ms)", label, total(fresh, probes.size),
							total(imagesNow, probes.size), "%.1f".format(LensWavefront.propagateMillis))
					}
					if (frame == 8) LensWavefront.waveLog.forEach { CreateRelativity.LOGGER.info("{}: every frame, frame 8's build: {}", label, it) }
					CreateRelativity.LOGGER.info("{}: every frame, frame {}: build {} ms ({} rays), index {} ms, polish {} ms; {} images (the search's {}){}", label, frame,
						"%.1f".format(ms[0]), LensWavefront.rayCount, "%.1f".format(ms[1]), "%.1f".format(ms[2]), total(imagesNow, probes.size), startImages,
						if (frame % 4 == 0) "; " + realness(pointsNow, imagesNow, eyeNow) else "")
					run {
						// (The polish's cost per image it had to find: leaves tried, solves begun, Newton steps.)
						val had = (0 until probes.size).sumOf { previousImages[it * (images + 1) * 4].toInt() }.toDouble()
						fun sum(k: Int) = (0 until probes.size).sumOf { imagesNow[it * (images + 1) * 4 + k].toDouble() }
						CreateRelativity.LOGGER.info("{}: every frame, frame {}: per image sought ({}): {} leaves, {} solves, {} Newton steps; {} tried again round their leaves (stage 0 {} ms of {})", label, frame,
							had.toInt(), "%.2f".format(sum(1) / had), "%.2f".format(sum(2) / had), "%.2f".format(sum(3) / had), LensWavefront.retried, "%.1f".format(LensWavefront.polishStageMillis), "%.1f".format(LensWavefront.polishMillis))
					}
					lastImages = previousImages
					lastFlat = previousFlat
					previousImages = imagesNow
					previousFlat = flatNow
				}
				// (The camera stopped: frame 8's place again, polished from frame 8's images (their turns say it was moving).)
				run {
					val (still, ms) = atLength { LensWavefront.polish(previousFlat, previousImages, previousFlat) to LensWavefront.polishMillis }
					val pointsNow = probes.map { doubleArrayOf(it[0] - 8 * step[0], it[1] - 8 * step[1], it[2] - 8 * step[2]) }
					CreateRelativity.LOGGER.info("{}: every frame, the camera stopped: polish {} ms, {} retried; {} images (frame 8's {}); {}", label, "%.1f".format(ms),
						LensWavefront.retried, total(still, probes.size), total(previousImages, probes.size), realness(pointsNow, still, Vector3d(built.eye).add(8 * step[0], 8 * step[1], 8 * step[2])))
				}
				// (The last frame's polish again, timed with parts of it left out; and from its own tracks.)
				run {
					val step8 = 8
					val prevFlat = FloatArray(4 * probes.size) { i -> if (i % 4 == 3) 0f else (probes[i / 4][i % 4] - (step8 - 1) * step[i % 4]).toFloat() }
					val times = atLength {
						val r = ArrayList<String>()
						for (debug in listOf(0, 1, 2, 3, 0)) {
							LensWavefront.polishDebug = debug
							LensWavefront.polish(previousFlat, previousImages, previousFlat)
							r += "no move, debug $debug: %.1f ms".format(LensWavefront.polishMillis)
						}
						for (debug in listOf(0, 1, 2, 3, 0)) {
							LensWavefront.polishDebug = debug
							val o = LensWavefront.polish(previousFlat, lastImages, lastFlat)
							r += "moved, debug $debug: %.1f ms (%d images)".format(LensWavefront.polishMillis, total(o, probes.size))
						}
						LensWavefront.polishDebug = 0
						LensWavefront.polish(previousFlat, previousImages, previousFlat, tracks = true)
						r += "tracks: %.1f ms".format(LensWavefront.polishMillis)
						r
					}
					times.forEach { CreateRelativity.LOGGER.info("{}: every frame: the polish's parts: {}", label, it) }
				}
				costs.sort()
				CreateRelativity.LOGGER.info("{}: every frame: median frame {} ms ({} fps)", label, "%.1f".format(costs[costs.size / 2]), "%.1f".format(1000.0 / costs[costs.size / 2]))
				atLength { LensWavefront.build(built.sources, built.eye, reach.toFloat(), built.pixel.toFloat()) }
			}
			if (System.getProperty("relativity.waveFramesOnly") != null) return@run
			val same = atLength { LensWavefront.polish(flat, out) }
			// (And from the polished images' own tracks, on the same build: the cost with nothing to look up.)
			val (fromTracks, trackMillis) = atLength {
				LensWavefront.polish(flat, same, tracks = true)
				LensWavefront.polish(flat, same, tracks = true) to LensWavefront.polishMillis
			}
			CreateRelativity.LOGGER.info("{}: polish from tracks, no move: {} points in {} ms; {} images (the polish's {})", label, probes.size,
				"%.1f".format(trackMillis), total(fromTracks, probes.size), total(same, probes.size))
			// (Debug: the stored camera derivatives, checked: rays' crossings corrected on the CPU from what the build read
			// back says, against those rays traced on the CPU from the moved camera.)
			run {
				val move = doubleArrayOf(0.1, 0.07, -0.08)
				val (heads, crossings) = atLength { LensWavefront.readHeads() to LensWavefront.readCrossings() }
				val stride = LensWavefront.CROSS_STRIDE
				val cpu = LightTruth(built.sources, Vector3d(built.eye).add(move[0], move[1], move[2]), Quaternionf())
				fun oct(x: Double, y: Double): DoubleArray {
					val v = doubleArrayOf(x, y, 1.0 - abs(x) - abs(y))
					val t = maxOf(-v[2], 0.0)
					v[0] -= t * (if (v[0] >= 0) 1.0 else -1.0); v[1] -= t * (if (v[1] >= 0) 1.0 else -1.0)
					val l = sqrt(dot(v, v)); return DoubleArray(3) { v[it] / l }
				}
				fun half(w: Int, hi: Boolean) = java.lang.Float.float16ToFloat((if (hi) w ushr 16 else w and 0xFFFF).toShort()).toDouble()
				fun snorm(w: Int, hi: Boolean) = ((if (hi) w ushr 16 else w and 0xFFFF).toShort() / 32767.0).coerceIn(-1.0, 1.0)
				val near = 0.5
				fun radius(k: Int) = near * Math.exp(Math.log(reach / near) * k / (LensWavefront.SPHERES - 1))
				val corrected = ArrayList<Double>()
				val byBin = java.util.TreeMap<String, ArrayList<Double>>()
				val plain = ArrayList<Double>()
				val random = java.util.Random(3)
				repeat(300) {
					val slot = random.nextInt(heads.size / 4)
					if ((heads[4 * slot + 2] and 1) == 1) return@repeat
					val key = heads[4 * slot]
					val face = key ushr 26
					val a = ((key ushr 13) and 8191).toDouble() / LensWavefront.UNIT
					val b = (key and 8191).toDouble() / LensWavefront.UNIT
					val axisF = face / 2
					val d = DoubleArray(3)
					d[axisF] = if (face % 2 == 0) 1.0 else -1.0
					d[(axisF + 1) % 3] = 2.0 * a - 1.0
					d[(axisF + 2) % 3] = 2.0 * b - 1.0
					val launch = unit(d)
					val path = cpu.path(launch, 3.0 * reach)
					val count = heads[4 * slot + 1]
					val seen = HashSet<Int>()
					for (n in 0 until count) {
						val at = stride * (slot * LensWavefront.CROSSINGS + n)
						val meta = crossings[at + 4]
						val k = meta and 63
						if ((meta shr 6) and 1 != 1 || !seen.add(k)) continue
						val r = radius(k)
						// (The CPU's first crossing of that sphere going out, round the moved camera.)
						val q = DoubleArray(3); val w = DoubleArray(3)
						var truthDir: DoubleArray? = null
						for (j in 1 until path.size) {
							path.point(j, q)
							if (dot(q, q) < r * r) continue
							path.point(j - 1, w)
							val seg = DoubleArray(3) { q[it] - w[it] }
							val len = sqrt(dot(seg, seg)); val u = DoubleArray(3) { seg[it] / len }
							val bb = dot(w, u)
							val tt = -bb + sqrt((bb * bb - (dot(w, w) - r * r)).coerceAtLeast(0.0))
							truthDir = unit(DoubleArray(3) { w[it] + u[it] * tt })
							break
						}
						if (truthDir == null) continue
						val dir = oct(java.lang.Float.intBitsToFloat(crossings[at]).toDouble(), java.lang.Float.intBitsToFloat(crossings[at + 1]).toDouble())
						val u = oct(snorm(crossings[at + 5], false), snorm(crossings[at + 5], true))
						val m = doubleArrayOf(half(crossings[at + 6], false), half(crossings[at + 6], true), half(crossings[at + 7], false),
							half(crossings[at + 7], true), half(crossings[at + 8], false), half(crossings[at + 8], true),
							half(crossings[at + 9], false), half(crossings[at + 9], true), half(crossings[at + 10], false))
						// (Columns: by x m[0..2], by y m[3..5], by z m[6..8].)
						val y = DoubleArray(3) { r * dir[it] + m[it] * move[0] + m[3 + it] * move[1] + m[6 + it] * move[2] }
						val bq = dot(y, u); val cq = dot(y, y) - r * r
						val disc = bq * bq - cq
						val sigma = if (disc < 0) 0.0 else listOf(-bq + sqrt(disc), -bq - sqrt(disc)).minByOrNull { abs(it) }!!
						val shifted = unit(DoubleArray(3) { y[it] + sigma * u[it] })
						fun px(p: DoubleArray, q2: DoubleArray) = acos(dot(p, q2).coerceIn(-1.0, 1.0)) / built.pixel
						corrected += px(shifted, truthDir)
						plain += px(dir, truthDir)
						val closest = path.closest.firstOrNull() ?: Double.POSITIVE_INFINITY
						val bin = "r<${listOf(2, 8, 16, 30, 70).first { r < it }} pass<${listOf(3, 6, 12, 1000).first { closest < it }}"
						byBin.getOrPut(bin) { ArrayList() } += px(shifted, truthDir)
					}
				}
				// (The strength on the CPU from the read-back derivatives, against what the heads say, for the same rays.)
				val compare = ArrayList<String>()
				for (slot in (0 until heads.size / 4).shuffled(java.util.Random(5)).take(6)) {
					var cpuStrength = 0.0
					var at0 = -1
					for (n in 0 until heads[4 * slot + 1]) {
						val at = stride * (slot * LensWavefront.CROSSINGS + n)
						val r = radius(crossings[at + 4] and 63)
						val dir = oct(java.lang.Float.intBitsToFloat(crossings[at]).toDouble(), java.lang.Float.intBitsToFloat(crossings[at + 1]).toDouble())
						val m = doubleArrayOf(half(crossings[at + 6], false), half(crossings[at + 6], true), half(crossings[at + 7], false),
							half(crossings[at + 7], true), half(crossings[at + 8], false), half(crossings[at + 8], true),
							half(crossings[at + 9], false), half(crossings[at + 9], true), half(crossings[at + 10], false))
						for (j in 0..2) {
							val col = doubleArrayOf(m[3 * j], m[3 * j + 1], m[3 * j + 2])
							val along = dot(col, dir)
							val t = sqrt((0..2).sumOf { (col[it] - dir[it] * along).let { v -> v * v } }) / r
							if (t > cpuStrength) { cpuStrength = t; at0 = n }
						}
					}
					compare += "slot $slot: head %.4f, cpu %.4f (at crossing %d of %d, sphere %d)".format(java.lang.Float.float16ToFloat((heads[4 * slot + 2] ushr 16).toShort()), cpuStrength, at0,
						heads[4 * slot + 1], if (at0 >= 0) crossings[stride * (slot * LensWavefront.CROSSINGS + at0) + 4] and 63 else -1)
				}
				compare.forEach { CreateRelativity.LOGGER.info("{}:   strength {}", label, it) }
				// (Rays aimed well away from the hole: each crossing's turn by the camera, and its spread by the launch.)
				val holeDir = unit(doubleArrayOf(built.sources.ofKind(net.kernelpanicsoft.relativity.spacetime.BlackHoleKind).first().x - built.eye.x,
					built.sources.ofKind(net.kernelpanicsoft.relativity.spacetime.BlackHoleKind).first().y - built.eye.y,
					built.sources.ofKind(net.kernelpanicsoft.relativity.spacetime.BlackHoleKind).first().z - built.eye.z))
				var shown = 0
				for (slot in (0 until heads.size / 4).shuffled(java.util.Random(6))) {
					if (shown >= 2) break
					val key = heads[4 * slot]
					val face = key ushr 26
					val a = ((key ushr 13) and 8191).toDouble() / LensWavefront.UNIT
					val b = (key and 8191).toDouble() / LensWavefront.UNIT
					val axisF = face / 2
					val d = DoubleArray(3)
					d[axisF] = if (face % 2 == 0) 1.0 else -1.0
					d[(axisF + 1) % 3] = 2.0 * a - 1.0
					d[(axisF + 2) % 3] = 2.0 * b - 1.0
					if (dot(unit(d), holeDir) > 0.0) continue
					shown++
					val text = StringBuilder("far ray $slot (head strength %.4f):".format(java.lang.Float.float16ToFloat((heads[4 * slot + 2] ushr 16).toShort())))
					for (n in 0 until heads[4 * slot + 1] step 4) {
						val at = stride * (slot * LensWavefront.CROSSINGS + n)
						val r = radius(crossings[at + 4] and 63)
						val dir = oct(java.lang.Float.intBitsToFloat(crossings[at]).toDouble(), java.lang.Float.intBitsToFloat(crossings[at + 1]).toDouble())
						val m = doubleArrayOf(half(crossings[at + 6], false), half(crossings[at + 6], true), half(crossings[at + 7], false),
							half(crossings[at + 7], true), half(crossings[at + 8], false), half(crossings[at + 8], true),
							half(crossings[at + 9], false), half(crossings[at + 9], true), half(crossings[at + 10], false))
						val turn = (0..2).maxOf { j -> val col = doubleArrayOf(m[3 * j], m[3 * j + 1], m[3 * j + 2]); val al = dot(col, dir); sqrt((0..2).sumOf { (col[it] - dir[it] * al).let { v -> v * v } }) } / r
						val da = doubleArrayOf(half(crossings[at + 2], false), half(crossings[at + 2], true))
						val db = doubleArrayOf(half(crossings[at + 3], false), half(crossings[at + 3], true))
						text.append(" r %.1f: turn %.4f, |da| %.3f |db| %.3f, m %s;".format(r, turn, sqrt(da[0] * da[0] + da[1] * da[1]), sqrt(db[0] * db[0] + db[1] * db[1]), m.joinToString(",") { "%.3f".format(it) }))
					}
					CreateRelativity.LOGGER.info("{}:   {}", label, text)
				}
				corrected.sort(); plain.sort()
				if (corrected.isNotEmpty()) CreateRelativity.LOGGER.info("{}: camera derivatives checked ({} crossings, camera moved 0.15): corrected median {}, 90% {}, 99% {} px; uncorrected median {}, 90% {} px",
					label, corrected.size, "%.3f".format(corrected[corrected.size / 2]), "%.3f".format(corrected[corrected.size * 9 / 10]), "%.3f".format(corrected[(corrected.size - 1) * 99 / 100]),
					"%.3f".format(plain[plain.size / 2]), "%.3f".format(plain[plain.size * 9 / 10]))
				CreateRelativity.LOGGER.info("{}:   corrected by sphere radius and the ray's closest pass to the hole (median/90%): {}", label,
					byBin.entries.joinToString { (k, v) -> v.sort(); "$k: %.2f/%.2f (%d)".format(v[v.size / 2], v[v.size * 9 / 10], v.size) })
			}
			// (Debug: the rays' strengths: how fast their crossings turn as the camera moves, radians per block.)
			run {
				val heads = atLength { LensWavefront.readHeads() }
				val v = (0 until heads.size / 4).map { java.lang.Float.float16ToFloat((heads[4 * it + 2] ushr 16).toShort()).toDouble() }.sorted()
				CreateRelativity.LOGGER.info("{}: ray strengths (rad/block): 10% {}, median {}, 90% {}, 99% {}, max {}", label,
					"%.4f".format(v[v.size / 10]), "%.4f".format(v[v.size / 2]), "%.4f".format(v[v.size * 9 / 10]), "%.3f".format(v[(v.size - 1) * 99 / 100]), "%.2f".format(v.last()))
			}
			// The camera moved, the build kept: polished from the tracks with every crossing corrected by its derivatives
			// by the camera's place (and, against it, uncorrected).
			for (move in listOf(doubleArrayOf(0.1, 0.07, -0.08), doubleArrayOf(0.3, 0.2, -0.25), doubleArrayOf(0.7, 0.45, -0.55))) {
				val movedEye = Vector3d(built.eye).add(move[0], move[1], move[2])
				val movedPoints = probes.map { doubleArrayOf(it[0] - move[0], it[1] - move[1], it[2] - move[2]) }
				val movedFlat = FloatArray(4 * probes.size) { i -> if (i % 4 == 3) 0f else movedPoints[i / 4][i % 4].toFloat() }
				// The tree kept, every ray marched again from the moved camera in one go, with and without the camera
				// fields; then polished from the tracks (the leaves the same).
				for (fields in listOf(true, false)) {
					val (tracked, timings) = atLength {
						LensWavefront.cameraFields = fields
						LensWavefront.retrace(built.sources, movedEye)
						val ms = listOf(LensWavefront.retraceMillis, LensWavefront.indexMillis)
						LensWavefront.cameraFields = true
						LensWavefront.polish(movedFlat, same, tracks = true) to (ms + LensWavefront.polishMillis)
					}
					CreateRelativity.LOGGER.info("{}: tree kept, camera moved {} blocks, camera fields {}: {} rays marched again in {} ms, index {} ms; from tracks {} images in {} ms ({})",
						label, "%.2f".format(sqrt(dot(move, move))), fields, LensWavefront.rayCount, "%.1f".format(timings[0]), "%.1f".format(timings[1]),
						total(tracked, probes.size), "%.1f".format(timings[2]), realness(movedPoints, tracked, movedEye))
				}
			}
			CreateRelativity.LOGGER.info("{}: polish, no move: {} points in {} ms; {} images (the search's {})", label, probes.size,
				"%.1f".format(LensWavefront.polishMillis), total(same, probes.size), total(out, probes.size))
			for (move in listOf(doubleArrayOf(0.1, 0.07, -0.08), doubleArrayOf(0.3, 0.2, -0.25))) {
			val movedEye = Vector3d(built.eye).add(move[0], move[1], move[2])
			val movedPoints = probes.map { doubleArrayOf(it[0] - move[0], it[1] - move[1], it[2] - move[2]) }
			val movedFlat = FloatArray(4 * probes.size) { i -> if (i % 4 == 3) 0f else movedPoints[i / 4][i % 4].toFloat() }
			val (polished, searched) = atLength {
				LensWavefront.build(built.sources, movedEye, reach.toFloat(), built.pixel.toFloat())
				LensWavefront.polish(movedFlat, out, flat) to LensWavefront.probe(movedFlat, (2.0 * built.pixel).toFloat())
			}
			CreateRelativity.LOGGER.info("{}: polish, camera moved {} blocks: {} ms ({} images; a fresh search {} ms, {} images); polished: {}; searched: {}", label,
				"%.2f".format(sqrt(dot(move, move))), "%.1f".format(LensWavefront.polishMillis), total(polished, probes.size), "%.1f".format(LensWavefront.probeMillis),
				total(searched, probes.size), realness(movedPoints, polished, movedEye), realness(movedPoints, searched, movedEye))
				// (The images the polish lost: each fresh-search image with no polished one within 2 px, how far its launch
				// is from the nearest old image (px), and its way/order against that old one's.)
				val lostShift = ArrayList<Double>()
				val lostGuess = ArrayList<Double>()
				var lostWay = 0
				var lostOrder = 0
				var sameLabel = 0
				for (i in probes.indices) {
					val base = i * (images + 1) * 4
					fun imagesOf(result: FloatArray) = (0 until result[base].toInt().coerceIn(0, images)).map { m ->
						val at = base + 4 * (1 + m)
						doubleArrayOf(result[at].toDouble(), result[at + 1].toDouble(), result[at + 2].toDouble(), result[at + 3].toDouble())
					}
					val fresh = imagesOf(searched)
					val kept = imagesOf(polished)
					val old = imagesOf(out)
					fun angle(a: DoubleArray, b: DoubleArray) = acos(((a[0] * b[0] + a[1] * b[1] + a[2] * b[2]) / sqrt((a[0] * a[0] + a[1] * a[1] + a[2] * a[2]) * (b[0] * b[0] + b[1] * b[1] + b[2] * b[2]))).coerceIn(-1.0, 1.0)) / built.pixel
					for (f in fresh) {
						if (kept.any { angle(it, f) < 2.0 }) continue
						val nearest = old.minByOrNull { angle(it, f) } ?: continue
						lostShift += angle(nearest, f)
						// (The polish's start for that old image: the point's direction now plus the deflection then.)
						val wasDir = probes[i].let { v -> val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); doubleArrayOf(v[0] / l, v[1] / l, v[2] / l) }
						val nowDir = movedPoints[i].let { v -> val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); doubleArrayOf(v[0] / l, v[1] / l, v[2] / l) }
						val nl = sqrt(nearest[0] * nearest[0] + nearest[1] * nearest[1] + nearest[2] * nearest[2])
						val guess = DoubleArray(4) { k -> if (k < 3) nowDir[k] + nearest[k] / nl - wasDir[k] else 0.0 }
						lostGuess += angle(guess, f)
						val wf = f[3].toInt() / 4; val wo = nearest[3].toInt() / 4
						if (wf != wo) lostWay++ else if (f[3].toInt() % 4 != nearest[3].toInt() % 4) lostOrder++ else sameLabel++
					}
				}
				lostShift.sort()
				lostGuess.sort()
				if (lostShift.isNotEmpty()) CreateRelativity.LOGGER.info("{}:   lost images {}: their launch moved from the nearest old image (px) median {}, 90% {}; from the carried start median {}, 10% {}, 90% {}; way changed {}, order changed {}, same labels {}",
					label, lostShift.size, "%.2f".format(lostShift[lostShift.size / 2]), "%.2f".format(lostShift[lostShift.size * 9 / 10]),
					"%.2f".format(lostGuess[lostGuess.size / 2]), "%.2f".format(lostGuess[lostGuess.size / 10]), "%.2f".format(lostGuess[lostGuess.size * 9 / 10]), lostWay, lostOrder, sameLabel)
			}
			// The rolling rebuild: eight frames 0.15 blocks apart (walking at 30 fps), a quarter of the rays marched again
			// each, every point polished from the last frame's images (their deflection carried); against a fresh build
			// and search at the last.
			run {
				val step = doubleArrayOf(0.1, 0.07, -0.08)
				var previousImages = atLength {
					LensWavefront.build(built.sources, built.eye, reach.toFloat(), built.pixel.toFloat())
					LensWavefront.probe(flat, (2.0 * built.pixel).toFloat())
				}
				var previousFlat = flat
				val startImages = total(previousImages, probes.size)
				for (frame in 1..8) {
					val eyeNow = Vector3d(built.eye).add(frame * step[0], frame * step[1], frame * step[2])
					val pointsNow = probes.map { doubleArrayOf(it[0] - frame * step[0], it[1] - frame * step[1], it[2] - frame * step[2]) }
					val flatNow = FloatArray(4 * probes.size) { i -> if (i % 4 == 3) 0f else pointsNow[i / 4][i % 4].toFloat() }
					val (imagesNow, ms) = atLength {
						LensWavefront.roll(eyeNow, 0.25f)
						val rollMs = LensWavefront.rollMillis
						val indexMs = LensWavefront.indexMillis
						LensWavefront.polish(flatNow, previousImages, previousFlat) to listOf(rollMs, indexMs, LensWavefront.polishMillis)
					}
					CreateRelativity.LOGGER.info("{}: rolling, frame {}: {} rays marched again in {} ms, index {} ms, polish {} ms; {} images (started with {}){}", label, frame,
						LensWavefront.rolled, "%.1f".format(ms[0]), "%.1f".format(ms[1]), "%.1f".format(ms[2]), total(imagesNow, probes.size), startImages,
						if (frame % 4 == 0) "; " + realness(pointsNow, imagesNow, eyeNow) else "")
					previousImages = imagesNow
					previousFlat = flatNow
					if (frame == 8) {
						val fresh = atLength {
							LensWavefront.build(built.sources, eyeNow, reach.toFloat(), built.pixel.toFloat())
							LensWavefront.probe(flatNow, (2.0 * built.pixel).toFloat())
						}
						CreateRelativity.LOGGER.info("{}: rolling, at frame 8 a fresh build and search: {} images; {}", label, total(fresh, probes.size), realness(pointsNow, fresh, eyeNow))
					}
				}
			}
			// Three frames 0.15 blocks apart: searched at the first, polished at the second, then at the third two ways:
			// carrying the second's deflection, and predicting it from both (2 d1 - d0, the images matched frame to frame
			// by nearest launch), against a fresh search there.
			run {
				val step = doubleArrayOf(0.1, 0.07, -0.08)
				fun frame(k: Int) = probes.map { doubleArrayOf(it[0] - k * step[0], it[1] - k * step[1], it[2] - k * step[2]) }
				fun flatOf(points: List<DoubleArray>) = FloatArray(4 * points.size) { i -> if (i % 4 == 3) 0f else points[i / 4][i % 4].toFloat() }
				val p1 = frame(1); val p2 = frame(2)
				val f1 = flatOf(p1); val f2 = flatOf(p2)
				val eye1 = Vector3d(built.eye).add(step[0], step[1], step[2])
				val eye2 = Vector3d(built.eye).add(2 * step[0], 2 * step[1], 2 * step[2])
				val images1 = atLength {
					LensWavefront.build(built.sources, eye1, reach.toFloat(), built.pixel.toFloat())
					LensWavefront.polish(f1, out, flat)
				}
				fun unit(v: DoubleArray): DoubleArray { val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); return doubleArrayOf(v[0] / l, v[1] / l, v[2] / l) }
				fun imagesAt(result: FloatArray, i: Int) = (0 until result[i * (images + 1) * 4].toInt().coerceIn(0, images)).map { m ->
					val at = i * (images + 1) * 4 + 4 * (1 + m)
					doubleArrayOf(result[at].toDouble(), result[at + 1].toDouble(), result[at + 2].toDouble(), result[at + 3].toDouble())
				}
				// (The predicted starts: each frame-1 image's deflection d1, its frame-0 match's d0, start = dir2 + 2 d1 - d0.)
				val starts = out.copyOf()
				for (i in probes.indices) {
					val base = i * (images + 1) * 4
					val dir0 = unit(probes[i]); val dir1 = unit(p1[i]); val dir2 = unit(p2[i])
					val now = imagesAt(images1, i)
					val before = imagesAt(out, i)
					starts[base] = now.size.toFloat()
					for ((m, image) in now.withIndex()) {
						val d1 = DoubleArray(3) { unit(image)[it] - dir1[it] }
						// (Its frame-0 match: the old image whose carried launch is nearest.)
						val match = before.minByOrNull { b -> val c = DoubleArray(3) { dir1[it] + unit(b)[it] - dir0[it] }; (0..2).sumOf { (c[it] - unit(image)[it]).let { d -> d * d } } }
						val d0 = match?.let { b -> DoubleArray(3) { unit(b)[it] - dir0[it] } } ?: d1
						val at = base + 4 * (1 + m)
						for (k in 0..2) starts[at + k] = (dir2[k] + 2 * d1[k] - d0[k]).toFloat()
						starts[at + 3] = image[3].toFloat()
					}
				}
				val timings = ArrayList<Double>()
				val (carried, predicted, searched) = atLength {
					LensWavefront.build(built.sources, eye2, reach.toFloat(), built.pixel.toFloat())
					val c = LensWavefront.polish(f2, images1, f1)
					timings += LensWavefront.polishMillis
					val p = LensWavefront.polish(f2, starts, f2, carry = false)
					timings += LensWavefront.polishMillis
					// (Again, the same starts: a second run's timing, warm.)
					LensWavefront.polish(f2, starts, f2, carry = false)
					timings += LensWavefront.polishMillis
					Triple(c, p, LensWavefront.probe(f2, (2.0 * built.pixel).toFloat()))
				}
				CreateRelativity.LOGGER.info("{}: three frames 0.15 blocks apart: at the second {} images polished; at the third: carried {} ({} ms), predicted {} ({} ms, again {} ms), a fresh search {} ({} ms); {} points",
					label, total(images1, probes.size), total(carried, probes.size), "%.1f".format(timings[0]), total(predicted, probes.size), "%.1f".format(timings[1]),
					"%.1f".format(timings[2]), total(searched, probes.size), "%.1f".format(LensWavefront.probeMillis), probes.size)
			}
			// (Back to where it was, for what follows.)
			atLength { LensWavefront.build(built.sources, built.eye, reach.toFloat(), built.pixel.toFloat()) }
			atLength { LensWavefront.build(built.sources, built.eye, reach.toFloat(), built.pixel.toFloat()) }
		}
		for (order in 0..2) {
			val e = errors[order].sorted()
			fun q(p: Double) = e.getOrNull(((e.size - 1) * p).toInt())?.let { "%.3f".format(it) } ?: "-"
			CreateRelativity.LOGGER.info("{}: GPU order {}: {} points, launch error (px) median {}, 90% {}, 99% {}, max {}; over 1 px {}; labelled the wrong order {}; no image within 20 px {}",
				label, order, e.size, q(0.5), q(0.9), q(0.99), q(1.0), e.count { it > 1.0 }, wrongOrder[order], misses[order])
		}
	}
}
