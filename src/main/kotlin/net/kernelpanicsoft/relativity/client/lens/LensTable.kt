package net.kernelpanicsoft.relativity.client.lens

import net.kernelpanicsoft.relativity.CreateRelativity
import net.kernelpanicsoft.relativity.client.lens.field.GeneratedFields
import net.kernelpanicsoft.relativity.spacetime.FieldSource
import net.kernelpanicsoft.relativity.spacetime.FieldSourceInstances
import net.minecraft.client.Minecraft
import org.joml.Quaternionf
import org.joml.Vector3dc
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL15
import org.lwjgl.opengl.GL20
import org.lwjgl.opengl.GL30
import org.lwjgl.opengl.GL31
import org.lwjgl.opengl.GL42
import org.lwjgl.opengl.GL43

/**
 * The lens table (v2; layout in pinwheel/shaders/include/lens_table.glsl, built by shaders/lens/table.comp): the light
 * marched from the camera along a cube of directions fixed to the world's axes, through every field source the
 * registered field types compile (GeneratedFields), with its Jacobi fields. Turning the camera changes nothing in it;
 * it's built again only when what it's made from moves (the sources relative to the camera, their parameters, its
 * spheres' reach), past float noise (TableInputs).
 *
 * Its textures: [crossings] (RGBA16 snorm: per sphere crossing its direction and heading, octahedral in the face's frame;
 * the last layer the escape), [flags] (R32UI), [derivs] (RGBA16F: the crossing's derivatives by grid position).
 */
object LensTable {
	/** lens_table.glsl's LENS_FACE, LENS_APRON, LENS_SHELLS. */
	const val FACE = 128
	const val APRON = 1
	const val GRID = FACE + 2 * APRON
	const val SHELLS = 32

	/** lens_table.glsl's LENS_INVERSE, LENS_SLOTS: the inverse map's cube faces' size, its image slots. */
	const val INVERSE = 64
	const val SLOTS = 3

	/** lens_table.glsl's LENS_BLOCK: rays a block's side; the blocks' grid. */
	const val BLOCK = 8
	val blocksWide = (6 * GRID + BLOCK - 1) / BLOCK
	val blocksHigh = (GRID + BLOCK - 1) / BLOCK

	/** Each block's camera place against [anchor] (RGBA32F). */
	var blocks = 0
		private set

	/** Where the camera was at the last full build (world), and where it is now. */
	val anchor = org.joml.Vector3d()
	val camera = org.joml.Vector3d()

	/**
	 * How far (blocks) the camera may move from [anchor] before the table's built again; in between, crossings are
	 * corrected by their derivatives by the camera's place. 0 (for now): built again on any move.
	 */
	@JvmField
	var driftMost = System.getProperty("relativity.lensDrift", "0").toDouble()

	/** The lazy cube (lens_table.glsl): marched by block, as wanted; off: the whole cube every build (-Drelativity.lensLazy). */
	@JvmField
	var lazy = System.getProperty("relativity.lensLazy", "true").toBoolean()

	/** The most blocks a frame marches (64 rays each) after a reset. */
	@JvmField
	var blockBudget = Integer.getInteger("relativity.lensBlockBudget", 48)

	/** A marched block is stale once its crossings have moved this many pixels (by its strength) since. */
	@JvmField
	var stalePixels = System.getProperty("relativity.lensStale", "2").toDouble()

	/** Blocks a table or inverse submission takes (short: the driver resets long ones). */
	const val CHUNK = 32

	/** How far (blocks) the camera may go from the anchor before the table's reset. */
	const val RESET_DRIFT = 16.0

	private var forceReset = false
	private var lastSources: List<FieldSource> = emptyList()
	private var blockState = 0
	private var blockStrength = 0
	private var blockList = 0
	private var blockCount = 0
	private var scheduleProgram = 0

	/** The first sphere's radius (blocks). */
	const val NEAR = 0.5f

	/** Rows of a face a table submission marches (table.comp's LensSpan). */
	val BAND = Integer.getInteger("relativity.lensBand", 16)

	var crossings = 0
		private set
	var flags = 0
		private set
	var derivs = 0
		private set
	/** The crossings' derivatives by the camera's place (RGBA16F, layers 2k and 2k + 1: table.comp). */
	var cameraDerivs = 0
		private set

	/**
	 * Whether the table gets detail (extra rays in cells too coarse for their light). Off: it cost ~2/3 of a build for a
	 * handful of images (2026-11-24); -Drelativity.lensDetail=true turns it on.
	 */
	@JvmField
	var detail = System.getProperty("relativity.lensDetail", "false").toBoolean()

	/** Whether the table's rays carry their derivatives by the camera's place (the partial rebuild's): -Drelativity.lensCamera. */
	val cameraFields = System.getProperty("relativity.lensCamera", "true").toBoolean()

	/** Debug: whether the rays carry Jacobi fields at all (off: no derivatives; to time the march without them). */
	val jacobiFields = System.getProperty("relativity.lensJacobi", "true").toBoolean()
	/** The inverse map (R32UI, layer k SLOTS + slot) and its folds (R32UI, layer k): lens_table.glsl. */
	var inverse = 0
		private set
	var folds = 0
		private set
	/**
	 * The detail (lens_table.glsl): its atlas (the table's formats), each cell's tile + 1 (R32UI, the table's strip),
	 * each tile's cell, how many tiles were wanted.
	 */
	const val DETAIL = 8
	const val TILE_SIZE = DETAIL + 1
	const val TILE_ROW = 48
	const val TILES = 1536
	val atlasWidth = TILE_ROW * TILE_SIZE
	val atlasHeight = (TILES + TILE_ROW - 1) / TILE_ROW * TILE_SIZE
	var detailCrossings = 0
		private set
	var detailFlags = 0
		private set
	var detailDerivs = 0
		private set
	var tiles = 0
		private set
	private var tileCells = 0
	private var tileCount = 0
	private var markProgram = 0
	private var program = 0
	private var inverseProgram = 0
	private var probeProgram = 0
	private var probeBuffers = IntArray(0)
	private var failed = false

