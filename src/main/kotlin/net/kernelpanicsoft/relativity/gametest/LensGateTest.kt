package net.kernelpanicsoft.relativity.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.relativity.CreateRelativity
import net.kernelpanicsoft.relativity.client.SpacetimeDebugRenderer
import net.kernelpanicsoft.relativity.client.lens.BlackHoleLens
import net.kernelpanicsoft.relativity.client.lens.LightTable
import net.kernelpanicsoft.relativity.client.lens.VertexLens
import net.kernelpanicsoft.relativity.spacetime.BlackHole
import net.kernelpanicsoft.relativity.spacetime.FieldSource
import net.kernelpanicsoft.relativity.spacetime.SpacetimeField
import org.joml.Quaternionf
import org.joml.Vector3d
import org.joml.Vector3f
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The lens's acceptance gate: in each scene, every image of a sample of points that's truly on screen (CPU truth:
 * CpuLensReference, light traced through the scene's own sources, every image order) must be drawn within 1 px by
 * some image order's pass (LensCheck.images), nothing may be drawn where no true image is, and the frame rate must
 * reach [MIN_FPS]. Scenes: a lone hole, two holes, a hole spinning at 0.9, a wormhole.
 */
@Suppress("unused")
class LensGateTest {
	private class Scene(val name: String, val setup: List<String>, val pose: String)

	/** Scenes to run (system property relativity.gate: names with _ for spaces, comma-separated; all if unset). */
	private val only = System.getProperty("relativity.gate")?.split(",")?.map { it.trim() }?.toSet()

	/** Only the timing (no truth, no images): -Drelativity.gateTiming=true. */
	private val timingOnly = System.getProperty("relativity.gateTiming", "false").toBoolean()

	private val scenes = listOf(
		Scene("lone hole", listOf("relativity bh create 0.5 -54 0.5 2 0"), "-14.5 -54 0.5 -90 10"),
		Scene("two holes", listOf("relativity bh create 0.5 -54 0.5 2 0", "relativity bh create 16.5 -54 -6.5 1.5 0"), "-14.5 -54 0.5 -90 10"),
		Scene("spin 0.9", listOf("relativity bh create 0.5 -54 0.5 2 0.9"), "-14.5 -54 0.5 -90 10"),
		Scene("wormhole", listOf("relativity wormhole add 0.5 -57 0.5 30.5 -57 -2.5 2.0 0"), "-9.5 -57 0.5 -90 0"),
	)

	/** How many image orders the passes draw (LightTable.SLOTS). */
	private val orders = 4

	/** A compact source round which images wrap: its centre and the impact parameter of its shadow's edge (blocks). */
	private class Compact(val centre: Vector3d, val edge: Double)

	private fun compacts(sources: List<FieldSource>): List<Compact> = sources.mapNotNull {
		when (it) {
			// (The photon orbit's impact parameter: 3√3/2 r_s.)
			is BlackHole -> Compact(Vector3d(it.x, it.y, it.z), 2.59807621 * it.schwarzschildRadius)
			is FieldSource.WormholeMouth -> Compact(Vector3d(it.center), it.throat)
			else -> null
		}
	}

	/** A scene's result. */
	private class Result(
		val truths: Int, val primaries: Int, val within: Int, val imprecise: Int, val missed: Int, val wrong: Int,
		val errors: List<Double>, val fps: Int, val gpuMillis: Double,
	) {
		val passed get() = imprecise == 0 && missed == 0 && wrong == 0 && fps >= MIN_FPS
	}

	@ClientGameTest
	fun ClientGameTestContext.lensGate() {
		if (!ClientTestInput.selected("lensGate")) return
		runOnClient { minecraft ->
			minecraft.options.renderDistance().set(8)
			minecraft.options.hideGui = true
			SpacetimeDebugRenderer.hidden = true
			minecraft.options.bobView().set(false)
			minecraft.options.fovEffectScale().set(0.0)
		}
		val failures = ArrayList<String>()
		withTestWorld {
			// (Anything thrown here is logged before the world closes: Immersive Portals can stall the close, and the
			// harness then reports that instead.)
			try {
			waitTicks(60)
			for (command in listOf(
				"gamemode spectator @a", "difficulty peaceful", "gamerule doMobSpawning false", "time set noon",
				"gamerule doDaylightCycle false", "gamerule doWeatherCycle false", "weather clear", "gamerule relativityBlackHoleGrowth false",
			)) command(command)
			for (scene in scenes.filter { only == null || it.name.replace(" ", "_") in only }) {
				command("relativity bh clear")
				command("relativity wormhole clear")
				scene.setup.forEach { command(it) }
				command("tp @a ${scene.pose}")
				// (A new source's programs compile cold: the client is waited for at length first.)
				for (round in 0 until 10) if (settleClient("Lens gate, ${scene.name}") < 3000) break
				atLength { it.player?.deltaMovement = net.minecraft.world.phys.Vec3.ZERO }
				waitTicks(60)
				settle()
				// (The camera still before anything's measured: the truth's taken from where it is then, the lens's from
				// the table built for an earlier frame. At a frame or two a second the player can still be settling.)
				for (round in 0 until 20) {
					val before = atLength { minecraft -> minecraft.gameRenderer.mainCamera.let { doubleArrayOf(it.position.x, it.position.y, it.position.z, it.xRot.toDouble(), it.yRot.toDouble()) } }
					waitTicks(10)
					val after = atLength { minecraft -> minecraft.gameRenderer.mainCamera.let { doubleArrayOf(it.position.x, it.position.y, it.position.z, it.xRot.toDouble(), it.yRot.toDouble()) } }
					if (before.indices.all { kotlin.math.abs(before[it] - after[it]) < 1e-5 }) break
					CreateRelativity.LOGGER.info("Lens gate, {}: camera still moving ({} -> {})", scene.name, before.joinToString { "%.4f".format(it) }, after.joinToString { "%.4f".format(it) })
				}
				// (What the scene looks like, to compare with the numbers: lens_gate_<scene>.)
				val shot = "lens_gate_${scene.name.replace(" ", "_").replace(".", "")}"
				takeScreenshot(shot)
				val result = try {
					measure(scene, shot)
				} catch (e: Throwable) {
					CreateRelativity.LOGGER.error("Lens gate, {}: failed to measure", scene.name, e)
					failures += "${scene.name}: ${e.message}"
					continue
				}
				val errors = result.errors.sorted()
				fun at(q: Double) = errors.getOrNull(((errors.size - 1) * q).toInt())?.let { "%.2f".format(it) } ?: "-"
				CreateRelativity.LOGGER.info(
					"Lens gate, {}: true images on screen {} ({} primary); within 1 px {}, 1 to 3 px {}, missed {}; drawn with no true image {}; " +
						"error (px) median {}, 90% {}, max {}; {} fps, GPU {} ms — {}",
					scene.name, result.truths, result.primaries, result.within, result.imprecise, result.missed, result.wrong,
					at(0.5), at(0.9), at(1.0), result.fps, "%.2f".format(result.gpuMillis), if (result.passed) "PASS" else "FAIL",
				)
				if (!result.passed) failures += scene.name
			}
			command("relativity bh clear")
			command("relativity wormhole clear")
			} catch (e: Throwable) {
				CreateRelativity.LOGGER.error("Lens gate failed", e)
				failures += "error: ${e.message}"
			}
			runOnClient {
				it.options.hideGui = false
				SpacetimeDebugRenderer.hidden = false
			}
		}
		assertTrue(failures.isEmpty()) { "Lens gate failed: ${failures.joinToString(", ")}" }
	}

	/**
	 * The light table against the truth, ray by ray: a grid of its own rays (every 8th each way) traced on the CPU
	 * (LightTruth.path) and compared with what the table holds for them. Logged: captures it calls that the truth doesn't
	 * (false) and the other way (missed); spheres it says the light doesn't reach that it does, and the reverse; how far
	 * off its crossings are (blocks); the worst rays. Tells a table that's wrong from a lookup that misreads a right one.
	 */
	private fun ClientGameTestContext.checkTable(scene: Scene, truth: LightTruth, shot: String, pixel: Double, m00: Double, m11: Double) {
		// (Against the view it was built with: other frames' setups (a perspective's, the check's) change the current one.)
		val (data, view) = atLength {
			val now = floatArrayOf(LightTable.tanX, LightTable.tanY, LightTable.far)
			if (!now.contentEquals(LightTable.builtView)) CreateRelativity.LOGGER.info("Lens gate, {}: table built with view {}, current {}", scene.name,
				LightTable.builtView.joinToString(), now.joinToString())
			Pair(LightTable.readBack(), LightTable.builtView)
		}
		val w = LightTable.WIDTH
		val h = LightTable.HEIGHT
		val shells = LightTable.SHELLS
		fun texel(x: Int, y: Int, layer: Int, c: Int) = data[((layer * h + y) * w + x) * 4 + c]
		// (Every second ray each way: enough to paint the table's accuracy over the screenshot, MissView.drawTable.)
		val rays = (0 until h step 2).flatMap { y -> (0 until w step 2).map { x -> x to y } }
		class Verdict(val x: Int, val y: Int, val falseCapture: Boolean, val missedCapture: Boolean, val lost: Int, val extra: Int, val worst: Double, val worstShell: Int,
			val worstPixels: Double, val direction: FloatArray)
		val verdicts = rays.parallelStream().map { (x, y) ->
			val u = (2.0 * (x + 0.5) / w - 1.0) * view[0]
			val v = (2.0 * (y + 0.5) / h - 1.0) * view[1]
			val n = sqrt(u * u + v * v + 1.0)
			val d = doubleArrayOf(u / n, v / n, -1.0 / n)
			val path = truth.path(d, 3.0 * view[2] + 50.0)
			val captured = path.end == net.kernelpanicsoft.relativity.physics.integrate.LightPath.End.CAPTURED
			val tableCaptured = texel(x, y, 2 * shells, 3) < 0.5f
			// (Each sphere: where the truth first crosses it going out, by its path's points.)
			val a = DoubleArray(3)
			val b = DoubleArray(3)
			var lost = 0
			var extra = 0
			var worst = 0.0
			var worstShell = -1
			var worstPixels = 0.0
			var i = 1
			for (k in 0 until shells) {
				val r = LightTable.shellRadius(k, view[2])
				var hit: DoubleArray? = null
				while (i < path.size) {
					path.point(i, b)
					if (b[0] * b[0] + b[1] * b[1] + b[2] * b[2] >= r * r) {
						path.point(i - 1, a)
						val la = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])
						val lb = sqrt(b[0] * b[0] + b[1] * b[1] + b[2] * b[2])
						val t = ((r - la) / maxOf(lb - la, 1e-9)).coerceIn(0.0, 1.0)
						hit = DoubleArray(3) { a[it] + (b[it] - a[it]) * t }
						break
					}
					i++
				}
				val whole = texel(x, y, 2 * k, 3) > 0.999f
				when {
					hit != null && !whole -> lost++
					hit == null && whole -> extra++
					hit != null -> {
						val e = sqrt((0..2).sumOf { c -> (texel(x, y, 2 * k, c) - hit[c]).let { it * it } })
						if (e > worst) { worst = e; worstShell = k }
						// (On screen: the error's angle at the camera, in pixels.)
						worstPixels = maxOf(worstPixels, e / r / pixel)
					}
				}
			}
			Verdict(x, y, tableCaptured && !captured, captured && !tableCaptured, lost, extra, worst, worstShell, worstPixels,
				floatArrayOf(d[0].toFloat(), d[1].toFloat(), d[2].toFloat()))
		}.toList()
		val cells = verdicts.map { v ->
			MissView.TableCell(v.direction, when {
				v.falseCapture || v.missedCapture -> MissView.TableCell.CAPTURE_WRONG
				v.lost > 0 || v.extra > 0 -> MissView.TableCell.SPHERES_WRONG
				else -> v.worstPixels
			})
		}
		// (A table ray's footprint on screen: its spacing, 2 texels, in view-plane units.)
		val step = floatArrayOf(2f * 2f * view[0] / w, 2f * 2f * view[1] / h)
		atLength { minecraft -> MissView.drawTable(minecraft.gameDirectory.toPath(), shot, cells, step, m00, m11) }?.let {
			val px = verdicts.map { it.worstPixels }.sorted()
			CreateRelativity.LOGGER.info("Lens gate, {}: table accuracy drawn on {} ({} rays; on screen median {} px, 90% {}, 99% {}, max {})", scene.name, it, verdicts.size,
				"%.3f".format(px[px.size / 2]), "%.3f".format(px[px.size * 9 / 10]), "%.3f".format(px[px.size * 99 / 100]), "%.3f".format(px.last()))
		}
		val errors = verdicts.map { it.worst }.sorted()
		CreateRelativity.LOGGER.info("Lens gate, {}: table vs truth on {} rays: captures false {}, missed {}; spheres it lacks that light reaches {} (rays {}), " +
			"it has that light doesn't {} (rays {}); crossing error (blocks) median {}, 90% {}, max {}",
			scene.name, verdicts.size, verdicts.count { it.falseCapture }, verdicts.count { it.missedCapture },
			verdicts.sumOf { it.lost }, verdicts.count { it.lost > 0 }, verdicts.sumOf { it.extra }, verdicts.count { it.extra > 0 },
			"%.3f".format(errors[errors.size / 2]), "%.3f".format(errors[(errors.size * 9) / 10]), "%.3f".format(errors.last()))
		for (v in verdicts.filter { it.falseCapture || it.missedCapture || it.lost > 0 || it.extra > 0 }.take(8) + verdicts.sortedByDescending { it.worst }.take(3)) {
			CreateRelativity.LOGGER.info("Lens gate, {}: table ray ({}, {}): {}{}lacks {}, extra {}, worst crossing {} blocks at sphere {} (r {})", scene.name, v.x, v.y,
				if (v.falseCapture) "FALSE CAPTURE, " else "", if (v.missedCapture) "MISSED CAPTURE, " else "", v.lost, v.extra,
				"%.3f".format(v.worst), v.worstShell, if (v.worstShell >= 0) "%.1f".format(LightTable.shellRadius(v.worstShell)) else "-")
		}
	}

	/** The scene's frame rate, the post pass's GPU time, and (logged) where a frame's time goes, by variant. */
	private fun ClientGameTestContext.timing(scene: Scene): Pair<Int, Double> {
		atLength { BlackHoleLens.timeGpu = true; LightTable.timeBuild = true; VertexLens.timeLevel = true }
		// (Frames timed directly, back to back on the client thread: Minecraft's own counter lags and can read low.)
		// (The build's own cost, and the curvature pass's within it: a rebuild forced, then read.)
		atLength { LightTable.timeBuild = true; VertexLens.rebuildTable = true }
		repeat(3) { atLength { } }
		atLength { VertexLens.rebuildTable = false }
		repeat(4) { atLength { } }
		atLength { CreateRelativity.LOGGER.info("Lens gate, {}: table build {} ms, of it the curvature pass {} ms", scene.name,
			"%.1f".format(LightTable.buildTimer.millis), "%.1f".format(LightTable.curvatureTimer.millis)) }
		// (The table's certificate: its blocks' worst interpolation errors, and the factors they were traced finer by.)
		atLength {
			val (errors, factors) = LightTable.readCertificate()
			val sorted = errors.filter { it > 0f }.sorted()
			if (sorted.isNotEmpty()) CreateRelativity.LOGGER.info("Lens gate, {}: certificate: {} blocks; error (px) median {}, 90% {}, max {}; over 0.5 px {}; factors {}",
				scene.name, sorted.size, "%.3f".format(sorted[sorted.size / 2]), "%.3f".format(sorted[sorted.size * 9 / 10]), "%.2f".format(sorted.last()),
				sorted.count { it > 0.5f }, factors.groupBy { it }.toSortedMap().entries.joinToString(" ") { "${it.key}:${it.value.size}" } + "; atlas: " + LightTable.detailBlocks() + "; solved inverse: " + LightTable.solvedTileCount() + " blocks finer (of " + LightTable.SOLVED_TILES + ")")
		}
		// (What the curvature map holds, per slot: its spread over the texels with a value, and how many have none.)
		val curve = atLength { LightTable.readCurvature() }
		val perLayer = 6 * LightTable.CURVE * LightTable.CURVE
		for (slot in 0 until LightTable.SLOTS) {
			val values = (0 until LightTable.SHELLS).flatMap { k -> (0 until perLayer).map { curve[(slot * LightTable.SHELLS + k) * perLayer + it] } }
			val known = values.filter { it > 0f && it < 1e8f }.sorted()
			if (known.isEmpty()) continue
			CreateRelativity.LOGGER.info("Lens gate, {}: curvature slot {}: {} texels with a bound, {} unknown; median {}, 90% {}, 99% {}, max {}", scene.name, slot,
				known.size, values.count { it >= 1e8f }, known[known.size / 2], known[known.size * 9 / 10], known[known.size * 99 / 100], known.last())
		}
		// (A few tries only: at a frame or two a second it never settles below, and waiting longer tells nothing.)
		for (round in 0 until 3) if (settleClient("Lens gate, ${scene.name}, timing") < 3000) break
		val frames = 30
		// (Why it's rebuilt, if it is: logged for the first few frames.)
		atLength { VertexLens.explainRebuilds = true }
		repeat(4) { atLength { } }
		atLength { VertexLens.explainRebuilds = false }
		val builtBefore = atLength { LightTable.builds }
		val start = System.nanoTime()
		repeat(frames) { atLength { } }
		val fps = (frames * 1e9 / (System.nanoTime() - start)).toInt()
		val builtDuring = atLength { LightTable.builds } - builtBefore
		fun median(reads: Int = 20, read: () -> Double) = (0 until reads).map { atLength { read() } }.filter { it.isFinite() }.sorted()
			.let { if (it.isEmpty()) Double.NaN else it[it.size / 2] }
		val gpu = median { BlackHoleLens.gpuMillis }
		val level = median { VertexLens.levelTimer.millis }
		val table = median { LightTable.buildTimer.millis }
		// (Where a frame's time goes: the level's drawing (every lensed vertex, every image order), the table's build
		// (each time it's built), the post pass; the frame's own wall time against them.)
		CreateRelativity.LOGGER.info("Lens gate, {}: frame {} ms ({} fps); GPU: level {} ms, post {} ms, table build {} ms, built {} times in {} frames",
			scene.name, "%.1f".format(1000.0 / maxOf(fps, 1)), fps, "%.1f".format(level), "%.1f".format(gpu), "%.1f".format(table), builtDuring, frames)
		// (The level's GPU time with parts of the lookup left out, each alternated twice within
		// the run (separate runs drift with the laptop's heat): what each part costs.)
		// (Each: the lookup's parts left out (VertexLens.lookupSkip) and the tessellation's (TessellationStage.skip).)
		val variants = if (net.kernelpanicsoft.relativity.client.lens.ImageStage.pixelPlace) listOf("all" to (0 to 0),
			"curvature unused" to (256 to 0), "pixels straight" to (128 to 0), "no table at all" to (-2 to 0))
		else listOf("all" to (0 to 0), "no field-type split rules" to (0 to 8), "no second-image span rule" to (0 to 16),
			"neither rule" to (0 to 24), "neither rule, primaries only" to (32 to 24), "tess midpoints unlensed" to (0 to 1),
			"no table at all" to (-2 to 0))
		val times = HashMap<String, ArrayList<Double>>()
		// (The debug bits it was started with, -Drelativity.lookupSkip, kept under each variant's.)
		val baseSkip = atLength { VertexLens.lookupSkip }
		val triangles = HashMap<String, Long>()
		atLength { VertexLens.countLevel = true }
		// (Twice each, alternated, to see the noise; once in the per-pixel prototype, whose effects are large.)
		val rounds = if (net.kernelpanicsoft.relativity.client.lens.ImageStage.pixelPlace) 1 else 2
		for (round in 0 until rounds) for ((name, setting) in variants) {
			atLength {
				// (-1: the pixel check off; -2: no table lookups, every vertex at its straight direction.)
				VertexLens.lookupSkip = maxOf(setting.first, 0) or baseSkip
				VertexLens.pixelCheck = setting.first != -1
				VertexLens.skipTable = setting.first == -2
				net.kernelpanicsoft.relativity.client.lens.TessellationStage.skip = setting.second
			}
			repeat(4) { atLength { } }
			times.getOrPut(name) { ArrayList() } += median(8) { VertexLens.levelTimer.millis }
			triangles[name] = atLength { VertexLens.levelCounter.count }
		}
		atLength { VertexLens.lookupSkip = baseSkip; VertexLens.pixelCheck = true; VertexLens.skipTable = false; net.kernelpanicsoft.relativity.client.lens.TessellationStage.skip = 0 }
		atLength { VertexLens.countLevel = false }
		CreateRelativity.LOGGER.info("Lens gate, {}: level GPU ms (and triangles drawn) by variant: {}", scene.name,
			variants.joinToString("; ") { (name, _) -> "$name ${times[name]!!.joinToString("/") { "%.1f".format(it) }} (${triangles[name]})" })
		atLength { BlackHoleLens.timeGpu = false; LightTable.timeBuild = false; VertexLens.timeLevel = false }
		return fps to gpu
	}

	private fun ClientGameTestContext.measure(scene: Scene, shot: String): Result {
		if (timingOnly) {
			val (fps, gpu) = timing(scene)
			return Result(0, 0, 0, 0, 0, 0, emptyList(), fps, gpu)
		}
		val (eye, rotation) = atLength { minecraft ->
			val camera = minecraft.gameRenderer.mainCamera
			camera.position to Quaternionf(camera.rotation()).conjugate()
		}
		val sources = atLength { minecraft -> SpacetimeField.sources(minecraft.level!!) }
		CreateRelativity.LOGGER.info("Lens gate, {}: sources {}", scene.name, sources)
		val compact = compacts(sources)
		fun view(x: Double, y: Double, z: Double) = rotation.transform(Vector3f((x - eye.x).toFloat(), (y - eye.y).toFloat(), (z - eye.z).toFloat())).let { floatArrayOf(it.x, it.y, it.z) }

		// The points: the floor's top in front of the camera, and round each compact source.
		val points = ArrayList<FloatArray>()
		for (x in -12..40 step 4) for (z in -16..16 step 4) {
			val v = view(x + 0.5, -60.0, z + 0.5)
			if (v[2] < -1f) points += v
		}
		val random = java.util.Random(7)
		for (c in compact) repeat(40) {
			val d = Vector3d(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).normalize()
			val r = c.edge * (1.2 + random.nextDouble() * 4.0)
			points += view(c.centre.x + d.x * r, c.centre.y + d.y * r, c.centre.z + d.z * r)
		}

		// (The check program compiles cold after a shader change, past the harness's wait: once, at length.)
		atLength { LensCheck.images(points.take(1), VertexLens.lastProjection, 0) }
		val drawn = (0 until orders).map { order -> points.chunked(200).flatMap { chunk -> atLength { LensCheck.images(chunk, VertexLens.lastProjection, order) } } }

		val (pixel, m00, m11) = atLength { minecraft ->
			val p = VertexLens.lastProjection
			Triple(2.0 / (p.m11() * minecraft.window.height), p.m00().toDouble(), p.m11().toDouble())
		}
		fun onScreen(t: FloatArray) = t[2] < 0f && abs(t[0] / -t[2]) * m00 < 1.0 && abs(t[1] / -t[2]) * m11 < 1.0
		// (What to mark on the screenshot, MissView: each true image by how it was found, each image drawn where none is.)
		val marks = ArrayList<MissView.Mark>()
		fun angle(a: FloatArray, b: FloatArray): Double {
			val n = sqrt((a[0] * a[0] + a[1] * a[1] + a[2] * a[2]).toDouble()) * sqrt((b[0] * b[0] + b[1] * b[1] + b[2] * b[2]).toDouble())
			return acos(((a[0] * b[0] + a[1] * b[1] + a[2] * b[2]) / n).coerceIn(-1.0, 1.0)) / pixel
		}

		// The truth, seeded by what the passes drew and by guesses either side of each compact source's shadow edge.
		// (The registered field types' light: LightTruth, physics-core's LightPath through the scene's own sources.)
		val truth = LightTruth(sources, Vector3d(eye.x, eye.y, eye.z), rotation)
		checkTable(scene, truth, shot, pixel, m00, m11)
		val centres = compact.map { c -> view(c.centre.x, c.centre.y, c.centre.z).let { Vector3f(it[0], it[1], it[2]) } to c.edge }
		// (Every point's seeds first; then each point and seed a task, all in parallel: a point by a hole, with many seeds
		// and long looping traces, spread over every core instead of left to one at the end.)
		val seedsOf = points.indices.map { i ->
			val n = Vector3f(points[i][0], points[i][1], points[i][2]).normalize()
			val seeds = ArrayList<FloatArray>()
			for (order in 0 until orders) drawn[order][i].takeIf { it[3] > 0f }?.let { seeds += floatArrayOf(it[0], it[1], it[2]) }
			// (Round the two compact sources nearest the point's line of sight, in their shadows' sizes: farther ones put
			// nothing else on screen.)
			val nearest = centres.sortedBy { (centre, edge) ->
				acos(n.dot(Vector3f(centre).normalize()).toDouble().coerceIn(-1.0, 1.0)) / asin((edge / centre.length()).coerceAtMost(1.0)).coerceAtLeast(1e-6)
			}.take(2)
			for ((centre, edge) in nearest) {
				val h = Vector3f(centre).normalize()
				val side = Vector3f(n).sub(Vector3f(h).mul(n.dot(h)))
				if (side.length() < 1e-6f) continue
				side.normalize()
				val rim = asin((edge / centre.length()).coerceAtMost(1.0))
				for (scale in listOf(1.03, 1.15, 1.4)) for (way in listOf(-1f, 1f)) {
					val g = Vector3f(h).mul(cos(scale * rim).toFloat()).add(Vector3f(side).mul(way * sin(scale * rim).toFloat()))
					seeds += floatArrayOf(g.x, g.y, g.z)
				}
			}
			listOf(points[i]) + seeds
		}
		val tasks = points.indices.flatMap { i -> seedsOf[i].indices.map { s -> i to s } }
		val solved = tasks.parallelStream().map { (i, s) -> truth.image(points[i], seedsOf[i][s], pixel) }.toList()
		val found = Array(points.size) { ArrayList<FloatArray>() }
		for ((t, task) in tasks.withIndex()) {
			val d = solved[t] ?: continue
			val list = found[task.first]
			val dv = Vector3f(d[0], d[1], d[2])
			if (list.none { f -> acos(Vector3f(f[0], f[1], f[2]).dot(dv).toDouble().coerceIn(-1.0, 1.0)) < 1e-3 }) list += d
		}
		val truths: List<List<FloatArray>> = found.map { it }

		var total = 0
		var primaries = 0
		var within = 0
		var imprecise = 0
		var missed = 0
		val errors = ArrayList<Double>()
		// (Each miss: what each order's lookup said, "o<order>:why<code>/tube<0|1>" or "o<order>:off<px>", primary or not.)
		val missWhy = HashMap<String, Int>()
		for (i in points.indices) {
			val answers = (0 until orders).mapNotNull { order -> drawn[order][i].takeIf { it[3] > 0f } }
			for ((k, t) in truths[i].withIndex()) {
				if (!onScreen(t)) continue
				total += 1
				if (k == 0) primaries += 1
				val off = answers.minOfOrNull { angle(t, it) } ?: Double.POSITIVE_INFINITY
				when {
					off <= 1.0 -> { within += 1; errors += off; marks += MissView.Mark(t, MissView.Kind.FOUND) }
					off <= 3.0 -> { imprecise += 1; errors += off; marks += MissView.Mark(t, MissView.Kind.IMPRECISE) }
					else -> {
						missed += 1
						marks += MissView.Mark(t, if (k == 0) MissView.Kind.MISSED_PRIMARY else MissView.Kind.MISSED_OTHER)
						val said = (0 until orders).joinToString(" ") { order ->
							val a = drawn[order][i]
							if (a[3] > 0f) "o$order:off${angle(t, a).toInt()}" else "o$order:why${a[0].toInt()}/tube${a[1].toInt()}/walk${"%.3f".format(a[2])}"
						}
						val key = "${if (k == 0) "primary" else "other"} [$said]"
						missWhy[key] = (missWhy[key] ?: 0) + 1
					}
				}
			}
		}
		// Drawn where no true image is (more than 3 px from every one): wrong geometry on screen.
		// (A sample of the misses, for diagnosis: the point, its true images and what each order drew.)
		var shown = 0
		for (i in points.indices) {
			if (shown >= 6) break
			val answers = (0 until orders).map { order -> drawn[order][i] }
			val t = truths[i].firstOrNull { onScreen(it) } ?: continue
			val off = answers.filter { it[3] > 0f }.minOfOrNull { angle(t, it) } ?: Double.POSITIVE_INFINITY
			if (off <= 1.0) continue
			shown += 1
			CreateRelativity.LOGGER.info("Lens gate, {}: point {} truths {} drawn {} nearest {} px", scene.name, points[i].joinToString(" ") { "%.2f".format(it) },
				truths[i].joinToString("; ") { v -> v.joinToString(" ") { "%.4f".format(it) } }, answers.joinToString("; ") { v -> v.joinToString(" ") { "%.4f".format(it) } }, "%.1f".format(off))
		}
		var wrong = 0
		for (i in points.indices) for (order in 0 until orders) {
			val a = drawn[order][i]
			if (a[3] <= 0f || !onScreen(a)) continue
			if (truths[i].none { angle(it, a) <= 3.0 }) {
				wrong += 1
				marks += MissView.Mark(a, MissView.Kind.WRONG)
			}
		}

		// Found (within 1 px) against all, by how far the true image is from its nearest compact source's shadow centre in
		// that shadow's angular radii (1 its edge; the Einstein ring just outside): where lookups fail.
		val bins = doubleArrayOf(1.0, 1.05, 1.1, 1.25, 1.5, 2.0, 3.0, 5.0, Double.POSITIVE_INFINITY)
		val tally = Array(2) { Array(bins.size - 1) { IntArray(2) } }
		for (i in points.indices) {
			val answers = (0 until orders).mapNotNull { order -> drawn[order][i].takeIf { it[3] > 0f } }
			for ((k, t) in truths[i].withIndex()) {
				if (!onScreen(t)) continue
				val tv = Vector3f(t[0], t[1], t[2]).normalize()
				val ratio = centres.minOfOrNull { (centre, edge) ->
					val dist = centre.length()
					acos(tv.dot(Vector3f(centre).normalize()).toDouble().coerceIn(-1.0, 1.0)) / asin((edge / dist).coerceAtMost(1.0)).coerceAtLeast(1e-6)
				} ?: Double.POSITIVE_INFINITY
				val bin = (0 until bins.size - 1).firstOrNull { ratio < bins[it + 1] } ?: (bins.size - 2)
				val kind = if (k == 0) 0 else 1
				tally[kind][bin][1]++
				if ((answers.minOfOrNull { angle(t, it) } ?: Double.POSITIVE_INFINITY) <= 1.0) tally[kind][bin][0]++
			}
		}
		for ((kind, name) in listOf(0 to "primary", 1 to "other")) {
			CreateRelativity.LOGGER.info("Lens gate, {}: {} images found within 1 px by distance from the shadow (its radii): {}", scene.name, name,
				(0 until bins.size - 1).filter { tally[kind][it][1] > 0 }.joinToString("  ") { "${bins[it]}-${bins[it + 1]}: ${tally[kind][it][0]}/${tally[kind][it][1]}" })
		}
		CreateRelativity.LOGGER.info("Lens gate, {}: misses by what each order said: {}", scene.name, missWhy.entries.sortedByDescending { it.value }.take(12).joinToString("; ") { "${it.value}x ${it.key}" })
		atLength { minecraft -> MissView.draw(minecraft.gameDirectory.toPath(), shot, marks, m00, m11) }?.let {
			CreateRelativity.LOGGER.info("Lens gate, {}: misses drawn on {}", scene.name, it)
		}
		val (fps, gpu) = timing(scene)
		return Result(total, primaries, within, imprecise, missed, wrong, errors, fps, gpu)
	}

	companion object {
		/** The frame rate to reach (the dev laptop's Iris Xe). */
		const val MIN_FPS = 30
	}
}
