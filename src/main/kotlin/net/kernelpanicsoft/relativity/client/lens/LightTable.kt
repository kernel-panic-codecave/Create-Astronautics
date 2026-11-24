package net.kernelpanicsoft.relativity.client.lens

import net.kernelpanicsoft.relativity.CreateRelativity
import net.minecraft.client.Minecraft
import net.minecraft.resources.ResourceLocation
import org.joml.Matrix4f
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import org.lwjgl.opengl.GL15
import org.lwjgl.opengl.GL20
import org.lwjgl.opengl.GL30
import org.lwjgl.opengl.GL31
import org.lwjgl.opengl.GL42
import org.lwjgl.opengl.GL43

/**
 * The frame's light table (light_table.comp; vertex_lens_core.glsl's relativityTable*): for a grid of view directions a
 * little past the screen, where each one's light, marched through every source's field, first crosses each of [SHELLS]
 * spheres round the camera, and where it ends heading. The vertex lens inverts it for composed sources (several holes,
 * holes and masses) instead of solving each vertex through the field, and the post pass reads its sky from it. Built each
 * frame for that frame's camera (no lag), by a compute pass: OpenGL 4.3 (NeoForge asks for 4.6); without it the field
 * lens's chain stands in.
 */
object LightTable {
	const val WIDTH = 240
	const val HEIGHT = 136
	const val SHELLS = 32
	const val NEAR = 0.5f

	/** Signatures drawn (a geometry pass each: VertexLens.drawSecondImages): vertex_lens_core.glsl's RELATIVITY_TABLE_SLOTS. */
	const val SLOTS = 4

	/** The inverse map's cube faces' edge (texels): vertex_lens_core.glsl's RELATIVITY_TABLE_CUBE. */
	const val CUBE = 128

	/** The curvature map's coarse cube faces' edge (texels): vertex_lens_core.glsl's RELATIVITY_TABLE_CURVE. */
	const val CURVE = 32

	/** How far past the screen's edges the table reaches (of its half-tangents). */
	private const val MARGIN = 1.15f

	/** Debug (GameTests): off, the chain stands in. */
	@JvmField
	var enabled = true

	/** The table (GL_TEXTURE_2D_ARRAY, 2 SHELLS + 1 layers), 0 until made; its inverse, the seeds (R32UI, 6 CUBE x CUBE: a
	 * cube map's faces side by side; SHELLS layers per slot, then the slots' signatures). */
	var texture = 0
		private set
	var seeds = 0
		private set

	/** The table's flags (R32UI, SHELLS + 1 layers: relativityTableFlags) and its return crossings (RGBA32F, 2 SHELLS layers). */
	var flags = 0
		private set
	var returns = 0
		private set

	/** The detail atlas's flags (as [flags]). */
	var detailFlags = 0
		private set

	/**
	 * Each crossing's derivatives by its ray's table position (RGBA16F, SHELLS layers: du and dv in the sphere's tangent
	 * basis there; the generated march's tangent rays, light_table.comp), the table's and the detail's: the lookup's
	 * Hermite patch (vertex_lens_core.glsl's relativityTableHermite).
	 */
	var derivs = 0
		private set
	var detailDerivs = 0
		private set

	/**
	 * The curvature map (R32F, 6 CURVE x CURVE, SLOTS * SHELLS layers): per coarse cube texel, sphere and slot, the bound
	 * on how sharply a point's image turns (light_table_curvature.comp), for the per-pixel geometry stage's proxies.
	 */
	var curvature = 0
		private set

	/**
	 * The solved inverse (RG32F, as [seeds]' cube layout, SLOTS * SHELLS layers): per cube texel and sphere, the image's
	 * table position, solved once a build (light_table_solve.comp) so the vertex lens only reads it.
	 */
	var solved = 0
		private set
	private var solveProgram = 0

	/**
	 * The solved inverse's adaptive detail (light_table_solve.comp): blocks of SOLVED_BLOCK texels whose blend misses by
	 * more than half a pixel solved SOLVED_FINE times as finely, each a tile (with an apron) of the atlas. [solvedTiles]
	 * (R32I, a texel a block and layer: tile + 1), [solvedAtlas] (RG32F); the certificate, tile list and counter beside.
	 */
	const val SOLVED_BLOCK = 8
	const val SOLVED_FINE = 4
	const val SOLVED_ROW = 60
	const val SOLVED_TILES = 3600
	private const val SOLVED_SIDE = SOLVED_BLOCK * SOLVED_FINE + 2
	var solvedTiles = 0
		private set
	var solvedAtlas = 0
		private set
	private var solvedCertify = 0
	private var solvedInfo = 0
	private var solvedCounter = 0

