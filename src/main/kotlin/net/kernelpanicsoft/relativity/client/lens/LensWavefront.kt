package net.kernelpanicsoft.relativity.client.lens

import net.kernelpanicsoft.relativity.CreateRelativity
import net.kernelpanicsoft.relativity.client.lens.field.GeneratedFields
import net.kernelpanicsoft.relativity.spacetime.FieldSource
import net.kernelpanicsoft.relativity.spacetime.FieldSourceInstances
import net.minecraft.client.Minecraft
import org.joml.Quaternionf
import org.joml.Vector3dc
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL15
import org.lwjgl.opengl.GL20
import org.lwjgl.opengl.GL30
import org.lwjgl.opengl.GL42
import org.lwjgl.opengl.GL43
import org.lwjgl.opengl.GL45

/**
 * The lens's light (GPU; physics-core's WavefrontPrototypeTest is its CPU forerunner): light from the camera on a cube
 * of launch directions, a quadtree per face, every ray marched exactly through the generated field (march.glsl) with
 * its Jacobi fields, and kept where it crosses [SPHERES] spheres round the camera (log-spaced from [NEAR] to the reach),
 * out or back in. Built a wave per quadtree level, all on the GPU (shaders/lens/wavefront_*.comp): the wave's cells'
 * new rays found and allocated (need), marched (trace), and the cells judged (judge: split in four into the next wave
 * while their cubic Hermite patches miss, or kept as leaves). Then the index (every leaf's patch on each sphere, in the
 * buckets it covers), which the lookup (wavefront_lookup.glsl; [probe] for tests) inverts. The CPU only sequences the
 * waves, and every pass goes in submissions of about [BUDGET_MS] (this GPU runs the desktop too).
 *
 * Its buffers (wavefront.glsl, wavefront_lookup.glsl): the rays' heads and crossings, the launch and leaf hash, the
 * waves' cells and the leaves, the index's buckets and entries.
 */
object LensWavefront {
	/** Launch coordinates' resolution (the deepest level 12); crossings a ray keeps at most; the spheres; the first's radius. */
	const val UNIT = 4096
	const val CROSSINGS = 64
	/** The spheres crossings are kept on (-Drelativity.waveSpheres; at most 63). */
	val SPHERES = Integer.getInteger("relativity.waveSpheres", 32).coerceIn(4, 63)
	const val NEAR = 0.5f
	/** 32-bit words a crossing (wavefront.glsl). */
	const val CROSS_STRIDE = 11

	/** Rays the pool holds (-Drelativity.waveRays; each CROSSINGS x 44 bytes), cells a wave or the leaves may. */
	val RAYS = Integer.getInteger("relativity.waveRays", 81920)
	val CELLS = RAYS
	val HASH = Integer.highestOneBit(4 * RAYS - 1) shl 1

	/** The index's entries at most, and its buckets' hash. */
	val ENTRIES = Integer.getInteger("relativity.waveEntries", 3 shl 20)
	val BUCKET_HASH = Integer.highestOneBit(2 * ENTRIES - 1) shl 1
	/** The pieces of light the index may hold (its piece table: 32 bytes each). */
	val PIECES = Integer.getInteger("relativity.wavePieces", 1 shl 20)

	/** Images a probed point returns at most (wavefront_probe.comp). */
	const val IMAGES = 8

	/**
	 * Milliseconds a submission may take (-Drelativity.waveBudget): this GPU runs the desktop too, and can't preempt
	 * compute, so everything waits on a long one (and the driver resets it). Each pass's submissions are sized to it.
	 */
	val BUDGET_MS = System.getProperty("relativity.waveBudget", "12").toDouble()
	private var traceChunk = 256
	private var indexChunk = 4096
	private var needChunk = 4096
	private var judgeChunk = 1024
	private var probeChunk = 1024

	/**
	 * [total] items in submissions of [start] (a multiple of 64) at first, each waited for and timed, the next resized
	 * toward [BUDGET_MS]: returns the size it settled on (the next build's start).
	 */
	private fun budgeted(total: Int, start: Int, least: Int = 64, always: Boolean = false, run: (offset: Int, count: Int) -> Unit): Int {
		if (!chunked && !always) {
			// (Whole: in pieces only as big as a dispatch may be, none waited on.)
			var offset = 0
			while (offset < total) {
				val n = minOf(WHOLE, total - offset)
				run(offset, n)
				offset += n
			}
			return start
		}
		var chunk = maxOf(start, least)
		var offset = 0
		while (offset < total) {
			val n = minOf(chunk, total - offset)
			val t0 = System.nanoTime()
			run(offset, n)
			GL11.glFinish()
			val ms = (System.nanoTime() - t0) / 1e6
			// (Never under [least]: a long ray alone takes milliseconds, and a submission of a few is the GPU mostly idle.)
			if (n == chunk) chunk = ((chunk * (BUDGET_MS / maxOf(ms, 0.05)).coerceIn(0.25, 2.0)).toInt() / 64 * 64).coerceIn(least, 1 shl 18)
			offset += n
		}
		return chunk
	}

	/**
	 * Whether work is submitted in budgeted chunks, each waited on (-Drelativity.waveChunked): kinder to the desktop
	 * on a slow GPU, but each chunk waits on its slowest invocation (3-6x the time). Off: whole dispatches.
	 */
	@JvmField var chunked = System.getProperty("relativity.waveChunked", "false").toBoolean()
	private const val WHOLE = 64 * 65535

