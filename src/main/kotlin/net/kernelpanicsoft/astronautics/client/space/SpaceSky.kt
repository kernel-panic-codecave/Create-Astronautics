package net.kernelpanicsoft.astronautics.client.space

import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexBuffer
import com.mojang.blaze3d.vertex.VertexFormat
import net.kernelpanicsoft.astronautics.client.pack.PackSky
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.client.lens.look.SkyLenses
import net.kernelpanicsoft.astronautics.physics.galaxy.CompactBody
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.RemnantSort
import net.kernelpanicsoft.astronautics.physics.galaxy.SeededRandom
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.minecraft.client.Camera
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.DimensionSpecialEffects
import net.minecraft.client.renderer.GameRenderer
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.ViewportEvent
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.opengl.GL11
import java.util.concurrent.CompletableFuture
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Space's sky (a space cell's dimension: SpaceDimensions): no sun, moon, clouds or fog, black, with the real stars
 * round you (the galaxy's, within [NEAR] light years of your place in light years, each where it lies, as bright and as
 * big as its light at your distance, in its colour) and beyond them the galaxy's own glow (samples of its shape: its
 * band). Made off thread ([build]) when you've moved [MOVE] light years; drawn round the camera,
 * added.
 */
object SpaceSky : DimensionSpecialEffects(Float.NaN, false, SkyType.NONE, false, false) {
	/** The stars drawn one by one, out to this far (light years). */
	private const val NEAR = 30.0

	/** How far you move (light years) before the sky's made again. */
	private const val MOVE = 0.25

	/** The galaxy's glow: this many samples of its shape. */
	private const val GLOW = 60_000

	/** The sky dome's radius (the vertex buffer's units). */
	private const val DOME = 100.0

	private class Made(val galaxy: Galaxy, val at: DoubleArray, val vertices: FloatArray)

	/** A sky as it's drawn: from [at] in [galaxy]. */
	private class Kept(val galaxy: Galaxy, val at: DoubleArray, val buffer: VertexBuffer)

	/** How many skies are kept: here's, and those seen through wormholes. */
	private const val KEPT = 4

	/** The skies made, the last drawn last. */
	private val kept = ArrayList<Kept>()
	private var making: CompletableFuture<Made>? = null

	/** Whether the sky's made for where you are (tests). */
	val ready: Boolean get() = kept.isNotEmpty() && making == null

	override fun getBrightnessDependentFogColor(color: Vec3, brightness: Float): Vec3 = Vec3.ZERO

	override fun isFoggyAt(x: Int, y: Int): Boolean = false

	/** Space's clear colour: black (vanilla's fog colour leans toward the biome's sky). */
	fun fogColour(event: ViewportEvent.ComputeFogColor) {
		val level = Minecraft.getInstance().level ?: return
		if (!SpaceDimensions.isSpace(level)) return
		// (But in a giant's air, its colour there.)
		val air = Giants.within?.colour
		event.red = air?.get(0)?.toFloat() ?: 0f
		event.green = air?.get(1)?.toFloat() ?: 0f
		event.blue = air?.get(2)?.toFloat() ?: 0f
	}

	/** What's out here lit by its star, and in a giant's air by that (SpaceLight), there being no other light. */
	override fun adjustLightmapColors(level: ClientLevel, partialTicks: Float, skyDarken: Float, blockLightRedFlicker: Float, skyLight: Float, pixelX: Int, pixelY: Int, colors: Vector3f) {
		SpaceLight.lightmap(level, pixelX, pixelY, colors)
	}

	override fun renderClouds(level: ClientLevel, ticks: Int, partialTick: Float, poseStack: PoseStack, camX: Double, camY: Double, camZ: Double, modelViewMatrix: Matrix4f, projectionMatrix: Matrix4f): Boolean = true

	override fun renderSnowAndRain(level: ClientLevel, ticks: Int, partialTick: Float, lightTexture: LightTexture, camX: Double, camY: Double, camZ: Double): Boolean = true

