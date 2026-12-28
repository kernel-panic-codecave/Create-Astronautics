package net.kernelpanicsoft.astronautics.client.space

import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.pack.PackClouds
import net.kernelpanicsoft.astronautics.client.pack.PackPatches
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.CloudField
import net.kernelpanicsoft.astronautics.physics.galaxy.CloudField.Layer
import net.kernelpanicsoft.astronautics.physics.galaxy.WeatherField
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.Weather
import net.minecraft.client.CloudStatus
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.ShaderInstance
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.RegisterShadersEvent
import org.joml.Matrix4f
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import org.lwjgl.opengl.GL30
import java.nio.ByteBuffer
import java.util.WeakHashMap
import java.util.concurrent.CompletableFuture
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow

/**
 * A planet's clouds from its surface (docs/space.md: clouds), in place of the game's: [CloudField]'s, over the weather
 * there is ([Weather]), out to the horizon. Nothing's meshed: the shader (clouds.fsh) follows each pixel's way through
 * the cells of a layer, laid on the planet's sphere as its far ground is, to the first it meets.
 *
 * The cells near the camera are had one by one, farther ones 2, 4, 8 at a time: [LEVELS] squares of [WIDE] cells round
 * it, each layer's own (each is blown its own way), made again as the camera leaves the middle; and over each, the
 * weather. What's past the real chunks is drawn with the far ground ([far]), so it's behind its mountains; the rest over
 * the real ones ([near]). With a shader pack that's patched for them (PackPatches) they're drawn by its own program ([PackClouds]); with another, the game's are left to it.
 */
object Clouds {
	/** How many cells across a square of them is, how many of those there are, and how much weather there is over one. */
	private const val WIDE = 512
	internal const val LEVELS = 8
	private const val SKY = 32

	/** How far from the camera a square's cells are used, in its own (clouds.fsh's). */
	internal const val USED = 200.0

	/** How many cells across a block of them is, passed over whole where there's nothing in it. */
	private const val BLOCK = 16
	private const val BLOCKS = WIDE / BLOCK

	/** How far (cells) the camera may be from a square's middle before it's made again. */
	private const val STRAY = 32

	/** How long (seconds of play) a square's cells go by before they're made again: those far from the camera go by the wind there, not over it. */
	private const val STALE = 60.0

	/** How often (seconds of play) the weather over them is looked at again. */
	private const val LOOKED = 1.0

	/** How many views' far clouds are remembered as drawn. */
	private const val VIEWS = 32

	private var SHADER: ShaderInstance? = null

	fun registerShaders(event: RegisterShadersEvent) {
		event.registerShader(ShaderInstance(event.resourceProvider, CreateAstronautics.id("clouds"), DefaultVertexFormat.POSITION)) { SHADER = it }
	}

	/** One level's square, as its clouds were at [t]: the middle cell of each layer's (its own cells, i then j), and their patterns, and each block of them's most, being made. */
	internal class Making(val middle: LongArray, val t: Double, val cells: CompletableFuture<Array<ByteArray>>)

	/** The weather over every square, round ([x], [z]), at [t]; and how high the clouds stand in it ([tops], each layer). */
	internal class Skies(val x: Double, val z: Double, val t: Double, val states: FloatArray, val worst: FloatArray, val tops: FloatArray)

	/** A level's clouds, as they are on the GPU. */
	internal class Over(val field: CloudField) {
		val middles = arrayOfNulls<LongArray>(LEVELS)
		val made = DoubleArray(LEVELS)

		/** How far (cells) each layer's cells have been carried since they were first drawn, east then south, and when that was so. */
		val gone = DoubleArray(6)
		var last = Double.NaN
		val making = arrayOfNulls<Making>(LEVELS)
		var cells = 0
		var blocks = 0
		var worst = 0
		var skies: Skies? = null
		var looking: CompletableFuture<Skies>? = null
		var weather = 0

		val ready get() = skies != null && middles.all { it != null }
	}

	/** How they look: the player's setting. */
	val style: AstronauticsConfig.CloudStyle
		get() = runCatching { AstronauticsConfig.Client.Render.cloudStyle }.getOrDefault(AstronauticsConfig.CloudStyle.VANILLA)

	private val overs = WeakHashMap<ClientLevel, Over>()

	/** Where far clouds have been drawn from lately: from there, only the rest are left to draw. */
	private val from = ArrayDeque<Vec3>()