	@JvmField var tolerancePx = System.getProperty("relativity.waveTolerance", "1.0").toFloat()
	@JvmField var deepest = Integer.getInteger("relativity.waveDeepest", 8)
	@JvmField var edge = Integer.getInteger("relativity.waveEdge", 9)
	@JvmField var pinch = System.getProperty("relativity.wavePinch", "50").toFloat()
	@JvmField var stepTolerance = System.getProperty("relativity.waveStepTolerance", "1e-3").toFloat()
	@JvmField var pastDoom = 1f

	/**
	 * Whether the trace carries its Jacobi fields by the directional Hessian (two generated calls a step) instead of the
	 * full one (one call, three matrices kept between steps): fewer registers live (-Drelativity.waveDirectional).
	 * Compiled in, as is [cameraFields]: changing either needs the programs compiled again.
	 */
	/** The trace's integrator, compiled in: 0 Dormand-Prince 5(4), 1 the same looped, 2 Bogacki-Shampine 3(2) (-Drelativity.waveIntegrator). */
	@JvmField var integrator = Integer.getInteger("relativity.waveIntegrator", 0)

	@JvmField var directional = System.getProperty("relativity.waveDirectional", "false").toBoolean()

	/** (Debug, for timing: false skips the Hessian in the trace; its Jacobi fields, and so the patches, are wrong.) */
	@JvmField var hessian = true

	/** (Debug: the build waits after each pass, so its log times each (-Drelativity.waveProfile).) */
	@JvmField var profile = System.getProperty("relativity.waveProfile") != null

	/** The image orders kept (0 up to this less 1): light wound past this many half turns is ended (-Drelativity.waveOrders). */
	@JvmField var orders = Integer.getInteger("relativity.waveOrders", 3)
	/**
	 * Blocks (world axes): where the camera is now against where the wavefront was built. Lookups ([probe], [polish])
	 * correct every crossing by it (its derivatives by the camera's place), so a build serves the camera as it moves.
	 */
	@JvmField var cameraShift = FloatArray(3)

	/** Where the camera was at the last build (world): every ray's march, and the field's sources, are from there. */
	val anchor = org.joml.Vector3d()
	private var pixel = 0.0013f

	/** A ray stale once its corrected crossings could be this many pixels off (-Drelativity.waveStale). */
	@JvmField var stalePx = System.getProperty("relativity.waveStale", "0.5").toFloat()

	/** The most rays an [update] marches again (-Drelativity.waveRemarch). */
	@JvmField var remarchBudget = Integer.getInteger("relativity.waveRemarch", 8192)

	/** The most neighbouring leaves a polish tries for an image when its own leaf fails (-Drelativity.wavePolishRing). */
	@JvmField var polishRing = Integer.getInteger("relativity.wavePolishRing", 16).coerceIn(0, 16)

	/** Whether a carried polish predicts each image's deflection from how it changed last frame (-Drelativity.wavePredict). */
	@JvmField var predict = System.getProperty("relativity.wavePredict", "true").toBoolean()

	/** (Debug, for timing the polish's parts: see wavefront_polish.comp's WavePolishDebug.) */
	@JvmField var polishDebug = 0

	/** Whether rays carry their Jacobi fields by the camera's place (for [update]'s corrections between builds). */
	@JvmField var cameraFields = System.getProperty("relativity.waveCameraFields", "false").toBoolean()

	/** The last [retrace]'s ms: the rays marched again, then the index. */
	var retraceMillis = 0.0
		private set

