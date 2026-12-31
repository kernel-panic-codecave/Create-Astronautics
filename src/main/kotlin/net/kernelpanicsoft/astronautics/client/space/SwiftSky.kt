package net.kernelpanicsoft.astronautics.client.space

import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.flight.ImpulseDrive
import net.kernelpanicsoft.astronautics.physics.galaxy.Relativity
import net.kernelpanicsoft.astronautics.sable.ShipWarp
import net.kernelpanicsoft.astronautics.spacetime.WarpBubble
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.ShaderInstance
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.RegisterShadersEvent
import org.joml.Matrix4f
import org.joml.Vector3d
import org.joml.Vector3f
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL30
import kotlin.math.abs
import kotlin.math.ln

/**
 * Space's sky as it's seen from a ship near light's speed (docs/space.md: the impulse engine): all that's out there, drawn as it's seen by one at rest
 * where the ship is, all round (six faces, three a row, those of them wanted), then every way looked given the light that comes from there for one going
 * so fast: from nearer behind, so everything crowds round where it's going, and bluer and brighter ahead, redder and darker behind (swift_sky.fsh;
 * [Relativity] has the same on the processor). A world's outline stays round so: that it's shorter along the way, and that light from its far side left
 * sooner, come to a turn of it. From in a warp bubble it's drawn all round the same way, and light followed out through the bubble's wall.
 */
object SwiftSky {
	/** Slower than this (of light) there's nothing to see of it. */
	private const val SLOW = 0.002

	/** A face's side (texels) at the most and the least; and how far past its edges its picture goes, so it's smooth across them. */
	private const val MOST = 1536
	private const val LEAST = 512
	private const val PAST = 1.01f

	/** How finely it's asked which faces the view has any of. */
	private const val ASKS = 16

	private var SHADER: ShaderInstance? = null
	private var faces: TextureTarget? = null

	/** Whether the sky's being drawn all round for this: its globes painted, not in voxels, which are chosen for one view. */
	var drawing = false
		private set

	/** How fast it's drawn as going (of light, the level's axes) instead of as fast as it does, if any (for tests: to look from one place). */
	var posing: DoubleArray? = null

	fun registerShaders(event: RegisterShadersEvent) {
		event.registerShader(ShaderInstance(event.resourceProvider, CreateAstronautics.id("swift_sky"), DefaultVertexFormat.POSITION)) { SHADER = it }
	}