	/** The spheres' reach (blocks) the table was last built with. */
	var far = 192f
		private set

	/** Debug (GameTests): how many times the table's been built; its last build's GPU time. */
	@JvmField
	var builds = 0
	val buildTimer = GpuTimer()

	/** Whether the table can be built here (compute shaders: OpenGL 4.3). */
	val available: Boolean get() = !failed && org.lwjgl.opengl.GL.getCapabilities().OpenGL43

	/**
	 * The table for [sources] round [camera] (world space; the table's frame is the world's axes, so no view), its
	 * spheres reaching [reach] blocks: built if what it's made from changed since its last build. False if it can't be.
	 */
	fun prepare(sources: List<FieldSource>, camera: Vector3dc, reach: Float, view: org.joml.Vector3fc? = null, viewCos: Float = -1f, pixel: Float = 0.0013f): Boolean {
		if (!available || !ensure()) return false
		lastSources = sources
		if (lazy) return prepareLazy(sources, camera, reach, view, viewCos, pixel)
		// What it's made from, in the anchor's frame (the world's axes: no turn): sources still against each other keep
		// it, the camera's moves don't.
		if (builds == 0) anchor.set(camera)
		GeneratedFields.upload(FieldSourceInstances.inView(sources, anchor, Quaternionf()))
		TableInputs.put("reach", floatArrayOf(reach))
		this.camera.set(camera)
		if (builds > 0 && TableInputs.changed().isEmpty() && camera.distance(anchor) <= driftMost) return true
		// Built again from here: the sources round the camera, every block marched from it.
		anchor.set(camera)
		GeneratedFields.upload(FieldSourceInstances.inView(sources, camera, Quaternionf()))
		far = reach
		org.lwjgl.opengl.GL44.glClearTexImage(blocks, 0, GL11.GL_RGBA, GL11.GL_FLOAT, null as java.nio.FloatBuffer?)
		build()
		TableInputs.commit()
		return true
	}

	/**
	 * The lazy cube (lens_table.glsl): reset (every block unmarched) when what the table's made from changed against its
	 * anchor, or the camera's gone [RESET_DRIFT] from it; then this frame's blocks marched from where the camera is:
	 * those in view not yet marched, then those in view gone stale, at most [blockBudget] (every one wanted, on a reset
	 * or with no [view]). All on the GPU (schedule.comp, table.comp and inverse.comp's mode 2), nothing read back.
	 */
	private fun prepareLazy(sources: List<FieldSource>, camera: Vector3dc, reach: Float, view: org.joml.Vector3fc?, viewCos: Float, pixel: Float): Boolean {
		if (builds == 0) anchor.set(camera)
		GeneratedFields.upload(FieldSourceInstances.inView(sources, anchor, Quaternionf()))
		TableInputs.put("reach", floatArrayOf(reach))
		this.camera.set(camera)
		val reset = builds == 0 || forceReset || TableInputs.changed().isNotEmpty() || camera.distance(anchor) > RESET_DRIFT
		forceReset = false
		if (reset) {
			builds++
			anchor.set(camera)
			GeneratedFields.upload(FieldSourceInstances.inView(sources, anchor, Quaternionf()))
			TableInputs.put("reach", floatArrayOf(reach))
			TableInputs.commit()
			far = reach
			for (texture in intArrayOf(blockState, blockStrength, flags, inverse, folds, tiles))
				org.lwjgl.opengl.GL44.glClearTexImage(texture, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, null as java.nio.IntBuffer?)
			org.lwjgl.opengl.GL44.glClearTexImage(blocks, 0, GL11.GL_RGBA, GL11.GL_FLOAT, null as java.nio.FloatBuffer?)
		}
		// (Marched from here: the sources round the camera now.)
		GeneratedFields.upload(FieldSourceInstances.inView(sources, camera, Quaternionf()))
		val all = blocksWide * blocksHigh
		update(view ?: org.joml.Vector3f(0f, 0f, -1f), if (view == null) -2f else viewCos, pixel, if (reset || view == null) all else minOf(blockBudget, all))
		return true
	}

