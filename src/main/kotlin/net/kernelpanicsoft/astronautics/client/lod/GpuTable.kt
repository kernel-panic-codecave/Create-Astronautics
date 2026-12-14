package net.kernelpanicsoft.astronautics.client.lod

import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL15
import org.lwjgl.opengl.GL31
import org.lwjgl.system.MemoryUtil

/**
 * A table of ints on the GPU, [stride] a row, grown as rows are wanted (the buffer made again bigger, all of it sent),
 * else only what's changed sent ([flush]: the span from the first changed int to the last). Readable as a texture buffer
 * of [format] (if one's given) and, where there are compute shaders, as a storage buffer. Render thread only.
 */
class GpuTable(private val stride: Int, private val format: Int = 0) : AutoCloseable {
	var data = IntArray(stride * 256)
		private set
	val buffer: Int = GL15.glGenBuffers()
	val texture: Int = if (format != 0) GL11.glGenTextures() else 0
	private var gpuSize = 0
	private var low = Int.MAX_VALUE
	private var high = -1

	/** Room for [rows] rows. */
	fun ensure(rows: Int) {
		if (rows * stride <= data.size) return
		var n = data.size
		while (n < rows * stride) n *= 2
		data = data.copyOf(n)
	}

	operator fun set(row: Int, column: Int, value: Int) {
		ensure(row + 1)
		val i = row * stride + column
		data[i] = value
		if (i < low) low = i
		if (i > high) high = i
	}

	operator fun get(row: Int, column: Int): Int = data[row * stride + column]

	/** What's changed onto the GPU (all of it, made bigger, if it's outgrown the buffer). */
	fun flush() {
		if (data.size != gpuSize) {
			GL15.glBindBuffer(GL31.GL_TEXTURE_BUFFER, buffer)
			GL15.glBufferData(GL31.GL_TEXTURE_BUFFER, data, GL15.GL_DYNAMIC_DRAW)
			GL15.glBindBuffer(GL31.GL_TEXTURE_BUFFER, 0)
			if (texture != 0) {
				GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, texture)
				GL31.glTexBuffer(GL31.GL_TEXTURE_BUFFER, format, buffer)
				GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, 0)
			}
			gpuSize = data.size
		} else if (high >= low) {
			val part = MemoryUtil.memAllocInt(high - low + 1).put(data, low, high - low + 1).flip()
			GL15.glBindBuffer(GL31.GL_TEXTURE_BUFFER, buffer)
			GL15.glBufferSubData(GL31.GL_TEXTURE_BUFFER, low * 4L, part)
			GL15.glBindBuffer(GL31.GL_TEXTURE_BUFFER, 0)
			MemoryUtil.memFree(part)
		}
		low = Int.MAX_VALUE
		high = -1
	}

	override fun close() {
		GL15.glDeleteBuffers(buffer)
		if (texture != 0) GL11.glDeleteTextures(texture)
	}
}
