package net.kernelpanicsoft.astronautics.client.map

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexFormat
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.space.Globes
import net.kernelpanicsoft.astronautics.map.MapKey
import net.kernelpanicsoft.astronautics.physics.galaxy.GuyouMap
import net.kernelpanicsoft.astronautics.space.GlobeFaces
import net.kernelpanicsoft.astronautics.space.GlobeMaps
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.world.PlanetNoise
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.GameRenderer
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.resources.ResourceLocation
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

	private var map: GlobeMaps.Map? = null
	private var coming: CompletableFuture<NativeImage>? = null
	private var made: ResourceLocation? = null
	private val ID = CreateAstronautics.id("map/profile")

	/** [planet]'s ground all laid out, edge to edge (null: it's still to come, its map asked for if it's to be: [ask]). */
	fun of(planet: PlanetGravity.Planet, ask: Boolean): ResourceLocation? {
		val now = (if (ask) GlobeMaps.clientMap(planet.star, planet.body.path) else GlobeMaps.received[planet.star to planet.body.path]) ?: return null
		if (now !== map) {
			coming?.thenAccept { it.close() }
			map = now
			made = null
			val globe = planet.shape.globe
			coming = CompletableFuture.supplyAsync({ paint(now, globe) }, Util.backgroundExecutor())
		}
		coming?.takeIf { it.isDone }?.let { done ->
			coming = null
			runCatching { done.join() }.onFailure { CreateAstronautics.LOGGER.warn("Map: no profile of {}", planet.body.path, it) }.getOrNull()?.let { image ->
				Minecraft.getInstance().textureManager.register(ID, DynamicTexture(image).also { it.setFilter(true, false) })
				GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE)
				GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE)
				made = ID
			}
		}
		return made
	}

	/** The grey (0 to 255) of ground [above] its sea (blocks), or of sea by how much of it's under that ([wet], 0 to 1). */
	fun grey(above: Double, wet: Double): Double = LAND + (above * 0.22).coerceIn(-14.0, 60.0) * (1.0 - wet) + (SEA - LAND) * wet

	/** How much of a place [wet] of whose ground's under its sea is drawn as sea: its shores sharpened. */
	fun shore(wet: Double): Double { val t = ((wet - 0.35) / 0.3).coerceIn(0.0, 1.0); return t * t * (3 - 2 * t) }

	private const val LAND = 92.0
	private const val SEA = 48.0

	private fun paint(map: GlobeMaps.Map, globe: GuyouMap): NativeImage {
		val texels = map.texels()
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
			}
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
		}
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
			modelView: Matrix4f, projection: Matrix4f) {
		val c = cos(spin); val s = sin(spin)
		val out = DoubleArray(3)
		val at = DoubleArray((CELLS + 1) * (CELLS + 1) * 3)
		val lit = DoubleArray((CELLS + 1) * (CELLS + 1))
		fun lay(key: MapKey) {
			val id = textures.of(key) ?: return
			// (Finer, where a pixel of it's more than one of the screen's, once all of that's here.)
			if (key.level > 0 && (1L shl key.level) * pixel > 1.5) {
				val under = (0 until 4).map { MapKey(key.level - 1, key.x * 2 + (it and 1), key.z * 2 + (it shr 1)) }
				if (under.count { textures.of(it) == null && !textures.isNothing(it) } == 0) { under.forEach(::lay); return }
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
		val shift = 8 + GroundMap.TOP
		for (tz in (-shape.halfZ shr shift)..((shape.halfZ - 1) shr shift)) for (tx in (-shape.half shr shift)..((shape.half - 1) shr shift)) lay(MapKey(GroundMap.TOP, tx, tz))
	}

	private val CORNERS = listOf(0 to 0, 1 to 0, 1 to 1, 0 to 1)
}