	/** Whether what the clouds cost is measured (tests: it holds the game up), and what the far and the near did last (milliseconds). */
	@Volatile
	var measured = false
	val cost = DoubleArray(2)

	/** Whether [level]'s clouds are made, every square of them, and so drawn (tests). */
	fun drawn(level: ClientLevel): Boolean = overs[level]?.ready == true

	/** How far off the clouds drawn with the far ground begin. */
	private fun split(): Double = Minecraft.getInstance().options.renderDistance().get() * 16.0

	private fun ours(level: ClientLevel): CloudField? =
		if (SHADER == null || SurfaceSky.packed() && PackPatches.patched == null || level.dimensionType().hasCeiling() || SurfaceSky.airless(level)) null else Weather.clouds(level)

	/** The clouds past the real chunks, over the far ground just drawn (its depth still there), from [camera]. */
	fun far(level: ClientLevel, modelView: Matrix4f, projection: Matrix4f, camera: Vec3) {
		// (A pack draws them all at once, over its own ground.)
		if (Minecraft.getInstance().options.cloudsType == CloudStatus.OFF || SurfaceSky.packed()) return
		val field = ours(level) ?: return
		if (!draw(level, field, modelView, projection, camera, split(), FAR)) return
		if (from.size >= VIEWS) from.removeFirst()
		from += camera
	}

	/** The clouds over the real chunks, from [camera] (all of them, if none's been drawn with the far ground); false if they're the game's to draw. */
	@JvmStatic
	fun near(level: ClientLevel, modelView: Matrix4f, projection: Matrix4f, camera: Vec3): Boolean {
		// (No air, no clouds: not the game's either.)
		if (SurfaceSky.airless(level)) return true
		val field = ours(level) ?: return false
		if (SurfaceSky.packed()) {
			val pack = PackClouds.now() ?: return false
			draw(level, field, modelView, projection, camera, 0.0, FAR, pack)
			return true
		}
		draw(level, field, modelView, projection, camera, 0.0, if (from.remove(camera)) split() else FAR)
		return true
	}

	private const val FAR = 1.0e7

	/** A level's clouds as they are now from the camera: its cells in each layer's ([at]), and its [height] over the sea of a planet [radius] round. */
	internal class Now(val over: Over, val at: DoubleArray, val skies: Skies, val height: Double, val radius: Double) {
		val field get() = over.field
	}

	/** [level]'s clouds at [t] from [camera], what's been made of them since taken in and what's wanted begun; null if they aren't made yet, or aren't ours. */
	internal fun now(level: ClientLevel, camera: Vec3, t: Double): Now? = ours(level)?.let { now(level, it, camera, t) }

	private fun now(level: ClientLevel, field: CloudField, camera: Vec3, t: Double): Now? {
		val planet = PlanetGravity.of(level) ?: return null
		val shape = planet.shape
		val over = overs[level]?.takeIf { it.field === field } ?: Over(field).also { overs.put(level, it)?.let(::drop) }
		// (Where the camera is in each layer's cells.)
		val at = carried(over, camera.x - shape.centreX, camera.z - shape.centreZ, t)
		take(over)
		make(over, at, t)
		look(level, over, camera, t)
		return if (over.ready) Now(over, at, over.skies!!, camera.y - planet.sea, planet.radius) else null
	}

