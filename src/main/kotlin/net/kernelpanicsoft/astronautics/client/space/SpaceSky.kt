package net.kernelpanicsoft.astronautics.client.space

import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.BufferBuilder
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexBuffer
import com.mojang.blaze3d.vertex.VertexFormat
import net.kernelpanicsoft.astronautics.client.galaxy.GalaxyGas
import net.kernelpanicsoft.astronautics.client.galaxy.Novas
import net.kernelpanicsoft.astronautics.client.pack.PackSky
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.client.lens.look.SkyLenses
import net.kernelpanicsoft.astronautics.physics.galaxy.CompactBody
import net.kernelpanicsoft.astronautics.physics.galaxy.Death
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.RemnantSort
import net.kernelpanicsoft.astronautics.physics.galaxy.Star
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
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Space's sky (a space cell's dimension: SpaceDimensions): no sun, moon, clouds or fog, black, with the real stars
 * round you (the galaxy's, within [NEAR] light years of your place in light years, each where it lies, as bright and as
 * big as its light at your distance, in its colour) and beyond them the galaxy's own glow, gas and dust ([GalaxyGas]: its
 * band). Made off thread ([build]) when you've moved [MOVE] light years; drawn round the camera,
 * added.
 */
object SpaceSky : DimensionSpecialEffects(Float.NaN, false, SkyType.NONE, false, false) {
	/** The stars drawn one by one, out to this far (light years). */
	private const val NEAR = 30.0

	/** How far you move (light years) before the sky's made again. */
	private const val MOVE = 0.25

	/** The sky dome's radius (the vertex buffer's units). */
	private const val DOME = 100.0

	/** [glaring]: the stars dying as it was made, not in it: drawn as they are then ([dying]). */
	private class Made(val galaxy: Galaxy, val at: DoubleArray, val vertices: FloatArray, val glaring: Set<Death>)

	/** A sky as it's drawn: from [at] in [galaxy]. */
	private class Kept(val galaxy: Galaxy, val at: DoubleArray, val buffer: VertexBuffer, val glaring: Set<Death>)

	/** How many skies are kept: here's, and those seen through wormholes. */
	private const val KEPT = 4

	/** The skies made, the last drawn last. */
	private val kept = ArrayList<Kept>()
	private var making: CompletableFuture<Made>? = null