	override fun renderSky(level: ClientLevel, ticks: Int, partialTick: Float, modelViewMatrix: Matrix4f, camera: Camera, projectionMatrix: Matrix4f, isFoggy: Boolean, setupFog: Runnable): Boolean {
		val galaxy = GalaxyWorld.client ?: return true
		val at = SpaceDimensions.lyAt(galaxy, level, camera.position) ?: return true
		val beyond = {
			// (In a giant's air what's cleared to is its colour, for what fades into it: its sky's drawn over black. By day it hides the stars.)
			val air = Giants.within
			if (air != null && !SurfaceSky.packed()) {
				RenderSystem.clearColor(0f, 0f, 0f, 0f)
				RenderSystem.clear(GL11.GL_COLOR_BUFFER_BIT, Minecraft.ON_OSX)
			}
			val hidden = air?.let { 2.0 * it.colour.max() * it.about } ?: 0.0
			stars(galaxy, at, modelViewMatrix, projectionMatrix, (1.0 - hidden).coerceIn(0.0, 1.0).toFloat(), SkyLenses.drawsCore(galaxy, at))
			// (In a star system: its bodies, in front of the stars.)
			Globes.render(level, camera, modelViewMatrix, projectionMatrix, partialTick)
		}
		// (Under a shader pack that takes our sky, its own to draw: there's no air, and always day.)
		if (SurfaceSky.packed() && PackSky.takes()) {
			PackSky.beyond(beyond)
			PackSky.space(Giants.within, modelViewMatrix, projectionMatrix)
		} else beyond()
		return true
	}

