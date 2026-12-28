package net.kernelpanicsoft.astronautics.client.space

import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexFormat
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.pack.PackSky
import net.kernelpanicsoft.astronautics.physics.galaxy.CloudField.Layer
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.minecraft.client.CloudStatus
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.ShaderInstance
import net.minecraft.world.phys.Vec3
import net.neoforged.bus.api.EventPriority
import net.neoforged.neoforge.client.event.RegisterShadersEvent
import net.neoforged.neoforge.client.event.RenderLevelStageEvent
import net.neoforged.neoforge.common.NeoForge
import org.joml.Matrix4f
import org.joml.Vector4f
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import kotlin.math.abs

/**
 * The shadows of a planet's clouds (docs/space.md: clouds), under a shader pack patched to have them ([PackSky.takes]): its light
 * from the sky and its lamps' are apart, so only the star's own is taken. Without a pack there are none: the game's one light is both.
 *
 * Before the ground's drawn, how much light each layer of [Clouds] lets through is drawn to a picture (cloud_shade.fsh), a layer to a
 * colour, over the sea round the camera: finest near it, and all the way out. The pack's patch (its shade.glsl) looks there along the
 * way to the light.
 */
object CloudShade {
	/** How many pixels across the picture is, and how far off (blocks) it's half used up: the patch's ASTRO_SHADE_HALF. */
	private const val WIDE = 1024
	private const val HALF = 2000f

	/** How high its light has to be (its sine) for there to be any shadows, and for them to be whole. */
	private const val LOW = 0.04
	private const val HIGH = 0.16

	private var SHADER: ShaderInstance? = null
	private var picture: TextureTarget? = null

	/** The picture's texture (0: none yet). */
	val texture: Int get() = picture?.colorTextureId ?: 0

	/** The way to what lights the ground, and how much its shadows are seen: 0, there are none. */
	val light = Vector4f()

	/** How high each layer's base is over the sea, and the camera. */
	val layers = Vector4f()

	/** How fast the ground falls away under the camera, with the square of how far off it is. */
	var curve = 0f
		private set

	/** Whether there are any (tests: to see the ground without). */
	@Volatile
	var on = true

	fun init() {
		// (Before the far ground's drawn, at the same stage.)
		NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, false, RenderLevelStageEvent::class.java) { event ->
			if (event.stage != RenderLevelStageEvent.Stage.AFTER_SKY) return@addListener
			val level = Minecraft.getInstance().level
			if (level == null || !SurfaceSky.packed() || !PackSky.takes() || !draw(level, event.camera.position)) light.w = 0f
		}
	}

	fun registerShaders(event: RegisterShadersEvent) {
		event.registerShader(ShaderInstance(event.resourceProvider, CreateAstronautics.id("cloud_shade"), DefaultVertexFormat.POSITION)) { SHADER = it }
	}

	/** The picture drawn for [camera]; false if there are no shadows to have. */
	private fun draw(level: ClientLevel, camera: Vec3): Boolean {
		val shader = SHADER ?: return false
		if (!on || Minecraft.getInstance().options.cloudsType == CloudStatus.OFF) return false
		val t = SpaceClock.seconds(level, Minecraft.getInstance().timer.getGameTimeDeltaPartialTick(false))
		val star = SurfaceSky.wayToStar(level, camera, t) ?: return false
		// (By night the pack's light is its Moon's, across from the star.)
		val side = if (star[1] < 0.0) -1.0 else 1.0
		val high = ((abs(star[1]) - LOW) / (HIGH - LOW)).coerceIn(0.0, 1.0)
		if (high <= 0.0) return false
		val now = Clouds.now(level, camera, t) ?: return false
		light.set((star[0] * side).toFloat(), (star[1] * side).toFloat(), (star[2] * side).toFloat(), high.toFloat())
		layers.set(Layer.LOW.base.toFloat(), Layer.entries[1].base.toFloat(), Layer.entries[2].base.toFloat(), now.height.toFloat())
		curve = (0.5 / now.radius).toFloat()
		val into = picture ?: TextureTarget(WIDE, WIDE, false, Minecraft.ON_OSX).also {
			it.setFilterMode(GL11.GL_LINEAR)
			it.setClearColor(1f, 1f, 1f, 1f)
			picture = it
		}
		shader.safeGetUniform("CloudCell").set(now.field.cellX.toFloat(), now.field.cellZ.toFloat(), now.radius.toFloat(), now.height.toFloat())
		shader.safeGetUniform("CloudSky").set((camera.x - now.skies.x).toFloat(), (camera.z - now.skies.z).toFloat(), 0f, 0f)
		shader.safeGetUniform("CloudStyle").set(Clouds.style.ordinal.toFloat(), light.x, light.y, light.z)
		shader.safeGetUniform("ShadeSize").set(HALF, WIDE.toFloat(), 0f, 0f)
		PackSky.aside(into) {
			RenderSystem.disableDepthTest()
			RenderSystem.depthMask(false)
			RenderSystem.disableBlend()
			RenderSystem.disableCull()
			RenderSystem.setShader { shader }
			listOf(now.over.cells, now.over.weather, now.over.blocks, now.over.worst).forEachIndexed { n, texture -> RenderSystem.setShaderTexture(n, texture) }
			for (layer in Layer.entries) {
				shader.safeGetUniform("CloudLayer").set(Clouds.layerOf(layer, now.skies))
				shader.safeGetUniform("CloudFrom").set(Clouds.from(now.over, now.at, layer))
				RenderSystem.colorMask(layer.ordinal == 0, layer.ordinal == 1, layer.ordinal == 2, false)
				val quad = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION)
				quad.addVertex(-1f, -1f, 0f)
				quad.addVertex(1f, -1f, 0f)
				quad.addVertex(1f, 1f, 0f)
				quad.addVertex(-1f, 1f, 0f)
				SurfaceSky.drawn(quad, Matrix4f(), Matrix4f())
			}
			RenderSystem.colorMask(true, true, true, true)
			RenderSystem.enableCull()
			RenderSystem.enableDepthTest()
			RenderSystem.depthMask(true)
		}
		return true
	}

	/** How much of the picture's shaded by its low clouds, 0 to 1 (tests: it holds the game up); -1 if there's none. */
	fun shaded(): Double {
		if (texture == 0 || light.w <= 0f) return -1.0
		val all = BufferUtils.createByteBuffer(WIDE * WIDE * 4)
		RenderSystem.bindTexture(texture)
		GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, all)
		return (0 until WIDE * WIDE).count { (all.get(it * 4).toInt() and 255) < 200 }.toDouble() / (WIDE * WIDE)
	}
}
