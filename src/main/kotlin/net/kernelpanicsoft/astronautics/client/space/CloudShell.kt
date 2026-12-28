package net.kernelpanicsoft.astronautics.client.space

import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.physics.galaxy.CloudDrift
import net.kernelpanicsoft.astronautics.physics.galaxy.CloudField
import net.kernelpanicsoft.astronautics.physics.galaxy.CloudField.Layer
import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.WeatherField
import net.kernelpanicsoft.astronautics.space.GlobeMaps
import net.kernelpanicsoft.astronautics.space.LodTiles
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.Weather
import net.minecraft.client.CloudStatus
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.ShaderInstance
import net.neoforged.neoforge.client.event.RegisterShadersEvent
import org.joml.Matrix4f
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import org.lwjgl.opengl.GL30
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ForkJoinPool
import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.ceil
import kotlin.math.log2
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Planets' clouds seen from space (docs/space.md: clouds): all three layers, each a shell round the globe, from its bottom's
 * height over the ground's sea to the top of its tallest cloud, the same clouds in the same weather as from under them ([Clouds], [Weather]). Drawn over
 * its globe before its air, by cloud_shell.fsh: near, out of the same squares of cells as the ground's; farther, out of a
 * picture of the whole map's; and from so far that no one cloud's to be seen, by how much cloud there is.
 * In the player's style ([Clouds.style]).
 */
object CloudShell {
	/** How many cells of the map there are to a texel of the picture of it all (the last square's own cells). */
	private const val WHOLE = 1L shl (Clouds.LEVELS - 1)

	/** How many blocks there are to a texel of the weather, at most how many texels it's wide, and how often (seconds of play) it's looked at again. */
	private const val WEATHER = 4000.0
	private const val WIDEST = 2048
	private const val LOOKED = 120.0

	/** A pixel as many of the picture's texels wide as this, nothing of the cells is seen (cloud_shell.fsh's). */
	private const val BLURRED = 5.0

	/** How many planets' are kept. */
	private const val KEPT = 4

	/** A planet seen bigger than this (its radius over its distance): all the view's drawn, not a square round it. */
	private const val WIDE = 0.5

	private var SHADER: ShaderInstance? = null

	/** The one for the styles whose clouds have bodies to them. */
	private var SOFT: ShaderInstance? = null

	fun registerShaders(event: RegisterShadersEvent) {
		event.registerShader(ShaderInstance(event.resourceProvider, CreateAstronautics.id("cloud_shell"), DefaultVertexFormat.POSITION)) { SHADER = it }
		event.registerShader(ShaderInstance(event.resourceProvider, CreateAstronautics.id("cloud_shell_soft"), DefaultVertexFormat.POSITION)) { SOFT = it }
	}

	/** A picture on its way: [wide] by [high] texels. */
	private class Picture<T>(val wide: Int, val high: Int, val t: Double, val made: CompletableFuture<T>)

	/** One planet's: its [squares], its weather's and its whole map's pictures. */
	private class Shell(val sky: Weather.Above) {
		val squares = Clouds.Over(sky.clouds)
		var looking: Picture<FloatArray>? = null
		var weather = 0
		var looked = Double.NEGATIVE_INFINITY

		/** How high the low clouds stand in the worst of it. */
		var stands = 0f
		var painting: Picture<ByteArray>? = null
		var whole = 0

		/** The winds of the rounds the whole map's clouds are drawn in ([CloudDrift]), those being worked out, and the texture they're in. */
		var blowing: Picture<FloatArray>? = null
		var coming: Array<CloudDrift.Round>? = null
		var rounds: Array<CloudDrift.Round>? = null
		var winds = 0

		fun drop() {
			Clouds.drop(squares)
			if (weather != 0) RenderSystem.deleteTexture(weather)
			if (whole != 0) RenderSystem.deleteTexture(whole)
			if (winds != 0) RenderSystem.deleteTexture(winds)
		}
	}