	/** Those between [a] and [b] off; false if they aren't made yet. */
	private fun draw(level: ClientLevel, field: CloudField, modelView: Matrix4f, projection: Matrix4f, camera: Vec3, a: Double, b: Double, pack: PackClouds? = null): Boolean {
		val shader = SHADER ?: return false
		val partial = Minecraft.getInstance().timer.getGameTimeDeltaPartialTick(false)
		val t = SpaceClock.seconds(level, partial)
		val now = now(level, field, camera, t) ?: return false
		val over = now.over
		val at = now.at
		val skies = now.skies
		val height = now.height
		val star = SurfaceSky.wayToStar(level, camera, t) ?: listOf(0.0, 1.0, 0.0)
		val look = floatArrayOf(style.ordinal.toFloat(), star[0].toFloat(), star[1].toFloat(), star[2].toFloat())
		if (pack != null) {
			pack.set("CloudCell", field.cellX.toFloat(), field.cellZ.toFloat(), now.radius.toFloat(), height.toFloat())
			pack.set("CloudSky", (camera.x - skies.x).toFloat(), (camera.z - skies.z).toFloat(), a.toFloat(), b.toFloat())
			pack.set("CloudStyle", *look)
			blended(true)
			pack.with(mapOf("CloudCells" to over.cells, "CloudWeather" to over.weather, "CloudBlocks" to over.blocks, "CloudWorst" to over.worst), modelView, projection) {
				for (layer in farthest(height)) {
					pack.set("CloudLayer", *layerOf(layer, skies))
					pack.set("CloudFrom", from(over, at, layer))
					pack.cube(modelView, projection)
				}
			}
			unblended()
			return true
		}
		val given = level.getCloudColor(partial)
		// (Lit from under as their star goes down, not dark as soon as the ground is.)
		val light = Vec3(given.x.pow(DIMMED), given.y.pow(DIMMED), given.z.pow(DIMMED))
		// (Lit by what comes through the air to them: red, as their star goes down.)
		val sun = SurfaceSky.sunlight(level, Layer.LOW.base)?.let { s -> val most = maxOf(s[0], s[1], s[2], 1.0e-6); DoubleArray(3) { 1.0 - REDDENED * (1.0 - s[it] / most) } } ?: doubleArrayOf(1.0, 1.0, 1.0)
		val seen = SurfaceSky.seen(level)
		val fog = RenderSystem.getShaderFogColor()
		shader.safeGetUniform("CloudLight").set((light.x * sun[0]).toFloat(), (light.y * sun[1]).toFloat(), (light.z * sun[2]).toFloat(), 1f)
		shader.safeGetUniform("CloudCell").set(field.cellX.toFloat(), field.cellZ.toFloat(), now.radius.toFloat(), height.toFloat())
		shader.safeGetUniform("CloudSky").set((camera.x - skies.x).toFloat(), (camera.z - skies.z).toFloat(), a.toFloat(), b.toFloat())
		shader.safeGetUniform("CloudStyle").set(look)
		shader.safeGetUniform("SkySun").set(seen?.sun ?: NONE)
		shader.safeGetUniform("SkyTint").set(seen?.tint ?: NONE)
		shader.safeGetUniform("SkyRain").set(seen?.rain ?: floatArrayOf(fog[0], fog[1], fog[2], 1f))
		RenderSystem.setShader { shader }
		RenderSystem.setShaderTexture(0, over.cells)
		RenderSystem.setShaderTexture(1, over.weather)
		if (seen != null) RenderSystem.setShaderTexture(2, seen.texture)
		RenderSystem.setShaderTexture(3, over.blocks)
		RenderSystem.setShaderTexture(4, over.worst)
		val start = if (measured) { GL11.glFinish(); System.nanoTime() } else 0L
		blended(a <= 0.0)
		for (layer in farthest(height)) {
			// (A storm hides the higher layers behind it: they're drawn after it from over them. Its depth goes with the far ground's.)
			if (a > 0.0) RenderSystem.depthMask(layer == Layer.LOW)
			shader.safeGetUniform("CloudLayer").set(layerOf(layer, skies))
			shader.safeGetUniform("CloudFrom").set(from(over, at, layer))
			SurfaceSky.cube(modelView, projection)
		}
		if (measured) { GL11.glFinish(); cost[if (a > 0.0) 0 else 1] = (System.nanoTime() - start) / 1.0e6 }
		unblended()
		return true
	}

	/** The layers, the farthest from a camera [height] up first. */
	private fun farthest(height: Double): List<Layer> = Layer.entries.sortedByDescending { abs(it.base - height) }

	internal fun layerOf(layer: Layer, skies: Skies): FloatArray = floatArrayOf(layer.ordinal.toFloat(), layer.base.toFloat(),
		skies.tops[layer.ordinal] + if (style == AstronauticsConfig.CloudStyle.VANILLA) 0f else BODIED, layer.share.toFloat())

	/** How much higher than the game's flat ones a cloud of the other styles can stand (blocks). */
	internal const val BODIED = 48f

	/** The camera's cells of [layer]'s ([at]) from each square's middle, in cells of that square's: exact near, whatever the map's size. */
	internal fun from(over: Over, at: DoubleArray, layer: Layer): Matrix4f {
		val c = layer.ordinal
		val from = FloatArray(LEVELS * 2)
		for (l in 0 until LEVELS) for (k in 0..1) from[2 * l + k] = ((at[2 * c + k] - over.middles[l]!![2 * c + k]) / (1L shl l)).toFloat()
		return Matrix4f().set(from)
	}

