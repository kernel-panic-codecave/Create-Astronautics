package net.kernelpanicsoft.relativity.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.relativity.CreateRelativity
import net.kernelpanicsoft.relativity.client.lens.field.GeneratedFields
import net.kernelpanicsoft.relativity.spacetime.CompiledFieldTypes
import net.kernelpanicsoft.relativity.physics.compile.FieldSet
import net.kernelpanicsoft.relativity.physics.field.CompactWarpBubble
import net.kernelpanicsoft.relativity.physics.field.KerrHole
import net.kernelpanicsoft.relativity.physics.field.KrasnikovSegment
import net.kernelpanicsoft.relativity.physics.field.SourceInstance
import net.kernelpanicsoft.relativity.physics.field.WarpBubble
import net.kernelpanicsoft.relativity.physics.field.WarpTubeSegment
import net.kernelpanicsoft.relativity.physics.field.WeakMass
import net.kernelpanicsoft.relativity.physics.field.WormholeMouth
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL20
import org.lwjgl.opengl.GL30
import org.lwjgl.system.MemoryStack
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * The field's generated GLSL (GeneratedFields: every registered kind's metric compiled) on the real driver, against
 * the CPU's FieldSet with the same sources: H, its gradients and the capture surfaces agree to float precision.
 */
@Suppress("unused")
class FieldShaderClientTest {
	/** Sources of every built-in kind, and a bent two-segment tube (a union group). */
	private fun sources(): List<SourceInstance> {
		fun unit(v: DoubleArray) = sqrt(v.sumOf { it * it }).let { l -> DoubleArray(3) { v[it] / l } }
		val a = doubleArrayOf(-20.0, -6.0, 0.0)
		val b = doubleArrayOf(-10.0, -6.0, 0.0)
		val c = doubleArrayOf(-4.0, 2.0, 0.0)
		val ab = DoubleArray(3) { b[it] - a[it] }
		val bc = DoubleArray(3) { c[it] - b[it] }
		val t1 = unit(ab)
		val t2 = unit(bc)
		val joint = unit(DoubleArray(3) { t1[it] + t2[it] })
		val scaled = doubleArrayOf(0.25, 0.0, 0.0, 0.0, 0.4, 0.0, 0.0, 0.0, 1.0 / 3.0)
		return listOf(
			SourceInstance(KerrHole, doubleArrayOf(0.0, 0.0, 0.0), doubleArrayOf(1.0, 0.0, 0.6, 0.3)),
			SourceInstance(WeakMass, doubleArrayOf(8.0, 3.0, -2.0), doubleArrayOf(0.4, 0.8)),
			SourceInstance(WormholeMouth, doubleArrayOf(-6.0, 9.0, 4.0), doubleArrayOf(2.0, 0.3)),
			SourceInstance(WarpTubeSegment, a, ab + t1 + t2 + DoubleArray(3) + joint + doubleArrayOf(2.0, 4.0, 2.5), group = 1),
			SourceInstance(WarpTubeSegment, b, bc + t1 + t2 + joint + DoubleArray(3) + doubleArrayOf(2.0, 4.0, 2.5), group = 1),
			SourceInstance(KrasnikovSegment, doubleArrayOf(12.0, -10.0, -8.0), doubleArrayOf(0.0, 0.0, 14.0, 0.0, 0.0, 1.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 1.5, 5.0, 0.3, 0.7), group = 2),
			SourceInstance(WarpBubble, doubleArrayOf(14.0, 10.0, 6.0), scaled + doubleArrayOf(0.6, 0.0, 0.8, 1.5, 8.0)),
			SourceInstance(CompactWarpBubble, doubleArrayOf(-14.0, 12.0, -6.0), scaled + doubleArrayOf(0.0, 1.0, 0.0, 1.2, 0.6)),
		)
	}

