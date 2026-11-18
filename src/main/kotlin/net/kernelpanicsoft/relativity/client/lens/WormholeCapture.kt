package net.kernelpanicsoft.relativity.client.lens

import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.systems.RenderSystem
import foundry.veil.api.client.render.VeilLevelPerspectiveRenderer
import foundry.veil.api.client.render.framebuffer.AdvancedFbo
import net.kernelpanicsoft.relativity.spacetime.FieldSource
import net.kernelpanicsoft.relativity.spacetime.SpacetimeField
import net.minecraft.client.Minecraft
import net.neoforged.neoforge.client.event.RenderFrameEvent
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3d
import org.joml.Vector3f
import org.lwjgl.opengl.GL30

/**
 * The far side of a wormhole, rendered: the level drawn again (Veil's perspective render, the level's own renderer) from
 * where the camera's view through the near mouth carries over to, and lensed there (VertexLens sets the lens up for this
 * camera while it draws: what's bent round the far mouth is bent here too). The post pass (black_hole_lens.fsh) fills
 * each pixel whose light goes into a throat from it, at where that light comes out of the twin and which way ([matrix]).
 *
 * The mouths' map is a translation (Wormholes: in at one, out of the twin's opposite side going on the same way), so the
 * camera P is carried to P′ = P + (B − A), turned and framed as it is; its near plane just short of the twin's throat (what
 * lies between P′ and the twin isn't seen through the mouth). The nearest mouth in view only; a mouth seen inside this
 * render shows dark (a recursion depth of 1).
 */
object WormholeCapture {
	/** Of the window's size, the render's. */
	private const val SCALE = 0.5

	/** The render's render distance at most (chunks). */
	private const val MAX_CHUNKS = 8

	/** Whether to render through wormholes (off: Immersive Portals draws what's across a mouth, WormholePortal). */
	@JvmField
	var enabled = false

	private var fbo: AdvancedFbo? = null

	/** The render's colour and depth (0 none), and its matrix: the level camera's view space in, its clip space out. */
	var texture = 0
		private set
	var depth = 0
		private set
	val matrix = Matrix4f()

	/** Whether this frame's is drawn. */
	var ready = false
		private set

	/** While it's drawing: its camera (world), for VertexLens to set the lens up from. */
	@JvmField
	var rendering = false
	val eye = Vector3d()
	val orientation = Quaternionf()

	private fun ensure(width: Int, height: Int): AdvancedFbo {
		fbo?.let { if (it.width == width && it.height == height) return it else it.free() }
		val made = AdvancedFbo.withSize(width, height).addColorTextureBuffer().setDepthTextureBuffer().setDebugLabel("Wormhole far side").build(true)
		made.getColorTextureAttachment(0).setFilter(true, false)
		fbo = made
		return made
	}

	/** Before each frame: the nearest mouth in view's far side, rendered. */
	fun onRenderFrame(event: RenderFrameEvent.Pre) {
		ready = false
		val minecraft = Minecraft.getInstance()
		val level = minecraft.level ?: return
		if (!enabled || minecraft.player == null || minecraft.gameMode == null) return
		if (VeilLevelPerspectiveRenderer.isRenderingPerspective()) return
		RenderSystem.assertOnRenderThread()
		val camera = minecraft.gameRenderer.mainCamera
		val p = Vector3d(camera.position.x, camera.position.y, camera.position.z)
		val look = Vector3d(camera.lookVector.x().toDouble(), camera.lookVector.y().toDouble(), camera.lookVector.z().toDouble())
		val reach = minecraft.gameRenderer.renderDistance.toDouble()
		// (Not a mouth into another level: its far side is that level's, not this one's.)
		val mouth = SpacetimeField.sources(level).filterIsInstance<FieldSource.WormholeMouth>()
			.filter { it.twinLevel == null }
			.filter { val to = Vector3d(it.center).sub(p); to.length() < reach && to.dot(look) > -it.throat }
			.minByOrNull { it.center.distance(p) } ?: return
		if (mouth.center.distance(p) <= mouth.throat * 1.05) return
		val shift = Vector3d(mouth.twin).sub(mouth.center)
		eye.set(p).add(shift)
		orientation.set(camera.rotation())
		// The main camera's framing (last frame's projection: its field of view and aspect), its near plane just short of
		// the twin's throat along the way it looks.
		val main = VertexLens.lastProjection
		val fov = 2f * kotlin.math.atan(1f / main.m11())
		val aspect = main.m11() / main.m00()
		val ahead = Vector3d(mouth.twin).sub(eye).dot(look) - 1.1 * mouth.throat
		val near = maxOf(ahead, 0.05).toFloat()
		val projection = Matrix4f().perspective(fov, aspect, near, maxOf(MAX_CHUNKS * 32f, 64f))
		val worldToView = Quaternionf(orientation).conjugate()
		val viewMatrix = Matrix4f().rotation(worldToView)
		// (Veil turns its model-view by the orientation (camera to world) after: this undoes that into the view, as
		// SceneCapture's faces.)
		val modelView = Matrix4f(viewMatrix).rotate(Quaternionf(orientation).conjugate())
		val window = minecraft.window
		val target = ensure(maxOf((window.width * SCALE).toInt(), 16), maxOf((window.height * SCALE).toInt(), 16))
		rendering = true
		val rendered = try {
			VeilLevelPerspectiveRenderer.render(
				target, modelView, projection, Vector3d(eye), Quaternionf(orientation),
				minOf(minecraft.options.effectiveRenderDistance, MAX_CHUNKS).toFloat(), minecraft.timer, false,
			)
		} finally {
			rendering = false
		}
		if (rendered.id != target.id) {
			GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, rendered.id)
			GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, target.id)
			GL30.glBlitFramebuffer(0, 0, target.width, target.height, 0, 0, target.width, target.height, org.lwjgl.opengl.GL11.GL_COLOR_BUFFER_BIT or org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, org.lwjgl.opengl.GL11.GL_NEAREST)
		}
		GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0)
		minecraft.mainRenderTarget.bindWrite(true)
		texture = target.getColorTextureAttachment(0).id
		depth = target.depthTextureAttachment?.id ?: 0
		// The level camera's view space to this render's clip space: the same turn, the camera moved by the shift (B − A):
		// v′ = v − R (B − A).
		val turned = Vector3f(shift.x.toFloat(), shift.y.toFloat(), shift.z.toFloat()).rotate(worldToView)
		matrix.set(projection).translate(-turned.x, -turned.y, -turned.z)
		ready = true
	}
}
