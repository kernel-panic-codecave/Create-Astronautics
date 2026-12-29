package net.kernelpanicsoft.astronautics.client.pack

import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.systems.RenderSystem
import net.irisshaders.iris.Iris
import net.irisshaders.iris.gl.sampler.SamplerHolder
import net.irisshaders.iris.gl.uniform.FloatSupplier
import net.irisshaders.iris.gl.uniform.UniformHolder
import net.irisshaders.iris.gl.uniform.UniformUpdateFrequency
import net.irisshaders.iris.pipeline.WorldRenderingPhase
import net.kernelpanicsoft.astronautics.client.space.CloudShade
import net.kernelpanicsoft.astronautics.client.space.Giants
import net.kernelpanicsoft.astronautics.client.space.SurfaceSky
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.GameRenderer
import org.joml.Matrix4f
import org.joml.Vector4f
import java.util.WeakHashMap
import java.util.function.Supplier

/**
 * Our sky for a shader pack patched to have it ([PackPatches]: its sky.glsl): what's beyond the air (the stars, the Sun, moons
 * and planets where they are) drawn to a picture of its own, and the air as its table (SurfaceSky), so the pack's sky, what
 * fades into it and what mirrors it are all the planet's own. An unpatched pack has its own sky.
 */
object PackSky {
	/** Whether the pack in use takes our sky. */
	fun takes(): Boolean = PackPatches.patched != null

	private var bodies: TextureTarget? = null

	/** What the pack's told of a level's sky. */
	private class Told {
		var table = 0
		/** The star's height (its sine), the horizon's (radians), how bright it's taken, and what sky it is: 0 the pack's, 1 ours, 2 ours with no air, 3 space's, where there's no horizon either. */
		val sky = Vector4f()
		/** The biomes' tint, and how much dimmer it is under the horizon. */
		val tint = Vector4f()
		/** How much air there is, beside Earth's: what the sky lights the ground by. */
		var air = 1f
		/** How strong its star's light is there, beside the Sun's at Earth. */
		var light = 1f
		/** In a giant's air: its colour there as on the screen, and how much of what's about is air; and how much of its star's light comes straight there. */
		val about = Vector4f()
		val straight = Vector4f(1f)
	}

	/** By level: another's, seen through a portal, is drawn amid a frame whose own is still wanted after. */
	private val levels = WeakHashMap<ClientLevel, Told>()
	private val nowhere = Told()
	/** Of the level being drawn. */
	private val told: Told get() = Minecraft.getInstance().level?.let { levels.getOrPut(it, ::Told) } ?: nowhere

	/** What's beyond the air drawn by [draw], to be the pack's. */
	fun beyond(draw: () -> Unit) {
		val main = Minecraft.getInstance().mainRenderTarget
		val into = bodies?.also { if (it.width != main.width || it.height != main.height) it.resize(main.width, main.height, Minecraft.ON_OSX) }
			?: TextureTarget(main.width, main.height, true, Minecraft.ON_OSX).also { it.setClearColor(0f, 0f, 0f, 0f); bodies = it }
		aside(into, draw)
	}

	/** [draw] into a picture of ours, cleared, and the pack's own again after. */
	fun aside(into: TextureTarget, draw: () -> Unit) {
		val main = Minecraft.getInstance().mainRenderTarget
		val pipeline = Iris.getPipelineManager().pipelineNullable
		// (Not the pack's to draw: not its sky's phase, nor its picture.)
		pipeline?.setOverridePhase(WorldRenderingPhase.NONE)
		into.clear(Minecraft.ON_OSX)
		into.bindWrite(true)
		pipeline?.setIsMainBound(false)
		try {
			draw()
		} finally {
			main.bindWrite(true)
			pipeline?.setIsMainBound(true)
			pipeline?.setOverridePhase(null)
		}
	}