	@ClientGameTest
	fun ClientGameTestContext.generatedFieldsMatchCpu() {
		if (!ClientTestInput.selected("generatedFieldsMatchCpu")) return
		val sources = sources()
		val random = java.util.Random(11)
		val points = List(1000) { doubleArrayOf((random.nextDouble() * 2 - 1) * 24.0, (random.nextDouble() * 2 - 1) * 16.0, (random.nextDouble() * 2 - 1) * 14.0) }
		val momenta = List(points.size) {
			val v = doubleArrayOf(random.nextGaussian(), random.nextGaussian(), random.nextGaussian())
			val n = sqrt(v.sumOf { it * it })
			DoubleArray(3) { v[it] / n }
		}
		val failures = ArrayList<String>()
		// Each kind alone (its sources only), then all together: where they disagree, which kind.
		val groups = sources.groupBy { it.type }.values.map { it } + listOf(sources)
		for (group in groups) {
			val label = if (group.size == sources.size) "all" else group.first().type.id
			val set = FieldSet(FieldSet.ordered(group, CompiledFieldTypes.all().map { it.second.type }), CompiledFieldTypes::of)
			val gpu = atLength { _ -> run(group, points, momenta) }
			if (gpu == null) { failures += "the generated include didn't compile (see the log)"; break }
			var worstH = 0.0
			var worstGradient = 0.0
			var captureMismatches = 0
			var nan = 0
			val out = DoubleArray(7)
			for (i in points.indices) {
				val captured = set.captured(points[i])
				if (captured != (gpu[8 * i + 7] > 0.5f)) captureMismatches++
				if (captured) continue
				if ((0..6).any { gpu[8 * i + it].isNaN() }) { nan++; continue }
				set.evaluate(points[i], momenta[i], out)
				val scale = max(1.0, abs(out[0]))
				worstH = max(worstH, abs(gpu[8 * i] - out[0]) / scale)
				for (k in 1..6) worstGradient = max(worstGradient, abs(gpu[8 * i + k] - out[k]) / max(1.0, abs(out[k])))
			}
			CreateRelativity.LOGGER.info("Generated fields vs CPU, {}: H off by {} (relative), gradients by {}, NaN at {}, capture disagrees at {} of {} points",
				label, worstH, worstGradient, nan, captureMismatches, points.size)
			if (worstH > 1e-3 || worstGradient > 1e-3 || nan > 0) failures += "$label: the GPU's field differs from the CPU's: H by $worstH, gradients by $worstGradient, NaN at $nan"
			if (captureMismatches > 0) failures += "$label: capture disagrees at $captureMismatches points"
		}
		assertTrue(failures.isEmpty()) { failures.joinToString("; ") }
	}

