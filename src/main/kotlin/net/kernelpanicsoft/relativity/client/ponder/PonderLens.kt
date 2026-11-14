package net.kernelpanicsoft.relativity.client.ponder

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.VertexSorting
import net.createmod.ponder.foundation.PonderScene
import net.kernelpanicsoft.relativity.client.lens.VertexLens
import net.kernelpanicsoft.relativity.spacetime.BlackHole
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.world.phys.Vec3
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f

/**
 * The lens in Ponder: a scene with a black hole (BlackHoleElement) is drawn through a perspective camera in front of the
 * panel (Ponder's own is orthographic, a camera at infinity, which the lens can't bend for), its view space in blocks,
 * and lensed there (VertexLens.drawLensed) by its holes; then its shadow drawn over it (PonderShadow). The camera is
 * placed so the plate's plane keeps its size on screen.
 */
object PonderLens {
	/** The camera's distance from the panel, in panel heights: the farther, the flatter the perspective. */
	private const val DISTANCE = 2.2f

	/** Whether scenes are lensed (else the holes show as gizmos only). */
	@JvmField
	var enabled = true

	/** The holes being drawn this scene (BlackHoleElement), while one is lensed: the gizmos stay off then. */
	@JvmField
	var lensing = false

	/** The lensed scene's view (its holes' centres in it) and projection, for its shadow at [end]. */
	private var holesInView: List<Vector3f> = emptyList()
	private var projection = Matrix4f()
	private var active = false

	/**
	 * Before Ponder draws [scene] (PonderUIMixin): if it has holes, the camera and lens set up, so what's drawn until [end]
	 * (the scene, its platform's shadow) is lensed.
	 */
	@JvmStatic
	fun begin(scene: PonderScene, graphics: GuiGraphics, width: Int, height: Int) {
		if (active) end()
		val holes = ArrayList<BlackHoleElement>()
		scene.forEachVisible(BlackHoleElement::class.java) { holes += it }
		if (!enabled || holes.isEmpty()) return
		// The scene's own transform (Ponder's pose: GUI pixels from scene blocks), then the camera's: centred on the
		// panel, y up, the plate's plane DISTANCE heights in front, all in blocks (1 / the scene's scale).
		val pose = Matrix4f(graphics.pose().last().pose())
		val scale = pose.getColumn(0, Vector3f()).length()
		val d = DISTANCE * height
		val camera = Matrix4f()
			.scale(1f / scale)
			.translate(-width / 2f, height / 2f, 600f - d)
			.scale(1f, -1f, 1f)
		val total = Matrix4f(camera).mul(pose)
		projection = Matrix4f().setPerspective(2f * kotlin.math.atan(0.5f * height / d), width.toFloat() / height, 0.05f, 400f)
		// The lens's world: scene blocks; its camera where the view's origin lands in them, turned by the view's rotation.
		val eye = Matrix4f(total).invert().transformPosition(Vector3f())
		val rotation = Matrix4f(total).getNormalizedRotation(Quaternionf())
		val sources = holes.map { h -> BlackHole(x = h.centre.x, y = h.centre.y, z = h.centre.z, schwarzschildRadius = h.rs, spin = h.spin) }
		holesInView = holes.map { total.transformPosition(Vector3f(it.centre.x.toFloat(), it.centre.y.toFloat(), it.centre.z.toFloat())) }

		RenderSystem.backupProjectionMatrix()
		RenderSystem.setProjectionMatrix(projection, VertexSorting.DISTANCE_TO_ORIGIN)
		val modelView = RenderSystem.getModelViewStack()
		modelView.pushMatrix()
		modelView.identity()
		modelView.mul(camera)
		RenderSystem.applyModelViewMatrix()
		active = true
		lensing = VertexLens.beginLensed(sources, Vec3(eye.x.toDouble(), eye.y.toDouble(), eye.z.toDouble()), rotation, projection)
	}

	/** After the scene and its platform's shadow (PonderUIMixin): the holes' shadow drawn, Ponder's camera put back. */
	@JvmStatic
	fun end() {
		if (!active) return
		active = false
		try {
			if (lensing) PonderShadow.draw(projection, holesInView)
		} finally {
			if (lensing) VertexLens.endLensed()
			lensing = false
			RenderSystem.getModelViewStack().popMatrix()
			RenderSystem.applyModelViewMatrix()
			RenderSystem.restoreProjectionMatrix()
		}
	}
}
