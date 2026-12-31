package net.kernelpanicsoft.astronautics.client.galaxy

import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexFormat
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.space.SurfaceSky
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyVolume
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.ShaderInstance
import net.neoforged.neoforge.client.event.RegisterShadersEvent
import org.joml.Matrix3f
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import org.lwjgl.opengl.GL30
import org.lwjgl.system.MemoryUtil
import java.nio.ShortBuffer
import java.util.concurrent.CompletableFuture
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * A galaxy's glow, gas and dust as they're seen (docs/space.md: gas and dust): looked through by a shader (galaxy.fsh) from its
 * shape's picture ([GalaxyVolume]), its dust dimming and reddening what's behind it, its gas lit where stars are born.
 * From in it, all round, to a picture of the sky ([sky]) made a piece a frame and again when you've moved; from anywhere, for the map ([map]).
 */
object GalaxyGas {
	/** How far you move (the galaxy's radii) before the sky's looked at again. */
	private const val MOVE = 0.0012

	/** The sky's picture: six faces, each this many pixels a side, made in pieces, this many a side of a face. */
	private const val FACE = 768
	private const val PIECES = 4

	/** How many pieces are made a frame: with a sky to show meanwhile, and with none. */
	private const val STEADY = 2
	private const val HURRIED = 12

	/** How far past its edges a face's picture goes: a pixel, so it's smooth across them. */
	private const val PAST = FACE / (FACE - 2.0)

	/** How long (seconds) a new sky takes to come, over the one before. */
	private const val COMES = 0.7

	/** How many skies are kept: here's, the one before, and those seen through wormholes. */
	private const val KEPT = 5

	/** How it's looked at from in it, and as a whole from outside: how thick its dust, how far that's clear round the eye, how bright, how dark the dark. */
	private val WITHIN = doubleArrayOf(2.0, 0.07, 1.8, 2.1)
	private val WHOLE = doubleArrayOf(12.0, 0.0, 4.0, 0.2)

	/**
	 * The light all round ([GalaxyVolume.light], its dust [SEEN_THROUGH] times as thick: there are ways between the clouds) an eye sees at its
	 * best; in more, by the galaxy's core, everything's shown that much darker.
	 */
	private const val USED_TO = 0.39
	private const val SEEN_THROUGH = 0.25

	private var LOOK: ShaderInstance? = null
	private var SKY: ShaderInstance? = null
	private var OVER: ShaderInstance? = null

	fun registerShaders(event: RegisterShadersEvent) {
		event.registerShader(ShaderInstance(event.resourceProvider, CreateAstronautics.id("galaxy"), DefaultVertexFormat.POSITION)) { LOOK = it }
		event.registerShader(ShaderInstance(event.resourceProvider, CreateAstronautics.id("galaxy_sky"), DefaultVertexFormat.POSITION)) { SKY = it }
		event.registerShader(ShaderInstance(event.resourceProvider, CreateAstronautics.id("giant_over"), DefaultVertexFormat.POSITION)) { OVER = it }
	}

	/** A galaxy's shape's picture: being made, then a texture. */
	private class Volume(val galaxy: Galaxy) {
		var making: CompletableFuture<ShortBuffer>? = GalaxyWorld.async { halves(GalaxyVolume.of(galaxy.shape)) }
		var texture = 0
	}

	/** Those in use, the last used last: the world's, and one looked at on the map. */
	private val volumes = ArrayList<Volume>()
	private var grain = 0

	/** Its grain's texture (galaxy.glsl reads it), or 0 till it's made. */
	val noise: Int get() = grain
	private var grainMaking: CompletableFuture<ShortBuffer>? = null

	/** A sky seen from [at] (radii) in [galaxy]: how many of its pieces are made, and when the last was (nanoseconds): since when it's whole. */
	private class Sky(val galaxy: Galaxy, val at: DoubleArray, val target: TextureTarget) {
		val used = used(galaxy, at)
		/** The clouds dead stars have left that are part of it: not those near, drawn as they are. */
		val clouds = Novas.seen(galaxy, DoubleArray(3) { at[it] * galaxy.radius }, true).filter { !it.near }
		var pieces = 0
		var since = System.nanoTime()
	}

