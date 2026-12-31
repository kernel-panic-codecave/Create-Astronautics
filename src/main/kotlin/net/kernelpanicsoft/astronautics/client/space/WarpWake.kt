package net.kernelpanicsoft.astronautics.client.space

import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.warp.WarpFlight
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.sable.ShipWarp
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.spacetime.WarpBubble
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.ShaderInstance
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.RegisterShadersEvent
import org.joml.Matrix4f
import kotlin.math.asin
import kotlin.math.cbrt
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.tan

/**
 * A warp ship's wake (docs/space.md: a wake in spacetime), as seen from aboard: what gas and dust there is, caught up in its bubble's shockwave and shining
 * blue, on a cone narrower the faster it goes, as sound's is (its half angle's sine light's speed over the ship's). Bright in a cloud of gas, faint in empty
 * space. What's piled up on its front bursts out ahead as it drops out of warp (wake.fsh).
 */
object WarpWake {
	/** How bright it is with next to nothing there; by as much gas as there is round home; and the most. */
	private const val EMPTY = 0.10
	private const val HOME = 0.30
	private const val MOST = 1.6

	/** The widest its cone's drawn (a radius out for each back): just past light's speed it'd be flat. */
	private const val WIDEST = 1.5

	/** How long it takes to come and go, and the burst (seconds); how fast what's in it streams back (radii a second, for each warp factor). */
	private const val COMES = 0.8
	private const val BURSTS = 1.8
	private const val STREAMS = 7.0

	private var SHADER: ShaderInstance? = null

	private var bubble: WarpBubble? = null
	private var going: WarpFlight.Going? = null
	private var shown = 0.0
	private var streamed = 0.0
	private var last = 0L

	/** When it dropped out of warp (nanoseconds), and how much there was to throw out. */
	private var dropped = 0L
	private var thrown = 0.0

	fun registerShaders(event: RegisterShadersEvent) {
		event.registerShader(ShaderInstance(event.resourceProvider, CreateAstronautics.id("wake"), DefaultVertexFormat.POSITION)) { SHADER = it }
	}

	/** It drawn over [level]'s sky from [camera], [at] in [galaxy] (light years). */
	fun draw(level: ClientLevel, galaxy: Galaxy, at: DoubleArray, camera: Vec3, modelView: Matrix4f, projection: Matrix4f) {
		val now = System.nanoTime()
		val dt = ((now - last) * 1e-9).coerceIn(0.0, 0.2)
		last = now
		val warp = LocalFrames.clientFrame(level.dimension())?.warp
		val round = ShipWarp.bubble(level)
		if (warp != null && round != null) {
			going = warp
			bubble = round
			dropped = 0L
		} else if (dropped == 0L && going != null) {
			dropped = now
			thrown = shown
		}
		// (Nothing of it below light's speed.)
		val to = if (warp != null && warp.factor > 1.0) 1.0 else 0.0
		shown += (to - shown) * (1.0 - exp(-dt / (if (to > 0.0) COMES else 0.15)))
		val burst = if (dropped == 0L) 1.0 else (now - dropped) * 1e-9 / BURSTS
		val was = going ?: return
		val ball = bubble ?: return
		if (shown < 0.003 && burst >= 1.0) { if (warp == null) going = null; return }
		val shader = SHADER ?: return
		streamed = (streamed + STREAMS * was.factor * dt).mod(4096.0)
		val gas = galaxy.shape.let { s ->
			val here = s.gas(at[0] / galaxy.radius, at[1] / galaxy.radius, at[2] / galaxy.radius)
			val home = galaxy.position(galaxy.home, 0.0).let { s.gas(it[0] / galaxy.radius, it[1] / galaxy.radius, it[2] / galaxy.radius) }
			here / max(home, 1e-12)
		}
		val bright = (EMPTY + HOME * gas).coerceAtMost(MOST)
		val radius = cbrt(ball.axes.fold(1.0) { all, axis -> all * axis.length() })
		val from = camera.subtract(ball.center.x(), ball.center.y(), ball.center.z()).scale(1.0 / radius)
		val opens = tan(asin((1.0 / max(was.speed, 1.0)).coerceAtMost(0.999))).coerceAtMost(WIDEST)
		shader.safeGetUniform("WakeFrom").set(from.x.toFloat(), from.y.toFloat(), from.z.toFloat(), opens.toFloat())
		shader.safeGetUniform("WakeWay").set(was.way[0].toFloat(), was.way[1].toFloat(), was.way[2].toFloat(), (shown * bright).toFloat())
		shader.safeGetUniform("WakeLook").set(streamed.toFloat(), (if (burst < 1.0) 3.0 * thrown * (1.0 - burst) * (1.0 - burst) else 0.0).toFloat(), burst.coerceAtMost(1.0).toFloat(), 0f)
		RenderSystem.setShader { shader }
		RenderSystem.disableDepthTest()
		RenderSystem.disableCull()
		RenderSystem.depthMask(false)
		RenderSystem.enableBlend()
		RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_COLOR, GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE)
		SurfaceSky.cube(modelView, projection)
		RenderSystem.defaultBlendFunc()
		RenderSystem.disableBlend()
		RenderSystem.depthMask(true)
		RenderSystem.enableCull()
		RenderSystem.enableDepthTest()
	}
}