	/** The GPU's H, gradients and capture at each point (8 floats a point), or null if the program didn't build. */
	private fun run(sources: List<SourceInstance>, points: List<DoubleArray>, momenta: List<DoubleArray>): FloatArray? {
		val body = """
			uniform sampler2D Points; // row 0: positions, row 1: momenta
			out vec4 Result;
			void main() {
			    ivec2 at = ivec2(gl_FragCoord.xy);
			    int i = at.x / 2;
			    vec3 x = texelFetch(Points, ivec2(i, 0), 0).xyz;
			    vec3 p = texelFetch(Points, ivec2(i, 1), 0).xyz;
			    vec3 gx;
			    vec3 gp;
			    float h = relativityFieldH(x, p, gx, gp);
			    if (at.x % 2 == 0) Result = vec4(h, gx);
			    else Result = vec4(gp, relativityFieldCaptured(x) ? 1.0 : 0.0);
			}
		""".trimIndent()
		fun compile(type: Int, source: String): Int? {
			val shader = GL20.glCreateShader(type)
			GL20.glShaderSource(shader, source)
			GL20.glCompileShader(shader)
			if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) != GL11.GL_TRUE) {
				CreateRelativity.LOGGER.error("Generated fields: {}", GL20.glGetShaderInfoLog(shader))
				return null
			}
			return shader
		}
		val vertex = compile(GL20.GL_VERTEX_SHADER, "#version 430 core\nvoid main() { vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2)); gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0); }") ?: return null
		val fragment = compile(GL20.GL_FRAGMENT_SHADER, "#version 430 core\n${GeneratedFields.include}\n$body") ?: return null
		val program = GL20.glCreateProgram()
		GL20.glAttachShader(program, vertex)
		GL20.glAttachShader(program, fragment)
		GL20.glLinkProgram(program)
		if (GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) != GL11.GL_TRUE) {
			CreateRelativity.LOGGER.error("Generated fields link: {}", GL20.glGetProgramInfoLog(program))
			return null
		}
		GeneratedFields.upload(sources)
		val n = points.size
		val input = GL11.glGenTextures()
		val output = GL11.glGenTextures()
		val framebuffer = GL30.glGenFramebuffers()
		val vao = GL30.glGenVertexArrays()
		val result = FloatArray(8 * n)
		MemoryStack.stackPush().use { stack ->
			val data = stack.mallocFloat(n * 4 * 2)
			for (p in points) data.put(p[0].toFloat()).put(p[1].toFloat()).put(p[2].toFloat()).put(0f)
			for (p in momenta) data.put(p[0].toFloat()).put(p[1].toFloat()).put(p[2].toFloat()).put(0f)
			data.flip()
			// (Minecraft's own uploads leave row lengths and skips set: plain rows here.)
			for (name in intArrayOf(GL11.GL_UNPACK_ROW_LENGTH, GL11.GL_UNPACK_SKIP_ROWS, GL11.GL_UNPACK_SKIP_PIXELS, GL11.GL_PACK_ROW_LENGTH, GL11.GL_PACK_SKIP_ROWS, GL11.GL_PACK_SKIP_PIXELS)) {
				com.mojang.blaze3d.platform.GlStateManager._pixelStore(name, 0)
			}
			com.mojang.blaze3d.platform.GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, 4)
			com.mojang.blaze3d.platform.GlStateManager._pixelStore(GL11.GL_PACK_ALIGNMENT, 4)
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, input)
			GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA32F, n, 2, 0, GL11.GL_RGBA, GL11.GL_FLOAT, data)
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST)
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST)
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, output)
			GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA32F, 2 * n, 1, 0, GL11.GL_RGBA, GL11.GL_FLOAT, null as java.nio.FloatBuffer?)
			val previousFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING)
			val viewport = stack.mallocInt(4)
			GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport)
			val previousProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)
			GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer)
			GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, output, 0)
			GL11.glViewport(0, 0, 2 * n, 1)
			// (Whatever's drawn last, a screen's scissor and culling among it: off for this draw, back after.)
			val scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST)
			val cull = GL11.glIsEnabled(GL11.GL_CULL_FACE)
			com.mojang.blaze3d.platform.GlStateManager._disableScissorTest()
			com.mojang.blaze3d.platform.GlStateManager._disableCull()
			com.mojang.blaze3d.platform.GlStateManager._disableBlend()
			com.mojang.blaze3d.platform.GlStateManager._disableDepthTest()
			com.mojang.blaze3d.platform.GlStateManager._colorMask(true, true, true, true)
			GL20.glUseProgram(program)
			org.lwjgl.opengl.GL13.glActiveTexture(org.lwjgl.opengl.GL13.GL_TEXTURE0)
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, input)
			GL20.glUniform1i(GL20.glGetUniformLocation(program, "Points"), 0)
			GL30.glBindVertexArray(vao)
			GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3)
			val out = stack.mallocFloat(8 * n)
			GL11.glReadPixels(0, 0, 2 * n, 1, GL11.GL_RGBA, GL11.GL_FLOAT, out)
			out.get(result)
			GL30.glBindVertexArray(0)
			if (scissor) com.mojang.blaze3d.platform.GlStateManager._enableScissorTest()
			if (cull) com.mojang.blaze3d.platform.GlStateManager._enableCull()
			GL20.glUseProgram(previousProgram)
			GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, previousFramebuffer)
			GL11.glViewport(viewport[0], viewport[1], viewport[2], viewport[3])
		}
		GL11.glDeleteTextures(input)
		GL11.glDeleteTextures(output)
		GL30.glDeleteFramebuffers(framebuffer)
		GL30.glDeleteVertexArrays(vao)
		GL20.glDeleteProgram(program)
		return result
	}
}
