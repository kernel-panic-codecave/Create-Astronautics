package net.kernelpanicsoft.astronautics.client.pack

import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexFormat
import com.mojang.blaze3d.systems.RenderSystem
import net.kernelpanicsoft.astronautics.client.space.SurfaceSky
import net.minecraft.client.renderer.GameRenderer
import net.minecraft.client.renderer.ShaderInstance
import org.joml.Matrix4f
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL13
import org.lwjgl.opengl.GL20
import org.lwjgl.opengl.GL41

/**
 * Our clouds drawn by a shader pack's own program for the game's, patched to follow ours ([PackPatches]), so they're in its
 * light. What that has of ours is given it here, past the game's own shaders, which know nothing of it.
 */
class PackClouds private constructor(val shader: ShaderInstance) {
	private val program = shader.id

	private fun at(name: String): Int = GL20.glGetUniformLocation(program, name)

	fun set(name: String, vararg values: Float) = GL41.glProgramUniform4fv(program, at(name), values)

	fun set(name: String, matrix: Matrix4f) = GL41.glProgramUniformMatrix4fv(program, at(name), false, matrix.get(FloatArray(16)))

	/** [draw] with [textures] given it by name, and told they're ours; the game's own (another level's) after as before. */
	fun with(textures: Map<String, Int>, modelView: Matrix4f, projection: Matrix4f, draw: () -> Unit) {
		val active = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE)
		textures.entries.forEachIndexed { n, (name, texture) ->
			GL13.glActiveTexture(GL13.GL_TEXTURE0 + FIRST + n)
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture)
			GL41.glProgramUniform1i(program, at(name), FIRST + n)
		}
		GL13.glActiveTexture(active)
		val onto = Matrix4f(projection).mul(modelView)
		set("CloudOnto", onto)
		set("CloudBack", Matrix4f(onto).invert())
		GL41.glProgramUniform1f(program, at("CloudOurs"), 1f)
		try {
			draw()
		} finally {
			GL41.glProgramUniform1f(program, at("CloudOurs"), 0f)
		}
	}

	/** All the view, in the form the game's clouds are. */
	fun cube(modelView: Matrix4f, projection: Matrix4f) {
		RenderSystem.setShader { shader }
		val builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL)
		for (axis in 0..2) for (side in listOf(-FAR, FAR)) for ((a, b) in listOf(-FAR to -FAR, FAR to -FAR, FAR to FAR, -FAR to FAR)) when (axis) {
			0 -> builder.addVertex(side, a, b)
			1 -> builder.addVertex(a, side, b)
			else -> builder.addVertex(a, b, side)
		}.setUv(0f, 0f).setColor(1f, 1f, 1f, 1f).setNormal(0f, 1f, 0f)
		SurfaceSky.drawn(builder, modelView, projection)
	}

	companion object {
		/** The first of the texture units they're put in: past any a pack has. */
		private const val FIRST = 24
		private const val FAR = 30f

		/** The pack's, or null if it has none for us. */
		fun now(): PackClouds? = GameRenderer.getRendertypeCloudsShader()?.let(::PackClouds)?.takeIf { it.at("CloudOurs") >= 0 }
	}
}