	private val shells = object : LinkedHashMap<String, Shell>(16, 0.75f, true) {
		override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Shell>): Boolean = (size > KEPT).also { if (it) eldest.value.drop() }
	}

	/** Whether the planet [name] (its star's number and path)'s clouds are drawn with all that's seen of them there (tests). */
	fun drawn(name: String): Boolean = shells[name]?.let { it.weather != 0 && it.whole != 0 && it.winds != 0 && it.squares.middles.last() != null } == true

	/** Every planet's let go (a world left). */
	fun forget() {
		shells.values.forEach { it.drop() }
		shells.clear()
	}

	/**
	 * Over [body]'s globe ([name]: its star's number and path), just drawn, the camera [toCamera] from its middle (its system's
	 * blocks, along the axes [modelView] turns from), over the place [chart] has; its star's way [light]. [depth]: what put its
	 * voxels on the screen, whose depth's still there, their peaks standing through; null if there are none.
	 */
	fun over(level: ClientLevel, star: Long, body: PlayBody, name: String, chart: GlobeChart, toCamera: DoubleArray, spin: Double, light: DoubleArray,
			modelView: Matrix4f, projection: Matrix4f, depth: Matrix4f?) {
		val style = Clouds.style
		val bodied = style != AstronauticsConfig.CloudStyle.VANILLA
		val shader = (if (bodied) SOFT else SHADER) ?: return
		val mc = Minecraft.getInstance()
		if (mc.options.cloudsType == CloudStatus.OFF || body.body?.let(GlobeMaps::mapped) != true) return
		val air = SpaceAir.of(star, body) ?: return
		val shape = GlobeMaps.shapeOf(body)
		val globe = shape.globe ?: return
		val shell = shells[name] ?: Shell(Weather.above(level, star, body, shape, LodTiles.clientSurface(star, body.path)?.dimension) ?: return).also { shells[name] = it }
		val field = shell.sky.clouds
		val t = SpaceClock.seconds(level, mc.timer.getGameTimeDeltaPartialTick(false))
		val radius = SphereFrames.trueRadius(body)
		val far = sqrt(toCamera.sumOf { it * it }) * SphereFrames.SYSTEM_GRID
		val height = far - radius
		if (height <= Layer.HIGH.base) return
		// (Its place on the ground, in blocks from the map's middle, and in each layer's cells.)
		val x = (chart.u - 0.5) * shape.side
		val z = (chart.v - 0.5) * shape.sideZ
		val at = Clouds.carried(shell.squares, x, z, t)
		val pixel = 2.0 / (abs(projection.m11().toDouble()) * mc.mainRenderTarget.height)
		// (The squares fine enough to be of use from this high up, if any cell's to be seen at all.)
		val cells = height * pixel < BLURRED * WHOLE * field.cellX
		val first = ceil(log2(maxOf(height / field.cellX / Clouds.USED, 1.0))).toInt().coerceIn(0, Clouds.LEVELS - 1)
		Clouds.take(shell.squares)
		if (cells) {
			Clouds.make(shell.squares, at, t, first)
			if (shell.whole == 0 && shell.painting == null) paint(shell, field)
			blow(shell, t)
		}
		look(shell, level, shape.side, shape.sideZ, t)
		take(shell)
		if (shell.weather == 0) return
		var there = Clouds.LEVELS
		while (there > first && shell.squares.middles[there - 1] != null) there--

		val f = DoubleArray(9).also { chart.frame(spin, it) }
		// (The view from the ground's east, up and south there, as its voxels' is.)
		val turned = Matrix4f(modelView).mul(Matrix4f(
			f[3].toFloat(), f[4].toFloat(), f[5].toFloat(), 0f,
			f[0].toFloat(), f[1].toFloat(), f[2].toFloat(), 0f,
			-f[6].toFloat(), -f[7].toFloat(), -f[8].toFloat(), 0f,
			0f, 0f, 0f, 1f))
		fun along(k: Int) = (light[0] * f[k] + light[1] * f[k + 1] + light[2] * f[k + 2]).toFloat()
		// (And those along the globe's own axes.)
		val g = DoubleArray(9).also { globe.frame(x, z, it) }
		shader.safeGetUniform("CloudGlobe").set(Matrix4f(
			g[3].toFloat(), g[4].toFloat(), g[5].toFloat(), 0f,
			g[0].toFloat(), g[1].toFloat(), g[2].toFloat(), 0f,
			-g[6].toFloat(), -g[7].toFloat(), -g[8].toFloat(), 0f,
			0f, 0f, 0f, 1f))
		shader.safeGetUniform("CloudDepth").set(depth ?: projection)
		shader.safeGetUniform("CloudCell").set(field.cellX.toFloat(), field.cellZ.toFloat(), radius.toFloat(), height.toFloat())
		shader.safeGetUniform("CloudMap").set(shape.half.toFloat(), x.toFloat(), z.toFloat(), VoxelLod.trueFrom(height, radius).toFloat())
		shader.safeGetUniform("CloudAir").set(air.air[0].toFloat(), air.air[1].toFloat(), air.air[2].toFloat(), 0f)
		RenderSystem.setShader { shader }
		RenderSystem.setShaderTexture(0, shell.squares.cells)
		RenderSystem.setShaderTexture(1, shell.weather)
		RenderSystem.setShaderTexture(2, shell.whole)
		RenderSystem.setShaderTexture(3, shell.winds)
		if (depth != null) RenderSystem.enableDepthTest() else RenderSystem.disableDepthTest()
		RenderSystem.depthFunc(GL11.GL_LEQUAL)
		RenderSystem.depthMask(false)
		RenderSystem.disableCull()
		RenderSystem.enableBlend()
		RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA, GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA)
		val top = (radius + Layer.HIGH.base) / far
		val (low, middle, highest) = Layer.entries
		shader.safeGetUniform("CloudBase").set(low.base.toFloat(), middle.base.toFloat(), highest.base.toFloat(), pixel.toFloat())
		shader.safeGetUniform("CloudShare").set(low.share.toFloat(), middle.share.toFloat(), highest.share.toFloat(), 0f)
		shader.safeGetUniform("CloudBlown").set(low.blown.toFloat(), middle.blown.toFloat(), highest.blown.toFloat(), 0f)
		shell.rounds?.forEachIndexed { of, round ->
			shader.safeGetUniform("CloudRound$of").set(round.age(t).coerceIn(-CloudDrift.LASTS, CloudDrift.LASTS).toFloat(), maxOf(round.much(t), 1.0e-3).toFloat(), 0f, 0f)
			for ((way, axis) in listOf("East" to field.across, "South" to field.down).withIndex()) {
				val from = Layer.entries.map { round.start(it, way).mod(axis.second).toFloat() }
				shader.safeGetUniform("Cloud${axis.first}$of").set(from[0], from[1], from[2], 0f)
			}
		}
		shader.safeGetUniform("CloudThere").set(there.toFloat(), if (shell.whole != 0 && shell.winds != 0) 1f else 0f, 0f, 0f)
		shader.safeGetUniform("CloudSun").set(along(3), along(0), -along(6), shell.stands + if (bodied) Clouds.BODIED else 0f)
		if (bodied) shader.safeGetUniform("CloudStyle").set(style.ordinal.toFloat(), 0f, 0f, 0f)
		for (c in 0..2) {
			val from = FloatArray(Clouds.LEVELS * 2)
			for (l in there until Clouds.LEVELS) for (k in 0..1) from[2 * l + k] = ((at[2 * c + k] - shell.squares.middles[l]!![2 * c + k]) / (1L shl l)).toFloat()
			shader.safeGetUniform("CloudFrom$c").set(Matrix4f().set(from))
		}
		if (top > WIDE) SurfaceSky.cube(turned, projection) else SpaceAir.square(doubleArrayOf(0.0, far, 0.0), far, tan(asin(top)) * 1.02, turned, projection)
		RenderSystem.defaultBlendFunc()
		RenderSystem.enableDepthTest()
	}

	/** A few threads for what's worked out of a whole map at once: all of them, and the game would stand still. */
	private val workers = ForkJoinPool(maxOf(1, Runtime.getRuntime().availableProcessors() / 4), { pool ->
		ForkJoinPool.defaultForkJoinWorkerThreadFactory.newThread(pool).apply { name = "Astronautics clouds"; priority = Thread.MIN_PRIORITY }
	}, null, false)

	private fun <T> all(make: () -> T): CompletableFuture<T> = CompletableFuture.supplyAsync(make, workers)

	/** The whole map's patterns begun. */
	private fun paint(shell: Shell, field: CloudField) {
		val wide = (field.across / WHOLE).toInt()
		val high = (field.down / WHOLE).toInt()
		shell.painting = Picture(wide, high, 0.0, all {
			val out = ByteArray(wide * high * 4)
			IntStream.range(0, high).parallel().forEach { y ->
				for (layer in Layer.entries) for (x in 0 until wide)
					out[(y * wide + x) * 4 + layer.ordinal] = (field.pattern(layer, x * WHOLE + WHOLE / 2, y * WHOLE + WHOLE / 2, WHOLE) * 255.0 + 0.5).toInt().toByte()
				for (x in 0 until wide) out[(y * wide + x) * 4 + 3] = (field.broad(x * WHOLE + WHOLE / 2, y * WHOLE + WHOLE / 2, WHOLE) * 255.0 + 0.5).toInt().toByte()
			}
			out
		})
	}

	/** The winds of the rounds there are at [t] over the whole map, if they aren't those that are drawn. */
	private fun blow(shell: Shell, t: Double) {
		val drift = shell.sky.clouds.drift ?: return
		val now = drift.rounds(t)
		if (shell.blowing != null || shell.rounds?.get(0)?.number == now[0].number) return
		shell.coming = now
		shell.blowing = Picture(CloudDrift.ACROSS, CloudDrift.DOWN + 1, t, all { drift.picture(t) })
	}

	/** The weather over the whole map looked at again, if it's time. */
	private fun look(shell: Shell, level: ClientLevel, side: Int, sideZ: Int, t: Double) {
		if (shell.looking != null || abs(t - shell.looked) < LOOKED && shell.weather != 0) return
		val wide = (side / WEATHER).roundToInt().coerceIn(64, WIDEST)
		val high = wide / 2
		val now = shell.sky.now(level)
		shell.looking = Picture(wide, high, t, all {
			val out = FloatArray(wide * high * 3)
			IntStream.range(0, high).parallel().forEach { y ->
				for (x in 0 until wide) {
					val state = now(((x + 0.5) / wide - 0.5) * side, ((y + 0.5) / high - 0.5) * sideZ)
					val n = (y * wide + x) * 3
					out[n] = state.cloud.toFloat(); out[n + 1] = state.rain.toFloat(); out[n + 2] = state.thunder.toFloat()
				}
			}
			out
		})
	}

	/** What's been made since, put on the GPU. */
	private fun take(shell: Shell) {
		shell.looking?.takeIf { it.made.isDone }?.let {
			shell.looking = null
			shell.looked = it.t
			val values = it.made.join()
			fun worst(part: Int): Double { var most = 0f; for (n in part until values.size step 3) most = maxOf(most, values[n]); return most.toDouble() }
			val worst = WeatherField.State(1.0, worst(1), worst(2))
			shell.stands = shell.sky.clouds.most(Layer.LOW, worst).toFloat()
			val fresh = shell.weather == 0
			if (fresh) shell.weather = Clouds.texture(GL30.GL_RGB16F, it.wide, it.high, GL11.GL_RGB, GL11.GL_FLOAT, GL11.GL_LINEAR)
			RenderSystem.bindTexture(shell.weather)
			Clouds.unpack()
			GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, it.wide, it.high, GL11.GL_RGB, GL11.GL_FLOAT, BufferUtils.createFloatBuffer(values.size).put(values).flip())
			GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D)
			// (Round the map from east to west; smaller ones for from afar.)
			RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT)
			RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 1000)
			RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR)
		}
		shell.blowing?.takeIf { it.made.isDone }?.let {
			shell.blowing = null
			val values = it.made.join()
			if (shell.winds == 0) shell.winds = Clouds.texture(GL30.GL_RGBA32F, it.wide, it.high, GL11.GL_RGBA, GL11.GL_FLOAT, GL11.GL_LINEAR)
			RenderSystem.bindTexture(shell.winds)
			Clouds.unpack()
			GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, it.wide, it.high, GL11.GL_RGBA, GL11.GL_FLOAT, BufferUtils.createFloatBuffer(values.size).put(values).flip())
			RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT)
			shell.rounds = shell.coming
		}
		shell.painting?.takeIf { it.made.isDone }?.let {
			shell.painting = null
			val bytes = it.made.join()
			shell.whole = Clouds.texture(GL30.GL_RGBA8, it.wide, it.high, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, GL11.GL_NEAREST)
			Clouds.unpack()
			GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, it.wide, it.high, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, BufferUtils.createByteBuffer(bytes.size).put(bytes).flip())
		}
	}
}
