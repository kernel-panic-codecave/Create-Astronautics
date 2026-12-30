package net.kernelpanicsoft.astronautics.client.lod

import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.BufferUploader
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.space.SurfaceSky
import net.kernelpanicsoft.astronautics.mixin.client.LightTextureAccessor
import net.kernelpanicsoft.astronautics.physics.galaxy.GuyouMap
import net.minecraft.client.GraphicsStatus
import net.minecraft.client.Minecraft
import net.minecraft.world.level.block.state.BlockState
import org.joml.Matrix4f
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL15
import org.lwjgl.opengl.GL20
import org.lwjgl.opengl.GL30
import org.lwjgl.opengl.GL31
import org.lwjgl.opengl.GL32
import org.lwjgl.opengl.GL40
import org.lwjgl.opengl.GL46
import org.lwjgl.opengl.ARBIndirectParameters
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.joml.Quaterniondc
import org.joml.Vector3dc
import java.util.TreeMap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The voxel LOD on the GPU (Voxy's design, our own code): every section's quads in one buffer (read by the shader as a
 * texture buffer, a quad two uints), handed out in blocks of [BLOCK] quads; each block's section ([owners]: a slot in
 * [sections], its place and level); each slot's mesh ([meshes]: its first quad, its buckets' sizes); each block id's
 * colour ([colours]). Drawn by multi-draws of a shared index buffer, each draw's base vertex its first quad's (runs from
 * the CPU's choice, or commands the GPU's made): the vertex shader makes a quad's corners from its number (and its
 * section from its block's), lays them on the sphere as the far terrain is, from the camera. In two passes, each its own
 * program of the same shaders: what's opaque ([begin]), then what's translucent, blended over it ([translucent]).
 *
 * Render thread only.
 */
class LodGpu : AutoCloseable {
	/** An allocation: its first quad and how many it has room for. */
	class Span(val first: Int, val room: Int)

	private var quadBuffer = 0
	private var quadTexture = 0
	/** Each quad's corners' shading and blended tint, an int a quad beside the quads (LodMesher.Mesh.extra). */
	private var shadeBuffer = 0
	private var shadeTexture = 0
	/** The sections' grounds' lies (LodMesher.Mesh.lie), those that have one, one after another: how many there's room for, and those free. */
	private var lieBuffer = 0
	private var lieTexture = 0
	private var lieRoom = 0
	private val freeLies = ArrayDeque<Int>()
	private var capacity = 0
	/** Free runs of blocks: start → length. */
	private val free = TreeMap<Int, Int>()

	val owners = GpuTable(1, GL30.GL_R32I)
	val sections = GpuTable(4, GL30.GL_RGBA32I)
	/** A slot's mesh: its first quad, then its eight buckets' sizes two to an int (the lower the first). */
	val meshes = GpuTable(8)
	private val colours = GpuTable(1, GL11.GL_RGBA8)
	/** How blocks look (their faces' pictures and data), as they're drawn: set before the first draw. */
	lateinit var models: LodModels
	private val freeSlots = ArrayDeque<Int>()
	var slotCount = 0
		private set
	/** Where ships are, one a row: how it's turned (a quaternion), then where its blocks' axes' origin is from the camera ([ship]). */
	private val ships = GpuTable(8, GL30.GL_RGBA32F)
	private var coloursKnown = 0
	/** The numbers a shader pack knows blocks by ([LodLit.number]), whose they are, and how many are known. */
	private val numbers = GpuTable(1, GL30.GL_R32I)
	private var numbersOf: Any? = null
	private var numbersKnown = 0
	/** What draws in place of our own programs now, if anything (set before each view's drawn). */
	var lit: LodLit? = null
	private val litPrograms = HashMap<Int, Program>()

	private val indexBuffer = GL15.glGenBuffers()
	private val vao = GL30.glGenVertexArrays()
	/** Our shaders compiled for a pass, and where its uniforms are. */
	private class Program(val id: Int) {
		private val uniforms = HashMap<String, Int>()
		fun at(name: String): Int = uniforms.getOrPut(name) { GL20.glGetUniformLocation(id, name) }
	}
	private val opaqueProgram: Program
	private val translucentProgram: Program
	/** The one being drawn with. */
	private var program: Program