	/** [curvature]'s storage viewed as R32F: what the shaders sample (RelativityLightCurvature). */
	var curvatureView = 0
		private set
	private var program = 0
	private var pickProgram = 0
	private var seedsProgram = 0
	private var counts = 0

	/**
	 * The detail: each block of [TILE] x [TILE] rays traced again as many times as finely as its rays spread apart (where
	 * they diverge, more of them make up for it: the marking pass, light_table_mark.comp, measures it, 1 to [FINE_MOST]
	 * times), each in a tile of the [ATLAS] x [ATLAS] atlas with an apron of [APRON] rays round, the most spread placed
	 * first (light_table.comp with LIGHT_TABLE_DETAIL traces them); the lookup reads them where they are
	 * (vertex_lens_core.glsl's relativityTableRead). [detail] the atlas, [tiles] each block's tile (RG32I: its origin
	 * x | y << 16, its factor), [owner] each atlas texel's block, [allocator] the packing's counts.
	 */
	const val TILE = 8
	// (4, not 8: a tile at 8 is 66 x 66 rays, and the atlas held only some 15 of them while the certificate wanted
	// about a hundred blocks finer; at 4 (34 x 34) it holds some 56.)
	const val FINE_MOST = 4
	const val APRON = 1
	// (512: the compact format, 12 bytes a crossing, leaves room for the certificate's blocks: 256 held half of them.)
	const val ATLAS = 512
	private val TILES_X = (WIDTH + TILE - 1) / TILE
	private val TILES_Y = (HEIGHT + TILE - 1) / TILE
	var detail = 0
		private set
	var tiles = 0
		private set
	var owner = 0
		private set
	private var allocator = 0
	private var markProgram = 0

	/** The certificate (R32UI, a texel a block: its worst interpolation error, float bits) and its pass (light_table.comp, LIGHT_TABLE_CERTIFY). */
	private var certify = 0
	private var certifyProgram = 0
	private var detailProgram = 0

	/** Last frame's slots in use (read back a frame late, so nothing waits on the GPU): a pass each beyond slot 0. */
	var slotsInUse = BooleanArray(SLOTS) { it == 0 }
		private set
	/** Last frame's slots' signatures (-1: none). Debug. */
	var slotSignatures = IntArray(SLOTS) { if (it == 0) 0 else -1 }
		private set
	private var slotBuffer = 0
	private var slotPending = false
	private var failed = false

	/** Whether this frame has a table (the block's [7].w). */
	var on = false
		private set

	/** The half-tangents across and up, and the farthest sphere (blocks), this frame. */
	var tanX = 1f
		private set
	var tanY = 1f
		private set
	var far = 512f
		private set

	/** Sphere [k]'s radius (blocks): NEAR to [far], spaced evenly in log (vertex_lens_core's relativityTableRadius). */
	fun shellRadius(k: Int, far: Float = this.far): Double = NEAR * Math.exp(Math.log((far / NEAR).toDouble()) * k / (SHELLS - 1))

