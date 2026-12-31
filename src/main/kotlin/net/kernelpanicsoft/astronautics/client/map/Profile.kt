package net.kernelpanicsoft.astronautics.client.map

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexFormat
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.space.Globes
import net.kernelpanicsoft.astronautics.map.MapKey
import net.kernelpanicsoft.astronautics.map.Satellites
import net.kernelpanicsoft.astronautics.physics.galaxy.GuyouMap
import net.kernelpanicsoft.astronautics.physics.galaxy.Survey
import net.kernelpanicsoft.astronautics.space.GlobeFaces
import net.kernelpanicsoft.astronautics.space.GlobeMaps
import net.kernelpanicsoft.astronautics.world.PlanetNoise
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.GameRenderer
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.core.Registry
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.biome.Biome
import org.joml.FrustumIntersection
import org.joml.Matrix4f
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import java.util.concurrent.CompletableFuture
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Ground nobody's seen, on the map (docs/space.md: The ground's map): its profile, the lie of its land and seas in greys and nothing more, from
 * its globe's map (GlobeMaps, a cell of it thousands of blocks). Under what's been seen on the painted ground ([of]); and over
 * its globe near by, with what's been seen on that ([seen]).
 */
object Profile {
	/** The whole ground's picture's size. */
	private const val WIDE = 2048
	private const val HIGH = 1024

	/** A planet's: its picture in greys, its ground's own colours (lit, ABGR) to be shown where it's been surveyed, and the picture of those that has been. */
	private class Made(val map: GlobeMaps.Map, val name: String) {
		val grey = Texture("$name/grey")
		val land = Texture("$name/land")
		@Volatile var colours: IntArray? = null
		var survey: Survey? = null
	}

	/** A picture made off the game's thread: the last that's done shown till the next is. */
	private class Texture(name: String) {
		private val id = CreateAstronautics.id("map/profile/$name")
		private var coming: CompletableFuture<NativeImage>? = null
		private var here = false
		val busy: Boolean get() = coming != null
		fun make(paint: () -> NativeImage) { coming = CompletableFuture.supplyAsync(paint, Util.backgroundExecutor()) }