	private fun update(view: org.joml.Vector3fc, viewCos: Float, pixel: Float, budget: Int) {
		buildTimer.begin()
		stage(-1)
		val previous = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)
		val cx = (camera.x - anchor.x).toFloat()
		val cy = (camera.y - anchor.y).toFloat()
		val cz = (camera.z - anchor.z).toFloat()
		// The schedule: unmarched blocks in view, then stale ones, while there's budget.
		org.lwjgl.opengl.GL44.glClearTexImage(blockCount, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, null as java.nio.IntBuffer?)
		GL42.glMemoryBarrier(GL42.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT)
		GL42.glBindImageTexture(0, blockState, 0, false, 0, GL15.GL_READ_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(1, blocks, 0, false, 0, GL15.GL_READ_ONLY, GL30.GL_RGBA32F)
		GL42.glBindImageTexture(2, blockStrength, 0, false, 0, GL15.GL_READ_WRITE, GL30.GL_R32UI)
		GL42.glBindImageTexture(3, blockList, 0, false, 0, GL15.GL_WRITE_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(4, blockCount, 0, false, 0, GL15.GL_READ_WRITE, GL30.GL_R32UI)
		GL20.glUseProgram(scheduleProgram)
		fun u(program: Int, name: String) = GL20.glGetUniformLocation(program, name)
		GL20.glUniform3f(u(scheduleProgram, "LensCamera"), cx, cy, cz)
		GL20.glUniform3f(u(scheduleProgram, "LensView"), view.x(), view.y(), view.z())
		GL20.glUniform1f(u(scheduleProgram, "LensViewCos"), viewCos)
		GL20.glUniform1f(u(scheduleProgram, "LensPixel"), pixel)
		GL20.glUniform1f(u(scheduleProgram, "LensStalePixels"), stalePixels.toFloat())
		GL20.glUniform1i(u(scheduleProgram, "LensBudget"), budget)
		for (pass in 0..1) {
			GL20.glUniform1i(u(scheduleProgram, "LensSchedulePass"), pass)
			GL43.glDispatchCompute((blocksWide + 7) / 8, (blocksHigh + 7) / 8, 1)
			GL42.glMemoryBarrier(GL42.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT)
		}
		stage(1)
		// The listed blocks marched, CHUNK a submission.
		GL42.glBindImageTexture(0, crossings, 0, true, 0, GL15.GL_WRITE_ONLY, GL31.GL_RGBA16_SNORM)
		GL42.glBindImageTexture(1, flags, 0, true, 0, GL15.GL_WRITE_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(2, derivs, 0, true, 0, GL15.GL_WRITE_ONLY, GL30.GL_RGBA16F)
		GL42.glBindImageTexture(3, tileCells, 0, false, 0, GL15.GL_READ_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(4, tileCount, 0, false, 0, GL15.GL_READ_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(5, cameraDerivs, 0, true, 0, GL15.GL_WRITE_ONLY, GL30.GL_RGBA16F)
		GL42.glBindImageTexture(6, blockList, 0, false, 0, GL15.GL_READ_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(7, blockCount, 0, false, 0, GL15.GL_READ_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(8, blockState, 0, false, 0, GL15.GL_WRITE_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(9, blocks, 0, false, 0, GL15.GL_WRITE_ONLY, GL30.GL_RGBA32F)
		GL42.glBindImageTexture(10, blockStrength, 0, false, 0, GL15.GL_READ_WRITE, GL30.GL_R32UI)
		GL20.glUseProgram(program)
		GL20.glUniform1f(u(program, "LensNear"), NEAR)
		GL20.glUniform1f(u(program, "LensFar"), far)
		GL20.glUniform1i(u(program, "LensDetailMode"), 2)
		GL20.glUniform1i(u(program, "LensZero"), 0)
		GL20.glUniform1i(u(program, "LensStepsMost"), 1 shl 30)
		GL20.glUniform1i(u(program, "LensBudget"), budget)
		GL20.glUniform3f(u(program, "LensCamera"), cx, cy, cz)
		for (offset in 0 until budget step CHUNK) {
			GL20.glUniform1i(u(program, "LensListOffset"), offset)
			GL43.glDispatchCompute(minOf(CHUNK, budget - offset), 1, 1)
			GL11.glFlush()
		}
		GL42.glMemoryBarrier(GL42.GL_TEXTURE_FETCH_BARRIER_BIT or GL42.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT)
		stage(0)
		// Their cells into the inverse map, every sphere.
		GL42.glBindImageTexture(0, crossings, 0, true, 0, GL15.GL_READ_ONLY, GL31.GL_RGBA16_SNORM)
		GL42.glBindImageTexture(1, flags, 0, true, 0, GL15.GL_READ_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(2, inverse, 0, true, 0, GL15.GL_WRITE_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(3, folds, 0, true, 0, GL15.GL_READ_WRITE, GL30.GL_R32UI)
		GL42.glBindImageTexture(4, derivs, 0, true, 0, GL15.GL_READ_ONLY, GL30.GL_RGBA16F)
		GL42.glBindImageTexture(5, detailCrossings, 0, true, 0, GL15.GL_READ_ONLY, GL31.GL_RGBA16_SNORM)
		GL42.glBindImageTexture(6, detailFlags, 0, true, 0, GL15.GL_READ_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(7, detailDerivs, 0, true, 0, GL15.GL_READ_ONLY, GL30.GL_RGBA16F)
		GL42.glBindImageTexture(8, tiles, 0, false, 0, GL15.GL_READ_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(9, tileCells, 0, false, 0, GL15.GL_READ_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(10, tileCount, 0, false, 0, GL15.GL_READ_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(11, cameraDerivs, 0, true, 0, GL15.GL_READ_ONLY, GL30.GL_RGBA16F)
		GL42.glBindImageTexture(12, blocks, 0, false, 0, GL15.GL_READ_ONLY, GL30.GL_RGBA32F)
		GL42.glBindImageTexture(13, blockState, 0, false, 0, GL15.GL_READ_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(14, blockList, 0, false, 0, GL15.GL_READ_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(15, blockCount, 0, false, 0, GL15.GL_READ_ONLY, GL30.GL_R32UI)
		if (exits == 0) exits = GL11.glGenTextures().also {
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, it)
			GL42.glTexStorage2D(GL11.GL_TEXTURE_2D, 1, GL30.GL_R32UI, 16, 1)
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
		}
		org.lwjgl.opengl.GL44.glClearTexImage(exits, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, null as java.nio.IntBuffer?)
		GL42.glBindImageTexture(16, exits, 0, false, 0, GL15.GL_READ_WRITE, GL30.GL_R32UI)
		GL20.glUseProgram(inverseProgram)
		GL20.glUniform1i(u(inverseProgram, "LensDebug"), if (traceExits) 1 else 0)
		GL20.glUniform1f(u(inverseProgram, "LensNear"), NEAR)
		GL20.glUniform1f(u(inverseProgram, "LensFar"), far)
		GL20.glUniform1i(u(inverseProgram, "LensBudget"), budget)
		GL20.glUniform3f(u(inverseProgram, "LensCamera"), cx, cy, cz)
		if (budget >= blocksWide * blocksHigh) {
			// (Every block listed (a reset): every cell, the whole grid at once, a face's strip at a time.)
			GL20.glUniform1i(u(inverseProgram, "LensDetailMode"), 0)
			GL43.glDispatchCompute((6 * GRID + 7) / 8, (GRID + 7) / 8, SHELLS)
			GL11.glFlush()
		} else {
			GL20.glUniform1i(u(inverseProgram, "LensDetailMode"), 2)
			for (offset in 0 until budget step CHUNK) {
				GL20.glUniform1i(u(inverseProgram, "LensListOffset"), offset)
				GL43.glDispatchCompute(minOf(CHUNK, budget - offset), 1, SHELLS)
				GL11.glFlush()
			}
		}
		GL42.glMemoryBarrier(GL42.GL_TEXTURE_FETCH_BARRIER_BIT or GL42.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT)
		stage(3)
		GL20.glUseProgram(previous)
		buildTimer.end()
	}

	/** Debug (GameTests): the blocks' states, origins, strengths and the list count, summarised. */
	fun blockSummary(): String {
		val n = blocksWide * blocksHigh
		val state = IntArray(n)
		val origin = FloatArray(n * 4)
		val strength = IntArray(n)
		GL42.glMemoryBarrier(GL42.GL_TEXTURE_UPDATE_BARRIER_BIT)
		org.lwjgl.opengl.GL45.glGetTextureImage(blockState, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, state)
		org.lwjgl.opengl.GL45.glGetTextureImage(blocks, 0, GL11.GL_RGBA, GL11.GL_FLOAT, origin)
		org.lwjgl.opengl.GL45.glGetTextureImage(blockStrength, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, strength)
		val s = strength.map { java.lang.Float.intBitsToFloat(it) }
		// (What's bound as the field's sources: each kind's start and count, then the first source's place.)
		val bound = GL30.glGetIntegeri(GL43.GL_SHADER_STORAGE_BUFFER_BINDING, GeneratedFields.BINDING)
		val head = FloatArray(17)
		if (bound != 0) {
			GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, bound)
			if (GL15.glGetBufferParameteri(GL43.GL_SHADER_STORAGE_BUFFER, GL15.GL_BUFFER_SIZE) >= 68) GL15.glGetBufferSubData(GL43.GL_SHADER_STORAGE_BUFFER, 0, head)
			GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, 0)
		}
		val sourcesNote = "sources buffer $bound: " + head.joinToString { "%.3g".format(it) }
		return "$sourcesNote; marched ${state.count { it != 0 }} of $n, origins non-finite ${origin.count { !it.isFinite() }}, first origin (%.3f, %.3f, %.3f), strength max %.3g, non-finite %d, listed %d".format(
			origin[0], origin[1], origin[2], s.filter { it.isFinite() }.maxOrNull() ?: Float.NaN, s.count { !it.isFinite() }, blocksWanted())
	}

	/** Debug (GameTests): count where the inverse pass's invocations leave ([exitCounts]). */
	@JvmField
	var traceExits = false
	private var exits = 0

	/** Debug: the last update's inverse exits by reason (inverse.comp's lensExit). */
	fun exitCounts(): IntArray {
		val out = IntArray(16)
		if (exits == 0) return out
		GL42.glMemoryBarrier(GL42.GL_TEXTURE_UPDATE_BARRIER_BIT)
		org.lwjgl.opengl.GL45.glGetTextureImage(exits, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, out)
		return out
	}

	/** The next prepare resets the table (every block unmarched). */
	fun invalidate() {
		forceReset = true
	}

	/** Debug (GameTests): how many blocks the last update wanted (more than its budget: some waited). */
	fun blocksWanted(): Int {
		val out = IntArray(1)
		GL42.glMemoryBarrier(GL42.GL_TEXTURE_UPDATE_BARRIER_BIT)
		org.lwjgl.opengl.GL45.glGetTextureImage(blockCount, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, out)
		return out[0]
	}

	/** Debug (GameTests): time each pass of a build (waits for the GPU between them); the passes' times (ms). */
	@JvmField
	var timeStages = false
	val stageMillis = DoubleArray(5)
	private var stageStart = 0L

	/** Debug (GameTests): log each pass of a build as it finishes (waits for each: to find which one hangs). */
	@JvmField
	var traceStages = false

	private fun stage(i: Int) {
		if (traceStages) {
			GL11.glFinish()
			CreateRelativity.LOGGER.info("Lens table: pass {} done", i)
		}
		if (!timeStages) return
		GL11.glFinish()
		val now = System.nanoTime()
		if (i >= 0) stageMillis[i] = (now - stageStart) / 1e6
		stageStart = now
	}

	private fun build() {
		builds++
		buildTimer.begin()
		stage(-1)
		val previous = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)
		GL42.glBindImageTexture(0, crossings, 0, true, 0, GL15.GL_WRITE_ONLY, GL31.GL_RGBA16_SNORM)
		GL42.glBindImageTexture(1, flags, 0, true, 0, GL15.GL_WRITE_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(2, derivs, 0, true, 0, GL15.GL_WRITE_ONLY, GL30.GL_RGBA16F)
		GL20.glUseProgram(program)
		GL20.glUniform1f(GL20.glGetUniformLocation(program, "LensNear"), NEAR)
		GL20.glUniform1f(GL20.glGetUniformLocation(program, "LensFar"), far)
		GL20.glUniform1i(GL20.glGetUniformLocation(program, "LensDetailMode"), 0)
		GL42.glBindImageTexture(3, tileCells, 0, false, 0, GL15.GL_READ_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(4, tileCount, 0, false, 0, GL15.GL_READ_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(5, cameraDerivs, 0, true, 0, GL15.GL_WRITE_ONLY, GL30.GL_RGBA16F)
		// (Debug: what's bound as the field's sources (binding 6): its first floats, each kind's start and count.)
		if (traceStages) {
			val bound = GL30.glGetIntegeri(org.lwjgl.opengl.GL43.GL_SHADER_STORAGE_BUFFER_BINDING, GeneratedFields.BINDING)
			val head = FloatArray(16)
			var size = 0L
			if (bound != 0) {
				GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, bound)
				size = org.lwjgl.opengl.GL15.glGetBufferParameteri(GL43.GL_SHADER_STORAGE_BUFFER, GL15.GL_BUFFER_SIZE).toLong()
				if (size >= 64) GL15.glGetBufferSubData(GL43.GL_SHADER_STORAGE_BUFFER, 0, head)
				GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, 0)
			}
			CreateRelativity.LOGGER.info("Lens table: sources buffer {} ({} bytes): {}", bound, size, head.joinToString { "%.3g".format(it) })
		}
		// (Debug: one ray marched with its steps capped at a few counts, each timed: what a ray costs, and how it grows.)
		if (traceStages) for (most in intArrayOf(1, 10, 100, 1500)) {
			GL20.glUniform1i(GL20.glGetUniformLocation(program, "LensStepsMost"), most)
			GL20.glUniform2i(GL20.glGetUniformLocation(program, "LensOffset"), 65, 65)
			GL20.glUniform2i(GL20.glGetUniformLocation(program, "LensSpan"), 1, 1)
			GL11.glFinish()
			val t0 = System.nanoTime()
			GL43.glDispatchCompute(1, 1, 1)
			GL11.glFinish()
			CreateRelativity.LOGGER.info("Lens table: one ray, at most {} steps: {} ms", most, "%.2f".format((System.nanoTime() - t0) / 1e6))
		}
		GL20.glUniform1i(GL20.glGetUniformLocation(program, "LensStepsMost"), 1 shl 30)
		// (In bands of BAND rows of a face, a submission each: none long enough for the driver to reset it (Intel resets
		// work it can't preempt within ~640 ms).)
		for (face in 0 until 6) for (row in 0 until GRID step BAND) {
			GL20.glUniform2i(GL20.glGetUniformLocation(program, "LensOffset"), face * GRID, row)
			GL20.glUniform2i(GL20.glGetUniformLocation(program, "LensSpan"), GRID, minOf(BAND, GRID - row))
			val bandStart = System.nanoTime()
			GL43.glDispatchCompute((GRID + 7) / 8, (BAND + 7) / 8, 1)
			GL11.glFlush()
			if (traceStages) {
				GL11.glFinish()
				CreateRelativity.LOGGER.info("Lens table: face {} rows {}: {} ms", face, row, "%.1f".format((System.nanoTime() - bandStart) / 1e6))
			}
		}
		GL42.glMemoryBarrier(GL42.GL_TEXTURE_FETCH_BARRIER_BIT or GL42.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT)
		stage(0)
		// The detail: the cells too coarse for their light marked (each given a tile), then their tiles' rays.
		org.lwjgl.opengl.GL44.glClearTexImage(tiles, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, null as java.nio.IntBuffer?)
		org.lwjgl.opengl.GL44.glClearTexImage(tileCount, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, null as java.nio.IntBuffer?)
		GL42.glMemoryBarrier(GL42.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT)
		if (detail) {
		GL42.glBindImageTexture(0, crossings, 0, true, 0, GL15.GL_READ_ONLY, GL31.GL_RGBA16_SNORM)
		GL42.glBindImageTexture(1, flags, 0, true, 0, GL15.GL_READ_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(2, tiles, 0, false, 0, GL15.GL_WRITE_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(3, tileCells, 0, false, 0, GL15.GL_WRITE_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(4, tileCount, 0, false, 0, GL15.GL_READ_WRITE, GL30.GL_R32UI)
		GL42.glBindImageTexture(2, tiles, 0, false, 0, GL15.GL_READ_WRITE, GL30.GL_R32UI)
		GL20.glUseProgram(markProgram)
		for (pass in 0..1) {
			GL20.glUniform1i(GL20.glGetUniformLocation(markProgram, "LensMarkPass"), pass)
			GL43.glDispatchCompute((6 * GRID + 7) / 8, (GRID + 7) / 8, 1)
			GL42.glMemoryBarrier(GL42.GL_TEXTURE_FETCH_BARRIER_BIT or GL42.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT)
		}
		stage(1)
		GL42.glBindImageTexture(0, detailCrossings, 0, true, 0, GL15.GL_WRITE_ONLY, GL31.GL_RGBA16_SNORM)
		GL42.glBindImageTexture(1, detailFlags, 0, true, 0, GL15.GL_WRITE_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(2, detailDerivs, 0, true, 0, GL15.GL_WRITE_ONLY, GL30.GL_RGBA16F)
		GL42.glBindImageTexture(3, tileCells, 0, false, 0, GL15.GL_READ_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(4, tileCount, 0, false, 0, GL15.GL_READ_ONLY, GL30.GL_R32UI)
		GL20.glUseProgram(program)
		GL20.glUniform1i(GL20.glGetUniformLocation(program, "LensDetailMode"), 1)
		GL43.glDispatchCompute((atlasWidth + 7) / 8, (atlasHeight + 7) / 8, 1)
		GL42.glMemoryBarrier(GL42.GL_TEXTURE_FETCH_BARRIER_BIT or GL42.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT)
		}
		stage(2)
		// The inverse map: cleared (0: none), then every cell on every sphere rasterised into it.
		org.lwjgl.opengl.GL44.glClearTexImage(inverse, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, null as java.nio.IntBuffer?)
		org.lwjgl.opengl.GL44.glClearTexImage(folds, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, null as java.nio.IntBuffer?)
		GL42.glMemoryBarrier(GL42.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT)
		GL42.glBindImageTexture(0, crossings, 0, true, 0, GL15.GL_READ_ONLY, GL31.GL_RGBA16_SNORM)
		GL42.glBindImageTexture(1, flags, 0, true, 0, GL15.GL_READ_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(2, inverse, 0, true, 0, GL15.GL_WRITE_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(3, folds, 0, true, 0, GL15.GL_READ_WRITE, GL30.GL_R32UI)
		GL42.glBindImageTexture(4, derivs, 0, true, 0, GL15.GL_READ_ONLY, GL30.GL_RGBA16F)
		GL42.glBindImageTexture(5, detailCrossings, 0, true, 0, GL15.GL_READ_ONLY, GL31.GL_RGBA16_SNORM)
		GL42.glBindImageTexture(6, detailFlags, 0, true, 0, GL15.GL_READ_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(7, detailDerivs, 0, true, 0, GL15.GL_READ_ONLY, GL30.GL_RGBA16F)
		GL42.glBindImageTexture(8, tiles, 0, false, 0, GL15.GL_READ_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(9, tileCells, 0, false, 0, GL15.GL_READ_ONLY, GL30.GL_R32UI)
		GL42.glBindImageTexture(10, tileCount, 0, false, 0, GL15.GL_READ_ONLY, GL30.GL_R32UI)
		GL20.glUseProgram(inverseProgram)
		GL20.glUniform1f(GL20.glGetUniformLocation(inverseProgram, "LensNear"), NEAR)
		GL20.glUniform1f(GL20.glGetUniformLocation(inverseProgram, "LensFar"), far)
		// (Base cells without detail, then every tile's sub-cells.)
		GL20.glUniform1i(GL20.glGetUniformLocation(inverseProgram, "LensDetailMode"), 0)
		GL43.glDispatchCompute((6 * GRID + 7) / 8, (GRID + 7) / 8, SHELLS)
		GL42.glMemoryBarrier(GL42.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT)
		stage(3)
		GL20.glUniform1i(GL20.glGetUniformLocation(inverseProgram, "LensDetailMode"), 1)
		if (detail) GL43.glDispatchCompute((TILES * DETAIL + 7) / 8, (DETAIL + 7) / 8, SHELLS)
		GL42.glMemoryBarrier(GL42.GL_TEXTURE_FETCH_BARRIER_BIT or GL42.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT)
		stage(4)
		GL20.glUseProgram(previous)
		buildTimer.end()
	}

	private fun ensure(): Boolean {
		if (program != 0) return true
		if (failed) return false
		fun array(layers: Int, internal: Int, linear: Boolean, size: Int = GRID): Int {
			val id = GL11.glGenTextures()
			GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, id)
			GL42.glTexStorage3D(GL30.GL_TEXTURE_2D_ARRAY, 1, internal, 6 * size, size, layers)
			val filter = if (linear) GL11.GL_LINEAR else GL11.GL_NEAREST
			GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_MIN_FILTER, filter)
			GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_MAG_FILTER, filter)
			GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_WRAP_S, org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE)
			GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_WRAP_T, org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE)
			GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, 0)
			return id
		}
		crossings = array(SHELLS + 1, GL31.GL_RGBA16_SNORM, true)
		flags = array(SHELLS + 1, GL30.GL_R32UI, false)
		derivs = array(SHELLS, GL30.GL_RGBA16F, false)
		cameraDerivs = array(2 * SHELLS, GL30.GL_RGBA16F, false)
		fun plainUint(width: Int, height: Int): Int {
			val id = GL11.glGenTextures()
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, id)
			GL42.glTexStorage2D(GL11.GL_TEXTURE_2D, 1, GL30.GL_R32UI, width, height)
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST)
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST)
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
			return id
		}
		blockState = plainUint(blocksWide, blocksHigh)
		blockStrength = plainUint(blocksWide, blocksHigh)
		blockList = plainUint(blocksWide * blocksHigh, 1)
		blockCount = plainUint(1, 1)
		blocks = GL11.glGenTextures()
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, blocks)
		GL42.glTexStorage2D(GL11.GL_TEXTURE_2D, 1, GL30.GL_RGBA32F, blocksWide, blocksHigh)
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST)
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST)
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
		inverse = array(SHELLS * SLOTS, GL30.GL_R32UI, false, INVERSE)
		folds = array(SHELLS, GL30.GL_R32UI, false, INVERSE)
		fun atlas(layers: Int, internal: Int): Int {
			val id = GL11.glGenTextures()
			GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, id)
			GL42.glTexStorage3D(GL30.GL_TEXTURE_2D_ARRAY, 1, internal, atlasWidth, atlasHeight, layers)
			GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST)
			GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST)
			GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, 0)
			return id
		}
		fun plain(width: Int, height: Int): Int {
			val id = GL11.glGenTextures()
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, id)
			GL42.glTexStorage2D(GL11.GL_TEXTURE_2D, 1, GL30.GL_R32UI, width, height)
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST)
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST)
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
			return id
		}
		detailCrossings = atlas(SHELLS + 1, GL31.GL_RGBA16_SNORM)
		detailFlags = atlas(SHELLS + 1, GL30.GL_R32UI)
		detailDerivs = atlas(SHELLS, GL30.GL_RGBA16F)
		tiles = plain(6 * GRID, GRID)
		tileCells = plain(TILES, 1)
		tileCount = plain(2, 1)
		program = compile("table") ?: 0
		inverseProgram = compile("inverse", march = false) ?: 0
		markProgram = compile("mark", march = false) ?: 0
		scheduleProgram = compile("schedule", march = false) ?: 0
		if (program == 0 || inverseProgram == 0 || markProgram == 0 || scheduleProgram == 0) {
			failed = true
			return false
		}
		return true
	}

	/** Compute program [name] (shaders/lens/<name>.comp) with the layout, the generated field and the march before it. */
	private fun compile(name: String, march: Boolean = true, lookup: Boolean = false): Int? {
		val resources = Minecraft.getInstance().resourceManager
		fun text(path: String) = resources.getResource(CreateRelativity.id(path)).orElse(null)?.open()?.use { String(it.readAllBytes(), Charsets.UTF_8) }
		val layout = text("pinwheel/shaders/include/lens_table.glsl") ?: return null
		val body = text("shaders/lens/$name.comp") ?: return null
		val shader = GL20.glCreateShader(GL43.GL_COMPUTE_SHADER)
		val lookupText = if (lookup) (text("pinwheel/shaders/include/lens_lookup.glsl") ?: return null) + "\n" else ""
		val prelude = lookupText + if (march) "${GeneratedFields.include}\n${text("shaders/lens/march.glsl") ?: return null}\n" else ""
		GL20.glShaderSource(shader, "#version 430 core\n#define LENS_CAMERA ${if (cameraFields) 1 else 0}\n#define LENS_JACOBI ${if (jacobiFields) 1 else 0}\n$layout\n$prelude$body")
		GL20.glCompileShader(shader)
		if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) != GL11.GL_TRUE) {
			CreateRelativity.LOGGER.error("Lens table ({}): {}", name, GL20.glGetShaderInfoLog(shader))
			GL20.glDeleteShader(shader)
			return null
		}
		val id = GL20.glCreateProgram()
		GL20.glAttachShader(id, shader)
		GL20.glLinkProgram(id)
		GL20.glDeleteShader(shader)
		if (GL20.glGetProgrami(id, GL20.GL_LINK_STATUS) != GL11.GL_TRUE) {
			CreateRelativity.LOGGER.error("Lens table ({}) link: {}", name, GL20.glGetProgramInfoLog(id))
			return null
		}
		return id
	}

