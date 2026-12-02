package net.kernelpanicsoft.relativity.client.lens.look

import net.kernelpanicsoft.relativity.spacetime.KrasnikovTube
import net.kernelpanicsoft.relativity.spacetime.WarpBubble
import net.kernelpanicsoft.relativity.spacetime.WarpTube
import net.kernelpanicsoft.relativity.spacetime.WormholeMouth
import net.minecraft.client.Minecraft
import org.joml.Vector3d
import org.joml.Vector3dc

/** The render distance (blocks). */
private fun renderBlocks(): Double = Minecraft.getInstance().options.renderDistance().get() * 16.0

/** How far round a wormhole's mouth (in throats) its bending shows. */
private const val MOUTH_SEEN = 64.0

/**
 * A wormhole mouth's look when it isn't seen through (no capture of it: LensCaptures, beyond the nearest few): light
 * bent round its throat, the far side through it Immersive Portals' to draw.
 */
object MouthLook : SourceLook<WormholeMouth> {
	override fun show(data: WormholeMouth, scene: LensScene) {
		val at = scene.relative(data.center)
		if (at.length() > renderBlocks() + MOUTH_SEEN * data.throat) return
		scene.mouths += LensScene.Mouth(at, data.throat)
	}
}

/** A warp bubble's look: its wall glowing edge-on, blue ahead and red behind, what's through it a little bent. */
object BubbleLook : SourceLook<WarpBubble> {
	override fun show(data: WarpBubble, scene: LensScene) {
		val at = scene.relative(data.center)
		if (at.length() > renderBlocks() + data.reach) return
		scene.bubbles += LensScene.Bubble(at, data.axes, Vector3d(data.direction).normalize(), data.speed)
	}
}

/** A warp tube's look: its stretches in view (LensScene.Segment), walls glowing edge-on. */
object WarpTubeLook : SourceLook<WarpTube> {
	override fun show(data: WarpTube, scene: LensScene) = tube(scene, data.spine, data.radius, false, data.speed)
}

/** A Krasnikov tube's look: as a warp tube's, in its own colour. */
object KrasnikovLook : SourceLook<KrasnikovTube> {
	override fun show(data: KrasnikovTube, scene: LensScene) = tube(scene, data.spine, data.radius, true, data.k)
}

/** [spine]'s stretches within the render distance (and [radius]) of the camera, as [scene]'s segments. */
private fun tube(scene: LensScene, spine: List<Vector3dc>, radius: Double, krasnikov: Boolean, strength: Double) {
	val reach = renderBlocks() + radius
	for (k in 0 until spine.size - 1) {
		val from = scene.relative(spine[k])
		val to = scene.relative(spine[k + 1])
		if (segmentDistance(from, to) > reach) continue
		scene.segments += LensScene.Segment(from, to, radius, krasnikov, strength)
	}
}

/** The segment [a]–[b]'s distance from the origin (the camera). */
internal fun segmentDistance(a: Vector3dc, b: Vector3dc): Double {
	val ab = Vector3d(b).sub(a)
	val t = if (ab.lengthSquared() < 1e-12) 0.0 else (-a.dot(ab) / ab.lengthSquared()).coerceIn(0.0, 1.0)
	return Vector3d(a).fma(t, ab).length()
}