	/**
	 * Debug (GameTests): the table's way-out layers read back (layers 0 to 2 [SHELLS], RGBA floats, [WIDTH] x [HEIGHT]
	 * each): per sphere k, layer 2k where the light crosses it (w 1; 0.5 partial, where captured light was last; 0
	 * none) and 2k + 1 its heading; layer 2 SHELLS its escape (w 1 escaped, 0 captured).
	 */
	fun readBack(): FloatArray {
		// (Decoded from the compact storage, as vertex_lens_core.glsl's relativityTableDecode does: the old layout.)
		val layers = 2 * SHELLS + 1
		val count = WIDTH * HEIGHT * (SHELLS + 1)
		val crossings = ShortArray(count * 4)
		val flagBits = IntArray(count)
		GL42.glMemoryBarrier(GL42.GL_TEXTURE_UPDATE_BARRIER_BIT)
		org.lwjgl.opengl.GL45.glGetTextureImage(texture, 0, GL11.GL_RGBA, GL11.GL_SHORT, crossings)
		org.lwjgl.opengl.GL45.glGetTextureImage(flags, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, flagBits)
		val out = FloatArray(WIDTH * HEIGHT * 4 * layers)
		fun octDecode(x: Float, y: Float, into: FloatArray, at: Int) {
			var vx = x
			var vy = y
			val vz = 1f - Math.abs(x) - Math.abs(y)
			val t = Math.max(-vz, 0f)
			vx -= if (vx >= 0f) t else -t
			vy -= if (vy >= 0f) t else -t
			val n = Math.sqrt((vx * vx + vy * vy + vz * vz).toDouble()).toFloat().coerceAtLeast(1e-20f)
			// (About -z: relativityOctDecode's flip.)
			into[at] = vx / n; into[at + 1] = vy / n; into[at + 2] = -vz / n
		}
		val dir = FloatArray(3)
		for (k in 0..SHELLS) for (i in 0 until WIDTH * HEIGHT) {
			val c = (k * WIDTH * HEIGHT + i) * 4
			val f = flagBits[k * WIDTH * HEIGHT + i]
			fun snorm(v: Short) = Math.max(v / 32767f, -1f)
			val state = f and 3
			if (k == SHELLS) {
				octDecode(snorm(crossings[c]), snorm(crossings[c + 1]), dir, 0)
				val o = ((2 * SHELLS * HEIGHT * WIDTH) + i) * 4
				out[o] = dir[0]; out[o + 1] = dir[1]; out[o + 2] = dir[2]; out[o + 3] = if (state == 1) 1f else 0f
				continue
			}
			val inner = if (k > 0) shellRadius(k - 1, builtView[2]) else 0.0
			val distance = when (state) {
				1 -> shellRadius(k, builtView[2])
				2 -> inner + (shellRadius(k, builtView[2]) - inner) * ((f ushr 16) / 65535.0)
				else -> 0.0
			}.toFloat()
			octDecode(snorm(crossings[c]), snorm(crossings[c + 1]), dir, 0)
			val p = ((2 * k * HEIGHT * WIDTH) + i) * 4
			out[p] = dir[0] * distance; out[p + 1] = dir[1] * distance; out[p + 2] = dir[2] * distance
			out[p + 3] = when (state) { 1 -> 1f; 2 -> 0.5f; else -> 0f }
			octDecode(snorm(crossings[c + 2]), snorm(crossings[c + 3]), dir, 0)
			val h = (((2 * k + 1) * HEIGHT * WIDTH) + i) * 4
			out[h] = dir[0]; out[h + 1] = dir[1]; out[h + 2] = dir[2]
			out[h + 3] = ((f ushr 2) and 1) + 2f * ((f ushr 3) and 255)
		}
		return out
	}


	val available: Boolean get() = !failed && GL.getCapabilities().OpenGL44

	/** Decides this frame's table ([wanted]: composed sources) and its view from [projection]; then [put] writes [6], [7]. */
	fun prepare(wanted: Boolean, projection: Matrix4f) {
		on = wanted && enabled && available && ensure()
		tanY = MARGIN / projection.m11()
		tanX = MARGIN / projection.m00()
		far = maxOf(Minecraft.getInstance().gameRenderer.renderDistance * 1.5f, 64f)
	}

	/** The block's [6] and [7]. */
	fun put(data: java.nio.FloatBuffer) {
		data.put(tanX).put(tanY).put(NEAR).put(far)
		data.put(WIDTH.toFloat()).put(HEIGHT.toFloat()).put(SHELLS.toFloat()).put(if (on) 1f else 0f)
	}

	/**
	 * Fills the table (the block uploaded and bound first; [link] points each program at it): the light marched and its
	 * signatures tallied (light_table.comp), the slots picked (light_table_pick.comp), the inverse map rasterized
	 * (light_table_seeds.comp).
	 */
	/** Debug (GameTests): times each build on the GPU, [buildTimer]. */
	@JvmField
	var timeBuild = false
	val buildTimer = GpuTimer()

	/** Debug (GameTests): how many blocks of the solved inverse wanted solving finer (its tiles; past SOLVED_TILES, left out). */
	fun solvedTileCount(): Int {
		val out = IntArray(1)
		GL42.glMemoryBarrier(GL42.GL_TEXTURE_UPDATE_BARRIER_BIT)
		org.lwjgl.opengl.GL45.glGetTextureImage(solvedCounter, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, out)
		return out[0]
	}

	/** Debug (GameTests): the certificate read back: each block's worst interpolation error (pixels) and its factor. */
	fun readCertificate(): Pair<FloatArray, IntArray> {
		val errors = IntArray(TILES_X * TILES_Y)
		GL42.glMemoryBarrier(GL42.GL_TEXTURE_UPDATE_BARRIER_BIT)
		org.lwjgl.opengl.GL45.glGetTextureImage(certify, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, errors)
		val factors = IntArray(TILES_X * TILES_Y * 2)
		org.lwjgl.opengl.GL45.glGetTextureImage(tiles, 0, GL30.GL_RG_INTEGER, GL11.GL_INT, factors)
		return FloatArray(errors.size) { java.lang.Float.intBitsToFloat(errors[it]) } to IntArray(TILES_X * TILES_Y) { factors[2 * it + 1] }
	}