	/**
	 * Debug (GameTests): the table read back, decoded (as lens shaders read it): per grid ray (6 GRID x GRID, row-major
	 * per face strip) and sphere k, the crossing's world direction from the camera times its distance, and its state
	 * (1 whole, 0.5 partial, 0 none); [SHELLS] spheres, then the escape (its direction, 1 escaped / 0 captured).
	 */
	fun readBack(): FloatArray {
		val count = 6 * GRID * GRID * (SHELLS + 1)
		val raw = FloatArray(count * 4)
		val bits = IntArray(count)
		GL42.glMemoryBarrier(GL42.GL_TEXTURE_UPDATE_BARRIER_BIT)
		org.lwjgl.opengl.GL45.glGetTextureImage(crossings, 0, GL11.GL_RGBA, GL11.GL_FLOAT, raw)
		org.lwjgl.opengl.GL45.glGetTextureImage(flags, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, bits)
		val out = FloatArray(count * 4)
		val perLayer = 6 * GRID * GRID
		for (k in 0..SHELLS) for (i in 0 until perLayer) {
			val at = k * perLayer + i
			val face = (i % (6 * GRID)) / GRID
			val local = octDecode(raw[at * 4], raw[at * 4 + 1])
			val world = fromFace(local, face)
			val state = bits[at] and 3
			val distance = when {
				k == SHELLS -> 1.0
				state == 1 -> shellRadius(k)
				state == 2 -> {
					val inner = if (k > 0) shellRadius(k - 1) else 0.0
					inner + (shellRadius(k) - inner) * ((bits[at] ushr 16) / 65535.0)
				}
				else -> 0.0
			}.toFloat()
			out[at * 4] = world[0] * distance
			out[at * 4 + 1] = world[1] * distance
			out[at * 4 + 2] = world[2] * distance
			out[at * 4 + 3] = if (k == SHELLS) (if (state == 1) 1f else 0f) else when (state) { 1 -> 1f; 2 -> 0.5f; else -> 0f }
		}
		return out
	}