	/** Drawn over what's there, hidden by what's nearer; [deep]: and hiding what's drawn after. */
	private fun blended(deep: Boolean) {
		RenderSystem.enableDepthTest()
		RenderSystem.depthFunc(GL11.GL_LEQUAL)
		RenderSystem.depthMask(deep)
		RenderSystem.disableCull()
		RenderSystem.enableBlend()
		RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA, GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA)
	}

	private fun unblended() {
		RenderSystem.depthMask(true)
		RenderSystem.enableCull()
		RenderSystem.disableBlend()
		RenderSystem.defaultBlendFunc()
	}

	private val NONE = floatArrayOf(0f, 0f, 0f, 0f)

	/** How much of the air's reddening of its star's light clouds show. */
	private const val REDDENED = 0.4

	/** How far the clouds follow the game's own as those darken (1: wholly). */
	private const val DIMMED = 0.6

	/**
	 * Where ([x], [z]) (blocks from the map's middle) is in each layer's own cells at [t], those carried on since they were
	 * last looked at by the wind there: all of a layer's go together, so they glide, each still whole. Which clouds are in
	 * them is the field's own say, wherever they've got to: made again before the wind elsewhere has put them far out.
	 */
	internal fun carried(over: Over, x: Double, z: Double, t: Double): DoubleArray {
		val field = over.field
		if (!over.last.isNaN() && t != over.last) {
			val speed = DoubleArray(6).also { field.blown(x, z, t, it) }
			for (k in 0 until 6) over.gone[k] += speed[k] * (t - over.last)
		}
		over.last = t
		return DoubleArray(6) { k -> (if (k and 1 == 0) x / field.cellX + field.across / 2 else z / field.cellZ + field.down / 2) - over.gone[k] }
	}

	/** What's been made since, put on the GPU. */
	internal fun take(over: Over) {
		for (l in 0 until LEVELS) over.making[l]?.takeIf { it.cells.isDone }?.let {
			over.making[l] = null
			if (over.cells == 0) over.cells = texture(GL30.GL_RGBA8, WIDE, WIDE * LEVELS, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, GL11.GL_NEAREST)
			RenderSystem.bindTexture(over.cells)
			unpack()
			val (bytes, most) = it.cells.join()
			GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, l * WIDE, WIDE, WIDE, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, BufferUtils.createByteBuffer(bytes.size).put(bytes).flip())
			if (over.blocks == 0) over.blocks = texture(GL30.GL_RGBA8, BLOCKS, BLOCKS * LEVELS, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, GL11.GL_NEAREST)
			RenderSystem.bindTexture(over.blocks)
			GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, l * BLOCKS, BLOCKS, BLOCKS, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, BufferUtils.createByteBuffer(most.size).put(most).flip())
			over.middles[l] = it.middle
			over.made[l] = it.t
		}
		over.looking?.takeIf { it.isDone }?.let {
			over.looking = null
			val skies = it.join()
			if (over.weather == 0) over.weather = texture(GL30.GL_RGB16F, SKY, SKY * LEVELS, GL11.GL_RGB, GL11.GL_FLOAT, GL11.GL_LINEAR)
			RenderSystem.bindTexture(over.weather)
			unpack()
			GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, SKY, SKY * LEVELS, GL11.GL_RGB, GL11.GL_FLOAT, BufferUtils.createFloatBuffer(skies.states.size).put(skies.states).flip())
			if (over.worst == 0) over.worst = texture(GL30.GL_RGB16F, SKY, SKY * LEVELS, GL11.GL_RGB, GL11.GL_FLOAT, GL11.GL_NEAREST)
			RenderSystem.bindTexture(over.worst)
			GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, SKY, SKY * LEVELS, GL11.GL_RGB, GL11.GL_FLOAT, BufferUtils.createFloatBuffer(skies.worst.size).put(skies.worst).flip())
			over.skies = skies
		}
	}

	/** Squares the camera's left the middle of, or made too long before [t], from the [first] of any use, begun again round it. */
	internal fun make(over: Over, at: DoubleArray, t: Double, first: Int = 0) {
		val gone = over.gone.copyOf()
		for (l in first until LEVELS) {
			if (over.making[l] != null) continue
			val step = 1L shl l
			val middle = over.middles[l]
			if (middle != null && abs(t - over.made[l]) < STALE && (0 until 6).all { abs(at[it] - middle[it]) <= STRAY * step }) continue
			// (On whole cells of the square's, so a far cell's the same one wherever it's seen from.)
			val now = LongArray(6) { (floor(at[it]).toLong()).floorDiv(step) * step }
			val corner = DoubleArray(6) { now[it] - WIDE / 2 * step + gone[it] }
			over.making[l] = Making(now, t, GalaxyWorld.async { over.field.patterns(corner, step, WIDE, t).let { arrayOf(it, blocks(it)) } })
		}
	}

	/** The weather over them all, looked at again if it's time. */
	private fun look(level: ClientLevel, over: Over, camera: Vec3, t: Double) {
		if (over.looking != null) return
		val last = over.skies
		if (last != null && abs(t - last.t) < LOOKED && abs(camera.x - last.x) < STRAY * over.field.cellX && abs(camera.z - last.z) < STRAY * over.field.cellZ) return
		over.looking = GalaxyWorld.async {
			val states = FloatArray(SKY * SKY * LEVELS * 3)
			var rain = 0.0
			var thunder = 0.0
			var n = 0
			for (l in 0 until LEVELS) {
				val spanX = over.field.cellX * WIDE * (1L shl l); val spanZ = over.field.cellZ * WIDE * (1L shl l)
				for (y in 0 until SKY) for (x in 0 until SKY) {
					val state = Weather.now(level, camera.x + ((x + 0.5) / SKY - 0.5) * spanX, camera.z + ((y + 0.5) / SKY - 0.5) * spanZ) ?: WeatherField.State.CLEAR
					states[n++] = state.cloud.toFloat(); states[n++] = state.rain.toFloat(); states[n++] = state.thunder.toFloat()
					rain = maxOf(rain, state.rain); thunder = maxOf(thunder, state.thunder)
				}
			}
			val all = WeatherField.State(1.0, rain, thunder)
			Skies(camera.x, camera.z, t, states, worst(states), FloatArray(3) { over.field.most(Layer.entries[it], all).toFloat() })
		}
	}

	/** Every level's let go (a world left). */
	fun forget() {
		overs.values.forEach(::drop)
		overs.clear()
		from.clear()
	}

	/** The most of each layer's pattern in each block of a square's [cells]. */
	private fun blocks(cells: ByteArray): ByteArray {
		val out = ByteArray(BLOCKS * BLOCKS * 4)
		for (y in 0 until WIDE) for (x in 0 until WIDE) for (c in 0..3) {
			val i = (y / BLOCK * BLOCKS + x / BLOCK) * 4 + c
			val v = cells[(y * WIDE + x) * 4 + c]
			if ((v.toInt() and 255) > (out[i].toInt() and 255)) out[i] = v
		}
		return out
	}

	/** The worst of the weather [states] within two of each: as bad as it gets in a block of cells over it, wherever that lies. */
	private fun worst(states: FloatArray): FloatArray = FloatArray(states.size) { i ->
		val c = i % 3; val x = i / 3 % SKY; val row = i / 3 / SKY; val level = row / SKY; val y = row % SKY
		var most = 0f
		for (b in maxOf(y - 2, 0)..minOf(y + 2, SKY - 1)) for (a in maxOf(x - 2, 0)..minOf(x + 2, SKY - 1)) most = maxOf(most, states[((level * SKY + b) * SKY + a) * 3 + c])
		most
	}

	internal fun drop(over: Over) {
		if (over.blocks != 0) RenderSystem.deleteTexture(over.blocks)
		if (over.worst != 0) RenderSystem.deleteTexture(over.worst)
		if (over.cells != 0) RenderSystem.deleteTexture(over.cells)
		if (over.weather != 0) RenderSystem.deleteTexture(over.weather)
	}

	internal fun unpack() {
		GlStateManager._pixelStore(GL11.GL_UNPACK_ROW_LENGTH, 0)
		GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_ROWS, 0)
		GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_PIXELS, 0)
		GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, 1)
	}

	internal fun texture(kind: Int, wide: Int, high: Int, format: Int, type: Int, filter: Int): Int {
		val texture = GL11.glGenTextures()
		RenderSystem.bindTexture(texture)
		unpack()
		GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, kind, wide, high, 0, format, type, null as ByteBuffer?)
		RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filter)
		RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, filter)
		RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE)
		RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE)
		return texture
	}
}
