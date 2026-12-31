package net.kernelpanicsoft.astronautics.client.map

import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.platform.TextureUtil
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.BufferUploader
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexFormat
import net.kernelpanicsoft.astronautics.map.MapKey
import net.kernelpanicsoft.astronautics.map.MapTile
import net.kernelpanicsoft.astronautics.map.Satellites
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.world.MapMove
import net.kernelpanicsoft.astronautics.world.PlanetNoise
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.renderer.GameRenderer
import net.minecraft.resources.ResourceLocation
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.sin

/** A map's pictures on the graphics card, asked for as they're drawn and let go when long unused (render thread). */
class MapTextures(val map: MapPictures) {
	private val textures = LinkedHashMap<MapKey, Int>(256, 0.75f, true)
	/** Where there's nothing (till there is). */
	private val nothing = HashSet<MapKey>()

	/** What's finished, a few a frame. */
	fun take() {
		repeat(UPLOADS) {
			val ready = map.ready.poll() ?: return@repeat
			val image = ready.image
			if (image == null) { nothing += ready.key; return@repeat }
			nothing -= ready.key
			val id = textures.getOrPut(ready.key) {
				TextureUtil.generateTextureId().also {
					TextureUtil.prepareImage(it, MapTile.SIZE, MapTile.SIZE)
					// (A tile's edge never takes its far side's colour.)
					GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE)
					GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE)
				}
			}
			GlStateManager._bindTexture(id)
			image.upload(0, 0, 0, false)
			image.close()
		}
		while (textures.size > MOST) textures.entries.first().let { (key, id) -> TextureUtil.releaseTextureId(id); map.unwant(key); textures.remove(key) }
		if (nothing.size > MOST_NOTHING) { nothing.forEach(map::unwant); nothing.clear() }
	}

	fun isNothing(key: MapKey): Boolean = key in nothing

	/** [key]'s texture if it's here (asked for if not). */
	fun of(key: MapKey): Int? = textures[key] ?: run { if (key !in nothing) map.want(key); null }

	/** [key]'s texture if it's here, not asked for. */
	fun here(key: MapKey): Int? = textures[key]

	/** How many are here (tests). */
	val count: Int get() = textures.size

	fun close() {
		textures.values.forEach(TextureUtil::releaseTextureId)
		textures.clear(); nothing.clear()
	}

	private companion object {
		const val UPLOADS = 8
		const val MOST = 384
		const val MOST_NOTHING = 4096
	}
}

/**
 * How the ground's looked at: block ([x], [z]) at screen point ([atX], [atY]) (GUI pixels), [blocks] blocks a pixel, turned [turn]
 * (radians, clockwise; 0: the blocks' north up). [scale]: how many of the screen's own pixels one of its is.
 */