	/** Debug (GameTests): the derivatives read back, 4 floats per grid ray and sphere (layout as [readBack]'s). */
	fun readFlags(): IntArray {
		val out = IntArray(6 * GRID * GRID * (SHELLS + 1))
		GL42.glMemoryBarrier(GL42.GL_TEXTURE_UPDATE_BARRIER_BIT)
		org.lwjgl.opengl.GL45.glGetTextureImage(flags, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, out)
		return out
	}

	/** Face [f] and grid position of world direction [d] on it (lensFaceOf, lensGridOf), x local to the face. */
	fun gridOf(d: DoubleArray): Triple<Int, Double, Double> {
		val a = doubleArrayOf(Math.abs(d[0]), Math.abs(d[1]), Math.abs(d[2]))
		val axis = if (a[0] >= a[1] && a[0] >= a[2]) 0 else if (a[1] >= a[2]) 1 else 2
		val f = 2 * axis + if (d[axis] < 0) 1 else 0
		val sign = if (f % 2 == 1) -1.0 else 1.0
		val lx = d[(axis + 1) % 3]
		val ly = d[(axis + 2) % 3]
		val lz = sign * d[axis]
		return Triple(f, (lx / lz * 0.5 + 0.5) * FACE + APRON, (ly / lz * 0.5 + 0.5) * FACE + APRON)
	}

