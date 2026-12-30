package net.kernelpanicsoft.astronautics.client.space

import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexFormat
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Giant
import net.kernelpanicsoft.astronautics.physics.galaxy.GiantStyles
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.space.GiantAir
import net.kernelpanicsoft.astronautics.space.PlanetRings
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import net.kernelpanicsoft.astronautics.world.GiantStyleFiles
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.FogRenderer
import net.minecraft.client.renderer.ShaderInstance
import net.minecraft.core.RegistryAccess
import net.minecraft.world.level.material.FogType
import net.neoforged.neoforge.client.event.RegisterShadersEvent
import net.neoforged.neoforge.client.event.ViewportEvent
import org.joml.Matrix4f
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import org.lwjgl.opengl.GL30
import java.util.concurrent.CompletableFuture
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.random.Random

/**
 * Gas and ice giants (docs/space.md: giants as thick air): their air ([Giant]) marched through (giant.fsh), from far off,
 * from over their clouds and from inside them alike. How their winds have curled their clouds is worked out once, off
 * thread, to a picture ([Giant.swirls]); till it's come they've bands alone.
 */
object Giants {
	/** How bright a giant's taken. */
	private const val EXPOSURE = 6.0

	/** The curls' picture's width. */
	private const val WIDE = 2048

	/** How long (seconds) a round of its clouds is carried by its winds, from none of it seen to none again; two overlap. */
	private const val LASTS = 14_400.0

	/** A giant seen bigger than this (its radius over its distance): all the view's drawn, not a square round it. */
	private const val BIG = 0.5

	/** How many giants' pictures are kept. */
	private const val KEPT = 8

	/** Lower over one than this many scale heights, all it shows is soft: drawn at half the size, and laid over. */
	private const val LOW = 40.0

	/** The random picture's width and height, and how far on in it the next layer is (giant.fsh's noise). */
	private const val NOISE = 256
	private const val NEXT_X = 37
	private const val NEXT_Y = 239

	private var SHADER: ShaderInstance? = null
	private var OVER: ShaderInstance? = null

	/** Loads [SHADER] and [OVER] with the game's others. */
	fun registerShaders(event: RegisterShadersEvent) {
		event.registerShader(ShaderInstance(event.resourceProvider, CreateAstronautics.id("giant_over"), DefaultVertexFormat.POSITION)) { OVER = it }
		event.registerShader(ShaderInstance(event.resourceProvider, CreateAstronautics.id("giant"), DefaultVertexFormat.POSITION)) { SHADER = it }
	}

	/** A giant, its curls (being made, then a texture) and its bands. */
	private class Look(val giant: Giant) {
		var making: CompletableFuture<FloatArray>? = null
		var curls = 0
		var bands = 0
	}

