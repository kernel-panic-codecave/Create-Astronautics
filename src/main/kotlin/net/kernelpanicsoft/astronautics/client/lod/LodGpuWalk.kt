package net.kernelpanicsoft.astronautics.client.lod

import com.mojang.blaze3d.platform.GlStateManager
import net.minecraft.client.Minecraft
import org.joml.Matrix4f
import org.joml.Vector4f
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import org.lwjgl.opengl.GL15
import org.lwjgl.opengl.GL20
import org.lwjgl.opengl.GL30
import org.lwjgl.opengl.GL31
import org.lwjgl.opengl.GL32
import org.lwjgl.opengl.GL42
import org.lwjgl.opengl.GL43
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import java.nio.IntBuffer

/**
 * The voxel LOD's tree walked and drawn on the GPU (Voxy's design, our own code; GL 4.3 and multi-draws counted on the
 * GPU): each frame, what was drawn last frame drawn first (with this frame's view); a depth pyramid made of what's then
 * drawn (the farthest depth a texel); the tree walked a level a step (a step of traverse.comp a level, each sized by the
 * last's queue), each node tested against the roots' reach, the view and the pyramid, split or drawn by its size on
 * screen; its render list made into draw commands (commands.comp); those newly seen drawn at once; then, asked for on
 * its own ([drawTranslucent]), what's translucent in all of it. Nodes it wants split
 * ([requests]) read back a frame or two later, for the tree to ask for their children.
 */
class LodGpuWalk(private val gpu: LodGpu) : AutoCloseable {
	private val prep = LodGpu.compileProgram(mapOf(GL43.GL_COMPUTE_SHADER to "prep.comp"))
	private val traverse = LodGpu.compileProgram(mapOf(GL43.GL_COMPUTE_SHADER to "traverse.comp"))
	private val commands = LodGpu.compileProgram(mapOf(GL43.GL_COMPUTE_SHADER to "commands.comp"))
	private val hiz = LodGpu.compileProgram(mapOf(GL43.GL_COMPUTE_SHADER to "hiz.comp"))

	private val queueA = storage(QUEUE * 4L)
	private val queueB = storage(QUEUE * 4L)
	private val counters = storage(64L)
	private val renderList = storage(LIST * 4L)
	private val requestBuffer = storage(REQUESTS * 4L)
	private var lastSeen = storage(4L)
	private var lastSeenRoom = 1
	private val commandBuffer = storage(COMMANDS * 20L)
	private val freshBuffer = storage(FRESH * 20L)
	private val clearBuffer = storage(LIST * 20L)
	private var visible = storage(4L)
	private var visibleRoom = 1

	/** Read-backs, two in turn: each the counters then the requests, and the fence they're waited on by. */
	private val readBack = IntArray(2) { storage(64L + REQUESTS * 4L) }
	private val fences = LongArray(2)
	private var turn = 0

	private var hizTexture = 0
	private var hizWidth = 0
	private var hizHeight = 0
	private var hizLevels = 0
	private val uniforms = HashMap<Pair<Int, String>, Int>()

	/** Whether there are commands from last frame to draw first. */
	private var drewBefore = false

	/** Sections in the last render list read back (for tests). */
	var listed = 0
		private set