	/** Quads in use (for budgets). */
	var used = 0
		private set

	init {
		grow(1 shl 20)
		// (A quad's two triangles, for as many as a bucket can have: a section's every face.)
		val quads = 32 * 32 * 32
		val indices = MemoryUtil.memAllocInt(quads * 6)
		for (q in 0 until quads) { val v = q * 4; indices.put(v).put(v + 1).put(v + 2).put(v).put(v + 2).put(v + 3) }
		indices.flip()
		GL30.glBindVertexArray(vao)
		GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, indexBuffer)
		GL15.glBufferData(GL15.GL_ELEMENT_ARRAY_BUFFER, indices, GL15.GL_STATIC_DRAW)
		GL30.glBindVertexArray(0)
		// (The game's own next draw would think its array still bound.)
		BufferUploader.invalidate()
		MemoryUtil.memFree(indices)
		val stages = mapOf(GL20.GL_VERTEX_SHADER to "voxels.vsh", GL20.GL_FRAGMENT_SHADER to "voxels.fsh")
		opaqueProgram = Program(compileProgram(stages))
		translucentProgram = Program(compileProgram(stages, "TRANSLUCENT"))
		program = opaqueProgram
		for (p in listOf(opaqueProgram, translucentProgram)) {
			GlStateManager._glUseProgram(p.id)
			for ((i, name) in SAMPLERS.withIndex()) GL20.glUniform1i(p.at(name), UNIT + i)
		}
		GlStateManager._glUseProgram(0)
	}

	/** Room for [count] quads (null if it can't be had), the blocks' section [slot]. */
	fun allocate(count: Int, slot: Int): Span? {
		val blocks = (count + BLOCK - 1) / BLOCK
		if (blocks == 0) return Span(0, 0)
		var start = free.entries.firstOrNull { it.value >= blocks }?.key
		if (start == null) {
			if (capacity * 2L * 8 > MAX_BYTES) return null
			grow(capacity * 2)
			start = free.entries.first { it.value >= blocks }.key
		}
		val len = free.remove(start)!!
		if (len > blocks) free[start + blocks] = len - blocks
		for (b in start until start + blocks) owners[b, 0] = slot
		used += blocks * BLOCK
		return Span(start * BLOCK, blocks * BLOCK)
	}

	fun release(span: Span) {
		if (span.room == 0) return
		var start = span.first / BLOCK
		var len = span.room / BLOCK
		used -= span.room
		free.floorEntry(start - 1)?.let { if (it.key + it.value == start) { free.remove(it.key); start = it.key; len += it.value } }
		free[start + len]?.let { free.remove(start + len); len += it }
		free[start] = len
	}

	/** [quads] and their [extra] (shading and tint) into [span]. */
	fun upload(span: Span, quads: LongArray, extra: IntArray) {
		if (quads.isEmpty()) return
		val data = MemoryUtil.memAllocLong(quads.size).put(quads).flip()
		GL15.glBindBuffer(GL31.GL_TEXTURE_BUFFER, quadBuffer)
		GL15.glBufferSubData(GL31.GL_TEXTURE_BUFFER, span.first * 8L, data)
		MemoryUtil.memFree(data)
		val ints = MemoryUtil.memAllocInt(extra.size).put(extra).flip()
		GL15.glBindBuffer(GL31.GL_TEXTURE_BUFFER, shadeBuffer)
		GL15.glBufferSubData(GL31.GL_TEXTURE_BUFFER, span.first * 4L, ints)
		GL15.glBindBuffer(GL31.GL_TEXTURE_BUFFER, 0)
		MemoryUtil.memFree(ints)
	}

	/** A section's slot: its place (in sections of its level) and level (the low byte), and which of the lies is its ground's [lie] (over that, from 1; 0, it has none). */
	fun slot(x: Int, y: Int, z: Int, level: Int, lie: IntArray? = null): Int {
		val s = freeSlots.removeFirstOrNull() ?: slotCount++
		sections[s, 0] = x; sections[s, 1] = y; sections[s, 2] = z; sections[s, 3] = level or ((if (lie == null) 0 else keep(lie) + 1) shl 8)
		return s
	}

	/** A slot for a section of the ship in [row] of [ships]. */
	fun shipSlot(x: Int, y: Int, z: Int, level: Int, row: Int): Int = slot(x, y, z, level).also { sections[it, 3] = level or (row shl 8) or Int.MIN_VALUE }

	/** The ship in [row]: how it's turned ([turn]), and where its blocks' axes' origin is from the camera, along the level's axes. */
	fun ship(row: Int, turn: Quaterniondc, from: Vector3dc) {
		val values = doubleArrayOf(turn.x(), turn.y(), turn.z(), turn.w(), from.x(), from.y(), from.z(), 0.0)
		for ((column, value) in values.withIndex()) ships[row, column] = value.toFloat().toRawBits()
	}

	/** Slot [s]'s mesh: from [first], its buckets' sizes [counts]. */
	fun mesh(s: Int, first: Int, counts: IntArray) {
		meshes[s, 0] = first
		for (i in 0 until 4) meshes[s, 1 + i] = (counts[2 * i] and 0xFFFF) or (counts[2 * i + 1] shl 16)
	}

	/** [lie] onto the GPU, and which it is there. */
	private fun keep(lie: IntArray): Int {
		if (freeLies.isEmpty()) {
			val room = maxOf(256, lieRoom * 2)
			lieBuffer = grown(lieBuffer, lieRoom * LIE_BYTES, room * LIE_BYTES)
			lieTexture = seen(lieTexture, lieBuffer, GL30.GL_RG16F)
			freeLies.addAll(lieRoom until room)
			lieRoom = room
		}
		val at = freeLies.removeFirst()
		val data = MemoryUtil.memAllocInt(lie.size).put(lie).flip()
		GL15.glBindBuffer(GL31.GL_TEXTURE_BUFFER, lieBuffer)
		GL15.glBufferSubData(GL31.GL_TEXTURE_BUFFER, at * LIE_BYTES, data)
		GL15.glBindBuffer(GL31.GL_TEXTURE_BUFFER, 0)
		MemoryUtil.memFree(data)
		return at
	}

	fun releaseSlot(s: Int) {
		mesh(s, 0, IntArray(8))
		val lie = if (sections[s, 3] < 0) 0 else sections[s, 3] ushr 8
		if (lie != 0) { freeLies.addLast(lie - 1); sections[s, 3] = sections[s, 3] and 0xFF }
		freeSlots.addLast(s)
	}

	/** Block ids' colours (ARGB), from [colourOf] for those not yet known up to [count]. */
	fun colours(count: Int, colourOf: (Int) -> Int) {
		if (count <= coloursKnown) return
		for (id in coloursKnown until count) {
			val c = colourOf(id)
			// (As the texture buffer's RGBA8 reads it: red the lowest byte.)
			colours[id, 0] = (0xFF shl 24) or ((c and 0xFF) shl 16) or (c and 0xFF00) or ((c shr 16) and 0xFF)
		}
		coloursKnown = count
	}

	/** Block ids' numbers in the pack that's drawing them ([lit]), by the states [state] says they are, up to [count]. */
	fun numbers(count: Int, state: (Int) -> BlockState) {
		val lit = lit ?: return
		val whose = lit.numbers
		if (numbersOf !== whose) { numbersOf = whose; numbersKnown = 0 }
		for (id in numbersKnown until count) numbers[id, 0] = if (id == 0) 0 else lit.number(state(id))
		numbersKnown = maxOf(numbersKnown, count)
	}

	/** The chunks the game's drawing itself, round the camera: [size] a side from chunk ([x], [z]), a byte each (0 not its; [WATER], only its water's surface; [ALL], its ground too). */
	class ChunkMask(val x: Int, val z: Int, val size: Int, val shown: ByteArray) {
		companion object {
			/** As the shader tells them apart (voxels.fsh): over a half what's translucent's left out, over three quarters all of it. */
			const val WATER: Byte = -96
			const val ALL: Byte = -1
		}
	}

	private val maskTexture = GL11.glGenTextures()
	var mask: ChunkMask? = null
		private set

	/** No chunks are the game's (its planet seen from space). */
	fun noMask() { mask = null }

	/** [m] as the chunks the LOD leaves be this frame (the shader discards over them). */
	fun chunkMask(m: ChunkMask) {
		mask = m
		val data = MemoryUtil.memAlloc(m.shown.size).put(m.shown).flip()
		// (On its own unit, past those the game keeps a record of: no texture of the game's unbound behind its back.)
		GlStateManager._activeTexture(GL20.GL_TEXTURE0 + UNIT + 9)
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, maskTexture)
		GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1)
		GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_R8, m.size, m.size, 0, GL11.GL_RED, GL11.GL_UNSIGNED_BYTE, data)
		GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 4)
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST)
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST)
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
		GlStateManager._activeTexture(GL20.GL_TEXTURE0)
		MemoryUtil.memFree(data)
	}

	/**
	 * Where the camera is, how it's seen, and the planet it's on. [sun]: the star's way there (east, up, south) and how
	 * much of the light's by it (voxels.fsh). [round]: seen as a sphere, from high up or from space (null: as nearly flat).
	 * [ships]: they're what's drawn, not ground. [globe]: from space, its ground a map of its globe (null: laid round the camera at its own scale).
	 */
	class View(val modelView: Matrix4f, val projection: Matrix4f, val cx: Double, val cy: Double, val cz: Double, val sea: Int,
		val radius: Float, val hazeStart: Float, val hazeEnd: Float, val haze: FloatArray, val shade: FloatArray,
		val sun: FloatArray = floatArrayOf(0f, 1f, 0f, 0f), val round: Round? = null,
		val sky: SurfaceSky.Seen? = null, val globe: OnGlobe? = null, val turned: Boolean = false,
		val ships: Ships? = null) {
		val bx = floor(cx).toInt()
		val by = floor(cy).toInt()
		val bz = floor(cz).toInt()
	}

	/** How ships are lit: [sun], the star's way in the level and the least light there is (under 0: there's no star, they're shaded as the level's blocks are); [sky], the lightmap's row for them. */
	class Ships(val sun: FloatArray, val sky: Int)

	/** How a planet's seen as a sphere: how far round from under the camera its ground shows ([horizon], radians), and the lowest and highest it is ([bottom], [top]). */
	class Round(val horizon: Double, val bottom: Int, val top: Int)

	/**
	 * A planet's ground seen as its globe ([map]: the ground a map of it), the camera over ([x], [z]) on it (wherever past its
	 * edges); [much] of where the ground really is on it, the rest at the ground's own scale round the camera, as its surface
	 * has it (globe.glsl, whose sums these are).
	 */
	class OnGlobe(private val map: GuyouMap, x: Double, z: Double, val much: Double) {
		private val half = map.half
		private val here = DoubleArray(9).also { map.frame(x, z, it) }
		// (Whole turns round the planet taken off, for the shaders' few digits.)
		private val cu = (x / half).let { it - 2.0 * floor((it + 1.0) / 2.0) }
		private val cv = (z / half).let { it - 2.0 * floor((it + 1.0) / 2.0) }

		/** Whether all the ground within [side] each way of [dx], [dz] from the camera is nearer it the other way round the planet. */
		fun elsewhere(dx: Double, dz: Double, side: Double): Boolean {
			val u = dx / half; val v = dz / half
			fun nearest(d: Double) = d - 2.0 * floor(0.5 * d + 0.5)
			return hypot(u, v) - hypot(nearest(2.0 * cu + u - 1.0), nearest(2.0 * cv + v - 1.0)) > 2.8284272 * side / half ||
				maxOf(abs(u), abs(v)) - side / half > 1.0
		}

		/** How far the way out to the ground [dx], [dz] from the camera is from the camera's own (east, up, south), on a planet of [radius], into [out]. */
		fun laid(dx: Double, dz: Double, radius: Double, out: DoubleArray) {
			val lambda = dx / radius; val phi = -dz / radius
			out[0] = cos(phi) * sin(lambda); out[1] = cos(phi) * cos(lambda) - 1.0; out[2] = -sin(phi)
			val u = dx / half; val v = dz / half
			fun nearest(d: Double) = d - 2.0 * floor(0.5 * d + 0.5)
			val t = ((hypot(u, v) / hypot(nearest(2.0 * cu + u - 1.0), nearest(2.0 * cv + v - 1.0)).coerceAtLeast(1e-6) - 0.6) / 0.4).coerceIn(0.0, 1.0)
			val much = maxOf(much, t * t * (3.0 - 2.0 * t))
			if (much <= 0.0) return
			val there = DoubleArray(3)
			map.toGlobe(cu * half + dx, cv * half + dz, there)
			fun along(k: Int) = there[0] * here[k] + there[1] * here[k + 1] + there[2] * here[k + 2]
			out[0] += much * (along(3) - out[0]); out[1] += much * (along(0) - 1.0 - out[1]); out[2] += much * (-along(6) - out[2])
			val length = sqrt(out[0] * out[0] + (1.0 + out[1]) * (1.0 + out[1]) + out[2] * out[2]).coerceAtLeast(1e-3)
			out[0] /= length; out[1] = (1.0 + out[1]) / length - 1.0; out[2] /= length
		}

		/** Set for a shader, its uniforms where [at] says. */
		fun set(at: (String) -> Int) {
			GL20.glUniform4f(at("Globe"), half.toFloat(), cu.toFloat(), cv.toFloat(), much.toFloat())
			val f = here
			GL20.glUniformMatrix3fv(at("GlobeAxes"), false, floatArrayOf(f[3].toFloat(), f[4].toFloat(), f[5].toFloat(), f[0].toFloat(), f[1].toFloat(), f[2].toFloat(),
				-f[6].toFloat(), -f[7].toFloat(), -f[8].toFloat()))
		}
	}

	/** What's changed onto the GPU. */
	fun flush() {
		owners.flush(); sections.flush(); meshes.flush(); colours.flush(); numbers.flush(); ships.flush()
	}

	/**
	 * What's translucent, drawn by [draw] (called twice) over what's there: its depth alone first, then blended where it's
	 * the nearest of it. So a place shows one layer of it, whichever order its sections come in (the GPU's choice of them
	 * is in none), and what's behind that's opaque through it. Its depth's left written.
	 */
	fun translucent(view: LodGpu.View, draw: () -> Unit) {
		begin(view, translucentProgram)
		RenderSystem.depthMask(true)
		RenderSystem.colorMask(false, false, false, false)
		draw()
		RenderSystem.colorMask(true, true, true, true)
		RenderSystem.depthMask(false)
		RenderSystem.enableBlend()
		if (lit != null) lit!!.blend() else RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
			GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA)
		draw()
		lit?.blended()
		RenderSystem.defaultBlendFunc()
		RenderSystem.disableBlend()
		RenderSystem.depthMask(true)
		end()
	}

	/** The opaque pass's shader bound and set for [view], our texture buffers bound, our index buffer's vertex array: for draws. */
	fun begin(view: LodGpu.View) = begin(view, opaqueProgram)

	/** As [begin], but only its depth drawn, into the game's own, by what's drawing in place of our programs ([lit]). */
	fun depths(view: LodGpu.View) = begin(view, opaqueProgram, true)

	private fun begin(view: LodGpu.View, with: Program, depths: Boolean = false) {
		flush()
		val lit = lit
		if (lit != null) {
			// (Its program, with our samplers where they always are.)
			val id = if (depths) lit.depths() else lit.begin(with === translucentProgram)
			program = litPrograms.getOrPut(id) { Program(id).also { p -> for ((i, name) in (SAMPLERS + "Numbers").withIndex()) GL20.glUniform1i(p.at(name), UNIT + i) } }
			for (i in PLAIN) { GlStateManager._activeTexture(GL20.GL_TEXTURE0 + i); had[i - PLAIN.first] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D) }
			GlStateManager._activeTexture(GL20.GL_TEXTURE0 + UNIT + SAMPLERS.size)
			GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, numbers.texture)
			GL20.glUniform1i(u("Turned"), if (view.turned) 1 else 0)
		} else {
			program = with
			GlStateManager._glUseProgram(with.id)
		}
		MemoryStack.stackPush().use { stack ->
			val m = stack.mallocFloat(16)
			GL20.glUniformMatrix4fv(u("ModelViewMat"), false, view.modelView.get(m))
			GL20.glUniformMatrix4fv(u("ProjMat"), false, view.projection.get(m))
		}
		GL20.glUniform3i(u("CamBlock"), view.bx, view.by, view.bz)
		GL20.glUniform3f(u("CamFrac"), (view.cx - view.bx).toFloat(), (view.cy - view.by).toFloat(), (view.cz - view.bz).toFloat())
		GL20.glUniform1f(u("CameraHeight"), (view.cy - view.sea).toFloat())
		GL20.glUniform1f(u("Radius"), view.radius)
		view.globe?.set(::u) ?: GL20.glUniform4f(u("Globe"), 0f, 0f, 0f, 0f)
		GL20.glUniform4f(u("HazeColor"), view.haze[0], view.haze[1], view.haze[2], 1f)
		GL20.glUniform1f(u("HazeStart"), view.hazeStart)
		GL20.glUniform1f(u("HazeEnd"), view.hazeEnd)
		GL20.glUniform1fv(u("Shade"), view.shade)
		view.ships?.let { GL20.glUniform4fv(u("ShipSun"), it.sun); GL20.glUniform1i(u("ShipSky"), it.sky) }
		GL20.glUniform4f(u("Sun"), view.sun[0], view.sun[1], view.sun[2], view.sun[3])
		for ((i, t) in intArrayOf(quadTexture, owners.texture, sections.texture, colours.texture, models.table.texture, models.lut.texture, shadeTexture).withIndex()) {
			GlStateManager._activeTexture(GL20.GL_TEXTURE0 + UNIT + i)
			GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, t)
		}
		GlStateManager._activeTexture(GL20.GL_TEXTURE0 + UNIT + 11)
		GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, lieTexture)
		GlStateManager._activeTexture(GL20.GL_TEXTURE0 + UNIT + 12)
		GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, ships.texture)
		GlStateManager._activeTexture(GL20.GL_TEXTURE0 + UNIT + 7)
		GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, models.atlas)
		GlStateManager._activeTexture(GL20.GL_TEXTURE0 + UNIT + 8)
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, lightmap())
		GlStateManager._activeTexture(GL20.GL_TEXTURE0 + UNIT + 9)
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, maskTexture)
		GlStateManager._activeTexture(GL20.GL_TEXTURE0 + UNIT + 10)
		val sky = view.sky
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, sky?.texture ?: 0)
		GL20.glUniform4fv(u("SkySun"), sky?.sun ?: NO_SKY)
		GL20.glUniform4fv(u("SkyTint"), sky?.tint ?: NO_SKY)
		GL20.glUniform4fv(u("SkyRain"), sky?.rain ?: NO_SKY)
		val m = mask
		// (The mask's first chunk's corner from the camera's block, and its size: none, 0.)
		GL20.glUniform2i(u("MaskOrigin"), (m?.x ?: 0) * 16 - view.bx, (m?.z ?: 0) * 16 - view.bz)
		GL20.glUniform1i(u("MaskSize"), m?.size ?: 0)
		GL20.glUniform1i(u("LeavesCut"), if (Minecraft.getInstance().options.graphicsMode().get() != GraphicsStatus.FAST) 1 else 0)
		GlStateManager._activeTexture(GL20.GL_TEXTURE0)
		GL30.glBindVertexArray(vao)
	}

	/** [count] runs of quads: [firsts] each's first quad, [sizes] how many. Between [begin] and [end]. */
	fun drawRuns(firsts: IntArray, sizes: IntArray, count: Int) {
		if (count == 0) return
		MemoryStack.stackPush().use { stack ->
			val counts = stack.mallocInt(count)
			val offsets = stack.mallocPointer(count)
			val bases = stack.mallocInt(count)
			for (i in 0 until count) { counts.put(i, sizes[i] * 6); offsets.put(i, 0L); bases.put(i, firsts[i] * 4) }
			GL32.glMultiDrawElementsBaseVertex(GL11.GL_TRIANGLES, counts, GL11.GL_UNSIGNED_INT, offsets, bases)
		}
	}

	/**
	 * The GPU's own commands (indexed, five uints each) in [commands], as many as the uint at [countAt] in [counts] says,
	 * at most [most]. Between [begin] and [end].
	 */
	fun drawIndirect(commands: Int, counts: Int, countAt: Long, most: Int) {
		GL15.glBindBuffer(GL40.GL_DRAW_INDIRECT_BUFFER, commands)
		GL15.glBindBuffer(GL46.GL_PARAMETER_BUFFER, counts)
		if (core46) GL46.glMultiDrawElementsIndirectCount(GL11.GL_TRIANGLES, GL11.GL_UNSIGNED_INT, 0L, countAt, most, 20)
		else ARBIndirectParameters.glMultiDrawElementsIndirectCountARB(GL11.GL_TRIANGLES, GL11.GL_UNSIGNED_INT, 0L, countAt, most, 20)
		GL15.glBindBuffer(GL40.GL_DRAW_INDIRECT_BUFFER, 0)
		GL15.glBindBuffer(GL46.GL_PARAMETER_BUFFER, 0)
	}

	/** GL's state put back as the game had it. */
	fun end() {
		GL30.glBindVertexArray(0)
		for (i in (0 until 7) + 11 + 12) {
			GlStateManager._activeTexture(GL20.GL_TEXTURE0 + UNIT + i)
			GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, 0)
		}
		GlStateManager._activeTexture(GL20.GL_TEXTURE0 + UNIT + 7)
		GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, 0)
		GlStateManager._activeTexture(GL20.GL_TEXTURE0 + UNIT + 8)
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
		for (i in 9..10) {
			GlStateManager._activeTexture(GL20.GL_TEXTURE0 + UNIT + i)
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
		}
		// (The pack's own keeps count of what's on each: as it left them.)
		if (lit != null) for (i in PLAIN) { GlStateManager._activeTexture(GL20.GL_TEXTURE0 + i); GL11.glBindTexture(GL11.GL_TEXTURE_2D, had[i - PLAIN.first]) }
		GlStateManager._activeTexture(GL20.GL_TEXTURE0)
		GlStateManager._glUseProgram(0)
		lit?.end()
		BufferUploader.invalidate()
	}

	/** The game's lightmap's texture (block light across, sky light up). */
	private fun lightmap(): Int {
		val mc = Minecraft.getInstance()
		val location = (mc.gameRenderer.lightTexture() as LightTextureAccessor).`astronautics$location`()
		return mc.textureManager.getTexture(location).id
	}

	private fun u(name: String): Int = program.at(name)

	private val had = IntArray(PLAIN.count())

	/** A buffer of [bytes], what's in [old] (its first [had] bytes; 0: there's none) in it, and [old] let go. */
	private fun grown(old: Int, had: Long, bytes: Long): Int {
		val buffer = GL15.glGenBuffers()
		GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER, buffer)
		GL15.glBufferData(GL31.GL_COPY_WRITE_BUFFER, bytes, GL15.GL_DYNAMIC_DRAW)
		if (old != 0) {
			GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER, old)
			GL31.glCopyBufferSubData(GL31.GL_COPY_READ_BUFFER, GL31.GL_COPY_WRITE_BUFFER, 0, 0, had)
			GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER, 0)
			GL15.glDeleteBuffers(old)
		}
		GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER, 0)
		return buffer
	}

	/** [buffer] as shaders read it, in [format]: by [texture], or a new one if that's 0. */
	private fun seen(texture: Int, buffer: Int, format: Int): Int {
		val by = if (texture == 0) GL11.glGenTextures() else texture
		GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, by)
		GL31.glTexBuffer(GL31.GL_TEXTURE_BUFFER, format, buffer)
		GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, 0)
		return by
	}

	/** The quad buffer [quads] quads big (what's in it kept), and the shading beside them. */
	private fun grow(quads: Int) {
		quadBuffer = grown(quadBuffer, capacity * 8L, quads * 8L)
		shadeBuffer = grown(shadeBuffer, capacity * 4L, quads * 4L)
		quadTexture = seen(quadTexture, quadBuffer, GL30.GL_RG32UI)
		shadeTexture = seen(shadeTexture, shadeBuffer, GL30.GL_R32UI)
		val oldBlocks = capacity / BLOCK
		val newBlocks = quads / BLOCK
		// (The new room free, joined to a free run at the old end.)
		val last = free.lastEntry()
		if (last != null && last.key + last.value == oldBlocks) free[last.key] = last.value + newBlocks - oldBlocks
		else free[oldBlocks] = newBlocks - oldBlocks
		capacity = quads
		owners.ensure(newBlocks)
		CreateAstronautics.LOGGER.debug("Voxel LOD: room for {} quads", quads)
	}

	override fun close() {
		RenderSystem.assertOnRenderThread()
		GL15.glDeleteBuffers(intArrayOf(quadBuffer, shadeBuffer, lieBuffer, indexBuffer))
		GL11.glDeleteTextures(intArrayOf(quadTexture, shadeTexture, lieTexture, maskTexture))
		listOf(owners, sections, meshes, colours, numbers, ships).forEach { it.close() }
		if (::models.isInitialized) models.close()
		GL30.glDeleteVertexArrays(vao)
		GL20.glDeleteProgram(opaqueProgram.id)
		GL20.glDeleteProgram(translucentProgram.id)
	}

	companion object {
		/** Quads a block (Voxy's 128: 1 KB). */
		const val BLOCK = 128

		/** The most the quad buffer's let grow to (bytes). */
		const val MAX_BYTES = 768L shl 20

		/** How big a section's ground's lie is (bytes). */
		private const val LIE_BYTES = LodMesher.LIE * LodMesher.LIE * 4L

		/** The first texture unit ours are bound to (past those the game uses). */
		private const val UNIT = 8
		private val NO_SKY = FloatArray(4)

		/** Our shader's samplers, bound from [UNIT] on. */
		private val SAMPLERS = listOf("Quads", "Owners", "Sections", "Colours", "Models", "Lut", "Shades", "Atlas", "Lightmap", "ChunkMask", "SkyTable", "Lies", "Ships")

		/** Those of our units that have plain textures, and all of them (a pack's own go elsewhere). */
		private val PLAIN = UNIT + 8..UNIT + 10
		val UNITS: IntRange = UNIT..UNIT + SAMPLERS.size

		/** Whether this GL has multi-draws counted on the GPU in its core (4.6), not only by the ARB's extension. */
		private val core46: Boolean get() = GL.getCapabilities().OpenGL46

		/**
		 * Whether the LOD can be chosen and drawn on the GPU here: compute shaders (GL 4.3) and multi-draws counted on the
		 * GPU (GL 4.6, or the ARB's extension); not if `-Dastronautics.lod.cpu=true` asks for the CPU's way.
		 */
		val gpuDriven: Boolean by lazy {
			val caps = GL.getCapabilities()
			!System.getProperty("astronautics.lod.cpu").toBoolean() && caps.OpenGL43 && (caps.OpenGL46 || caps.GL_ARB_indirect_parameters)
		}

		/** One of our shaders' source, each of [defines] defined in it (after the version's line, which has to be the first), and [more] put before the rest. */
		fun source(name: String, vararg defines: String, more: String = ""): String {
			val resources = Minecraft.getInstance().resourceManager
			fun text(name: String) = resources.getResourceOrThrow(CreateAstronautics.id("shaders/lod/$name")).open().use { String(it.readAllBytes()) }
			return text(name).let { s -> s.substringBefore('\n') + "\n" + defines.joinToString("") { "#define $it\n" } + more +
				(if (name in ON_GLOBE) text("globe.glsl") else "") + s.substringAfter('\n') }
		}

		/** A program of our shaders (assets/astronautics/shaders/lod/), by stage, each of [defines] defined in them. */
		private val ON_GLOBE = setOf("voxels.vsh", "traverse.comp")

		fun compileProgram(stages: Map<Int, String>, vararg defines: String): Int {
			val shaders = stages.map { (type, name) ->
				val s = GL20.glCreateShader(type)
				GL20.glShaderSource(s, source(name, *defines))
				GL20.glCompileShader(s)
				if (GL20.glGetShaderi(s, GL20.GL_COMPILE_STATUS) == 0) error("voxel LOD shader $name: ${GL20.glGetShaderInfoLog(s)}")
				s
			}
			val p = GL20.glCreateProgram()
			shaders.forEach { GL20.glAttachShader(p, it) }
			if (GL20.GL_FRAGMENT_SHADER in stages) GL30.glBindFragDataLocation(p, 0, "fragColor")
			GL20.glLinkProgram(p)
			if (GL20.glGetProgrami(p, GL20.GL_LINK_STATUS) == 0) error("voxel LOD shader ${stages.values}: ${GL20.glGetProgramInfoLog(p)}")
			shaders.forEach { GL20.glDeleteShader(it) }
			return p
		}
	}
}