	/** [draw] (a sky, by a view's turn and its projection) as it's seen from [camera] in [level], however fast that goes. */
	fun draw(level: ClientLevel, camera: Vec3, modelView: Matrix4f, projection: Matrix4f, draw: (Matrix4f, Matrix4f) -> Unit) {
		val shader = SHADER ?: return draw(modelView, projection)
		val bubble = if (posing == null) ShipWarp.bubble(level)?.takeIf { it.speed > SLOW } else null
		val going = posing ?: ImpulseDrive.beta(level)
		val beta = Relativity.length(going)
		if (bubble == null && beta < SLOW) return draw(modelView, projection)
		val side = Minecraft.getInstance().mainRenderTarget.height.coerceIn(LEAST, MOST)
		val into = faces?.takeIf { it.height == 2 * side } ?: run {
			faces?.destroyBuffers()
			TextureTarget(3 * side, 2 * side, true, Minecraft.ON_OSX).also { it.setFilterMode(GL11.GL_LINEAR); it.setClearColor(0f, 0f, 0f, 1f); faces = it }
		}
		val port = IntArray(4).also { GL11.glGetIntegerv(GL11.GL_VIEWPORT, it) }
		val before = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING)
		into.clear(Minecraft.ON_OSX)
		drawing = true
		try {
			for (face in if (bubble != null) ALL else wanted(going, modelView, projection)) {
				into.bindWrite(false)
				RenderSystem.viewport(face % 3 * side, face / 3 * side, side, side)
				draw(turned(face), Matrix4f().frustum(-PAST * NEAR, PAST * NEAR, -PAST * NEAR, PAST * NEAR, NEAR, FAR))
			}
		} finally {
			drawing = false
			GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, before)
			RenderSystem.viewport(port[0], port[1], port[2], port[3])
		}
		shader.safeGetUniform("Swift").set(going[0].toFloat(), going[1].toFloat(), going[2].toFloat(), Relativity.gamma(beta).toFloat())
		shader.safeGetUniform("Faces").set(side.toFloat(), PAST)
		round(shader, bubble, camera)
		RenderSystem.setShader { shader }
		RenderSystem.setShaderTexture(0, into.colorTextureId)
		RenderSystem.disableBlend()
		RenderSystem.disableDepthTest()
		RenderSystem.disableCull()
		RenderSystem.depthMask(false)
		SurfaceSky.cube(modelView, projection)
		RenderSystem.depthMask(true)
		RenderSystem.enableCull()
		RenderSystem.enableDepthTest()
	}

	/** The [bubble] it's seen from in, if it's one, on [shader]. */
	private fun round(shader: ShaderInstance, bubble: WarpBubble?, camera: Vec3) {
		if (bubble == null) return shader.safeGetUniform("Bubble").set(0f, 0f, 0f, 0f)
		val from = Vector3d(camera.x, camera.y, camera.z).sub(bubble.center)
		shader.safeGetUniform("Bubble").set(from.x.toFloat(), from.y.toFloat(), from.z.toFloat(), drawn(bubble.speed).toFloat())
		shader.safeGetUniform("BubbleWay").set(bubble.direction.x().toFloat(), bubble.direction.y().toFloat(), bubble.direction.z().toFloat(), FLAT.toFloat())
		// (Its flat inside as big as the whole of the ship's: its wall's drawn thicker, so there's more to see of it.)
		val axes = bubble.axes.map { axis -> Vector3d(axis).div(FLAT).let { it.div(it.lengthSquared()) } }
		shader.safeGetUniform("BubbleX").set(axes[0].x.toFloat(), axes[0].y.toFloat(), axes[0].z.toFloat(), (bubble.axes.minOf { it.length() } / FLAT).toFloat())
		shader.safeGetUniform("BubbleY").set(axes[1].x.toFloat(), axes[1].y.toFloat(), axes[1].z.toFloat())
		shader.safeGetUniform("BubbleZ").set(axes[2].x.toFloat(), axes[2].y.toFloat(), axes[2].z.toFloat())
	}

	/** How fast (times light) a bubble at [speed] is drawn as going: as it is up to light's speed, then ever less of it, or all there is to see is squeezed into one thin ring. */
	private fun drawn(speed: Double): Double = if (speed <= 1.0) speed else 1.0 + SQUEEZE * ln(speed)

	private const val SQUEEZE = 0.3

	/** A bubble's flat inside, of its whole, as drawn. */
	private const val FLAT = 0.4

	private val ALL = (0..5).toSet()

	private const val NEAR = 0.05f
	private const val FAR = 1000f

	/** The faces light comes from to anywhere in the view, going so fast. */
	private fun wanted(going: DoubleArray, modelView: Matrix4f, projection: Matrix4f): Set<Int> {
		val back = Matrix4f(projection).mul(modelView).invert()
		val at = Vector3f()
		val back2 = DoubleArray(3) { -going[it] }
		val out = DoubleArray(3)
		return (0..ASKS).flatMap { i -> (0..ASKS).map { j ->
			back.transformProject(at.set(2f * i / ASKS - 1f, 2f * j / ASKS - 1f, 0.5f)).normalize()
			// (As one at rest sees what's seen there: seen from the ship, slowed again.)
			Relativity.seen(doubleArrayOf(at.x.toDouble(), at.y.toDouble(), at.z.toDouble()), back2, out)
			val (x, y, z) = out.map(::abs)
			if (x >= y && x >= z) (if (out[0] >= 0) 0 else 3) else if (y >= z) (if (out[1] >= 0) 1 else 4) else if (out[2] >= 0) 2 else 5
		} }.toSet()
	}

	/** The turn of a view of [face]: +x, +y, +z, then −x, −y and −z (swift_sky.fsh reads them so). */
	private fun turned(face: Int): Matrix4f {
		val way = Vector3f().setComponent(face % 3, if (face < 3) 1f else -1f)
		val up = if (face % 3 == 1) Vector3f(0f, 0f, 1f) else Vector3f(0f, 1f, 0f)
		val right = Vector3f(way).cross(up)
		return Matrix4f(right.x, up.x, -way.x, 0f, right.y, up.y, -way.y, 0f, right.z, up.z, -way.z, 0f, 0f, 0f, 0f, 1f)
	}
}
