package net.kernelpanicsoft.relativity.client.ponder

import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.BufferUploader
import net.kernelpanicsoft.relativity.CreateRelativity
import net.kernelpanicsoft.relativity.client.lens.VertexLens
import net.minecraft.client.Minecraft
import net.minecraft.resources.ResourceLocation
import org.joml.Matrix4f
import org.joml.Vector3f
import org.joml.Vector4f
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL20
import org.lwjgl.opengl.GL30

/**
 * A lensed Ponder scene's shadow (PonderLens): black wherever the light seen there is captured, decided per pixel as the
 * level's post pass decides it (relativityEscapes: each pixel's own light, never the light table), at the nearest hole's
 * depth, so what's in front of the hole stays in front. The level's post pass draws the level's; a GUI scene has none.
 */
object PonderShadow {
	private var program = 0
	private var failed = false
	private var vao = 0

	private const val VERTEX = """#version 430 core
void main() {
    vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
    gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
}
"""

	private const val FRAGMENT = """
uniform mat4 RelativityInverseProjection;
uniform vec4 RelativityViewport;
uniform float RelativityShadowDepth;
out vec4 relativityColour;
void main() {
    vec2 ndc = (gl_FragCoord.xy - RelativityViewport.xy) / RelativityViewport.zw * 2.0 - 1.0;
    vec4 v = RelativityInverseProjection * vec4(ndc, 1.0, 1.0);
    vec3 d = normalize(v.xyz / v.w);
    // (As the level's post pass decides it, black_hole_lens.fsh: the pixel's own light.)
    vec3 escape;
    if (relativityEscapes(d, escape)) discard;
    relativityColour = vec4(0.0, 0.0, 0.0, 1.0);
    gl_FragDepth = RelativityShadowDepth;
}
"""

	/** Draws the shadow for [projection], the holes' centres [holes] in view space (blocks). */
	fun draw(projection: Matrix4f, holes: List<Vector3f>) {
		if (holes.isEmpty() || !ensure()) return
		val nearest = holes.minBy { it.lengthSquared() }
		val clip = projection.transform(Vector4f(nearest, 1f))
		val depth = (0.5f * (clip.z / clip.w) + 0.5f).coerceIn(0f, 1f)
		val viewport = IntArray(4)
		GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport)
		RenderSystem.enableDepthTest()
		RenderSystem.depthFunc(GL11.GL_LEQUAL)
		RenderSystem.disableBlend()
		RenderSystem.colorMask(true, true, true, true)
		GlStateManager._glUseProgram(program)
		GL20.glUniformMatrix4fv(GL20.glGetUniformLocation(program, "RelativityInverseProjection"), false, Matrix4f(projection).invert().get(FloatArray(16)))
		GL20.glUniform4f(GL20.glGetUniformLocation(program, "RelativityViewport"), viewport[0].toFloat(), viewport[1].toFloat(), viewport[2].toFloat(), viewport[3].toFloat())
		GL20.glUniform1f(GL20.glGetUniformLocation(program, "RelativityShadowDepth"), depth)
		GlStateManager._glBindVertexArray(vao)
		GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3)
		GlStateManager._glBindVertexArray(0)
		GlStateManager._glUseProgram(0)
		BufferUploader.invalidate()
		RenderSystem.depthFunc(GL11.GL_LEQUAL)
	}

	private fun ensure(): Boolean {
		if (program != 0) return true
		if (failed) return false
		failed = true
		val resources = Minecraft.getInstance().resourceManager
		val core = resources.getResource(ResourceLocation.fromNamespaceAndPath(CreateRelativity.MOD_ID, "pinwheel/shaders/include/vertex_lens_core.glsl"))
			.orElse(null)?.open()?.use { String(it.readAllBytes(), Charsets.UTF_8) } ?: return false
		val fields = net.kernelpanicsoft.relativity.client.lens.field.LensFields.include
		val vertex = compile(GL20.GL_VERTEX_SHADER, VERTEX) ?: return false
		val fragment = compile(GL20.GL_FRAGMENT_SHADER, "#version 430 core\n$core\n$fields\n$FRAGMENT") ?: return false
		val id = GL20.glCreateProgram()
		GL20.glAttachShader(id, vertex)
		GL20.glAttachShader(id, fragment)
		GL20.glLinkProgram(id)
		GL20.glDeleteShader(vertex)
		GL20.glDeleteShader(fragment)
		if (GL20.glGetProgrami(id, GL20.GL_LINK_STATUS) != GL11.GL_TRUE) {
			CreateRelativity.LOGGER.error("Ponder shadow link: {}", GL20.glGetProgramInfoLog(id))
			GL20.glDeleteProgram(id)
			return false
		}
		VertexLens.linkProgram(id)
		vao = GL30.glGenVertexArrays()
		program = id
		failed = false
		return true
	}

	private fun compile(type: Int, source: String): Int? {
		val shader = GL20.glCreateShader(type)
		GL20.glShaderSource(shader, source)
		GL20.glCompileShader(shader)
		if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) != GL11.GL_TRUE) {
			CreateRelativity.LOGGER.error("Ponder shadow shader: {}", GL20.glGetShaderInfoLog(shader))
			GL20.glDeleteShader(shader)
			return null
		}
		return shader
	}
}
