package net.kernelpanicsoft.relativity.client.lens.field

import net.kernelpanicsoft.relativity.CreateRelativity
import net.kernelpanicsoft.relativity.client.lens.TableInputs
import net.kernelpanicsoft.relativity.spacetime.CompiledFieldTypes
import net.kernelpanicsoft.relativity.physics.compile.FieldGlsl
import net.kernelpanicsoft.relativity.physics.field.SourceInstance
import net.minecraft.client.Minecraft
import org.lwjgl.opengl.GL15
import org.lwjgl.opengl.GL30
import org.lwjgl.opengl.GL43
import org.lwjgl.system.MemoryUtil
import space.kscience.kmath.memory.asMemory
import net.kernelpanicsoft.relativity.spacetime.RelativityRegistries

/**
 * The field on the GPU, generated from the registered field types (RelativityRegistries.FIELD_TYPES, from any mod):
 * one include ([include]: every kind's metric compiled to GLSL, relativityFieldH and relativityFieldCaptured, FieldGlsl)
 * and the sources in a storage buffer at binding [BINDING] ([upload]). Nothing per kind is written by hand.
 */
object GeneratedFields {
	/** The sources' storage buffer's binding (7 is the tessellation stage's tally). */
	const val BINDING = 6

	/** The registered kinds, compiled, in id order (settled the first time they're needed: registries are frozen). */
	val glsl: FieldGlsl by lazy { FieldGlsl(CompiledFieldTypes.all().map { it.second }, binding = BINDING) }

	/** The include: the sources' buffer, every kind's functions, the field's H and capture. */
	val include: String get() = glsl.include

	/** The include and the light's march through it (lens_fields/march.glsl): Veil's `create_relativity:generated_fields`. */
	val includeWithMarch: String by lazy {
		val march = Minecraft.getInstance().resourceManager
			.getResource(CreateRelativity.id("lens_fields/march.glsl")).orElse(null)
			?.open()?.use { String(it.readAllBytes(), Charsets.UTF_8) } ?: ""
		"$include\n$march"
	}

	private var buffer = 0

	/** The sources' packed contents' hash as last uploaded (the light table is rebuilt when it changes). */
	var hash = 0
		private set

	/**
	 * [sources] (in the shaders' frame: view space for the lens) into the buffer, bound at [BINDING]: written in place
	 * into native memory as the GPU reads it (FieldGlsl.packInto, KMath's Memory over the buffer), no copy between.
	 */
	fun upload(sources: List<SourceInstance>) {
		val bytes = glsl.packedBytes(sources)
		val data = MemoryUtil.memAlloc(bytes)
		try {
			glsl.packInto(sources, data.asMemory())
			hash = data.hashCode()
			TableInputs.put("generated", data.asFloatBuffer(), bytes / 4)
			if (buffer == 0) buffer = GL15.glGenBuffers()
			GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, buffer)
			GL15.glBufferData(GL43.GL_SHADER_STORAGE_BUFFER, data, GL15.GL_DYNAMIC_DRAW)
			GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, 0)
			GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, BINDING, buffer)
		} finally {
			MemoryUtil.memFree(data)
		}
	}
}