class MapView(val x: Double, val z: Double, val blocks: Double, val turn: Double, val atX: Double, val atY: Double,
              private val scale: Double = Minecraft.getInstance().window.guiScale) {
	private val c = cos(turn)
	private val s = sin(turn)

	fun screenX(wx: Double, wz: Double): Double = atX + ((wx - x) * c - (wz - z) * s) / blocks
	fun screenY(wx: Double, wz: Double): Double = atY + ((wx - x) * s + (wz - z) * c) / blocks
	fun worldX(px: Double, py: Double): Double = x + ((px - atX) * c + (py - atY) * s) * blocks
	fun worldZ(px: Double, py: Double): Double = z + (-(px - atX) * s + (py - atY) * c) * blocks

	/** The ground as it's known ([alpha] of it, so bright: [light]), within [clip] (a convex outline on the screen: x, y, x, y…), folded past its edges as [shape] is. */
	fun draw(graphics: GuiGraphics, textures: MapTextures, clip: DoubleArray, shape: PlanetNoise.Shape?, alpha: Double = 1.0, light: Double = 1.0,
			levels: IntRange = 0..GroundMap.TOP) {
		val level = floor(log2(blocks / scale) + 0.5).toInt().coerceIn(levels)
		val texel = (1L shl level) / blocks * scale
		graphics.flush()
		RenderSystem.setShader(GameRenderer::getPositionTexShader)
		RenderSystem.setShaderColor(light.toFloat(), light.toFloat(), light.toFloat(), alpha.toFloat())
		RenderSystem.disableDepthTest()
		RenderSystem.disableCull()
		RenderSystem.enableBlend()
		RenderSystem.defaultBlendFunc()
		val pose = graphics.pose().last().pose()
		var x0 = Double.MAX_VALUE; var x1 = -Double.MAX_VALUE; var y0 = Double.MAX_VALUE; var y1 = -Double.MAX_VALUE
		for (i in clip.indices step 2) {
			x0 = minOf(x0, clip[i]); x1 = maxOf(x1, clip[i]); y0 = minOf(y0, clip[i + 1]); y1 = maxOf(y1, clip[i + 1])
		}
		for (move in moves(x0, y0, x1, y1, shape)) {
			val back = move.back
			// (What's in view of the ground as it's kept.)
			var hx0 = Double.MAX_VALUE; var hx1 = -Double.MAX_VALUE; var hz0 = Double.MAX_VALUE; var hz1 = -Double.MAX_VALUE
			for (k in 0 until 4) {
				val px = if (k and 1 == 0) x0 else x1; val py = if (k and 2 == 0) y0 else y1
				val hx = back.x(worldX(px, py)); val hz = back.z(worldZ(px, py))
				hx0 = minOf(hx0, hx); hx1 = maxOf(hx1, hx); hz0 = minOf(hz0, hz); hz1 = maxOf(hz1, hz)
			}
			if (shape != null) {
				hx0 = maxOf(hx0, -shape.half.toDouble()); hx1 = minOf(hx1, shape.half - 1.0)
				hz0 = maxOf(hz0, -shape.halfZ.toDouble()); hz1 = minOf(hz1, shape.halfZ - 1.0)
			}
			if (hx0 > hx1 || hz0 > hz1) continue
			val shift = 8 + level
			for (tz in (floor(hz0).toInt() shr shift)..(floor(hz1).toInt() shr shift)) for (tx in (floor(hx0).toInt() shr shift)..(floor(hx1).toInt() shr shift)) {
				val key = MapKey(level, tx, tz)
				var from = key
				var id = textures.of(key)
				if (id == null) {
					if (textures.isNothing(key)) continue
					// (Not here yet: a coarser one's part of it till it is.)
					while (id == null && from.level < levels.last) { from = from.parent; id = textures.here(from) }
				}
				if (id == null) continue
				val span = key.span.toDouble()
				val quad = DoubleArray(8)
				for ((n, corner) in CORNERS.withIndex()) {
					val wx = move.x(key.blockX + corner.first * span); val wz = move.z(key.blockZ + corner.second * span)
					quad[n * 2] = screenX(wx, wz); quad[n * 2 + 1] = screenY(wx, wz)
				}
				val part = clipped(quad, clip)
				if (part.size < 6) continue
				RenderSystem.setShaderTexture(0, id)
				GlStateManager._bindTexture(id)
				GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, if (texel > 1.01 && levels.first == 0) GL11.GL_NEAREST else GL11.GL_LINEAR)
				GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR)
				val buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLE_FAN, DefaultVertexFormat.POSITION_TEX)
				for (i in part.indices step 2) {
					val hx = back.x(worldX(part[i], part[i + 1])); val hz = back.z(worldZ(part[i], part[i + 1]))
					buffer.addVertex(pose, part[i].toFloat(), part[i + 1].toFloat(), 0f)
						.setUv(((hx - from.blockX) / from.span).toFloat(), ((hz - from.blockZ) / from.span).toFloat())
				}
				BufferUploader.drawWithShader(buffer.buildOrThrow())
			}
		}
		RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
		RenderSystem.enableCull()
		RenderSystem.enableDepthTest()
	}

	/** What the ground nobody's seen is, under what's drawn of what has been: [planet]'s [Profile], and over that what satellites have seen of it ([Surveyed]), as [draw] draws ([ask]ed for, if it's not here). */
	fun profile(graphics: GuiGraphics, planet: PlanetGravity.Planet, clip: DoubleArray, alpha: Double = 1.0, light: Double = 1.0, ask: Boolean = true) {
		val shape = planet.shape
		val at = Satellites.Planet(planet.star, planet.body.path)
		Profile.of(at, shape, ask)?.let { whole(graphics, it, shape, clip, alpha, light) }
		surveyed(graphics, planet, clip, alpha, light)
	}

	/** What satellites have seen of [planet]'s ground, as [draw] draws. */
	fun surveyed(graphics: GuiGraphics, planet: PlanetGravity.Planet, clip: DoubleArray, alpha: Double, light: Double) {
		val shape = planet.shape
		val at = Satellites.Planet(planet.star, planet.body.path)
		val layer = Surveyed.of(at, shape) ?: return
		Profile.land(at, shape, layer.survey)?.let { whole(graphics, it, shape, clip, alpha, light) }
		draw(graphics, layer.textures, clip, shape, alpha, light, SurveyMap.LEVELS)
	}

	/** [picture], all of the ground there is ([shape]) edge to edge, drawn as [draw] does. */
	private fun whole(graphics: GuiGraphics, picture: ResourceLocation, shape: PlanetNoise.Shape, clip: DoubleArray, alpha: Double, light: Double) {
		graphics.flush()
		RenderSystem.setShader(GameRenderer::getPositionTexShader)
		RenderSystem.setShaderTexture(0, picture)
		RenderSystem.setShaderColor(light.toFloat(), light.toFloat(), light.toFloat(), alpha.toFloat())
		RenderSystem.disableDepthTest()
		RenderSystem.disableCull()
		RenderSystem.enableBlend()
		RenderSystem.defaultBlendFunc()
		val pose = graphics.pose().last().pose()
		val xs = clip.indices.filter { it % 2 == 0 }.map { clip[it] }; val ys = clip.indices.filter { it % 2 == 1 }.map { clip[it] }
		for (move in moves(xs.min(), ys.min(), xs.max(), ys.max(), shape)) {
			val back = move.back
			val quad = DoubleArray(8)
			for ((n, corner) in CORNERS.withIndex()) {
				val wx = move.x((corner.first * 2 - 1) * shape.half.toDouble()); val wz = move.z((corner.second * 2 - 1) * shape.halfZ.toDouble())
				quad[n * 2] = screenX(wx, wz); quad[n * 2 + 1] = screenY(wx, wz)
			}
			val part = clipped(quad, clip)
			if (part.size < 6) continue
			val buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLE_FAN, DefaultVertexFormat.POSITION_TEX)
			for (i in part.indices step 2) {
				val wx = worldX(part[i], part[i + 1]); val wz = worldZ(part[i], part[i + 1])
				buffer.addVertex(pose, part[i].toFloat(), part[i + 1].toFloat(), 0f)
					.setUv(((back.x(wx) + shape.half) / shape.side).toFloat(), ((back.z(wz) + shape.halfZ) / shape.sideZ).toFloat())
			}
			BufferUploader.drawWithShader(buffer.buildOrThrow())
		}
		RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
		RenderSystem.enableCull()
		RenderSystem.enableDepthTest()
	}

	/** Every way the map's laid down in view: as it is, and over each edge that's in it. */
	private fun moves(x0: Double, y0: Double, x1: Double, y1: Double, shape: PlanetNoise.Shape?): Set<MapMove> {
		if (shape == null) return setOf(MapMove.NONE)
		val found = LinkedHashSet<MapMove>()
		for (i in 0..STEPS) for (j in 0..STEPS) {
			val px = x0 + (x1 - x0) * i / STEPS; val py = y0 + (y1 - y0) * j / STEPS
			found += shape.onto(floor(worldX(px, py)).toLong(), floor(worldZ(px, py)).toLong()).back
		}
		return found
	}

	private companion object {
		val CORNERS = listOf(0 to 0, 1 to 0, 1 to 1, 0 to 1)
		const val STEPS = 6

		/** The part of convex outline [quad] within convex outline [clip] (each its sides cut in turn). */
		fun clipped(quad: DoubleArray, clip: DoubleArray): DoubleArray {
			val n = clip.size / 2
			var area = 0.0
			for (i in 0 until n) { val j = (i + 1) % n; area += clip[i * 2] * clip[j * 2 + 1] - clip[j * 2] * clip[i * 2 + 1] }
			val way = if (area > 0.0) 1.0 else -1.0
			var from = quad
			for (i in 0 until n) {
				val j = (i + 1) % n
				val ax = clip[i * 2]; val ay = clip[i * 2 + 1]
				val ex = (clip[j * 2] - ax) * way; val ey = (clip[j * 2 + 1] - ay) * way
				fun side(px: Double, py: Double) = ex * (py - ay) - ey * (px - ax)
				val m = from.size / 2
				var all = true
				for (k in 0 until m) if (side(from[k * 2], from[k * 2 + 1]) < 0.0) { all = false; break }
				if (all) continue
				val to = DoubleArray(from.size + 4)
				var size = 0
				for (k in 0 until m) {
					val l = (k + 1) % m
					val px = from[k * 2]; val py = from[k * 2 + 1]; val qx = from[l * 2]; val qy = from[l * 2 + 1]
					val a = side(px, py); val b = side(qx, qy)
					if (a >= 0.0) { to[size++] = px; to[size++] = py }
					if ((a >= 0.0) != (b >= 0.0)) { val t = a / (a - b); to[size++] = px + (qx - px) * t; to[size++] = py + (qy - py) * t }
				}
				if (size < 6) return DoubleArray(0)
				from = to.copyOf(size)
			}
			return from
		}
	}
}