	/**
	 * A frame: [nodes] (the tree's, eight ints a node), [roots] (their nodes' ids), [frame] its number; [view] where from;
	 * [focal], [split], [reach] as the CPU's walk's. Nodes wanting their children split, read back from a frame or two
	 * ago, to [requested].
	 */
	fun frame(nodes: GpuTable, nodeCount: Int, roots: GpuTable, rootCount: Int, frame: Long, view: LodGpu.View, focal: Float,
			split: Float, splitMade: Float, standIn: Float, reach: Float, steps: Int, requested: (Int) -> Unit) {
		readRequests(requested)
		nodes.flush(); roots.flush()
		gpu.flush()
		if (lastSeenRoom < nodeCount) { lastSeen = regrow(lastSeen, nodeCount * 2L * 4); lastSeenRoom = nodeCount * 2 }
		if (visibleRoom < gpu.slotCount) { visible = regrow(visible, gpu.slotCount * 2L * 4); visibleRoom = gpu.slotCount * 2 }

		// (Last frame's choice drawn now, for the depth pyramid.)
		if (drewBefore) { gpu.begin(view); gpu.drawIndirect(commandBuffer, counters, 32L, COMMANDS); gpu.end() }
		if (HIZ) buildHiZ()

		// (The counters emptied, the roots the first queue.)
		MemoryStack.stackPush().use { stack ->
			val zero = stack.callocInt(16)
			zero.put(0, rootCount)
			GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, counters)
			GL15.glBufferSubData(GL43.GL_SHADER_STORAGE_BUFFER, 0L, zero)
			GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, 0)
		}
		val viewProj = Matrix4f(view.projection).mul(view.modelView)
		GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 0, nodes.buffer)
		GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 3, counters)
		GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 4, renderList)
		GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 5, requestBuffer)
		GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 6, lastSeen)
		GlStateManager._glUseProgram(traverse)
		setCamera(traverse, view)
		GL30.glUniform1ui(u(traverse, "Frame"), frame.toInt())
		MemoryStack.stackPush().use { stack ->
			val m = stack.mallocFloat(16)
			GL20.glUniformMatrix4fv(u(traverse, "ViewProj"), false, viewProj.get(m))
			val planes = stack.mallocFloat(20)
			val v = Vector4f()
			for (p in 0 until 5) { viewProj.frustumPlane(p, v); planes.put(v.x).put(v.y).put(v.z).put(v.w) }
			planes.flip()
			GL20.glUniform4fv(u(traverse, "Planes"), planes)
		}
		GL20.glUniform1f(u(traverse, "Focal"), focal)
		GL20.glUniform1f(u(traverse, "Split"), split)
		GL20.glUniform1f(u(traverse, "SplitMade"), splitMade)
		GL20.glUniform1f(u(traverse, "StandIn"), standIn)
		GL20.glUniform1f(u(traverse, "Reach"), reach)
		GL20.glUniform1f(u(traverse, "Radius"), view.radius)
		view.globe?.set { u(traverse, it) } ?: GL20.glUniform4f(u(traverse, "Globe"), 0f, 0f, 0f, 0f)
		GL20.glUniform1f(u(traverse, "Horizon"), view.round?.horizon?.toFloat() ?: 0f)
		GL20.glUniform1f(u(traverse, "CameraHeight"), (view.cy - view.sea).toFloat())
		GL20.glUniform2f(u(traverse, "Heights"), ((view.round?.bottom ?: 0) - view.cy).toFloat(), ((view.round?.top ?: 0) - view.cy).toFloat())
		GL30.glUniform1ui(u(traverse, "QueueRoom"), QUEUE)
		GL30.glUniform1ui(u(traverse, "ListRoom"), LIST)
		GL30.glUniform1ui(u(traverse, "MaxRequests"), REQUESTS)
		GL20.glUniform2i(u(traverse, "HiZSize"), hizWidth, hizHeight)
		// (No levels: no occlusion test. Off unless -Dastronautics.lod.hiZ=true: as it stands it hides sections that are
		// in view (a band past the loaded chunks, on one side), to be found out.)
		GL20.glUniform1i(u(traverse, "HiZLevels"), if (HIZ) hizLevels else 0)
		GL20.glUniform1i(u(traverse, "HiZ"), HIZ_UNIT)
		GlStateManager._activeTexture(GL20.GL_TEXTURE0 + HIZ_UNIT)
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, hizTexture)
		GlStateManager._activeTexture(GL20.GL_TEXTURE0)
		for (step in 0 until steps) {
			val inSlot = step and 1
			GlStateManager._glUseProgram(prep)
			GL20.glUniform1i(u(prep, "InSlot"), inSlot)
			GL43.glDispatchCompute(1, 1, 1)
			GL42.glMemoryBarrier(GL42.GL_COMMAND_BARRIER_BIT or GL43.GL_SHADER_STORAGE_BARRIER_BIT)
			GlStateManager._glUseProgram(traverse)
			GL20.glUniform1i(u(traverse, "InSlot"), inSlot)
			GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 1, if (step == 0) roots.buffer else if (inSlot == 0) queueA else queueB)
			GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 2, if (inSlot == 0) queueB else queueA)
			GL15.glBindBuffer(GL43.GL_DISPATCH_INDIRECT_BUFFER, counters)
			GL43.glDispatchComputeIndirect(16L)
			GL15.glBindBuffer(GL43.GL_DISPATCH_INDIRECT_BUFFER, 0)
			GL42.glMemoryBarrier(GL43.GL_SHADER_STORAGE_BARRIER_BIT or GL42.GL_COMMAND_BARRIER_BIT)
		}
		GlStateManager._activeTexture(GL20.GL_TEXTURE0 + HIZ_UNIT)
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
		GlStateManager._activeTexture(GL20.GL_TEXTURE0)

		// (The render list made into commands.)
		GlStateManager._glUseProgram(commands)
		GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 5, clearBuffer)
		GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 7, commandBuffer)
		GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 8, freshBuffer)
		GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 9, visible)
		GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 10, gpu.meshes.buffer)
		GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 11, gpu.sections.buffer)
		GL30.glUniform1ui(u(commands, "Frame"), frame.toInt())
		GL20.glUniform3i(u(commands, "CamBlock"), view.bx, view.by, view.bz)
		GL20.glUniform1i(u(commands, "AllSides"), if (view.globe != null) 1 else 0)
		GL30.glUniform1ui(u(commands, "CommandRoom"), COMMANDS)
		GL30.glUniform1ui(u(commands, "FreshRoom"), FRESH)
		GL30.glUniform1ui(u(commands, "ClearRoom"), LIST)
		GL43.glDispatchCompute((LIST + 63) / 64, 1, 1)
		GL42.glMemoryBarrier(GL42.GL_COMMAND_BARRIER_BIT or GL43.GL_SHADER_STORAGE_BARRIER_BIT or GL42.GL_BUFFER_UPDATE_BARRIER_BIT)
		for (b in 0..11) GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, b, 0)
		GlStateManager._glUseProgram(0)

		// (Those newly seen drawn now.)
		gpu.begin(view)
		gpu.drawIndirect(freshBuffer, counters, 36L, FRESH)
		gpu.end()
		drewBefore = true

		// (The counters and requests copied out, to be read once they're there.)
		GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER, counters)
		GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER, readBack[turn])
		GL31.glCopyBufferSubData(GL31.GL_COPY_READ_BUFFER, GL31.GL_COPY_WRITE_BUFFER, 0, 0, 64)
		GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER, requestBuffer)
		GL31.glCopyBufferSubData(GL31.GL_COPY_READ_BUFFER, GL31.GL_COPY_WRITE_BUFFER, 0, 64, REQUESTS * 4L)
		GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER, 0)
		GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER, 0)
		fences[turn] = GL32.glFenceSync(GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
		turn = 1 - turn
	}

	/** The requests of the read-back about to be written again (two frames old: waited for if it must be). */
	private fun readRequests(requested: (Int) -> Unit) {
		val fence = fences[turn]
		if (fence == 0L) return
		GL32.glClientWaitSync(fence, GL32.GL_SYNC_FLUSH_COMMANDS_BIT, 1_000_000_000L)
		GL32.glDeleteSync(fence)
		fences[turn] = 0L
		val data = MemoryUtil.memAllocInt(16 + REQUESTS)
		GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER, readBack[turn])
		GL15.glGetBufferSubData(GL31.GL_COPY_READ_BUFFER, 0L, data)
		GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER, 0)
		listed = data.get(2)
		val n = minOf(data.get(3), REQUESTS)
		for (i in 0 until n) requested(data.get(16 + i))
		MemoryUtil.memFree(data)
	}

	/** What's translucent of this frame's choice drawn for [view], over what's drawn already. */
	fun drawTranslucent(view: LodGpu.View) {
		if (drewBefore) gpu.translucent(view) { gpu.drawIndirect(clearBuffer, counters, 40L, LIST) }
	}

	/**
	 * This frame's opaque choice drawn again for [view] (another view of the same frame, as through a portal: its commands
	 * as the walk left them, nothing walked again).
	 */
	fun redraw(view: LodGpu.View) {
		if (!drewBefore) return
		gpu.begin(view)
		gpu.drawIndirect(commandBuffer, counters, 32L, COMMANDS)
		gpu.end()
	}

	/** The mesh slots in the last frame's render list (read back at once: for tests). */
	fun listedSlots(): IntArray {
		val n = minOf(listed, LIST)
		if (n <= 0) return IntArray(0)
		val data = MemoryUtil.memAllocInt(n)
		GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER, renderList)
		GL15.glGetBufferSubData(GL31.GL_COPY_READ_BUFFER, 0L, data)
		GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER, 0)
		val out = IntArray(n).also { data.get(it) }
		MemoryUtil.memFree(data)
		return out
	}

	/** When each node was last reached (frames), [count] of them (read back at once: seldom). */
	fun lastSeen(count: Int): IntArray {
		val data = MemoryUtil.memAllocInt(minOf(count, lastSeenRoom))
		GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER, lastSeen)
		GL15.glGetBufferSubData(GL31.GL_COPY_READ_BUFFER, 0L, data)
		GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER, 0)
		val out = IntArray(data.remaining()).also { data.get(it) }
		MemoryUtil.memFree(data)
		return out
	}

	/** The depth pyramid made from the depth buffer as it stands (the largest powers of two within the screen). */
	private fun buildHiZ() {
		val target = Minecraft.getInstance().mainRenderTarget
		val w = Integer.highestOneBit(maxOf(1, target.width)); val h = Integer.highestOneBit(maxOf(1, target.height))
		if (w != hizWidth || h != hizHeight) {
			if (hizTexture != 0) GL11.glDeleteTextures(hizTexture)
			hizTexture = GL11.glGenTextures()
			hizWidth = w; hizHeight = h
			hizLevels = 32 - Integer.numberOfLeadingZeros(maxOf(w, h))
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, hizTexture)
			GL42.glTexStorage2D(GL11.GL_TEXTURE_2D, hizLevels, GL30.GL_R32F, w, h)
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST_MIPMAP_NEAREST)
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST)
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
		}
		GlStateManager._glUseProgram(hiz)
		GL20.glUniform1i(u(hiz, "Source"), HIZ_UNIT)
		GlStateManager._activeTexture(GL20.GL_TEXTURE0 + HIZ_UNIT)
		for (level in 0 until hizLevels) {
			val (source, sw, sh, sl) = if (level == 0) listOf(target.depthTextureId, target.width, target.height, 0)
				else listOf(hizTexture, maxOf(1, w shr (level - 1)), maxOf(1, h shr (level - 1)), level - 1)
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, source)
			if (level == 0) {
				// (The depth buffer read as numbers, not compared.)
				GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL14_COMPARE_MODE, GL11.GL_NONE)
			}
			GL20.glUniform1i(u(hiz, "SourceLevel"), sl)
			GL20.glUniform2i(u(hiz, "SourceSize"), sw, sh)
			GL42.glBindImageTexture(0, hizTexture, level, false, 0, GL15.GL_WRITE_ONLY, GL30.GL_R32F)
			val tw = maxOf(1, w shr level); val th = maxOf(1, h shr level)
			GL43.glDispatchCompute((tw + 7) / 8, (th + 7) / 8, 1)
			GL42.glMemoryBarrier(GL42.GL_TEXTURE_FETCH_BARRIER_BIT or GL42.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT)
		}
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
		GlStateManager._activeTexture(GL20.GL_TEXTURE0)
		GlStateManager._bindTexture(0)
		GL42.glBindImageTexture(0, 0, 0, false, 0, GL15.GL_WRITE_ONLY, GL30.GL_R32F)
		GlStateManager._glUseProgram(0)
	}

	private fun setCamera(program: Int, view: LodGpu.View) {
		GL20.glUniform3i(u(program, "CamBlock"), view.bx, view.by, view.bz)
		GL20.glUniform3f(u(program, "CamFrac"), (view.cx - view.bx).toFloat(), (view.cy - view.by).toFloat(), (view.cz - view.bz).toFloat())
	}

	private fun u(program: Int, name: String): Int = uniforms.getOrPut(program to name) { GL20.glGetUniformLocation(program, name) }

	private fun storage(bytes: Long): Int {
		val b = GL15.glGenBuffers()
		GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, b)
		GL15.glBufferData(GL43.GL_SHADER_STORAGE_BUFFER, bytes, GL15.GL_DYNAMIC_DRAW)
		GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, 0)
		return b
	}

	/** [old] let go for a new one [bytes] big (zeroed). */
	private fun regrow(old: Int, bytes: Long): Int {
		GL15.glDeleteBuffers(old)
		val b = storage(bytes)
		GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, b)
		GL43.glClearBufferData(GL43.GL_SHADER_STORAGE_BUFFER, GL30.GL_R32UI, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_INT, null as IntBuffer?)
		GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, 0)
		return b
	}

	override fun close() {
		for (f in fences) if (f != 0L) GL32.glDeleteSync(f)
		GL15.glDeleteBuffers(intArrayOf(queueA, queueB, counters, renderList, requestBuffer, lastSeen, commandBuffer, freshBuffer, clearBuffer, visible) + readBack)
		if (hizTexture != 0) GL11.glDeleteTextures(hizTexture)
		for (p in intArrayOf(prep, traverse, commands, hiz)) GL20.glDeleteProgram(p)
	}

	companion object {
		const val QUEUE = 262_144
		const val LIST = 200_000
		const val REQUESTS = 64
		const val COMMANDS = 400_000
		const val FRESH = 100_000

		/** Whether what's hidden is told by a depth pyramid (not unless asked for: see where it's used). */
		private val HIZ = System.getProperty("astronautics.lod.hiZ").toBoolean()

		/** The texture unit the depth pyramid's read from. */
		private const val HIZ_UNIT = 12

		private const val GL14_COMPARE_MODE = 0x884C
	}
}
