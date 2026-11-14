package net.kernelpanicsoft.relativity.client.ponder

import net.createmod.ponder.api.level.PonderLevel
import net.createmod.ponder.foundation.element.AnimatedSceneElementBase
import net.kernelpanicsoft.relativity.client.SpacetimeDebugRenderer
import net.kernelpanicsoft.relativity.spacetime.BlackHole
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.world.phys.Vec3

/**
 * A black hole in a Ponder scene, at [centre] (scene blocks) with Schwarzschild radius [rs] and [spin] (both may change
 * as the scene runs: a hole that feeds grows). Drawn as the debug view draws one (SpacetimeDebugRenderer's gizmos:
 * horizon, inner horizon, ergosphere, photon orbit, ISCO) where the lens doesn't draw the scene (PonderLens).
 */
class BlackHoleElement(val centre: Vec3, var rs: Double, var spin: Double = 0.0) : AnimatedSceneElementBase() {
	/** The hole as the physics sees it (centred at the origin: the gizmos are drawn about [centre]). */
	fun hole(): BlackHole = BlackHole(x = 0.0, y = 0.0, z = 0.0, schwarzschildRadius = rs, spin = spin)

	override fun renderLast(world: PonderLevel, buffer: MultiBufferSource, graphics: GuiGraphics, fade: Float, pt: Float) {
		// (Lensed, the lens shows it: PonderLens. The gizmos only where it isn't.)
		if (fade <= 0f || PonderLens.lensing) return
		val pose = graphics.pose()
		pose.pushPose()
		pose.translate(centre.x, centre.y, centre.z)
		SpacetimeDebugRenderer.drawHoleGizmos(buffer.getBuffer(RenderType.lines()), pose.last(), hole(), drag = false)
		pose.popPose()
	}
}