	private val looks = object : LinkedHashMap<Giant, Look>(16, 0.75f, true) {
		override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Giant, Look>): Boolean {
			if (size <= KEPT) return false
			for (texture in listOf(eldest.value.curls, eldest.value.bands)) if (texture != 0) RenderSystem.deleteTexture(texture)
			return true
		}
	}

	private var plain = 0
	private var noise = 0
	private var half: TextureTarget? = null

	/** A random value a texel, and beside it that of the layer over it. */
	private fun noise(): FloatArray {
		val random = Random(7)
		val values = FloatArray(NOISE * NOISE) { random.nextFloat() }
		return FloatArray(NOISE * NOISE * 4) { k ->
			val x = k / 4 % NOISE; val y = k / 4 / NOISE
			when (k % 4) { 0 -> values[y * NOISE + x]; 1 -> values[(y + NEXT_Y) % NOISE * NOISE + (x + NEXT_X) % NOISE]; else -> 0f }
		}
	}

	/** The world's giants' styles, and the registries they're from. */
	private class Styles(val from: RegistryAccess, val all: GiantStyles)

	@Volatile private var styles: Styles? = null

	/** [body]'s air, in [system], in its style in this world; null if it's no giant. */
	fun of(system: PlaySystem, body: PlayBody): Giant? {
		val registries = Minecraft.getInstance().level?.registryAccess() ?: return GiantAir.of(system, body, GiantStyles.OWN)
		val known = styles?.takeIf { it.from === registries } ?: Styles(registries, GiantStyleFiles.styles(registries)).also { styles = it }
		return GiantAir.of(system, body, known.all)
	}

	/** Whether [body]'s curls have come (tests). */
	fun ready(system: PlaySystem, body: PlayBody): Boolean = looks[of(system, body)]?.let { it.curls != 0 } == true

	/** The air the camera was last in: how high in it (scale heights), its colour there as on the screen, how far is seen through it (blocks), and how much of its star's light comes straight there; null out of any. */
	class Within(val height: Double, val colour: DoubleArray, val sight: Double, val straight: DoubleArray) {
		/** How much of what's about the camera is air, 0 to 1: all of it low down, none at its top. */
		val about: Double get() = exp((3.0 - height) / 1.5).coerceAtMost(1.0)
	}

	@Volatile
	var within: Within? = null
		internal set

	/**
	 * [system]'s giant [body], the camera [from] its middle (its radii, the system's axes), turned [spin], lit from [sun],
	 * at play time [t].
	 */
	fun draw(system: PlaySystem, body: PlayBody, from: DoubleArray, sun: DoubleArray, spin: Double, t: Double, modelView: Matrix4f, projection: Matrix4f) {
		val shader = SHADER ?: return
		val giant = of(system, body) ?: return
		val look = looks.getOrPut(giant) { Look(giant) }
		if (look.bands == 0) look.bands = texture(giant.bands, Giant.BANDS, 1, GL12.GL_CLAMP_TO_EDGE)
		if (look.curls == 0) {
			val making = look.making ?: GalaxyWorld.async { giant.swirls(WIDE) }.also { look.making = it }
			if (making.isDone) { look.curls = texture(making.join(), WIDE, WIDE / 2, GL11.GL_REPEAT); look.making = null }
		}
		if (plain == 0) plain = texture(FloatArray(8), 2, 1, GL11.GL_REPEAT)
		if (noise == 0) noise = texture(noise(), NOISE, NOISE, GL11.GL_REPEAT, GL11.GL_REPEAT)

		val radius = SphereFrames.trueRadius(body)
		val scale = GiantAir.scale(body)
		val rings = PlanetRings.of(system, body)
		// (From inside its air, they're past that: under it. From outside, over it, but where it's before them.)
		val inside = (sqrt(from.sumOf { it * it }) - 1.0) * radius < GiantAir.HEIGHTS * scale
		if (inside) RingView.draw(system, body, from, sun, modelView, projection)
		val c = cos(spin); val s = sin(spin)
		// (Along the giant's own axes, turned back as it's turned.)
		fun own(way: DoubleArray): DoubleArray {
			// (Tipped with its rings, if it has any.)
			val v = rings?.own(way) ?: way
			return doubleArrayOf(v[0] * c - v[2] * s, v[1], v[2] * c + v[0] * s)
		}
		val eye = own(from); val star = own(sun)
		val turned = (rings?.let { RingView.turned(modelView, it) } ?: Matrix4f(modelView)).mul(Matrix4f(
			c.toFloat(), 0f, -s.toFloat(), 0f,
			0f, 1f, 0f, 0f,
			s.toFloat(), 0f, c.toFloat(), 0f,
			0f, 0f, 0f, 1f))
		fun set(name: String, of: DoubleArray, last: Double) = shader.safeGetUniform("Giant$name").set(of[0].toFloat(), of[1].toFloat(), of[2].toFloat(), last.toFloat())
		set("From", eye, scale / radius)
		set("Sun", star, EXPOSURE)
		set("Gas", giant.gas, giant.haze)
		set("Haze", giant.given, Giant.MURK)
		set("Zone", giant.zone, giant.decks[0])
		set("Belt", giant.belt, giant.decks[1])
		set("Deep", giant.deep, giant.decks[2])
		val far = sqrt(eye.sumOf { it * it })
		val height = (far - 1.0) * radius / scale
		val low = height < LOW
		val port = IntArray(4).also { GL11.glGetIntegerv(GL11.GL_VIEWPORT, it) }
		val high = if (low) port[3] / 2 else port[3]
		set("Glow", giant.glow, 2.0 / (abs(projection.m11().toDouble()) * high))
		// (Two rounds of clouds, each carried by the winds from half way through it, one coming as the other goes.)
		val now = t / (LASTS / 2.0)
		for (k in 0..1) {
			val round = floor(now).toLong() + k
			val middle = if (Math.floorMod(round, 2L) == k.toLong()) round else floor(now).toLong() + 1 - k
			val age = (now - middle) * LASTS / 2.0
			val much = ((1.0 - abs(now - middle) - 0.2) / 0.6).coerceIn(0.0, 1.0)
			val start = (middle * 2.399963).mod(2.0 * PI)
			set("Round$k", doubleArrayOf(start, giant.gale / radius * age, much), 0.0)
		}
		for (k in 0 until Giant.STORMS) {
			val storm = giant.storms.getOrNull(k)
			set("Storm$k", doubleArrayOf(storm?.let { (it.longitude + it.rate * t).mod(2.0 * PI) } ?: 0.0, storm?.latitude ?: 0.0, storm?.wide ?: 0.0), storm?.high ?: 0.0)
			set("Tint$k", storm?.tint ?: DoubleArray(3), storm?.winds ?: 0.0)
		}
		shader.safeGetUniform("GiantRing").set((rings?.inner ?: 0.0).toFloat(), (rings?.outer ?: 0.0).toFloat())
		val shade = rings?.let(RingView::profile) ?: plain
		RenderSystem.setShader { shader }
		RenderSystem.setShaderTexture(3, shade)
		RenderSystem.setShaderTexture(0, if (look.curls != 0) look.curls else plain)
		RenderSystem.setShaderTexture(1, look.bands)
		RenderSystem.setShaderTexture(2, noise)
		RenderSystem.depthMask(false)
		RenderSystem.disableDepthTest()
		RenderSystem.disableCull()
		if (low) small(port) { SurfaceSky.cube(turned, projection) }
		RenderSystem.enableBlend()
		RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.SRC_ALPHA, GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE)
		val top = 1.0 + GiantAir.HEIGHTS * scale / radius
		if (low) laid(port) else if (top / far > BIG) SurfaceSky.cube(turned, projection) else SpaceAir.square(eye, far, tan(asin(top / far)) * 1.02, turned, projection)
		RenderSystem.defaultBlendFunc()

		if (!inside) RingView.draw(system, body, from, sun, modelView, projection)
		if (height < GiantAir.HEIGHTS) {
			val m = (0..2).sumOf { eye[it] * star[it] } / far
			within = Within(height, giant.about(height, m, EXPOSURE), 3.0 * scale / giant.thickness(height), giant.straight(height, m))
		}
	}

	/** What [draw] draws, half the size of what's being drawn to ([port], its view), to [half]; then that's drawn to again. */
	private fun small(port: IntArray, draw: () -> Unit) {
		val wide = (port[2] / 2).coerceAtLeast(1); val high = (port[3] / 2).coerceAtLeast(1)
		val before = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING)
		val into = half?.also { if (it.width != wide || it.height != high) it.resize(wide, high, Minecraft.ON_OSX) } ?: TextureTarget(wide, high, false, Minecraft.ON_OSX).also { half = it }
		into.setFilterMode(GL11.GL_LINEAR)
		// (Where there's none of it, all that's behind comes through.)
		into.setClearColor(0f, 0f, 0f, 1f)
		into.clear(Minecraft.ON_OSX)
		into.bindWrite(true)
		RenderSystem.disableBlend()
		draw()
		GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, before)
		RenderSystem.viewport(port[0], port[1], port[2], port[3])
	}

	/** [half] laid over all the view ([port]). */
	private fun laid(port: IntArray) {
		val shader = OVER ?: return
		shader.safeGetUniform("OverSize").set(port[0].toFloat(), port[1].toFloat(), port[2].toFloat(), port[3].toFloat())
		RenderSystem.setShader { shader }
		RenderSystem.setShaderTexture(0, half!!.colorTextureId)
		val quad = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION)
		quad.addVertex(-1f, -1f, 0f)
		quad.addVertex(1f, -1f, 0f)
		quad.addVertex(1f, 1f, 0f)
		quad.addVertex(-1f, 1f, 0f)
		SurfaceSky.drawn(quad, Matrix4f(), Matrix4f())
	}

	/** In a giant's air, things fade into it as far off as it's seen through; elsewhere in space there's nothing to fade into (a ship past the render distance would be black). */
	fun fog(event: ViewportEvent.RenderFog) {
		val air = within
		if (event.mode != FogRenderer.FogMode.FOG_TERRAIN || event.camera.fluidInCamera != FogType.NONE || !SpaceDimensions.isSpace(Minecraft.getInstance().level ?: return)) return
		event.nearPlaneDistance = if (air == null) 0.9e6f else 0f
		event.farPlaneDistance = (air?.sight ?: 1.0e6).coerceAtMost(1.0e6).toFloat()
		event.isCanceled = true
	}

	/** [values], four to a texel, as a [wide] by [high] texture, smooth, with its smaller sizes; [round] and [over]: what's past its sides, and its top and bottom. */
	internal fun texture(values: FloatArray, wide: Int, high: Int, round: Int, over: Int = GL12.GL_CLAMP_TO_EDGE): Int {
		val texture = GL11.glGenTextures()
		val buffer = BufferUtils.createFloatBuffer(values.size).put(values).flip()
		RenderSystem.bindTexture(texture)
		GlStateManager._pixelStore(GL11.GL_UNPACK_ROW_LENGTH, 0)
		GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_ROWS, 0)
		GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_PIXELS, 0)
		GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, 4)
		GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA16F, wide, high, 0, GL11.GL_RGBA, GL11.GL_FLOAT, buffer)
		GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D)
		RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR)
		RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR)
		RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, round)
		RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, over)
		return texture
	}
}