	/** The stars and the galaxy's glow from [at] (light years), [shine] as bright as they are, round the camera ([modelView] its turn from the galaxy's axes); the galaxy's core a point of light, unless it's the lens's to draw ([lensed]). */
	fun stars(galaxy: Galaxy, at: DoubleArray, modelView: Matrix4f, projection: Matrix4f, shine: Float, lensed: Boolean = false) {
		making?.takeIf { it.isDone }?.let { future ->
			making = null
			future.getNow(null)?.let(::upload)
		}
		// (The nearest made, till its own is.)
		val current = kept.filter { it.galaxy === galaxy }.minByOrNull { distance(it.at, at) }
		if ((current == null || distance(current.at, at) > MOVE) && making == null) making = GalaxyWorld.async { build(galaxy, at) }
		val vb = (current ?: return).buffer
		kept.remove(current)
		kept.add(current)
		RenderSystem.depthMask(false)
		RenderSystem.disableCull()
		RenderSystem.enableBlend()
		RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE)
		RenderSystem.setShaderTexture(0, spriteTexture())
		RenderSystem.setShaderColor(shine, shine, shine, 1f)
		vb.bind()
		vb.drawWithShader(modelView, projection, GameRenderer.getPositionTexColorShader()!!)
		VertexBuffer.unbind()
		RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
		if (!lensed) core(galaxy, at, modelView, projection, shine)
		RenderSystem.defaultBlendFunc()
		RenderSystem.disableBlend()
		RenderSystem.enableCull()
		RenderSystem.depthMask(true)
	}

	/** The galaxy's core's light from [at]: an active one's outshines all its stars, from anywhere in it; a quiet one's is a bright star's. */
	private fun core(galaxy: Galaxy, at: DoubleArray, modelView: Matrix4f, projection: Matrix4f, shine: Float) {
		val away = sqrt(at.sumOf { it * it })
		if (away < BY_CORE) return
		val active = CompactBody.of(galaxy, galaxy.coreStar).sort === RemnantSort.QUASAR
		val (size, light) = coreLight(galaxy, away) ?: return
		val centre = DoubleArray(3) { -at[it] / away * DOME }
		val alpha = minOf(1f, light.toFloat()) * shine
		if (active) Globes.halo(centre, 2.5 * size * DOME, 0x9DB8FF, 0.35f * alpha, modelView, projection)
		Globes.halo(centre, size * DOME, 0xE4ECFF, alpha, modelView, projection)
	}

	/** How wide (radians) and how bright (1 a star's the brightest, more near it) the core's light is seen from [away] light years; null if it isn't. */
	fun coreLight(galaxy: Galaxy, away: Double): Pair<Double, Double>? {
		val active = CompactBody.of(galaxy, galaxy.coreStar).sort === RemnantSort.QUASAR
		val bright = log10(EDDINGTON * galaxy.core.mass * (if (active) 1.0 else QUIET) / (away * away))
		if (bright < -4.0) return null
		// (From stars by it, unlike any other light in the sky: wider the faster the nearer.)
		val near = (bright + 3.0).coerceIn(0.0, 10.0)
		return 0.006 * (1.0 + 0.5 * near + 0.12 * near * near) to (0.7 + 0.2 * near).coerceAtMost(2.5)
	}

	/** The sky seen from [at] (light years): a quad per star and per glow sample, round the dome. */
	private fun build(galaxy: Galaxy, at: DoubleArray): Made {
		val start = System.nanoTime()
		val out = ArrayList<Float>(GLOW * 36)
		fun quad(dx: Double, dy: Double, dz: Double, size: Double, rgb: Int, alpha: Double) {
			val l = sqrt(dx * dx + dy * dy + dz * dz)
			if (l <= 0.0) return
			val x = dx / l; val y = dy / l; val z = dz / l
			// (Two directions across it, on the dome.)
			val ax = if (abs(y) < 0.9) doubleArrayOf(-z, 0.0, x) else doubleArrayOf(0.0, z, -y)
			val al = sqrt(ax[0] * ax[0] + ax[1] * ax[1] + ax[2] * ax[2])
			val ux = ax[0] / al; val uy = ax[1] / al; val uz = ax[2] / al
			val vx = y * uz - z * uy; val vy = z * ux - x * uz; val vz = x * uy - y * ux
			val h = size * DOME
			val r = ((rgb shr 16) and 0xFF) / 255f; val g = ((rgb shr 8) and 0xFF) / 255f; val b = (rgb and 0xFF) / 255f
			for ((su, sv) in CORNERS) {
				out += (x * DOME + (ux * su + vx * sv) * h).toFloat(); out += (y * DOME + (uy * su + vy * sv) * h).toFloat()
				out += (z * DOME + (uz * su + vz * sv) * h).toFloat()
				out += ((su + 1.0) / 2.0).toFloat(); out += ((sv + 1.0) / 2.0).toFloat()
				out += r; out += g; out += b; out += alpha.toFloat()
			}
		}
		// (The galaxy's glow: its shape's samples beyond the stars drawn one by one, faint, coloured by their stars' age.)
		val random = SeededRandom(galaxy.seed xor 0x5C7L)
		val sample = DoubleArray(4)
		val r = galaxy.radius
		repeat(GLOW) {
			galaxy.shape.sample(random, sample)
			val dx = sample[0] * r - at[0]; val dy = sample[1] * r - at[1]; val dz = sample[2] * r - at[2]
			if (dx * dx + dy * dy + dz * dz < NEAR * NEAR) return@repeat
			val young = sample[3]
			val rgb = (((1.0 - 0.35 * young) * 255).toInt() shl 16) or (((0.8 - 0.02 * young) * 255).toInt() shl 8) or ((0.55 + 0.45 * young) * 255).toInt()
			quad(dx, dy, dz, 0.009, rgb, 0.16)
		}
		// (The stars round you: brightness their light over distance², as its log their size and opacity.)
		for (star in galaxy.near(at[0], at[1], at[2], NEAR)) {
			// (A black hole alone: nothing to see. With company, its brightest companion's colour.)
			if (star.totalLuminosity <= 0.0) continue
			val colour = if (star.luminosity > 0.0) star.colour else star.companions.maxBy { it.luminosity }.colour
			val p = galaxy.position(star, 0.0)
			val dx = p[0] - at[0]; val dy = p[1] - at[1]; val dz = p[2] - at[2]
			val d2 = (dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-12)
			val bright = log10((star.totalLuminosity / d2).coerceAtLeast(1e-9))
			val size = (0.006 * (1.0 + 0.5 * (bright + 3.0).coerceIn(0.0, 8.0))).coerceAtMost(0.06)
			val alpha = (0.5 + 0.2 * (bright + 4.0)).coerceIn(0.35, 1.0)
			quad(dx, dy, dz, size, colour, alpha)
		}
		CreateAstronautics.LOGGER.debug("Space sky: {} quads in {} ms", out.size / 36, (System.nanoTime() - start) / 1_000_000)
		return Made(galaxy, at, out.toFloatArray())
	}

	/** [made]'s quads into the vertex buffer (render thread). */
	private fun upload(made: Made) {
		val v = made.vertices
		val builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR)
		var i = 0
		while (i < v.size) {
			builder.addVertex(v[i], v[i + 1], v[i + 2]).setUv(v[i + 3], v[i + 4]).setColor(v[i + 5], v[i + 6], v[i + 7], v[i + 8])
			i += 9
		}
		val mesh = builder.build()
		// (In place of another galaxy's, one it's moved on from, or the longest not drawn.)
		val old = kept.firstOrNull { it.galaxy !== made.galaxy } ?: kept.firstOrNull { distance(it.at, made.at) < 4.0 * MOVE } ?: kept.firstOrNull()?.takeIf { kept.size >= KEPT }
		if (old != null) kept.remove(old)
		val vb = old?.buffer ?: VertexBuffer(VertexBuffer.Usage.STATIC)
		if (mesh != null) {
			vb.bind()
			vb.upload(mesh)
			VertexBuffer.unbind()
		}
		kept.add(Kept(made.galaxy, made.at, vb))
	}

	/** The most light a black hole's disk gives out for each of its suns' mass (Eddington's), in the Sun's. */
	private const val EDDINGTON = 3.2e4

	/** How much of that a quiet core gives out. */
	private const val QUIET = 1e-8

	/** How near the galaxy's core (light years) its light's no longer a point in the sky. */
	private const val BY_CORE = 0.1

	private val SPRITE = CreateAstronautics.id("space/star")
	private val HALO = CreateAstronautics.id("space/glow")
	private var spritesMade = false

	/** A soft round point (a gaussian, a brighter core), white by its alpha: each star's and glow sample's look. */
	fun spriteTexture(): ResourceLocation = sprites().let { SPRITE }

	/** The same by its colour, opaque: added on, a globe's halo (Globes.halo). */
	fun glowTexture(): ResourceLocation = sprites().let { HALO }

	private fun sprites() {
		if (spritesMade) return
		fun make(id: ResourceLocation, n: Int, pixel: (Int) -> Int) {
			val image = NativeImage(n, n, false)
			for (y in 0 until n) for (x in 0 until n) {
				val dx = (x + 0.5) / n * 2.0 - 1.0
				val dy = (y + 0.5) / n * 2.0 - 1.0
				val r2 = dx * dx + dy * dy
				val a = (exp(-r2 * 6.0) + 0.6 * exp(-r2 * 40.0)).coerceAtMost(1.0)
				image.setPixelRGBA(x, y, pixel((a * 255).toInt()))
			}
			Minecraft.getInstance().textureManager.register(id, DynamicTexture(image).also { it.setFilter(true, false) })
		}
		make(SPRITE, 32) { (it shl 24) or 0xFFFFFF }
		make(HALO, 64) { (0xFF shl 24) or it * 0x10101 }
		spritesMade = true
	}

	private fun distance(a: DoubleArray, b: DoubleArray) = sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]))

	private val CORNERS = listOf(-1.0 to -1.0, 1.0 to -1.0, 1.0 to 1.0, -1.0 to 1.0)
}