	private val skies = ArrayList<Sky>()
	private var making: Sky? = null
	private var last = 0L

	/** Whether the sky last asked for is made and has come (tests). */
	val ready: Boolean get() = making == null && skies.isNotEmpty() && skies.last().galaxy === GalaxyWorld.client && (System.nanoTime() - skies.last().since) * 1e-9 > COMES

	private fun halves(values: FloatArray): ShortBuffer {
		val out = MemoryUtil.memAllocShort(values.size)
		for (k in values.indices) out.put(k, java.lang.Float.floatToFloat16(values[k]))
		return out
	}

	/** [values], halves four to a texel, as a texture; freed. */
	private fun texture(values: ShortBuffer, wide: Int, high: Int): Int {
		val texture = GL11.glGenTextures()
		RenderSystem.bindTexture(texture)
		GlStateManager._pixelStore(GL11.GL_UNPACK_ROW_LENGTH, 0)
		GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_ROWS, 0)
		GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_PIXELS, 0)
		GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, 4)
		GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA16F, wide, high, 0, GL11.GL_RGBA, GL30.GL_HALF_FLOAT, values)
		MemoryUtil.memFree(values)
		RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR)
		RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR)
		RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE)
		RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE)
		return texture
	}

	/** [galaxy]'s picture, or null while it's made (and its grain). */
	private fun volume(galaxy: Galaxy): Volume? {
		if (grain == 0) {
			val values = grainMaking ?: GalaxyWorld.async { halves(GalaxyVolume.grain()) }.also { grainMaking = it }
			if (values.isDone) { grain = texture(values.join(), GalaxyVolume.GRAINED, GalaxyVolume.GRAINED); grainMaking = null }
		}
		val volume = volumes.firstOrNull { it.galaxy === galaxy } ?: Volume(galaxy).also { new ->
			if (volumes.size >= 2) volumes.removeAt(0).let { old ->
				if (old.texture != 0) RenderSystem.deleteTexture(old.texture)
				old.making?.thenAccept(MemoryUtil::memFree)
			}
			volumes += new
		}
		if (volumes.last() !== volume) { volumes.remove(volume); volumes += volume }
		volume.making?.takeIf { it.isDone }?.let { volume.making = null; volume.texture = texture(it.join(), GalaxyVolume.WIDTH, GalaxyVolume.HEIGHT) }
		return volume.takeIf { it.texture != 0 && grain != 0 }
	}

	/** The sky's glow from [at] (light years) in [galaxy], [shine] as bright as it is, added to what's drawn; as last made till its own is. */
	fun sky(galaxy: Galaxy, at: DoubleArray, modelView: Matrix4f, projection: Matrix4f, shine: Float) {
		val shader = SKY ?: return
		val here = DoubleArray(3) { at[it] / galaxy.radius }
		work(galaxy, here)
		val near = skies.filter { it.galaxy === galaxy }.minByOrNull { distance(it.at, here) } ?: return
		val now = System.nanoTime()
		val come = ((now - near.since) * 1e-9 / COMES).coerceIn(0.0, 1.0)
		// (Over the one before it, if that's from about here.)
		val before = if (come < 1.0) skies.lastOrNull { it !== near && it.galaxy === galaxy && it.since < near.since && distance(it.at, near.at) < 20.0 * MOVE } else null
		skies.remove(near)
		skies += near
		val live = Novas.seen(galaxy, at, true).filter { it.near && near.clouds.none { baked -> baked.death === it.death } }
		RenderSystem.depthMask(false)
		RenderSystem.disableDepthTest()
		RenderSystem.disableCull()
		RenderSystem.enableBlend()
		RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE, GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE)
		fun draw(sky: Sky, much: Double) {
			shader.safeGetUniform("GalaxyShown").set((much * shine).toFloat(), FACE.toFloat(), PAST.toFloat(), 0f)
			RenderSystem.setShader { shader }
			RenderSystem.setShaderTexture(0, sky.target.colorTextureId)
			SurfaceSky.cube(modelView, projection)
		}
		if (before != null) draw(before, 1.0 - come)
		draw(near, come)
		if (live.isNotEmpty()) near(live, modelView, projection, shine)
		RenderSystem.defaultBlendFunc()
		RenderSystem.disableBlend()
		RenderSystem.enableCull()
		RenderSystem.enableDepthTest()
		RenderSystem.depthMask(true)
	}

	/** The fireball of the star whose system [at] (light years) is in, if it's just exploded: seen by day too, [much] as bright as it is. */
	fun fireball(galaxy: Galaxy, at: DoubleArray, modelView: Matrix4f, projection: Matrix4f, much: Float) {
		val own = Novas.seen(galaxy, at, true).filter { it.near && it.since < FIREBALL && distance(it.death.place, at) < OWN }
		if (own.isNotEmpty()) near(own, modelView, projection, much)
		RenderSystem.defaultBlendFunc()
		RenderSystem.disableBlend()
		RenderSystem.enableCull()
		RenderSystem.enableDepthTest()
		RenderSystem.depthMask(true)
	}

	/** How long (years) after it's still so bright; how far (light years) from a star's still in its system. */
	private const val FIREBALL = 10.0
	private const val OWN = 0.02

	private var beside: TextureTarget? = null

	/** The [clouds] near by, at half the screen's size: they may fill it. */
	private fun near(clouds: List<Novas.Cloud>, modelView: Matrix4f, projection: Matrix4f, shine: Float) {
		val over = OVER ?: return
		val port = IntArray(4).also { GL11.glGetIntegerv(GL11.GL_VIEWPORT, it) }
		val wide = (port[2] / 2).coerceAtLeast(1)
		val high = (port[3] / 2).coerceAtLeast(1)
		val into = beside?.also { if (it.width != wide || it.height != high) it.resize(wide, high, Minecraft.ON_OSX) }
			?: TextureTarget(wide, high, false, Minecraft.ON_OSX).also { beside = it }
		into.setFilterMode(GL11.GL_LINEAR)
		aside(into) {
			RenderSystem.clearColor(0f, 0f, 0f, 0f)
			RenderSystem.clear(GL11.GL_COLOR_BUFFER_BIT, Minecraft.ON_OSX)
			Novas.into(clouds, modelView, projection, shine.toDouble(), own = true)
		}
		RenderSystem.depthMask(false)
		RenderSystem.enableBlend()
		RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA, GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE)
		over(over, into, port)
	}

	/** [from] by [shader] over all of what's drawn to, its corner and size [port]. */
	private fun over(shader: ShaderInstance, from: TextureTarget, port: IntArray) {
		shader.safeGetUniform("OverSize").set(port[0].toFloat(), port[1].toFloat(), port[2].toFloat(), port[3].toFloat())
		RenderSystem.disableDepthTest()
		RenderSystem.disableCull()
		RenderSystem.setShader { shader }
		RenderSystem.setShaderTexture(0, from.colorTextureId)
		val quad = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION)
		quad.addVertex(-1f, -1f, 0f)
		quad.addVertex(1f, -1f, 0f)
		quad.addVertex(1f, 1f, 0f)
		quad.addVertex(-1f, 1f, 0f)
		SurfaceSky.drawn(quad, Matrix4f(), Matrix4f())
	}

	/** How bright dead stars' clouds are on the map. */
	private const val ON_MAP = 1.0

	/** Some more of the sky from [here] (radii) made, if there's none from near enough. */
	private fun work(galaxy: Galaxy, here: DoubleArray) {
		val shader = LOOK ?: return
		// (Once a frame, however many views are drawn in it.)
		val frame = Minecraft.getInstance().frameTimeNs + 1
		val volume = volume(galaxy) ?: return
		val sky = making ?: run {
			if (skies.any { it.galaxy === galaxy && distance(it.at, here) <= MOVE }) return
			val old = if (skies.size < KEPT) null else skies.removeAt(0)
			Sky(galaxy, here, old?.target ?: TextureTarget(3 * FACE, 2 * FACE, false, Minecraft.ON_OSX)).also { it.target.setFilterMode(GL11.GL_LINEAR); making = it }
		}
		if (frame == last) return
		last = frame
		// (Another galaxy's, seen through a wormhole: its own turn, unless it's looked at no more.)
		if (sky.galaxy !== galaxy) {
			if (System.nanoTime() - sky.since > 500_000_000L) { sky.target.destroyBuffers(); making = null }
			return
		}
		sky.since = System.nanoTime()
		aside(sky.target) {
			val count = if (skies.any { it.galaxy === galaxy }) STEADY else HURRIED
			repeat(count) {
				if (sky.pieces >= 6 * PIECES * PIECES) return@repeat
				// (Each time: the clouds are another shader's.)
				look(shader, volume, sky.at, WITHIN, sky.used)
				piece(sky.pieces++, sky.clouds)
			}
		}
		if (sky.pieces < 6 * PIECES * PIECES) return
		sky.since = System.nanoTime()
		skies += sky
		making = null
	}

	/** Piece [n] of a sky's picture: its face looked at through a window of its own (galaxy_sky.fsh reads them the same way). */
	private fun piece(n: Int, clouds: List<Novas.Cloud>) {
		val face = n / (PIECES * PIECES)
		val i = n % PIECES
		val j = n / PIECES % PIECES
		val side = FACE / PIECES
		RenderSystem.viewport(face % 3 * FACE + i * side, face / 3 * FACE + j * side, side, side)
		val way = if (face < 3) 1f else -1f
		// (Its right, its up and against its way, by row.)
		val turned = when (face % 3) {
			0 -> rows(0f, 0f, 1f, 0f, 1f, 0f, -way, 0f, 0f)
			1 -> rows(1f, 0f, 0f, 0f, 0f, 1f, 0f, -way, 0f)
			else -> rows(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, -way)
		}
		fun edge(k: Int) = (PAST * (2.0 * k / PIECES - 1.0)).toFloat()
		val window = Matrix4f().frustum(edge(i), edge(i + 1), edge(j), edge(j + 1), 1f, 1000f)
		SurfaceSky.cube(turned, window)
		// (Its middle's way: its rows' sums, against its way ahead.)
		val u = (2.0 * i + 1.0) / PIECES - 1.0
		val v = (2.0 * j + 1.0) / PIECES - 1.0
		val middle = Vector3f(u.toFloat(), v.toFloat(), -1f).normalize().mulTranspose(Matrix3f(turned))
		Novas.into(clouds, turned, window, toward = middle, wide = 1.6 / PIECES)
		RenderSystem.disableBlend()
	}

	private fun rows(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float, g: Float, h: Float, i: Float) =
		Matrix4f(a, d, g, 0f, b, e, h, 0f, c, f, i, 0f, 0f, 0f, 0f, 1f)

	/** How much of the light at [at] (radii) in [galaxy] an eye used to it sees. */
	private fun used(galaxy: Galaxy, at: DoubleArray): Double = (USED_TO / GalaxyVolume.light(galaxy.shape, at, SEEN_THROUGH).coerceAtLeast(1e-9)).coerceAtMost(1.0)

	private fun look(shader: ShaderInstance, volume: Volume, from: DoubleArray, how: DoubleArray, used: Double) {
		shader.safeGetUniform("GalaxyFrom").set(from[0].toFloat(), from[1].toFloat(), from[2].toFloat(), 0f)
		shader.safeGetUniform("GalaxyLook").set(how[0].toFloat(), how[1].toFloat(), (how[2] * used).toFloat(), how[3].toFloat())
		RenderSystem.setShader { shader }
		RenderSystem.setShaderTexture(0, volume.texture)
		RenderSystem.setShaderTexture(1, grain)
	}

	/** [draw] into [target], then back to what was drawn to. */
	private fun aside(target: TextureTarget, draw: () -> Unit) {
		val port = IntArray(4).also { GL11.glGetIntegerv(GL11.GL_VIEWPORT, it) }
		val before = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING)
		target.bindWrite(true)
		RenderSystem.disableBlend()
		RenderSystem.disableDepthTest()
		RenderSystem.disableCull()
		RenderSystem.depthMask(false)
		draw()
		RenderSystem.depthMask(true)
		RenderSystem.enableCull()
		RenderSystem.enableDepthTest()
		GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, before)
		RenderSystem.viewport(port[0], port[1], port[2], port[3])
	}

	private var dimmed: Triple<Galaxy, DoubleArray, Double>? = null

	/** How much of [galaxy]'s core's light comes through its dust to [at] (light years), as a power of ten: none but from near it, or out of its plane. */
	fun toCore(galaxy: Galaxy, at: DoubleArray): Double {
		val here = DoubleArray(3) { at[it] / galaxy.radius }
		dimmed?.takeIf { it.first === galaxy && distance(it.second, here) <= MOVE }?.let { return it.third }
		val away = sqrt(here.sumOf { it * it })
		var gas = 0.0
		for (k in 0 until LOOKS) {
			val f = (k + 0.5) / LOOKS
			gas += galaxy.shape.gas(here[0] * f, here[1] * f, here[2] * f) * away / LOOKS
		}
		// (To base ten.)
		return (-GalaxyVolume.DUST * WITHIN[0] * gas / ln(10.0)).also { dimmed = Triple(galaxy, here, it) }
	}

	/** How many looks are taken at the gas on the way to the core. */
	private const val LOOKS = 200

	private var view: TextureTarget? = null
	private var viewed: List<Any>? = null

	/** Whether the map's galaxy is there to be drawn (tests). */
	fun shows(galaxy: Galaxy): Boolean = volumes.any { it.galaxy === galaxy && it.texture != 0 }

	/**
	 * [galaxy] from [from] (light years), over the whole screen, [modelView] and [projection] the camera's, [far] (light years) from what it
	 * looks at: as a whole from outside it, as the sky has it from in it. At half the screen's size, and again only when that's changed.
	 */
	fun map(galaxy: Galaxy, from: DoubleArray, far: Double, modelView: Matrix4f, projection: Matrix4f) {
		val shader = LOOK ?: return
		val over = OVER ?: return
		val volume = volume(galaxy) ?: return
		val window = Minecraft.getInstance().window
		val wide = (window.width / 2).coerceAtLeast(1)
		val high = (window.height / 2).coerceAtLeast(1)
		val into = view?.also { if (it.width != wide || it.height != high) { it.resize(wide, high, Minecraft.ON_OSX); viewed = null } }
			?: TextureTarget(wide, high, false, Minecraft.ON_OSX).also { view = it }
		into.setFilterMode(GL11.GL_LINEAR)
		val asked = listOf(galaxy, volume.texture, from.toList(), far, Matrix4f(modelView), Matrix4f(projection))
		if (asked != viewed) {
			viewed = asked
			val out = ((far / galaxy.radius - 0.15) / 0.85).coerceIn(0.0, 1.0).let { it * it * (3.0 - 2.0 * it) }
			// (Dimmer from in it than the sky is: its stars and sectors are drawn over it.)
			val how = DoubleArray(4) {
				if (it == 0 || it == 2) (WITHIN[it] * (if (it == 2) 0.7 else 1.0)).pow(1.0 - out) * WHOLE[it].pow(out) else WITHIN[it] * (1.0 - out) + WHOLE[it] * out
			}
			aside(into) {
				val at = DoubleArray(3) { from[it] / galaxy.radius }
				look(shader, volume, at, how, if (out < 1.0) used(galaxy, at).pow(1.0 - out) else 1.0)
				SurfaceSky.cube(modelView, projection)
				Novas.into(Novas.seen(galaxy, from, false), modelView, projection, ON_MAP)
			}
		}
		RenderSystem.disableBlend()
		over(over, into, intArrayOf(0, 0, window.width, window.height))
		RenderSystem.enableBlend()
	}

	private fun distance(a: DoubleArray, b: DoubleArray) = sqrt((0..2).sumOf { (a[it] - b[it]) * (a[it] - b[it]) })
}