	/** Debug (GameTests): the curvature map read back (6 CURVE x CURVE x SLOTS SHELLS floats, layer-major). */
	fun readCurvature(): FloatArray {
		val out = org.lwjgl.system.MemoryUtil.memAllocFloat(6 * CURVE * CURVE * SLOTS * SHELLS)
		try {
			GL42.glMemoryBarrier(GL42.GL_TEXTURE_UPDATE_BARRIER_BIT)
			org.lwjgl.opengl.GL45.glGetTextureImage(curvatureView, 0, GL11.GL_RED, GL11.GL_FLOAT, out)
			return FloatArray(out.remaining()).also { out.get(it) }
		} finally {
			org.lwjgl.system.MemoryUtil.memFree(out)
		}
	}


	/** The curvature pass's GPU time, within the build's (timestamps: it nests in buildTimer's span). */
	val curvatureTimer = GpuSpanTimer()

	/** Debug (GameTests): how many times the table has been built. */
	@JvmField
	var builds = 0

	/** The half-tangents and farthest sphere the table was last built with (debug: GameTests read it back against them). */
	var builtView = floatArrayOf(1f, 1f, 512f)
		private set

	fun build(link: (Int) -> Unit) {
		if (!on) return
		builds++
		builtView = floatArrayOf(tanX, tanY, far)
		if (timeBuild) buildTimer.begin()
		try {
			buildPasses(link)
		} finally {
			if (timeBuild) buildTimer.end()
		}
	}