		fun get(): ResourceLocation? {
			coming?.takeIf { it.isDone }?.let { done ->
				coming = null
				runCatching { done.join() }.onFailure { CreateAstronautics.LOGGER.warn("Map: no profile {}", id, it) }.getOrNull()?.let { image ->
					Minecraft.getInstance().textureManager.register(id, DynamicTexture(image).also { it.setFilter(true, false) })
					GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE)
					GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE)
					here = true
				}
			}
			return id.takeIf { here }
		}

		fun close() {
			coming?.thenAccept { it.close() }
			if (here) Minecraft.getInstance().textureManager.release(id)
			coming = null; here = false
		}
	}

	/** The planets' last looked at. */
	private val made = LinkedHashMap<Satellites.Planet, Made>(4, 0.75f, true)
	private const val KEPT = 3

	private fun made(planet: Satellites.Planet, shape: PlanetNoise.Shape, ask: Boolean): Made? {
		val now = (if (ask) GlobeMaps.clientMap(planet.star, planet.path) else GlobeMaps.received[planet.star to planet.path]) ?: return null
		made[planet]?.let { if (it.map === now) return it else it.close() }
		val biomes = Minecraft.getInstance().level?.registryAccess()?.registryOrThrow(Registries.BIOME) ?: return null
		return Made(now, "${planet.star.toULong().toString(16)}/${planet.path.lowercase().replace(Regex("[^a-z0-9/._-]"), "_")}").also { new ->
			made[planet] = new
			while (made.size > KEPT) made.entries.first().let { (key, old) -> old.close(); made.remove(key) }
			new.grey.make { paint(new, shape.globe, biomes) }
		}
	}

	private fun Made.close() { grey.close(); land.close() }

	/** [planet]'s ground all laid out, edge to edge, in greys (null: it's still to come, its map asked for if it's to be: [ask]). */
	fun of(planet: Satellites.Planet, shape: PlanetNoise.Shape, ask: Boolean): ResourceLocation? = made(planet, shape, ask)?.grey?.get()

	/** The same in its own colours where it's in [survey], and nothing where it isn't. */
	fun land(planet: Satellites.Planet, shape: PlanetNoise.Shape, survey: Survey): ResourceLocation? {
		val made = made(planet, shape, false) ?: return null
		val colours = made.colours ?: return null
		if (made.survey !== survey && !made.land.busy) {
			made.survey = survey
			made.land.make { cut(colours, survey) }
		}
		return made.land.get()
	}

	/** [colours] where they're in [survey]. */
	private fun cut(colours: IntArray, survey: Survey): NativeImage {
		val image = NativeImage(WIDE, HIGH, false)
		for (j in 0 until HIGH) for (i in 0 until WIDE) {
			val a = (255 * cover(survey, (i + 0.5) / WIDE, (j + 0.5) / HIGH)).toInt()
			image.setPixelRGBA(i, j, (a shl 24) or (colours[j * WIDE + i] and 0xFFFFFF))
		}
		return image
	}

	/** How much ([u], [v]) (0 to 1 across the ground and down it) is in [survey], its cells' corners rounded off: 0 to 1. */
	fun cover(survey: Survey, u: Double, v: Double): Double {
		val x = u * Survey.WIDE; val y = v * Survey.HIGH
		val i = floor(x).toInt(); val j = floor(y).toInt()
		if (i < -1 || j < -1 || i > Survey.WIDE || j > Survey.HIGH) return 0.0
		// (A curve through the nine round it: a strip aslant hasn't its cells' steps.)
		fun by(f: Double, at: Int) = when (at) { -1 -> 0.5 * (1 - f) * (1 - f); 0 -> 0.75 - (f - 0.5) * (f - 0.5); else -> 0.5 * f * f }
		var c = 0.0
		for (dj in -1..1) for (di in -1..1) if (survey.cells[Survey.beside(i + di, j + dj)].toInt() != 0) c += by(x - i, di) * by(y - j, dj)
		val t = ((c - 0.3) / 0.4).coerceIn(0.0, 1.0)
		return t * t * (3 - 2 * t)
	}

	/** The grey (0 to 255) of ground [above] its sea (blocks), or of sea by how much of it's under that ([wet], 0 to 1). */
	fun grey(above: Double, wet: Double): Double = LAND + (above * 0.22).coerceIn(-14.0, 60.0) * (1.0 - wet) + (SEA - LAND) * wet

	/** How much of a place [wet] of whose ground's under its sea is drawn as sea: its shores sharpened. */
	fun shore(wet: Double): Double { val t = ((wet - 0.35) / 0.3).coerceIn(0.0, 1.0); return t * t * (3 - 2 * t) }

	private const val LAND = 92.0
	private const val SEA = 48.0

	private fun paint(made: Made, globe: GuyouMap, biomes: Registry<Biome>): NativeImage {
		val map = made.map
		val texels = map.texels()
		val colour = Globes.colours(map, texels, biomes)
		val colours = IntArray(WIDE * HIGH)
		val t = GlobeMaps.TEXEL
		fun wet(i: Int) = texels[i * t + 2].toInt() != 0
		fun high(i: Int) = map.y(texels[i * t + if (wet(i)) 3 else 1]).toDouble()
		var heights = FloatArray(WIDE * HIGH)
		var wets = FloatArray(WIDE * HIGH)
		val out = DoubleArray(3); val n = DoubleArray(3); val m = DoubleArray(3); val on = DoubleArray(2)
		val size = GlobeFaces.SIZE
		for (j in 0 until HIGH) for (i in 0 until WIDE) {
			globe.toGlobe(((i + 0.5) / WIDE * 2.0 - 1.0) * globe.half, ((j + 0.5) / HIGH - 0.5) * globe.half, out)
			n[0] = -out[0]; n[1] = out[2]; n[2] = out[1]
			val face = GlobeFaces.on(n, on)
			val x = on[0] - 0.5; val y = on[1] - 0.5
			val x0 = floor(x).toInt(); val y0 = floor(y).toInt()
			var h = 0.0; var w = 0.0
			var red = 0.0; var green = 0.0; var blue = 0.0
			for (k in 0 until 4) {
				val cx = x0 + (k and 1); val cy = y0 + (k shr 1)
				var at = (face * size + cy) * size + cx
				// (Past its face's edge: its neighbour's.)
				if (cx !in 0 until size || cy !in 0 until size) {
					GlobeFaces.out(face, GlobeFaces.middle(cx), GlobeFaces.middle(cy), m)
					val f = GlobeFaces.on(m, on)
					at = (f * size + on[1].toInt().coerceIn(0, size - 1)) * size + on[0].toInt().coerceIn(0, size - 1)
				}
				val by = (if (k and 1 == 0) 1.0 - (x - x0) else x - x0) * (if (k shr 1 == 0) 1.0 - (y - y0) else y - y0)
				h += by * high(at)
				if (wet(at)) w += by
				val c = colour(at)
				red += by * ((c shr 16) and 0xFF); green += by * ((c shr 8) and 0xFF); blue += by * (c and 0xFF)
			}
			colours[j * WIDE + i] = (blue.toInt() shl 16) or (green.toInt() shl 8) or red.toInt()
			heights[j * WIDE + i] = h.toFloat(); wets[j * WIDE + i] = w.toFloat()
		}
		heights = smooth(heights); wets = smooth(wets)
		val image = NativeImage(WIDE, HIGH, false)
		// (Lit from the top left, as the painted map's slopes are, and as steep.)
		val block = 2.0 * globe.half / WIDE / STEEPER
		for (j in 0 until HIGH) for (i in 0 until WIDE) {
			fun at(i: Int, j: Int) = heights[j.coerceIn(0, HIGH - 1) * WIDE + i.mod(WIDE)]
			val across = (at(i + 1, j) - at(i - 1, j)) / 2.0 / block; val down = (at(i, j + 1) - at(i, j - 1)) / 2.0 / block
			val light = (1.0 + 0.7 * (across + down) / sqrt(1.0 + across * across + down * down)).coerceIn(0.55, 1.45)
			val g = (grey(heights[j * WIDE + i].toDouble() - map.seaLevel, shore(wets[j * WIDE + i].toDouble())) * light).toInt().coerceIn(0, 255)
			image.setPixelRGBA(i, j, (0xFF shl 24) or (g shl 16) or (g shl 8) or g)
			val c = colours[j * WIDE + i]
			fun part(at: Int) = (((c shr at) and 0xFF) * light).toInt().coerceIn(0, 255) shl at
			colours[j * WIDE + i] = part(16) or part(8) or part(0)
		}
		made.colours = colours
		return image
	}

	/** [from] with the corners its cells leave in it rounded off. */
	private fun smooth(from: FloatArray): FloatArray {
		var now = from
		repeat(2) {
			for (step in listOf(1 to 0, 0 to 1)) {
				val last = now
				now = FloatArray(last.size)
				for (j in 0 until HIGH) for (i in 0 until WIDE) {
					fun at(k: Int) = last[(j + k * step.second).coerceIn(0, HIGH - 1) * WIDE + (i + k * step.first).mod(WIDE)]
					now[j * WIDE + i] = (at(-2) + 4 * at(-1) + 6 * at(0) + 4 * at(1) + at(2)) / 16f
				}
			}
		}
		return now
	}

	/** How much steeper than they are its slopes are lit as: they're of thousands of blocks. */
	private const val STEEPER = 24.0

	/** How finely what's been seen is bent round its globe: a tile's cells a side. */
	private const val CELLS = 6

	/**
	 * What's been seen of a globe's ground ([textures], on [shape]) laid on it: at [centre], [radius] across, turned [spin], [light]'s way to its star;
	 * [alpha] of it; a block [pixel]s of the screen.
	 */
	fun seen(textures: MapTextures, shape: PlanetNoise.Shape, centre: DoubleArray, radius: Double, spin: Double, light: DoubleArray, alpha: Double, pixel: Double,
			modelView: Matrix4f, projection: Matrix4f, levels: IntRange = 0..GroundMap.TOP) {
		val c = cos(spin); val s = sin(spin)
		val out = DoubleArray(3)
		val at = DoubleArray((CELLS + 1) * (CELLS + 1) * 3)
		val lit = DoubleArray((CELLS + 1) * (CELLS + 1))
		// (Whether any of a tile's on the near side and in view, the camera at the origin: what isn't is not asked for.)
		val view = FrustumIntersection(Matrix4f(projection).mul(modelView))
		val nine = DoubleArray(27)
		fun shows(key: MapKey): Boolean {
			var most = -1.0
			for (k in 0 until 9) {
				shape.globe.toGlobe(key.blockX + key.span * (k % 3) / 2.0, key.blockZ + key.span * (k / 3) / 2.0, out)
				val x = -out[0]; val y = out[2]; val z = out[1]
				val wx = x * c + z * s; val wz = z * c - x * s
				nine[k * 3] = centre[0] + wx * radius; nine[k * 3 + 1] = centre[1] + y * radius; nine[k * 3 + 2] = centre[2] + wz * radius
				most = maxOf(most, -(wx * nine[k * 3] + y * nine[k * 3 + 1] + wz * nine[k * 3 + 2]))
			}
			if (most <= 0.0) return false
			val round = (0 until 9).maxOf { k -> sqrt((0..2).sumOf { (nine[k * 3 + it] - nine[12 + it]).let { d -> d * d } }) }
			return view.testSphere(nine[12].toFloat(), nine[13].toFloat(), nine[14].toFloat(), (1.1 * round).toFloat())
		}
		fun lay(key: MapKey) {
			if (levels.first > 0 && !shows(key)) return
			val id = textures.of(key) ?: return
			// (Finer, where a pixel of it's more than one of the screen's, once all of that's here.)
			if (key.level > levels.first && (1L shl key.level) * pixel > 1.5) {
				val under = (0 until 4).map { MapKey(key.level - 1, key.x * 2 + (it and 1), key.z * 2 + (it shr 1)) }
				if (under.count { (levels.first == 0 || shows(it)) && textures.of(it) == null && !textures.isNothing(it) } == 0) { under.forEach(::lay); return }
			}
			for (i in 0..CELLS) for (j in 0..CELLS) {
				val k = i * (CELLS + 1) + j
				shape.globe.toGlobe(key.blockX + key.span * j.toDouble() / CELLS, key.blockZ + key.span * i.toDouble() / CELLS, out)
				val x = -out[0]; val y = out[2]; val z = out[1]
				at[k * 3] = x * c + z * s; at[k * 3 + 1] = y; at[k * 3 + 2] = z * c - x * s
				lit[k] = 0.04 + 0.96 * maxOf(0.0, at[k * 3] * light[0] + y * light[1] + at[k * 3 + 2] * light[2])
			}
			RenderSystem.setShaderTexture(0, id)
			RenderSystem.setShader(GameRenderer::getPositionTexColorShader)
			val builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR)
			for (i in 0 until CELLS) for (j in 0 until CELLS) {
				val first = i * (CELLS + 1) + j
				// (Its near side only: the camera's at the origin.)
				if ((0..2).sumOf { at[first * 3 + it] * (centre[it] + at[first * 3 + it] * radius) } >= 0.0) continue
				for ((down, across) in CORNERS) {
					val k = first + down * (CELLS + 1) + across
					val l = lit[k].toFloat()
					builder.addVertex(modelView, (centre[0] + at[k * 3] * radius).toFloat(), (centre[1] + at[k * 3 + 1] * radius).toFloat(), (centre[2] + at[k * 3 + 2] * radius).toFloat())
						.setUv((j + across) / CELLS.toFloat(), (i + down) / CELLS.toFloat()).setColor(l, l, l, alpha.toFloat())
				}
			}
			Globes.upload(builder, projection)
		}
		if (levels.first > 0 && WHOLE_BLOCKS * shape.side / GlobeMaps.EARTH_SIDE * pixel < 1.5) return
		val shift = 8 + levels.last
		for (tz in (-shape.halfZ shr shift)..((shape.halfZ - 1) shr shift)) for (tx in (-shape.half shr shift)..((shape.half - 1) shr shift)) lay(MapKey(levels.last, tx, tz))
	}

	/** How many blocks of Earth's ground a pixel of the whole ground's picture is. */
	private const val WHOLE_BLOCKS = 3906.0

	/** The whole ground's cells it's bent round its globe in; and where their corners are on that, each way out as Globes has it. */
	private const val ACROSS = 128
	private const val DOWN = 64
	private val corners by lazy {
		val out = DoubleArray(3)
		val unit = GuyouMap(1.0)
		DoubleArray((ACROSS + 1) * (DOWN + 1) * 3).also { all ->
			for (j in 0..DOWN) for (i in 0..ACROSS) {
				unit.toGlobe(i * 2.0 / ACROSS - 1, j / DOWN.toDouble() - 0.5, out)
				val k = (j * (ACROSS + 1) + i) * 3
				all[k] = -out[0]; all[k + 1] = out[2]; all[k + 2] = out[1]
			}
		}
	}

	/** [picture], all of a globe's ground, laid on it as [seen] lays what's been seen. */
	fun whole(picture: ResourceLocation, centre: DoubleArray, radius: Double, spin: Double, light: DoubleArray, alpha: Double, modelView: Matrix4f, projection: Matrix4f) {
		val c = cos(spin); val s = sin(spin)
		RenderSystem.setShaderTexture(0, picture)
		RenderSystem.setShader(GameRenderer::getPositionTexColorShader)
		val builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR)
		for (j in 0 until DOWN) for (i in 0 until ACROSS) {
			val first = (j * (ACROSS + 1) + i) * 3
			val fx = corners[first] * c + corners[first + 2] * s; val fy = corners[first + 1]; val fz = corners[first + 2] * c - corners[first] * s
			if (fx * (centre[0] + fx * radius) + fy * (centre[1] + fy * radius) + fz * (centre[2] + fz * radius) >= 0.0) continue
			for ((down, across) in CORNERS) {
				val k = ((j + down) * (ACROSS + 1) + i + across) * 3
				val x = corners[k] * c + corners[k + 2] * s; val y = corners[k + 1]; val z = corners[k + 2] * c - corners[k] * s
				val l = (0.04 + 0.96 * maxOf(0.0, x * light[0] + y * light[1] + z * light[2])).toFloat()
				builder.addVertex(modelView, (centre[0] + x * radius).toFloat(), (centre[1] + y * radius).toFloat(), (centre[2] + z * radius).toFloat())
					.setUv((i + across) / ACROSS.toFloat(), (j + down) / DOWN.toFloat()).setColor(l, l, l, alpha.toFloat())
			}
		}
		Globes.upload(builder, projection)
	}

	private val CORNERS = listOf(0 to 0, 1 to 0, 1 to 1, 0 to 1)
}