	/**
	 * The build again from [camera] (world), keeping its tree: [sources] placed round there, every ray marched again
	 * from there in one go (no refinement waves: the leaves, and so tracks, stay), and the index. Waits for it, timed
	 * ([retraceMillis], then [indexMillis]).
	 */
	fun retrace(sources: List<FieldSource<*>>, camera: Vector3dc) {
		if (needProgram == 0 || rayCount == 0) return
		val previous = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)
		GeneratedFields.upload(FieldSourceInstances.inView(sources, camera, Quaternionf()))
		anchor.set(camera)
		cameraShift = FloatArray(3)
		GL11.glFinish()
		val started = System.nanoTime()
		// (Every ray listed to trace: slots 0 .. rayCount.)
		GL45.glNamedBufferSubData(trace, 0, IntArray(rayCount) { it })
		GL45.glNamedBufferSubData(counters, 4L, intArrayOf(rayCount))
		bind()
		GL42.glMemoryBarrier(GL43.GL_SHADER_STORAGE_BARRIER_BIT or GL42.GL_BUFFER_UPDATE_BARRIER_BIT)
		GL20.glUseProgram(traceProgram)
		GL20.glUniform3f(uniform(traceProgram, "WaveOrigin"), 0f, 0f, 0f)
		GL20.glUniform1i(uniform(traceProgram, "WaveCameraFields"), if (cameraFields) 1 else 0)
		GL20.glUniform1i(uniform(traceProgram, "WaveOffset"), 0)
		GL20.glUniform1i(uniform(traceProgram, "WaveSpan"), rayCount)
		GL43.glDispatchCompute((rayCount + 63) / 64, 1, 1)
		GL42.glMemoryBarrier(GL43.GL_SHADER_STORAGE_BARRIER_BIT)
		GL11.glFinish()
		retraceMillis = (System.nanoTime() - started) / 1e6
		buildIndex()
		GL20.glUseProgram(previous)
	}

	/** The rolling rebuild's next ray ([roll]), and its last call's ms (the rays marched again; then [indexMillis]). */
	private var rollCursor = 0
	var rollMillis = 0.0
		private set
	var rolled = 0
		private set

	/**
	 * The rolling rebuild, a frame's share: the camera now at [camera] (world), the next [fraction] of the rays marched
	 * again from there (round the pool in turn: every ray fresh within 1 / [fraction] calls), every other crossing
	 * corrected to there by its derivatives by the camera's place from where its ray was marched ([cameraShift]); then
	 * the index. The tree (and so tracks) kept. Waits for it, timed ([rollMillis], [indexMillis]).
	 */
	fun roll(camera: Vector3dc, fraction: Float) {
		if (needProgram == 0 || rayCount == 0) return
		val previous = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)
		val shift = floatArrayOf((camera.x() - anchor.x).toFloat(), (camera.y() - anchor.y).toFloat(), (camera.z() - anchor.z).toFloat())
		cameraShift = shift
		val n = minOf(rayCount, maxOf(1, kotlin.math.ceil(rayCount * fraction.toDouble()).toInt()))
		GL11.glFinish()
		val started = System.nanoTime()
		GL45.glNamedBufferSubData(trace, 0, IntArray(n) { (rollCursor + it) % rayCount })
		GL45.glNamedBufferSubData(counters, 4L, intArrayOf(n))
		rollCursor = (rollCursor + n) % rayCount
		bind()
		GL42.glMemoryBarrier(GL43.GL_SHADER_STORAGE_BARRIER_BIT or GL42.GL_BUFFER_UPDATE_BARRIER_BIT)
		GL20.glUseProgram(traceProgram)
		GL20.glUniform3f(uniform(traceProgram, "WaveOrigin"), shift[0], shift[1], shift[2])
		GL20.glUniform1i(uniform(traceProgram, "WaveCameraFields"), 1)
		GL20.glUniform1i(uniform(traceProgram, "WaveOffset"), 0)
		GL20.glUniform1i(uniform(traceProgram, "WaveSpan"), n)
		GL43.glDispatchCompute((n + 63) / 64, 1, 1)
		GL20.glUniform3f(uniform(traceProgram, "WaveOrigin"), 0f, 0f, 0f)
		GL42.glMemoryBarrier(GL43.GL_SHADER_STORAGE_BARRIER_BIT)
		GL11.glFinish()
		rollMillis = (System.nanoTime() - started) / 1e6
		rolled = n
		buildIndexShifted(shift)
		GL20.glUseProgram(previous)
	}

	/** The index with every crossing corrected to the camera's shift (the rolling rebuild's: its rays from many places). */
	private fun buildIndexShifted(shift: FloatArray) {
		GL20.glUseProgram(indexProgram)
		GL20.glUniform3f(uniform(indexProgram, "WaveCameraShift"), shift[0], shift[1], shift[2])
		buildIndex()
		GL20.glUseProgram(indexProgram)
		GL20.glUniform3f(uniform(indexProgram, "WaveCameraShift"), 0f, 0f, 0f)
	}

	/** The last [update]'s: rays stale, rays marched again, ms. */
	var staleCount = 0
		private set
	var remarched = 0
		private set
	var updateMillis = 0.0
		private set
	private var staleProgram = 0
	private var remarchChunk = 1024

	/**
	 * The camera moved to [camera] (world), the build kept: every lookup corrects crossings to there ([cameraShift]),
	 * and the rays whose correction could be off by more than [stalePx] are marched again from there, up to
	 * [remarchBudget] (the strongest bends first come). Leaves and their tracks stay. Waits for it ([updateMillis]).
	 */
	fun update(camera: Vector3dc) {
		if (needProgram == 0) return
		val started = System.nanoTime()
		val shift = floatArrayOf((camera.x() - anchor.x).toFloat(), (camera.y() - anchor.y).toFloat(), (camera.z() - anchor.z).toFloat())
		cameraShift = shift
		val previous = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)
		bind()
		GL45.glNamedBufferSubData(counters, 4L, intArrayOf(0))
		GL42.glMemoryBarrier(GL43.GL_SHADER_STORAGE_BARRIER_BIT or GL42.GL_BUFFER_UPDATE_BARRIER_BIT)
		GL20.glUseProgram(staleProgram)
		GL20.glUniform3f(uniform(staleProgram, "WaveCameraShift"), shift[0], shift[1], shift[2])
		GL20.glUniform1f(uniform(staleProgram, "WaveStalePx"), stalePx)
		GL20.glUniform1f(uniform(staleProgram, "WavePixel"), pixel)
		GL20.glUniform1i(uniform(staleProgram, "WaveBudget"), remarchBudget)
		GL43.glDispatchCompute((rayCount + 63) / 64, 1, 1)
		GL42.glMemoryBarrier(GL43.GL_SHADER_STORAGE_BARRIER_BIT or GL42.GL_BUFFER_UPDATE_BARRIER_BIT)
		val read = IntArray(2)
		GL45.glGetNamedBufferSubData(counters, 0, read)
		staleCount = read[1]
		remarched = minOf(read[1], remarchBudget)
		GL20.glUseProgram(traceProgram)
		GL20.glUniform3f(uniform(traceProgram, "WaveOrigin"), shift[0], shift[1], shift[2])
		remarchChunk = budgeted(remarched, remarchChunk, least = 1024) { offset, n ->
			GL20.glUniform1i(uniform(traceProgram, "WaveOffset"), offset)
			GL20.glUniform1i(uniform(traceProgram, "WaveSpan"), n)
			GL43.glDispatchCompute((n + 63) / 64, 1, 1)
		}
		GL20.glUniform3f(uniform(traceProgram, "WaveOrigin"), 0f, 0f, 0f)
		GL42.glMemoryBarrier(GL43.GL_SHADER_STORAGE_BARRIER_BIT)
		GL11.glFinish()
		updateMillis = (System.nanoTime() - started) / 1e6
		GL20.glUseProgram(previous)
	}
	/**
	 * A cell whose patch on a sphere spreads more than this many times its own width is refined like an edge: unstable
	 * light, whose fate may change between its rays (-Drelativity.waveDivergence; 0, the default, off: magnification
	 * by a photon orbit grows without bound, and 8 refined the pool full).
	 */
	@JvmField var divergence = System.getProperty("relativity.waveDivergence", "0").toFloat()
	/** The tree's first level, every face split 2^BASE a side (-Drelativity.waveBase). */
	private val BASE = Integer.getInteger("relativity.waveBase", 3)

	/** The last build's: rays, leaves, leaves left over the tolerance at the deepest level, refusals (pool full), ms. */
	var rayCount = 0
		private set
	var leafCount = 0
		private set
	var unresolved = 0
		private set
	var overflow = 0
		private set
	var buildMillis = 0.0
		private set
	/** The last index's: entries, refused, patches indexed, unmatched (a corner without the crossing), torn; ms. */
	var indexStats = IntArray(5)
		private set
	var indexMillis = 0.0
		private set
	var probeMillis = 0.0
		private set
	private var reach = 60f
	val waveLog = ArrayList<String>()

	private var counters = 0
	private var heads = 0
	private var crossings = 0
	private var hash = 0
	private var cells = 0
	private var next = 0
	private var leaves = 0
	private var trace = 0
	private var buckets = 0
	private var entries = 0
	private var entryCounts = 0
	private var pieces = 0
	private var needProgram = 0
	private var traceProgram = 0
	private var judgeProgram = 0
	private var indexProgram = 0
	private var probeProgram = 0
	private var polishProgram = 0
	private var polishPrevious = 0
	private var polishSize = 0
	var polishMillis = 0.0
		private set
	private var probeIn = 0
	private var probeOut = 0
	private var probeSize = 0
	private var failed = false

	val available: Boolean get() = !failed && GL.getCapabilities().OpenGL43

	private fun uniform(program: Int, name: String) = GL20.glGetUniformLocation(program, name)

	/**
	 * Builds the wavefront for [sources] round [camera] (world space; its frame is the world's axes, camera at the
	 * origin), its spheres reaching [reach] blocks, judged at [pixel] radians a pixel, and its index. Waits for it
	 * (timed). False if it can't be built.
	 */
	fun build(sources: List<FieldSource<*>>, camera: Vector3dc, reach: Float, pixel: Float): Boolean {
		if (!available || !ensure()) return false
		this.reach = reach
		this.pixel = pixel
		anchor.set(camera)
		cameraShift = FloatArray(3)
		GeneratedFields.upload(FieldSourceInstances.inView(sources, camera, Quaternionf()))
		val previous = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)
		GL11.glFinish()
		val started = System.nanoTime()
		waveLog.clear()
		// (Empty: every hash entry WAVE_EMPTY, the counters 0.)
		GL45.glClearNamedBufferData(hash, GL30.GL_RG32UI, GL30.GL_RG_INTEGER, GL11.GL_UNSIGNED_INT, intArrayOf(-1, -1))
		GL45.glClearNamedBufferData(counters, GL30.GL_R32UI, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, intArrayOf(0))
		// The first wave: every face's 8 x 8 cells.
		val side = 1 shl BASE
		val size = UNIT shr BASE
		val first = IntArray(6 * side * side * 4)
		var at = 0
		for (f in 0 until 6) for (x in 0 until side) for (y in 0 until side) {
			first[at++] = f; first[at++] = x * size; first[at++] = y * size; first[at++] = size
		}
		GL45.glNamedBufferSubData(cells, 0, first)
		var count = 6 * side * side
		bind()
		for (program in intArrayOf(traceProgram, judgeProgram, indexProgram, probeProgram, polishProgram)) {
			GL20.glUseProgram(program)
			GL20.glUniform1f(uniform(program, "WaveReach"), reach)
			GL20.glUniform1i(uniform(program, "LensZero"), 0)
		}
		GL20.glUseProgram(traceProgram)
		GL20.glUniform3f(uniform(traceProgram, "WaveOrigin"), 0f, 0f, 0f)
		GL20.glUniform1i(uniform(traceProgram, "WaveCameraFields"), if (cameraFields) 1 else 0)
		GL20.glUniform1f(uniform(traceProgram, "WaveTolerance"), stepTolerance)
		GL20.glUniform1f(uniform(traceProgram, "WavePastDoom"), pastDoom)
		GL20.glUniform1f(uniform(traceProgram, "WaveWindingMost"), (orders * Math.PI).toFloat())
		GL20.glUniform1i(uniform(traceProgram, "WaveHessian"), if (hessian) 1 else 0)
		GL20.glUseProgram(judgeProgram)
		GL20.glUniform1f(uniform(judgeProgram, "WaveTolerancePx"), tolerancePx)
		GL20.glUniform1f(uniform(judgeProgram, "WavePixel"), pixel)
		GL20.glUniform1f(uniform(judgeProgram, "WavePinch"), pinch)
		GL20.glUniform1i(uniform(judgeProgram, "WaveDeepest"), deepest)
		GL20.glUniform1i(uniform(judgeProgram, "WaveEdge"), edge)
		GL20.glUniform1f(uniform(judgeProgram, "WaveDivergence"), divergence)
		val read = IntArray(8)
		var level = BASE
		while (count > 0) {
			val waveStart = System.nanoTime()
			// (This wave's cells; nothing yet to trace or in the next.)
			GL45.glNamedBufferSubData(counters, 4L, intArrayOf(0, 0))
			GL45.glNamedBufferSubData(counters, 24L, intArrayOf(count, 0))
			GL42.glMemoryBarrier(GL43.GL_SHADER_STORAGE_BARRIER_BIT or GL42.GL_BUFFER_UPDATE_BARRIER_BIT)
			GL20.glUseProgram(needProgram)
			needChunk = budgeted(count, needChunk) { offset, n ->
				GL20.glUniform1i(uniform(needProgram, "WaveCellOffset"), offset)
				GL20.glUniform1i(uniform(needProgram, "WaveCellSpan"), n)
				GL43.glDispatchCompute((n + 63) / 64, 1, 1)
			}
			GL42.glMemoryBarrier(GL43.GL_SHADER_STORAGE_BARRIER_BIT or GL42.GL_BUFFER_UPDATE_BARRIER_BIT)
			GL45.glGetNamedBufferSubData(counters, 0, read)
			val needDone = System.nanoTime()
			val traced = minOf(read[1], RAYS)
			GL20.glUseProgram(traceProgram)
			traceChunk = budgeted(traced, traceChunk, least = 1024) { offset, n ->
				GL20.glUniform1i(uniform(traceProgram, "WaveOffset"), offset)
				GL20.glUniform1i(uniform(traceProgram, "WaveSpan"), n)
				GL43.glDispatchCompute((n + 63) / 64, 1, 1)
			}
			GL42.glMemoryBarrier(GL43.GL_SHADER_STORAGE_BARRIER_BIT)
			if (profile) GL11.glFinish()
			val traceDone = System.nanoTime()
			val traceMillis = (System.nanoTime() - waveStart) / 1e6
			GL20.glUseProgram(judgeProgram)
			judgeChunk = budgeted(count, judgeChunk) { offset, n ->
				GL20.glUniform1i(uniform(judgeProgram, "WaveCellOffset"), offset)
				GL20.glUniform1i(uniform(judgeProgram, "WaveCellSpan"), n)
				GL43.glDispatchCompute((n + 63) / 64, 1, 1)
			}
			GL42.glMemoryBarrier(GL43.GL_SHADER_STORAGE_BARRIER_BIT or GL42.GL_BUFFER_UPDATE_BARRIER_BIT)
			GL45.glGetNamedBufferSubData(counters, 0, read)
			waveLog += "level $level: $count cells, $traced rays traced; ${if (profile) "need ${"%.1f".format((needDone - waveStart) / 1e6)}, trace ${"%.1f".format((traceDone - needDone) / 1e6)}, judge ${"%.1f".format((System.nanoTime() - traceDone) / 1e6)} ms; " else ""}need + trace ${"%.1f".format(traceMillis)} ms, judge ${"%.1f".format((System.nanoTime() - waveStart) / 1e6 - traceMillis)} ms, longest march ${read[7]} steps"
			count = minOf(read[2], CELLS)
			if (count > 0) GL45.glCopyNamedBufferSubData(next, cells, 0, 0, count * 16L)
			level++
			if (level > 13) break
		}
		GL11.glFinish()
		buildMillis = (System.nanoTime() - started) / 1e6
		GL45.glGetNamedBufferSubData(counters, 0, read)
		rayCount = minOf(read[0], RAYS)
		leafCount = minOf(read[3], CELLS)
		unresolved = read[4]
		overflow = read[5]
		buildIndex()
		GL20.glUseProgram(previous)
		return true
	}

	/** The index for the last build's leaves (timed: waits for it). */
	private fun buildIndex() {
		val started = System.nanoTime()
		GL45.glClearNamedBufferData(buckets, GL30.GL_RG32UI, GL30.GL_RG_INTEGER, GL11.GL_UNSIGNED_INT, intArrayOf(-1, 0))
		GL45.glClearNamedBufferData(entryCounts, GL30.GL_R32UI, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, intArrayOf(0))
		bind()
		GL20.glUseProgram(indexProgram)
		GL42.glMemoryBarrier(GL43.GL_SHADER_STORAGE_BARRIER_BIT or GL42.GL_BUFFER_UPDATE_BARRIER_BIT)
		indexChunk = budgeted(leafCount * CROSSINGS, indexChunk) { offset, n ->
			GL20.glUniform1i(uniform(indexProgram, "WaveItemOffset"), offset)
			GL43.glDispatchCompute((n + 63) / 64, 1, 1)
		}
		GL42.glMemoryBarrier(GL43.GL_SHADER_STORAGE_BARRIER_BIT or GL42.GL_BUFFER_UPDATE_BARRIER_BIT)
		val read = IntArray(8)
		GL45.glGetNamedBufferSubData(entryCounts, 0, read)
		indexStats = read.copyOf(5)
		indexMillis = (System.nanoTime() - started) / 1e6
	}

	/**
	 * Debug (GameTests): the lookup (wavefront_probe.comp) on [points] (x, y, z camera-relative in the world's axes, w
	 * unused, each), images nearer than [same] radians taken as one: per point (IMAGES + 1) x 4 floats, its image count
	 * (and entries walked, patches inverted), then each image's launch direction and order. Waits for it ([probeMillis]).
	 */
	fun probe(points: FloatArray, same: Float, debugLeaf: Int = -1): FloatArray {
		val count = points.size / 4
		// (Per point its header and images, then (after every point's) its tracks, then its images' turns (how their
		// deflection changed since the last frame): (3 IMAGES + 1) x 4 floats a point.)
		val outFloats = count * (3 * IMAGES + 1) * 4
		if (probeSize < count) {
			if (probeIn != 0) GL15.glDeleteBuffers(intArrayOf(probeIn, probeOut))
			probeIn = GL45.glCreateBuffers()
			probeOut = GL45.glCreateBuffers()
			GL45.glNamedBufferStorage(probeIn, 48L * count, GL45.GL_DYNAMIC_STORAGE_BIT)
			GL45.glNamedBufferStorage(probeOut, 4L * outFloats, GL45.GL_DYNAMIC_STORAGE_BIT)
			probeSize = count
		}
		GL45.glNamedBufferSubData(probeIn, 0, points)
		val previous = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)
		bind()
		GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 19, probeIn)
		GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 20, probeOut)
		GL20.glUseProgram(probeProgram)
		GL20.glUniform1f(uniform(probeProgram, "WaveSame"), same)
		GL20.glUniform1i(uniform(probeProgram, "WaveDebugLeaf"), debugLeaf)
		GL20.glUniform1i(uniform(probeProgram, "WaveProbeCount"), count)
		GL20.glUniform3f(uniform(probeProgram, "WaveCameraShift"), cameraShift[0], cameraShift[1], cameraShift[2])
		GL11.glFinish()
		val started = System.nanoTime()
		// (Always in budgeted pieces: a whole search runs seconds, past what the driver allows one submission.)
		probeChunk = budgeted(count, probeChunk, least = 2048, always = true) { offset, n ->
			GL20.glUniform1i(uniform(probeProgram, "WaveProbeOffset"), offset)
			GL43.glDispatchCompute((n + 63) / 64, 1, 1)
		}
		GL42.glMemoryBarrier(GL43.GL_SHADER_STORAGE_BARRIER_BIT or GL42.GL_BUFFER_UPDATE_BARRIER_BIT)
		GL11.glFinish()
		probeMillis = (System.nanoTime() - started) / 1e6
		val out = FloatArray(outFloats)
		GL45.glGetNamedBufferSubData(probeOut, 0, out)
		GL20.glUseProgram(previous)
		return out
	}

	/**
	 * Debug (GameTests): the coherent lookup (wavefront_polish.comp) on [points] (as [probe]'s), each from its images
	 * [previous] had (as [probe] returns them): the same layout out. Waits for it ([polishMillis]).
	 */
	fun polish(points: FloatArray, previous: FloatArray, was: FloatArray = points, carry: Boolean = true, tracks: Boolean = false, neighbours: IntArray? = null, same: Float = 0f): FloatArray {
		val count = points.size / 4
		// (Per point its header and images, then (after every point's) its tracks, then its images' turns (how their
		// deflection changed since the last frame): (3 IMAGES + 1) x 4 floats a point.)
		val outFloats = count * (3 * IMAGES + 1) * 4
		if (probeSize < count || polishSize < count) {
			if (probeIn != 0) GL15.glDeleteBuffers(intArrayOf(probeIn, probeOut))
			probeIn = GL45.glCreateBuffers()
			probeOut = GL45.glCreateBuffers()
			// (Room for the neighbours after the points: two vec4 a point.)
			GL45.glNamedBufferStorage(probeIn, 48L * count, GL45.GL_DYNAMIC_STORAGE_BIT)
			GL45.glNamedBufferStorage(probeOut, 4L * outFloats, GL45.GL_DYNAMIC_STORAGE_BIT)
			probeSize = count
			if (polishPrevious != 0) GL15.glDeleteBuffers(polishPrevious)
			polishPrevious = GL45.glCreateBuffers()
			GL45.glNamedBufferStorage(polishPrevious, 4L * outFloats, GL45.GL_DYNAMIC_STORAGE_BIT)
			polishSize = count
		}
		GL45.glNamedBufferSubData(probeIn, 0, points)
		// (Each point's header's y, z, w: where it was then.)
		val withWas = previous.copyOf()
		for (i in 0 until count) for (k in 0..2) withWas[i * (IMAGES + 1) * 4 + 1 + k] = was[4 * i + k]
		GL45.glNamedBufferSubData(polishPrevious, 0, withWas)
		val before = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)
		bind()
		GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 19, probeIn)
		GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 20, probeOut)
		GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 22, polishPrevious)
		GL20.glUseProgram(polishProgram)
		GL20.glUniform1i(uniform(polishProgram, "WavePolishCount"), count)
		GL20.glUniform3f(uniform(polishProgram, "WaveCameraShift"), cameraShift[0], cameraShift[1], cameraShift[2])
		GL20.glUniform1i(uniform(polishProgram, "WavePolishRing"), polishRing)
		GL20.glUniform1i(uniform(polishProgram, "WavePolishDebug"), polishDebug)
		GL20.glUniform1i(uniform(polishProgram, "WavePolishPredict"), if (predict) 1 else 0)
		GL20.glUniform1i(uniform(polishProgram, "WavePolishCarry"), if (tracks) 2 else if (carry) 1 else 0)
		// (The images that fail in their own leaves are listed in the trace list, its count reset.)
		GL45.glNamedBufferSubData(counters, 4L, intArrayOf(0))
		GL42.glMemoryBarrier(GL42.GL_BUFFER_UPDATE_BARRIER_BIT)
		GL11.glFinish()
		val started = System.nanoTime()
		// (One dispatch: a frame's polish runs whole, and in pieces each waits on its slowest point (3-6x the time).)
		GL20.glUniform1i(uniform(polishProgram, "WavePolishStage"), 0)
		polishChunk = budgeted(count, polishChunk, least = 1 shl 18) { offset, n ->
			GL20.glUniform1i(uniform(polishProgram, "WavePolishOffset"), offset)
			GL43.glDispatchCompute((n + 63) / 64, 1, 1)
		}
		GL42.glMemoryBarrier(GL43.GL_SHADER_STORAGE_BARRIER_BIT or GL42.GL_BUFFER_UPDATE_BARRIER_BIT)
		val listed = IntArray(1)
		GL45.glGetNamedBufferSubData(counters, 4L, listed)
		polishStageMillis = (System.nanoTime() - started) / 1e6
		retried = minOf(listed[0], RAYS / 2)
		if (retried > 0) {
			GL20.glUniform1i(uniform(polishProgram, "WavePolishOffset"), 0)
			// (Each retry's 16 leaves round it, one invocation each; then each retry's best.)
			GL20.glUniform1i(uniform(polishProgram, "WavePolishStage"), 1)
			GL43.glDispatchCompute((16 * retried + 63) / 64, 1, 1)
			GL42.glMemoryBarrier(GL43.GL_SHADER_STORAGE_BARRIER_BIT)
			GL20.glUniform1i(uniform(polishProgram, "WavePolishStage"), 2)
			GL43.glDispatchCompute((retried + 63) / 64, 1, 1)
			GL42.glMemoryBarrier(GL43.GL_SHADER_STORAGE_BARRIER_BIT or GL42.GL_BUFFER_UPDATE_BARRIER_BIT)
		}
		// (Then, given each point's neighbours, the images they have and it lacks: propagated.)
		propagateMillis = 0.0
		if (neighbours != null) {
			GL11.glFinish()
			val propagateStart = System.nanoTime()
			GL45.glNamedBufferSubData(probeIn, 16L * count, neighbours.copyOf(8 * count))
			GL20.glUniform1i(uniform(polishProgram, "WavePolishStage"), 3)
			GL20.glUniform1f(uniform(polishProgram, "WavePolishSame"), same)
			GL20.glUniform1i(uniform(polishProgram, "WavePolishPropagate"), propagateStarts)
			GL20.glUniform1f(uniform(polishProgram, "WavePolishSameLabel"), sameLabel)
			GL20.glUniform1i(uniform(polishProgram, "WavePolishNeighbourCount"), propagateNeighbours)
			GL20.glUniform1i(uniform(polishProgram, "WavePolishOffset"), 0)
			GL43.glDispatchCompute((count + 63) / 64, 1, 1)
			GL42.glMemoryBarrier(GL43.GL_SHADER_STORAGE_BARRIER_BIT or GL42.GL_BUFFER_UPDATE_BARRIER_BIT)
			GL11.glFinish()
			propagateMillis = (System.nanoTime() - propagateStart) / 1e6
		}
		GL11.glFinish()
		polishMillis = (System.nanoTime() - started) / 1e6
		val out = FloatArray(outFloats)
		GL45.glGetNamedBufferSubData(probeOut, 0, out)
		GL20.glUseProgram(before)
		return out
	}
	private var polishChunk = 4096

	/** Propagation's starts: 0 a neighbour's deflection carried, 1 its launch, 2 both (-Drelativity.wavePropagate). */
	@JvmField var propagateStarts = Integer.getInteger("relativity.wavePropagate", 2)

	/** Radians: propagated images of the same order and way nearer than this to one of a point's own are it (-Drelativity.waveSameLabel). */
	@JvmField var sameLabel = System.getProperty("relativity.waveSameLabel", "0.02").toFloat()

	/** How many of each point's neighbours propagation tries (-Drelativity.wavePropagateNeighbours, at most 8). */
	@JvmField var propagateNeighbours = Integer.getInteger("relativity.wavePropagateNeighbours", 8).coerceIn(0, 8)

	/** The last [polish]'s propagation's ms (of [polishMillis]; 0 without neighbours). */
	var propagateMillis = 0.0
		private set

	/** The last [polish]'s first stage's ms (every image in its own leaves; the rest of [polishMillis] the retries). */
	var polishStageMillis = 0.0
		private set

	/** The last [polish]'s images that failed in their own leaves, tried again round them. */
	var retried = 0
		private set

	/** Point i's images in a probe's or polish's [result] of [count] points: its slots that hold one (a lost one, w < 0, not). */
	fun images(result: FloatArray, i: Int): List<FloatArray> {
		val base = i * (IMAGES + 1) * 4
		return (0 until result[base].toInt().coerceIn(0, IMAGES)).mapNotNull { m ->
			val at = base + 4 * (1 + m)
			if (result[at + 3] < 0f) null else floatArrayOf(result[at], result[at + 1], result[at + 2], result[at + 3])
		}
	}

	private fun bind() {
		val all = intArrayOf(counters, heads, crossings, hash, cells, next, leaves, trace, buckets, entries, entryCounts)
		for ((i, buffer) in all.withIndex()) GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 8 + i, buffer)
		GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 21, pieces)
	}

	/** Debug (GameTests): the rays' heads (key, crossings, end, winding bits), and their crossings (CROSS_STRIDE words each). */
	fun readHeads(): IntArray = IntArray(4 * rayCount).also { if (rayCount > 0) GL45.glGetNamedBufferSubData(heads, 0, it) }
	fun readCrossings(): IntArray = IntArray(CROSS_STRIDE * CROSSINGS * rayCount).also { if (rayCount > 0) GL45.glGetNamedBufferSubData(crossings, 0, it) }

	/** Debug (GameTests): the index's buckets (key, first entry + 1) and entries (payload, next + 1, cap centre, cap cos). */
	fun readBuckets(): IntArray = IntArray(2 * BUCKET_HASH).also { GL45.glGetNamedBufferSubData(buckets, 0, it) }
	fun readEntries(): IntArray = IntArray(4 * minOf(indexStats[0], ENTRIES)).also { if (it.isNotEmpty()) GL45.glGetNamedBufferSubData(entries, 0, it) }

	/** Debug (GameTests): the leaves (face, a, b, size), 4 ints each. */
	fun readLeaves(): IntArray = IntArray(4 * leafCount).also { if (leafCount > 0) GL45.glGetNamedBufferSubData(leaves, 0, it) }

	private fun ensure(): Boolean {
		if (needProgram != 0) return true
		if (failed) return false
		fun buffer(bytes: Long): Int {
			val id = GL45.glCreateBuffers()
			GL45.glNamedBufferStorage(id, bytes, GL45.GL_DYNAMIC_STORAGE_BIT)
			return id
		}
		counters = buffer(32)
		heads = buffer(16L * RAYS)
		crossings = buffer(4L * CROSS_STRIDE * CROSSINGS * RAYS)
		hash = buffer(8L * HASH)
		cells = buffer(16L * CELLS)
		next = buffer(16L * CELLS)
		leaves = buffer(16L * CELLS)
		trace = buffer(4L * RAYS)
		buckets = buffer(8L * BUCKET_HASH)
		entries = buffer(16L * ENTRIES)
		entryCounts = buffer(32)
		pieces = buffer(32L * PIECES)
		needProgram = compile("wavefront_need") ?: 0
		traceProgram = compile("wavefront_trace") ?: 0
		judgeProgram = compile("wavefront_judge") ?: 0
		indexProgram = compile("wavefront_index", lookup = true) ?: 0
		probeProgram = compile("wavefront_probe", lookup = true) ?: 0
		polishProgram = compile("wavefront_polish", lookup = true) ?: 0
		staleProgram = compile("wavefront_stale") ?: 0
		// (Debug: the trace compiled again with parts cut, only for the driver's register report (INTEL_DEBUG=cs):
		// -Drelativity.waveSpillProbe.)
		if (System.getProperty("relativity.waveSpillProbe") != null) for (cut in 1..3) compile("wavefront_trace", cut = cut)?.let(GL20::glDeleteProgram)
		if (needProgram == 0 || traceProgram == 0 || judgeProgram == 0 || indexProgram == 0 || probeProgram == 0 || polishProgram == 0 || staleProgram == 0) {
			failed = true
			return false
		}
		CreateRelativity.LOGGER.info("Lens wavefront: {} rays ({} MB of crossings), hash {}, index {} entries ({} MB)", RAYS,
			4L * CROSS_STRIDE * CROSSINGS * RAYS / 1_000_000, HASH, ENTRIES, (16L * ENTRIES + 8L * BUCKET_HASH) / 1_000_000)
		return true
	}

	private fun compile(name: String, lookup: Boolean = false, cut: Int = 0): Int? {
		val resources = Minecraft.getInstance().resourceManager
		fun text(path: String) = resources.getResource(CreateRelativity.id(path)).orElse(null)?.open()?.use { String(it.readAllBytes(), Charsets.UTF_8) }
		val march = text("shaders/lens/march.glsl") ?: return null
		val layout = text("shaders/lens/wavefront.glsl") ?: return null
		val body = text("shaders/lens/$name.comp") ?: return null
		val lookupText = if (lookup) (text("shaders/lens/wavefront_lookup.glsl") ?: return null) + "\n" else ""
		val constants = "const int WAVE_UNIT = $UNIT;\nconst int WAVE_CROSSINGS = $CROSSINGS;\nconst int WAVE_SPHERES = $SPHERES;\n" +
			"const float WAVE_NEAR = $NEAR;\nconst int WAVE_HASH = $HASH;\nconst int WAVE_RAYS = $RAYS;\nconst int WAVE_CELLS = $CELLS;\n" +
			"const int WAVE_ENTRIES = $ENTRIES;\nconst int WAVE_BUCKET_HASH = $BUCKET_HASH;\nconst int WAVE_PIECES = $PIECES;\n"
		val shader = GL20.glCreateShader(GL43.GL_COMPUTE_SHADER)
		val switches = "#define WAVE_CAMERA_FIELDS ${if (cameraFields) 1 else 0}\n#define WAVE_DIRECTIONAL ${if (directional) 1 else 0}\n#define WAVE_INTEGRATOR $integrator\n#define WAVE_CUT $cut\n"
		GL20.glShaderSource(shader, "#version 430 core\n#define LENS_CAMERA 0\n#define LENS_JACOBI 0\n$switches$constants${GeneratedFields.include}\n$march\n$layout\n$lookupText$body")
		GL20.glCompileShader(shader)
		if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) != GL11.GL_TRUE) {
			CreateRelativity.LOGGER.error("Lens wavefront ({}): {}", name, GL20.glGetShaderInfoLog(shader))
			GL20.glDeleteShader(shader)
			return null
		}
		val id = GL20.glCreateProgram()
		GL20.glAttachShader(id, shader)
		GL20.glLinkProgram(id)
		GL20.glDeleteShader(shader)
		if (GL20.glGetProgrami(id, GL20.GL_LINK_STATUS) != GL11.GL_TRUE) {
			CreateRelativity.LOGGER.error("Lens wavefront ({}) link: {}", name, GL20.glGetProgramInfoLog(id))
			return null
		}
		return id
	}
}