	/** The sky drawn by the pack, all round: under air ([table], as [Seen][SurfaceSky.Seen] has it, its star [sunY] up, [clear] of what's overhead coming through), or under none; its star's light [strong] beside the Sun's at Earth. */
	fun draw(seen: SurfaceSky.Seen?, sunY: Double, clear: Double, modelView: Matrix4f, projection: Matrix4f, strong: Double = 1.0) {
		with(told) { tell(seen, sunY, clear, strong) }
		RenderSystem.depthMask(false)
		RenderSystem.disableDepthTest()
		RenderSystem.disableBlend()
		RenderSystem.disableCull()
		RenderSystem.setShader { GameRenderer.getPositionShader() }
		SurfaceSky.cube(modelView, projection)
		RenderSystem.enableCull()
		RenderSystem.enableDepthTest()
		RenderSystem.depthMask(true)
	}

	private fun Told.tell(seen: SurfaceSky.Seen?, sunY: Double, clear: Double, strong: Double) {
		light = strong.coerceIn(0.0, 4.0).toFloat()
		about.set(0f)
		straight.set(1f)
		if (seen == null) { sky.set(sunY.toFloat(), 0f, 0f, 2f); air = 0f } else {
			sky.set(sunY.toFloat(), seen.sun[2], seen.sun[3], 1f)
			tint.set(seen.tint[0], seen.tint[1], seen.tint[2], seen.tint[3])
			table = seen.texture
			air = ((1.0 - clear) / EARTHS).coerceIn(0.0, 1.0).toFloat()
		}
	}

	/** Space's sky drawn by the pack: always day whichever way the star is, there being no up; in a giant's air ([within]), lit softly by that, and by the star as far as its light comes. */
	fun space(within: Giants.Within?, modelView: Matrix4f, projection: Matrix4f) {
		draw(null, 1.0, 1.0, modelView, projection)
		val told = told
		told.sky.w = 3f
		// (Past the planets before it. Never quite none: the pack makes a colour of it, whatever its strength.)
		val lit = PackSun.lit().toFloat().coerceAtLeast(1e-4f)
		told.straight.set(lit, lit, lit, 1f)
		if (within == null) return
		told.about.set(within.colour[0].toFloat(), within.colour[1].toFloat(), within.colour[2].toFloat(), within.about.toFloat())
		told.straight.set((within.straight[0].toFloat() * lit).coerceAtLeast(1e-4f), (within.straight[1].toFloat() * lit).coerceAtLeast(1e-4f), (within.straight[2].toFloat() * lit).coerceAtLeast(1e-4f), 1f)
	}

	/** A sky that's the pack's own. */
	fun none() = with(told) {
		sky.set(0f, 0f, 0f, 0f)
		air = 1f
		about.set(0f)
		straight.set(1f)
		Unit
	}

	/** How much of a star's light Earth's air stops, straight down. */
	private const val EARTHS = 0.1

	@JvmStatic
	fun uniforms(to: UniformHolder) {
		to.uniform4f(UniformUpdateFrequency.PER_FRAME, "astroSky", Supplier { told.sky })
		to.uniform4f(UniformUpdateFrequency.PER_FRAME, "astroTint", Supplier { told.tint })
		to.uniform1f(UniformUpdateFrequency.PER_FRAME, "astroAir", FloatSupplier { told.air })
		to.uniform1f(UniformUpdateFrequency.PER_FRAME, "astroSun", FloatSupplier { told.light })
		to.uniform4f(UniformUpdateFrequency.PER_FRAME, "astroAbout", Supplier { told.about })
		to.uniform4f(UniformUpdateFrequency.PER_FRAME, "astroStraight", Supplier { told.straight })
		to.uniform4f(UniformUpdateFrequency.PER_FRAME, "astroLight", Supplier { CloudShade.light })
		to.uniform4f(UniformUpdateFrequency.PER_FRAME, "astroLayers", Supplier { CloudShade.layers })
		to.uniform1f(UniformUpdateFrequency.PER_FRAME, "astroCurve", FloatSupplier { CloudShade.curve })
	}

	@JvmStatic
	fun samplers(to: SamplerHolder) {
		to.addDynamicSampler({ told.table }, "astroTable")
		to.addDynamicSampler({ bodies?.colorTextureId ?: 0 }, "astroBodies")
		to.addDynamicSampler({ CloudShade.texture }, "astroShade")
	}
}