	private fun buildPasses(link: (Int) -> Unit) {
		val previous = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)
		org.lwjgl.opengl.GL44.glClearTexImage(seeds, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, intArrayOf(-1))
		org.lwjgl.opengl.GL44.glClearTexImage(counts, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, intArrayOf(0))
		GL42.glBindImageTexture(0, texture, 0, true, 0, GL15.GL_READ_WRITE, GL31.GL_RGBA16_SNORM)
		GL42.glBindImageTexture(8, flags, 0, true, 0, GL15.GL_READ_WRITE, GL30.GL_R32UI)
		GL42.glBindImageTexture(9, returns, 0, true, 0, GL15.GL_READ_WRITE, GL30.GL_RGBA32F)
		GL42.glBindImageTexture(11, derivs, 0, true, 0, GL15.GL_READ_WRITE, GL30.GL_RGBA16F)
		GL42.glBindImageTexture(1, seeds, 0, true, 0, GL15.GL_READ_WRITE, GL30.GL_R32UI)
		GL42.glBindImageTexture(2, counts, 0, false, 0, GL15.GL_READ_WRITE, GL30.GL_R32UI)
		link(program)
		GL20.glUseProgram(program)
		GL43.glDispatchCompute((WIDTH + 7) / 8, (HEIGHT + 7) / 8, 1)
		GL42.glMemoryBarrier(GL42.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT)
		// (The table read back through the lens's samplers from here on: bound, the writes fetched.)
		GL42.glMemoryBarrier(GL42.GL_TEXTURE_FETCH_BARRIER_BIT)
		VertexLens.bindTablesNow()
		// The certificate: a ray through each cell's middle against the table's interpolation there.
		org.lwjgl.opengl.GL44.glClearTexImage(certify, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, intArrayOf(0))
		GL42.glBindImageTexture(7, certify, 0, false, 0, GL15.GL_READ_WRITE, GL30.GL_R32UI)
		link(certifyProgram)
		GL20.glUseProgram(certifyProgram)
		GL43.glDispatchCompute((WIDTH + 7) / 8, (HEIGHT + 7) / 8, 1)
		GL42.glMemoryBarrier(GL42.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT)
		// Each block's factor by its certificate (and by a shadow's edge, how far its rays spread), the tiles packed into
		// the atlas, then traced again finer.
		org.lwjgl.opengl.GL44.glClearTexImage(owner, 0, GL30.GL_RED_INTEGER, GL11.GL_INT, intArrayOf(-1))
		org.lwjgl.opengl.GL44.glClearTexImage(allocator, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, intArrayOf(0))
		GL42.glBindImageTexture(4, owner, 0, false, 0, GL15.GL_READ_WRITE, GL30.GL_R32I)
		GL42.glBindImageTexture(5, tiles, 0, false, 0, GL15.GL_READ_WRITE, GL30.GL_RG32I)
		GL42.glBindImageTexture(6, allocator, 0, false, 0, GL15.GL_READ_WRITE, GL30.GL_R32UI)
		link(markProgram)
		GL20.glUseProgram(markProgram)
		val stage = GL20.glGetUniformLocation(markProgram, "MarkStage")
		for (pass in 0..2) {
			GL20.glUniform1i(stage, pass)
			if (pass == 1) GL43.glDispatchCompute(1, 1, 1) else GL43.glDispatchCompute(TILES_X, TILES_Y, 1)
			GL42.glMemoryBarrier(GL42.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT)
		}
		GL42.glBindImageTexture(3, detail, 0, true, 0, GL15.GL_READ_WRITE, GL31.GL_RGBA16_SNORM)
		GL42.glBindImageTexture(10, detailFlags, 0, true, 0, GL15.GL_READ_WRITE, GL30.GL_R32UI)
		GL42.glBindImageTexture(12, detailDerivs, 0, true, 0, GL15.GL_READ_WRITE, GL30.GL_RGBA16F)
		link(detailProgram)
		GL20.glUseProgram(detailProgram)
		GL43.glDispatchCompute(ATLAS / 8, ATLAS / 8, 1)
		GL42.glMemoryBarrier(GL42.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT or GL42.GL_TEXTURE_FETCH_BARRIER_BIT)
		link(pickProgram)
		GL20.glUseProgram(pickProgram)
		GL43.glDispatchCompute(1, 1, 1)
		GL42.glMemoryBarrier(GL42.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT or GL42.GL_PIXEL_BUFFER_BARRIER_BIT)
		readSlots()
		link(seedsProgram)
		GL20.glUseProgram(seedsProgram)
		// (Its base cells, then the detail atlas's fine cells: light_table_seeds.comp's SeedsPass.)
		val seedsPass = GL20.glGetUniformLocation(seedsProgram, "SeedsPass")
		// (The curvature map, filled by the base cells as they're listed: cleared, and bound as R32UI for its atomic max.)
		org.lwjgl.opengl.GL44.glClearTexImage(curvature, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, intArrayOf(0))
		GL42.glBindImageTexture(2, curvature, 0, true, 0, GL15.GL_READ_WRITE, GL30.GL_R32UI)
		GL20.glUniform1i(seedsPass, 0)
		GL43.glDispatchCompute((WIDTH + 6) / 8, (HEIGHT + 6) / 8, SHELLS)
		GL42.glMemoryBarrier(GL42.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT)
		GL20.glUniform1i(seedsPass, 1)
		GL43.glDispatchCompute((ATLAS + 6) / 8, (ATLAS + 6) / 8, SHELLS)
		GL42.glMemoryBarrier(GL42.GL_TEXTURE_FETCH_BARRIER_BIT or GL42.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT)
		// The solved inverse: each listed cube texel's image solved once, for the vertex lens to read.
		VertexLens.bindTablesNow()
		GL42.glBindImageTexture(13, solved, 0, true, 0, GL15.GL_READ_WRITE, GL30.GL_RG32F)
		org.lwjgl.opengl.GL44.glClearTexImage(solvedCertify, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, intArrayOf(0))
		org.lwjgl.opengl.GL44.glClearTexImage(solvedTiles, 0, GL30.GL_RED_INTEGER, GL11.GL_INT, intArrayOf(0))
		org.lwjgl.opengl.GL44.glClearTexImage(solvedCounter, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, intArrayOf(0))
		GL42.glBindImageTexture(14, solvedCertify, 0, true, 0, GL15.GL_READ_WRITE, GL30.GL_R32UI)
		GL42.glBindImageTexture(15, solvedTiles, 0, true, 0, GL15.GL_READ_WRITE, GL30.GL_R32I)
		GL42.glBindImageTexture(16, solvedInfo, 0, false, 0, GL15.GL_READ_WRITE, GL30.GL_R32UI)
		GL42.glBindImageTexture(17, solvedCounter, 0, false, 0, GL15.GL_READ_WRITE, GL30.GL_R32UI)
		GL42.glBindImageTexture(18, solvedAtlas, 0, false, 0, GL15.GL_WRITE_ONLY, GL30.GL_RG32F)
		link(solveProgram)
		GL20.glUseProgram(solveProgram)
		val solvePass = GL20.glGetUniformLocation(solveProgram, "SolvePass")
		val blocks = CUBE / SOLVED_BLOCK
		// (Each texel solved; each cell checked; each block over the bound given a tile; each tile solved finer.)
		// (Stages 1 to 3, the adaptive detail, off: at a 13 px texel nearly every block wanted it (16 000 of 3 600 tiles,
		// 2026-11-20) for a second's build; the base's blend seeds the polish, which finishes in a step or two.)
		for (pass in 0..0) {
			GL20.glUniform1i(solvePass, pass)
			when (pass) {
				2 -> GL43.glDispatchCompute((6 * blocks + 7) / 8, (blocks + 7) / 8, SLOTS * SHELLS)
				3 -> GL43.glDispatchCompute((SOLVED_SIDE + 7) / 8, (SOLVED_SIDE + 7) / 8, SOLVED_TILES)
				else -> GL43.glDispatchCompute((6 * CUBE + 7) / 8, (CUBE + 7) / 8, SLOTS * SHELLS)
			}
			GL42.glMemoryBarrier(GL42.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT or GL42.GL_TEXTURE_FETCH_BARRIER_BIT)
		}
		GL20.glUseProgram(previous)
	}

	/**
	 * Reads last frame's slot signatures (copied into a buffer then) and copies this frame's: so which slots are in use is
	 * known a frame late, without waiting on the GPU.
	 */

	/** The last build's detail (blocking; for tests): tiles placed, of those wanted, and the atlas's share used. */
	fun detailBlocks(): String {
		if (allocator == 0) return "none"
		val out = IntArray(32)
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, allocator)
		GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, out)
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
		return "${out[0]} of ${out[2]} blocks traced finer; ${"%.0f".format(100.0 * out[1] / (ATLAS * ATLAS))}% of the atlas"
	}

	private fun readSlots() {
		if (slotBuffer == 0) {
			slotBuffer = GL15.glGenBuffers()
			GL15.glBindBuffer(org.lwjgl.opengl.GL21.GL_PIXEL_PACK_BUFFER, slotBuffer)
			GL15.glBufferData(org.lwjgl.opengl.GL21.GL_PIXEL_PACK_BUFFER, 4L * SLOTS, GL15.GL_STREAM_READ)
			GL15.glBindBuffer(org.lwjgl.opengl.GL21.GL_PIXEL_PACK_BUFFER, 0)
		}
		// (Only once the GPU has done the last copy, its fence signalled: mapping the buffer before then waits for every
		// frame queued ahead of it, a second and more at a few fps. Not done yet: last frame's slots kept, no new copy.)
		if (slotPending) {
			val fence = slotFence
			val done = fence == 0L || org.lwjgl.opengl.GL32.glClientWaitSync(fence, 0, 0L).let {
				it == org.lwjgl.opengl.GL32.GL_ALREADY_SIGNALED || it == org.lwjgl.opengl.GL32.GL_CONDITION_SATISFIED
			}
			if (!done) return
			if (fence != 0L) org.lwjgl.opengl.GL32.glDeleteSync(fence)
			slotFence = 0L
		}
		GL15.glBindBuffer(org.lwjgl.opengl.GL21.GL_PIXEL_PACK_BUFFER, slotBuffer)
		if (slotPending) {
			val data = GL15.glMapBuffer(org.lwjgl.opengl.GL21.GL_PIXEL_PACK_BUFFER, GL15.GL_READ_ONLY)
			if (data != null) {
				val ints = data.asIntBuffer()
				slotsInUse = BooleanArray(SLOTS) { it == 0 || ints.get(it) != -1 }
				slotSignatures = IntArray(SLOTS) { ints.get(it) }
				GL15.glUnmapBuffer(org.lwjgl.opengl.GL21.GL_PIXEL_PACK_BUFFER)
			}
		}
		org.lwjgl.opengl.GL45.glGetTextureSubImage(seeds, 0, 0, 0, SLOTS * SHELLS, SLOTS, 1, 1, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, 4 * SLOTS, 0L)
		GL15.glBindBuffer(org.lwjgl.opengl.GL21.GL_PIXEL_PACK_BUFFER, 0)
		slotFence = org.lwjgl.opengl.GL32.glFenceSync(org.lwjgl.opengl.GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
		slotPending = true
	}

	/** The GPU's fence after the slots' copy (0: none). */
	private var slotFence = 0L

	private fun ensure(): Boolean {
		if (texture != 0 && program != 0 && pickProgram != 0 && seedsProgram != 0 && markProgram != 0 && detailProgram != 0 && curvature != 0 && certifyProgram != 0 && solveProgram != 0) return true
		if (failed) return false
		// (Compact (vertex_lens_core.glsl's relativityTableDecode): per sphere and the escape, a layer of directions and
		// headings (RGBA16 snorm, octahedral) and one of flags (R32UI); the return crossings apart, as they were.)
		fun array(width: Int, height: Int, layers: Int, internal: Int, format: Int, type: Int, linear: Boolean): Int {
			val id = GL11.glGenTextures()
			GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, id)
			GL12.glTexImage3D(GL30.GL_TEXTURE_2D_ARRAY, 0, internal, width, height, layers, 0, format, type, null as java.nio.ByteBuffer?)
			val filter = if (linear) GL11.GL_LINEAR else GL11.GL_NEAREST
			GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_MIN_FILTER, filter)
			GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_MAG_FILTER, filter)
			GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE)
			GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE)
			GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, 0)
			return id
		}
		texture = array(WIDTH, HEIGHT, SHELLS + 1, GL31.GL_RGBA16_SNORM, GL11.GL_RGBA, GL11.GL_SHORT, true)
		flags = array(WIDTH, HEIGHT, SHELLS + 1, GL30.GL_R32UI, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, false)
		returns = array(WIDTH, HEIGHT, 2 * SHELLS, GL30.GL_RGBA32F, GL11.GL_RGBA, GL11.GL_FLOAT, true)
		derivs = array(WIDTH, HEIGHT, SHELLS, GL30.GL_RGBA16F, GL11.GL_RGBA, GL11.GL_FLOAT, false)
		seeds = GL11.glGenTextures()
		GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, seeds)
		GL12.glTexImage3D(GL30.GL_TEXTURE_2D_ARRAY, 0, GL30.GL_R32UI, 6 * CUBE, CUBE, SLOTS * SHELLS + 1, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, null as java.nio.IntBuffer?)
		GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST)
		GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST)
		GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, 0)
		counts = GL11.glGenTextures()
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, counts)
		GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_R32UI, 256, 1, 0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, null as java.nio.IntBuffer?)
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
		detail = array(ATLAS, ATLAS, SHELLS + 1, GL31.GL_RGBA16_SNORM, GL11.GL_RGBA, GL11.GL_SHORT, true)
		detailFlags = array(ATLAS, ATLAS, SHELLS + 1, GL30.GL_R32UI, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, false)
		detailDerivs = array(ATLAS, ATLAS, SHELLS, GL30.GL_RGBA16F, GL11.GL_RGBA, GL11.GL_FLOAT, false)
		fun intTexture(width: Int, height: Int, format: Int, pixel: Int, type: Int): Int {
			val id = GL11.glGenTextures()
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, id)
			GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, format, width, height, 0, pixel, type, null as java.nio.IntBuffer?)
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST)
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST)
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
			return id
		}
		tiles = intTexture(TILES_X, TILES_Y, GL30.GL_RG32I, GL30.GL_RG_INTEGER, GL11.GL_INT)
		org.lwjgl.opengl.GL44.glClearTexImage(tiles, 0, GL30.GL_RG_INTEGER, GL11.GL_INT, intArrayOf(-1, 0))
		owner = intTexture(ATLAS, ATLAS, GL30.GL_R32I, GL30.GL_RED_INTEGER, GL11.GL_INT)
		// (Tiles placed at x 0, atlas texels used at 1, tiles wanted at 2: light_table_mark.comp.)
		allocator = intTexture(32, 1, GL30.GL_R32UI, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT)
		program = compile("light_table") ?: 0
		pickProgram = compile("light_table_pick") ?: 0
		seedsProgram = compile("light_table_seeds") ?: 0
		solveProgram = compile("light_table_solve") ?: 0
		fun storage(target: Int, internal: Int, width: Int, height: Int, layers: Int): Int {
			val id = GL11.glGenTextures()
			GL11.glBindTexture(target, id)
			if (target == GL30.GL_TEXTURE_2D_ARRAY) org.lwjgl.opengl.GL42.glTexStorage3D(target, 1, internal, width, height, layers)
			else org.lwjgl.opengl.GL42.glTexStorage2D(target, 1, internal, width, height)
			GL11.glTexParameteri(target, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST)
			GL11.glTexParameteri(target, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST)
			GL11.glBindTexture(target, 0)
			return id
		}
		val blocks = CUBE / SOLVED_BLOCK
		solvedCertify = storage(GL30.GL_TEXTURE_2D_ARRAY, GL30.GL_R32UI, 6 * blocks, blocks, SLOTS * SHELLS)
		solvedTiles = storage(GL30.GL_TEXTURE_2D_ARRAY, GL30.GL_R32I, 6 * blocks, blocks, SLOTS * SHELLS)
		solvedInfo = storage(GL11.GL_TEXTURE_2D, GL30.GL_R32UI, SOLVED_TILES, 1, 1)
		solvedCounter = storage(GL11.GL_TEXTURE_2D, GL30.GL_R32UI, 1, 1, 1)
		solvedAtlas = storage(GL11.GL_TEXTURE_2D, GL30.GL_RG32F, SOLVED_ROW * SOLVED_SIDE, (SOLVED_TILES / SOLVED_ROW) * SOLVED_SIDE, 1)
		solved = GL11.glGenTextures()
		GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, solved)
		org.lwjgl.opengl.GL42.glTexStorage3D(GL30.GL_TEXTURE_2D_ARRAY, 1, GL30.GL_RG32F, 6 * CUBE, CUBE, SLOTS * SHELLS)
		GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST)
		GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST)
		GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, 0)
		// (R32UI, immutable, for the seeds pass's atomic max of positive floats' bits; read through an R32F view of the same
		// storage, so the shaders sample floats without converting: GLSL 1.50 programs have no uintBitsToFloat.)
		curvature = GL11.glGenTextures()
		GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, curvature)
		org.lwjgl.opengl.GL42.glTexStorage3D(GL30.GL_TEXTURE_2D_ARRAY, 1, GL30.GL_R32UI, 6 * CURVE, CURVE, SLOTS * SHELLS)
		GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, 0)
		curvatureView = GL11.glGenTextures()
		org.lwjgl.opengl.GL43.glTextureView(curvatureView, GL30.GL_TEXTURE_2D_ARRAY, curvature, GL30.GL_R32F, 0, 1, 0, SLOTS * SHELLS)
		GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, curvatureView)
		GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST)
		GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST)
		GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, 0)
		markProgram = compile("light_table_mark") ?: 0
		detailProgram = compile("light_table", "#define LIGHT_TABLE_DETAIL") ?: 0
		certifyProgram = compile("light_table", "#define LIGHT_TABLE_CERTIFY") ?: 0
		certify = intTexture(TILES_X, TILES_Y, GL30.GL_R32UI, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT)
		if (program == 0 || pickProgram == 0 || seedsProgram == 0 || markProgram == 0 || detailProgram == 0 || certifyProgram == 0 || solveProgram == 0) {
			failed = true
			return false
		}
		return true
	}

	/**
	 * Whether the table's light is marched by the generated field (the registered field types' compiled metrics:
	 * GeneratedFields, lens_fields/march.glsl) rather than the hand-written one (system property
	 * relativity.generatedMarch).
	 */
	@JvmField
	var generatedMarch: Boolean = System.getProperty("relativity.generatedMarch") == "true"

	private fun compile(name: String, defines: String = ""): Int? {
		val resources = Minecraft.getInstance().resourceManager
		fun text(path: String) = resources.getResource(ResourceLocation.fromNamespaceAndPath(CreateRelativity.MOD_ID, path)).orElse(null)
			?.open()?.use { String(it.readAllBytes(), Charsets.UTF_8) }
		val core = text("pinwheel/shaders/include/vertex_lens_core.glsl") ?: return null
		val body = text("shaders/relativity/$name.comp") ?: return null
		val shader = GL20.glCreateShader(GL43.GL_COMPUTE_SHADER)
		val fields = net.kernelpanicsoft.relativity.client.lens.field.LensFields.include
		// (The generated field and its march, GeneratedFields and lens_fields/march.glsl: the light marched by the registered
		// field types' compiled metrics, where that's on.)
		val generated = if (generatedMarch) {
			val march = text("lens_fields/march.glsl") ?: return null
			"#define RELATIVITY_GENERATED_MARCH\n${net.kernelpanicsoft.relativity.client.lens.field.GeneratedFields.include}\n$march\n"
		} else ""
		GL20.glShaderSource(shader, "#version 430 core\n$defines\n$core\n$fields\n$generated$body")
		GL20.glCompileShader(shader)
		if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) != GL11.GL_TRUE) {
			CreateRelativity.LOGGER.error("Light table ({}{}): {}", name, if (defines.isEmpty()) "" else ", detail", GL20.glGetShaderInfoLog(shader))
			return null
		}
		val id = GL20.glCreateProgram()
		GL20.glAttachShader(id, shader)
		GL20.glLinkProgram(id)
		if (GL20.glGetProgrami(id, GL20.GL_LINK_STATUS) != GL11.GL_TRUE) {
			CreateRelativity.LOGGER.error("Light table link: {}", GL20.glGetProgramInfoLog(id))
			return null
		}
		return id
	}
}