	/** Whether the sky's made for where you are (tests). */
	val ready: Boolean get() = kept.lastOrNull()?.galaxy === GalaxyWorld.client && kept.isNotEmpty() && making == null && GalaxyGas.ready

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
			// (As it's seen going so fast.)
			SwiftSky.draw(level, camera.position, modelViewMatrix, projectionMatrix) { modelView, projection ->
				stars(galaxy, at, modelView, projection, (1.0 - hidden).coerceIn(0.0, 1.0).toFloat(), SkyLenses.drawsCore(galaxy, at))
				// (In a star system: its bodies, in front of the stars.)
				Globes.render(level, camera, modelView, projection, partialTick)
			}
			WarpWake.draw(level, galaxy, at, camera.position, modelViewMatrix, projectionMatrix)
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
		GalaxyGas.sky(galaxy, at, modelView, projection, shine)
		// (The nearest made, till its own is.)
		val current = kept.filter { it.galaxy === galaxy }.minByOrNull { distance(it.at, at) }
		val glaring = glaring(galaxy, at)
		if ((current == null || distance(current.at, at) > MOVE || current.glaring != glaring) && making == null) making = GalaxyWorld.async { build(galaxy, at) }
		val vb = (current ?: return).buffer
		kept.remove(current)
		kept.add(current)
		RenderSystem.depthMask(false)
		RenderSystem.disableCull()
		RenderSystem.enableBlend()
		RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE)
		// (By its colour, not its alpha: the game's shader leaves out what's under a tenth opaque, a hard rim.)
		RenderSystem.setShaderTexture(0, glowTexture())
		RenderSystem.setShaderColor(shine, shine, shine, 1f)
		vb.bind()
		vb.drawWithShader(modelView, projection, GameRenderer.getPositionTexColorShader()!!)
		VertexBuffer.unbind()
		if (current.glaring.isNotEmpty()) {
			val quads = Quads()
			for (death in current.glaring) dying(quads, galaxy, at, death)
			quads.mesh()?.let { mesh ->
				RenderSystem.setShader(GameRenderer::getPositionTexColorShader)
				SurfaceSky.drawn(mesh, modelView, projection)
			}
		}
		RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
		if (!lensed) core(galaxy, at, modelView, projection, shine)
		RenderSystem.defaultBlendFunc()
		RenderSystem.disableBlend()
		RenderSystem.enableCull()
		RenderSystem.depthMask(true)
	}

	/** Stars exploding as seen from [at] (light years), so bright they're seen by day, when others aren't: over [shine], what [stars] has of them, up to [clear] through the rain. */
	fun byDay(galaxy: Galaxy, at: DoubleArray, modelView: Matrix4f, projection: Matrix4f, shine: Double, clear: Double) {
		GalaxyGas.fireball(galaxy, at, modelView, projection, ((1.0 - shine) * clear).toFloat())
		val quads = Quads()
		for (death in glaring(galaxy, at)) dying(quads, galaxy, at, death) { bright -> ((bright - DAY_FROM) / (DAY_ALL - DAY_FROM)).coerceIn(0.0, 1.0) * clear * (1.0 - shine) }
		val mesh = quads.mesh() ?: return
		RenderSystem.depthMask(false)
		RenderSystem.disableCull()
		RenderSystem.enableBlend()
		RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE)
		RenderSystem.setShaderTexture(0, glowTexture())
		RenderSystem.setShader(GameRenderer::getPositionTexColorShader)
		SurfaceSky.drawn(mesh, modelView, projection)
		RenderSystem.defaultBlendFunc()
		RenderSystem.disableBlend()
		RenderSystem.enableCull()
		RenderSystem.depthMask(true)
	}

	/** How much light (of the game's sky, 0 to 1) stars exploding cast on ground at [at] (light years) whose up is [up]: from a full moon's on, by its power of ten, as eyes have it. */
	fun cast(galaxy: Galaxy, at: DoubleArray, up: DoubleArray): Double {
		var all = 0.0
		for (death in glaring(galaxy, at)) {
			val away = distance(death.place, at)
			val height = (0..2).sumOf { (death.place[it] - at[it]) * up[it] } / away
			all += death.glare(galaxy.years - away - death.years) * Novas.through(galaxy, at, death)[1] / (away * away) * (height / 0.2).coerceIn(0.0, 1.0)
		}
		return (CAST * log10(1.0 + all / MOON)).coerceAtMost(MOST_CAST)
	}

	/** The full Moon's light (suns a light year off). */
	private const val MOON = 1.0e4
	private const val CAST = 0.25
	private const val MOST_CAST = 0.7

	/** How bright (the power of ten of its suns a light year off) a star's just seen by day (Venus is about there), and as plainly as by night. */
	private const val DAY_FROM = 1.5
	private const val DAY_ALL = 3.5

	/** The galaxy's core's light from [at]: an active one's outshines all its stars, wherever there's no dust before it; a quiet one's is a bright star's. */
	private fun core(galaxy: Galaxy, at: DoubleArray, modelView: Matrix4f, projection: Matrix4f, shine: Float) {
		val away = sqrt(at.sumOf { it * it })
		if (away < BY_CORE) return
		val active = CompactBody.of(galaxy, galaxy.coreStar).sort === RemnantSort.QUASAR
		val (size, light) = coreLight(galaxy, away, GalaxyGas.toCore(galaxy, at)) ?: return
		val centre = DoubleArray(3) { -at[it] / away * DOME }
		val alpha = minOf(1f, light.toFloat()) * shine
		if (active) Globes.halo(centre, 2.5 * size * DOME, 0x9DB8FF, 0.35f * alpha, modelView, projection)
		Globes.halo(centre, size * DOME, 0xE4ECFF, alpha, modelView, projection)
	}

	/** How wide (radians) and how bright (1 a star's the brightest, more near it) the core's light is seen from [away] light years, [passed] of it (a power of ten) through the dust before it; null if it isn't. */
	fun coreLight(galaxy: Galaxy, away: Double, passed: Double = 0.0): Pair<Double, Double>? {
		val active = CompactBody.of(galaxy, galaxy.coreStar).sort === RemnantSort.QUASAR
		val bright = log10(EDDINGTON * galaxy.core.mass * (if (active) 1.0 else QUIET) / (away * away)) + passed
		if (bright < -4.0) return null
		// (From stars by it, unlike any other light in the sky: wider the faster the nearer.)
		val near = (bright + 3.0).coerceIn(0.0, 10.0)
		return 0.006 * (1.0 + 0.5 * near + 0.12 * near * near) to (0.7 + 0.2 * near).coerceAtMost(2.5)
	}

	/** The stars seen from [at] (light years): a quad each, round the dome. */
	private fun build(galaxy: Galaxy, at: DoubleArray): Made {
		val start = System.nanoTime()
		val quads = Quads()
		// (The stars round you: brightness their light over distance², as its log their size and opacity.)
		for (star in galaxy.near(at[0], at[1], at[2], NEAR)) {
			// (A black hole alone: nothing to see. With company, its brightest companion's colour.)
			if (star.totalLuminosity <= 0.0 || galaxy.deaths.of(star.id) != null) continue
			val p = galaxy.position(star, 0.0)
			quads.star(p[0] - at[0], p[1] - at[1], p[2] - at[2], star.totalLuminosity, colour(star))
		}
		// (Those near their end, or just past it, are seen from all over the galaxy.)
		val glaring = glaring(galaxy, at)
		for (death in galaxy.deaths.all) if (death !in glaring) dying(quads, galaxy, at, death)
		val out = quads.out
		CreateAstronautics.LOGGER.debug("Space sky: {} quads in {} ms", out.size / 36, (System.nanoTime() - start) / 1_000_000)
		return Made(galaxy, at, out.toFloatArray(), glaring)
	}

	private fun colour(star: Star) = if (star.luminosity > 0.0) star.colour else star.companions.maxBy { it.luminosity }.colour

	/** The deaths seen from [at] (light years) as they happen, or about to be: their light changes. */
	private fun glaring(galaxy: Galaxy, at: DoubleArray): Set<Death> =
		galaxy.deaths.all.filterTo(HashSet()) { (galaxy.years - it.years - distance(it.place, at)) in -GLARES_FROM..GLARES_TO }

	private const val GLARES_FROM = 0.05
	private const val GLARES_TO = 10.0

	/** [death]'s star as it's seen from [at]: as it was as many years ago as it's light years off, and its blast's glare. */
	private fun dying(quads: Quads, galaxy: Galaxy, at: DoubleArray, death: Death, much: (Double) -> Double = { 1.0 }) {
		val away = distance(death.place, at)
		val t = galaxy.years - away
		val star = death.star(galaxy.star(death.star) ?: return, t)
		val glare = death.glare(t - death.years)
		val light = star.totalLuminosity + glare
		if (light <= 0.0 || (away > NEAR && light / (away * away) < FAINT)) return
		val through = if (away > NEAR) Novas.through(galaxy, at, death) else null
		val rgb = if (glare > star.totalLuminosity) GLARE else colour(star)
		// (Its dust before it reddens it, and dims it.)
		val seen = if (through == null) rgb else (0..2).fold(0) { sum, k -> (sum shl 8) or (((rgb shr (16 - 8 * k)) and 0xFF) * (through[k] / through[0]).pow(0.45)).toInt().coerceIn(0, 255) }
		quads.star(death.place[0] - at[0], death.place[1] - at[1], death.place[2] - at[2], light * (through?.get(1) ?: 1.0), seen, much, own = glare > star.totalLuminosity)
	}

	/** How faint (suns a light year off) a far star's no longer drawn; an exploding one's colour. */
	private const val FAINT = 0.01
	private const val GLARE = 0xF2F6FF

	/** Nearer a star than this (light years) you're in its system: it's drawn there. */
	private const val BY = 0.02

	/** The widest a glare is (beside how far off it's drawn). */
	private const val MOST = 0.8

	/** Stars' quads round the dome: nine numbers a corner. */
	private class Quads {
		val out = ArrayList<Float>(4096)

		/** A star of [light] suns, that way (light years). */
		fun star(dx: Double, dy: Double, dz: Double, light: Double, colour: Int, much: (Double) -> Double = { 1.0 }, own: Boolean = false) {
			val d2 = (dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-12)
			val bright = log10((light / d2).coerceAtLeast(1e-9))
			val shown = much(bright)
			if (shown <= 0.0) return
			val size = (0.006 * (1.0 + 0.5 * (bright + 3.0).coerceIn(0.0, 8.0))).coerceAtMost(0.06)
			quad(dx, dy, dz, size, colour, (0.5 + 0.2 * (bright + 4.0)).coerceIn(0.35, 1.0) * shown)
			// (Too bright for a point: a glare round it; but not the star you're by, which has its own.)
			if (bright > 1.0 && (own || d2 > BY * BY)) {
				// (One in another, ever brighter: no flat disk.)
				val wide = (size * (1.0 + bright)).coerceAtMost(MOST)
				val strong = (0.12 * (bright - 1.0)).coerceAtMost(0.7) * shown
				for (k in 0 until 4) quad(dx, dy, dz, wide * 0.55.pow(k), colour, strong * 0.3 * 1.5.pow(k))
			}
		}

		/** What's in it, to be drawn, or null if nothing is. */
		fun mesh(): BufferBuilder? {
			if (out.isEmpty()) return null
			val builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR)
			for (i in out.indices step 9) builder.addVertex(out[i], out[i + 1], out[i + 2]).setUv(out[i + 3], out[i + 4]).setColor(out[i + 5], out[i + 6], out[i + 7], out[i + 8])
			return builder
		}

		private fun quad(dx: Double, dy: Double, dz: Double, size: Double, rgb: Int, alpha: Double) {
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
				out += r * alpha.toFloat(); out += g * alpha.toFloat(); out += b * alpha.toFloat(); out += 1f
			}
		}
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
		kept.add(Kept(made.galaxy, made.at, vb, made.glaring))
	}

	/** The most light a black hole's disk gives out for each of its suns' mass (Eddington's), in the Sun's. */
	private const val EDDINGTON = 3.2e4

	/** How much of that a quiet core gives out. */
	private const val QUIET = 1e-8

	/** How near the galaxy's core (light years) its light's no longer a point in the sky. */
	private const val BY_CORE = 0.1

	private val HALO = CreateAstronautics.id("space/glow")
	private var spritesMade = false

	/** A soft round point (a gaussian, a brighter core), by its colour, opaque: added on, a star or a globe's halo (Globes.halo). */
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
		make(HALO, 64) { (0xFF shl 24) or it * 0x10101 }
		spritesMade = true
	}

	private fun distance(a: DoubleArray, b: DoubleArray) = sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]))

	private val CORNERS = listOf(-1.0 to -1.0, 1.0 to -1.0, 1.0 to 1.0, -1.0 to 1.0)
}