	/** Debug (GameTests): the camera derivatives read back, 4 floats per grid ray and layer (2 layers a sphere). */
	fun readCameraDerivs(): FloatArray {
		val out = FloatArray(6 * GRID * GRID * 2 * SHELLS * 4)
		GL42.glMemoryBarrier(GL42.GL_TEXTURE_UPDATE_BARRIER_BIT)
		org.lwjgl.opengl.GL45.glGetTextureImage(cameraDerivs, 0, GL11.GL_RGBA, GL11.GL_FLOAT, out)
		return out
	}

	fun readDerivs(): FloatArray {
		val out = FloatArray(6 * GRID * GRID * SHELLS * 4)
		GL42.glMemoryBarrier(GL42.GL_TEXTURE_UPDATE_BARRIER_BIT)
		org.lwjgl.opengl.GL45.glGetTextureImage(derivs, 0, GL11.GL_RGBA, GL11.GL_FLOAT, out)
		return out
	}

	/**
	 * Debug (GameTests): the lookup (lens_lookup.glsl, as every lens shader runs it) on [points] (x, y, z camera-relative
	 * in the world's axes, w the image slot, each): per point its image direction and residual (lensImage).
	 */
	fun probe(points: FloatArray): FloatArray {
		val count = points.size / 4
		val out = FloatArray(points.size)
		if (probeProgram == 0) probeProgram = compile("probe", march = false, lookup = true) ?: return out
		if (probeBuffers.isEmpty()) probeBuffers = IntArray(2).also { GL15.glGenBuffers(it) }
		GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, probeBuffers[0])
		GL15.glBufferData(GL43.GL_SHADER_STORAGE_BUFFER, points, GL15.GL_STREAM_DRAW)
		GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, probeBuffers[1])
		GL15.glBufferData(GL43.GL_SHADER_STORAGE_BUFFER, (points.size * 4).toLong(), GL15.GL_STREAM_READ)
		GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, 0)
		GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 0, probeBuffers[0])
		GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 1, probeBuffers[1])
		val previous = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)
		GL20.glUseProgram(probeProgram)
		bindForLookup(probeProgram, 8)
		GL20.glUniform1i(GL20.glGetUniformLocation(probeProgram, "ProbeCount"), count)
		GL43.glDispatchCompute((count + 63) / 64, 1, 1)
		GL42.glMemoryBarrier(GL43.GL_SHADER_STORAGE_BARRIER_BIT or GL42.GL_BUFFER_UPDATE_BARRIER_BIT)
		GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, probeBuffers[1])
		GL15.glGetBufferSubData(GL43.GL_SHADER_STORAGE_BUFFER, 0, out)
		GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, 0)
		for (unit in 8 until 18) org.lwjgl.opengl.GL45.glBindTextureUnit(unit, 0)
		GL20.glUseProgram(previous)
		return out
	}

	/**
	 * The lookup's textures on units [first] to [first] + 3 and its uniforms (lens_lookup.glsl), in [program] (current):
	 * every program that includes the lookup binds them so.
	 */
	fun bindForLookup(program: Int, first: Int) {
		val textures = intArrayOf(crossings, flags, derivs, inverse, tiles, detailCrossings, detailFlags, detailDerivs, cameraDerivs, blocks)
		val names = arrayOf("LensCrossings", "LensFlags", "LensDerivs", "LensInverse", "LensTiles", "LensDetailCrossings", "LensDetailFlags", "LensDetailDerivs", "LensCameraDerivs", "LensBlocks")
		for (i in textures.indices) {
			org.lwjgl.opengl.GL45.glBindTextureUnit(first + i, textures[i])
			GL20.glUniform1i(GL20.glGetUniformLocation(program, names[i]), first + i)
		}
		GL20.glUniform1f(GL20.glGetUniformLocation(program, "LensNear"), NEAR)
		GL20.glUniform1f(GL20.glGetUniformLocation(program, "LensFar"), far)
		GL20.glUniform1i(GL20.glGetUniformLocation(program, "LensZero"), 0)
		GL20.glUniform3f(GL20.glGetUniformLocation(program, "LensCamera"), (camera.x - anchor.x).toFloat(), (camera.y - anchor.y).toFloat(), (camera.z - anchor.z).toFloat())
	}

	/**
	 * Debug (GameTests): how many cells wanted detail at the last build (more than [TILES]: some went without), and of
	 * them how many for spanning too much sky (served first).
	 */
	fun tilesWanted(): IntArray {
		val out = IntArray(2)
		GL42.glMemoryBarrier(GL42.GL_TEXTURE_UPDATE_BARRIER_BIT)
		org.lwjgl.opengl.GL45.glGetTextureImage(tileCount, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, out)
		return out
	}

	/** Debug (GameTests): the inverse map read back (layer-major, 6 INVERSE x INVERSE a layer), and its folds. */
	fun readInverse(): IntArray {
		val out = IntArray(6 * INVERSE * INVERSE * SHELLS * SLOTS)
		GL42.glMemoryBarrier(GL42.GL_TEXTURE_UPDATE_BARRIER_BIT)
		org.lwjgl.opengl.GL45.glGetTextureImage(inverse, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, out)
		return out
	}

	fun readFolds(): IntArray {
		val out = IntArray(6 * INVERSE * INVERSE * SHELLS)
		GL42.glMemoryBarrier(GL42.GL_TEXTURE_UPDATE_BARRIER_BIT)
		org.lwjgl.opengl.GL45.glGetTextureImage(folds, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, out)
		return out
	}

	/** The inverse cube's face [f] texel [x], [y] centre's direction (lensInverseDirection). */
	fun inverseDirection(f: Int, x: Int, y: Int): DoubleArray {
		val tx = (x + 0.5) / INVERSE * 2.0 - 1.0
		val ty = (y + 0.5) / INVERSE * 2.0 - 1.0
		val d = fromFace(floatArrayOf(tx.toFloat(), ty.toFloat(), 1f), f)
		val n = Math.sqrt((d[0] * d[0] + d[1] * d[1] + d[2] * d[2]).toDouble())
		return doubleArrayOf(d[0] / n, d[1] / n, d[2] / n)
	}

	/** Debug (GameTests): the table built again now, waited for; its wall time (ms). */
	fun rebuildTimed(): Double {
		GL11.glFinish()
		val start = System.nanoTime()
		if (lazy) {
			forceReset = true
			prepare(lastSources, camera, far)
		} else build()
		GL11.glFinish()
		return (System.nanoTime() - start) / 1e6
	}

	/** Sphere [k]'s radius (lens_table.glsl's lensShellRadius). */
	fun shellRadius(k: Int): Double = NEAR * Math.exp(Math.log((far / NEAR).toDouble()) * k / (SHELLS - 1))

	/** Face [f]'s grid point [gx], [gy]'s ray direction, world axes (lensGridDirection). */
	fun gridDirection(f: Int, gx: Double, gy: Double): DoubleArray {
		val tx = (gx - APRON) / FACE * 2.0 - 1.0
		val ty = (gy - APRON) / FACE * 2.0 - 1.0
		val d = fromFace(floatArrayOf(tx.toFloat(), ty.toFloat(), 1f), f)
		val n = Math.sqrt((d[0] * d[0] + d[1] * d[1] + d[2] * d[2]).toDouble())
		return doubleArrayOf(d[0] / n, d[1] / n, d[2] / n)
	}

	private fun octDecode(x: Float, y: Float): FloatArray {
		var vx = Math.max(x, -1f)
		var vy = Math.max(y, -1f)
		val vz = 1f - Math.abs(vx) - Math.abs(vy)
		val t = Math.max(-vz, 0f)
		vx -= if (vx >= 0f) t else -t
		vy -= if (vy >= 0f) t else -t
		val n = Math.sqrt((vx * vx + vy * vy + vz * vz).toDouble()).toFloat().coerceAtLeast(1e-20f)
		return floatArrayOf(vx / n, vy / n, vz / n)
	}

	private fun fromFace(l: FloatArray, f: Int): FloatArray {
		val axis = f / 2
		val sign = if (f % 2 == 1) -1f else 1f
		val d = FloatArray(3)
		d[(axis + 1) % 3] = l[0]
		d[(axis + 2) % 3] = l[1]
		d[axis] = sign * l[2]
		return d
	}
}
