package net.kernelpanicsoft.astronautics.client.space

import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.BufferUploader
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexFormat
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Body
import net.kernelpanicsoft.astronautics.physics.galaxy.BodyBuild
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.space.GlobeMaps
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.client.Camera
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.GameRenderer
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.neoforged.neoforge.common.Tags
import net.minecraft.resources.ResourceLocation
import org.joml.Matrix4f
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A star system's bodies seen from inside it (a system's dimension, or a local frame falling through one): each star,
 * planet and moon as a globe where it is on its rails now, drawn in the sky in scaled space (moved toward the camera
 * and shrunk by the same factor: the same direction and apparent size, inside the sky dome), farthest first, so nearer
 * ones cover them; planets lit by the system's primary star (a little light on their night sides), turning on their
 * own day; stars glowing in their own colour with a halo.
 *
 * Looks, for now: made here from what the galaxy says of each body (gas and ice giants banded; rocky worlds by class:
 * oceans and continents, deserts, ice, clouds, bare rock), 3D noise on the sphere so they've no seam. (To come: a
 * rocky world's look from its own generator, sampled on the server.)
 */
object Globes {
	/** Where globes are put in scaled space: this far from the camera (inside SpaceSky's dome, 100). */
	private const val SKY = 90.0

	/** The sphere's divisions: latitude bands (and twice as many longitude ones). */
	private const val BANDS = 24

	/** A texture's size: longitude by latitude. */
	private const val WIDE = 256
	private const val HIGH = 128

	private val textures = HashMap<String, ResourceLocation>()

	/** Draws the globes round the camera (in SpaceSky's sky pass: [modelView] the camera's turn only). */
	fun render(level: ClientLevel, camera: Camera, modelView: Matrix4f, projection: Matrix4f, partialTick: Float) {
		val galaxy = GalaxyWorld.client ?: return
		val frame = LocalFrames.clientFrame(level.dimension())
		val key = frame?.parent ?: level.dimension()
		val star = SystemDimensions.starOf(key)?.let { galaxy.star(it) } ?: return
		val play = SystemDimensions.play(galaxy.system(star))
		val t = (level.gameTime + partialTick) / 20.0
		// (The camera in the system's blocks: in a frame, the frame's place added.)
		val cam = doubleArrayOf(camera.position.x, camera.position.y, camera.position.z)
		frame?.let { f ->
			val r = DoubleArray(3)
			f.at(t, r, null)
			for (k in 0..2) cam[k] += r[k]
		}
		val places = play.bodies.map { body -> DoubleArray(3).also { play.position(body, t, it) } }
		val sun = places[0]
		val order = play.bodies.indices.sortedByDescending { i -> distance(places[i], cam) }
		RenderSystem.depthMask(false)
		RenderSystem.disableCull()
		RenderSystem.enableBlend()
		for (i in order) {
			val body = play.bodies[i]
			val at = places[i]
			val d = distance(at, cam)
			if (d <= body.radius * 1.001) continue
			val k = SKY / d
			val centre = DoubleArray(3) { (at[it] - cam[it]) * k }
			val radius = body.radius * k
			if (body.star >= 0) {
				drawStar(play, body, centre, radius, modelView, projection)
				continue
			}
			// (Lit from the primary star: its direction from the body.)
			val light = DoubleArray(3) { sun[it] - at[it] }.also { normalise(it) }
			val spin = 2.0 * PI * t / day(body)
			RenderSystem.defaultBlendFunc()
			RenderSystem.setShaderTexture(0, texture(play, body))
			drawSphere(centre, radius, light, spin, ambient = 0.04, modelView, projection, rgb = 0xFFFFFF)
		}
		RenderSystem.defaultBlendFunc()
		RenderSystem.disableBlend()
		RenderSystem.enableCull()
		RenderSystem.depthMask(true)
	}

	/** A star: its globe in its colour, unshaded, and a halo round it (added). */
	private fun drawStar(play: PlaySystem, body: PlayBody, centre: DoubleArray, radius: Double, modelView: Matrix4f, projection: Matrix4f) {
		val colour = if (body.star == 0) play.system.star.colour else play.system.star.companions[body.star - 1].colour
		RenderSystem.defaultBlendFunc()
		RenderSystem.setShaderTexture(0, white())
		drawSphere(centre, radius, null, 0.0, ambient = 1.0, modelView, projection, rgb = colour)
		// (The halo: a soft sprite four times its size, facing the camera.)
		RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE)
		RenderSystem.setShaderTexture(0, SpaceSky.spriteTexture())
		RenderSystem.setShader { GameRenderer.getPositionTexColorShader() }
		val n = DoubleArray(3) { centre[it] }.also { normalise(it) }
		val ax = if (abs(n[1]) < 0.9) doubleArrayOf(-n[2], 0.0, n[0]) else doubleArrayOf(0.0, n[2], -n[1])
		normalise(ax)
		val ay = doubleArrayOf(n[1] * ax[2] - n[2] * ax[1], n[2] * ax[0] - n[0] * ax[2], n[0] * ax[1] - n[1] * ax[0])
		val h = radius * 4.0
		val r = ((colour shr 16) and 0xFF) / 255f; val g = ((colour shr 8) and 0xFF) / 255f; val b = (colour and 0xFF) / 255f
		val builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR)
		for ((su, sv) in listOf(-1.0 to -1.0, 1.0 to -1.0, 1.0 to 1.0, -1.0 to 1.0)) {
			builder.addVertex(modelView, (centre[0] + (ax[0] * su + ay[0] * sv) * h).toFloat(), (centre[1] + (ax[1] * su + ay[1] * sv) * h).toFloat(),
				(centre[2] + (ax[2] * su + ay[2] * sv) * h).toFloat()).setUv(((su + 1) / 2).toFloat(), ((sv + 1) / 2).toFloat()).setColor(r, g, b, 0.8f)
		}
		upload(builder, projection)
	}

	/**
	 * A globe at [centre] of [radius] (scaled space), its texture (longitude across, north at the top) turned [spin]
	 * about the up axis; each vertex's colour [rgb] times its light: [ambient] plus the sun's ([light]: its direction,
	 * null for none: full) on its face. Only the quads facing the camera (at the origin) drawn.
	 */
	private fun drawSphere(centre: DoubleArray, radius: Double, light: DoubleArray?, spin: Double, ambient: Double, modelView: Matrix4f, projection: Matrix4f, rgb: Int) {
		RenderSystem.setShader { GameRenderer.getPositionTexColorShader() }
		val builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR)
		val cr = ((rgb shr 16) and 0xFF) / 255.0; val cg = ((rgb shr 8) and 0xFF) / 255.0; val cb = (rgb and 0xFF) / 255.0
		val lon = 2 * BANDS
		fun normal(i: Int, j: Int): DoubleArray {
			val phi = PI / 2 - PI * i / BANDS
			val lambda = 2 * PI * j / lon + spin
			return doubleArrayOf(cos(phi) * cos(lambda), sin(phi), cos(phi) * sin(lambda))
		}
		var drawn = 0
		for (i in 0 until BANDS) for (j in 0 until lon) {
			val corners = listOf(i to j, i + 1 to j, i + 1 to j + 1, i to j + 1)
			// (Facing the camera: its middle's normal against the way from it to the camera.)
			val phi = PI / 2 - PI * (i + 0.5) / BANDS
			val lambda = 2 * PI * (j + 0.5) / lon + spin
			val m = doubleArrayOf(cos(phi) * cos(lambda), sin(phi), cos(phi) * sin(lambda))
			val toCamera = DoubleArray(3) { -(centre[it] + m[it] * radius) }
			if (m[0] * toCamera[0] + m[1] * toCamera[1] + m[2] * toCamera[2] <= 0.0) continue
			for ((a, b) in corners) {
				val n = normal(a, b)
				val lit = if (light == null) 1.0 else (ambient + (1.0 - ambient) * maxOf(0.0, n[0] * light[0] + n[1] * light[1] + n[2] * light[2]))
				builder.addVertex(modelView, (centre[0] + n[0] * radius).toFloat(), (centre[1] + n[1] * radius).toFloat(), (centre[2] + n[2] * radius).toFloat())
					.setUv(b.toFloat() / lon, a.toFloat() / BANDS).setColor((cr * lit).toFloat(), (cg * lit).toFloat(), (cb * lit).toFloat(), 1f)
			}
			drawn++
		}
		if (drawn > 0) upload(builder, projection) else builder.build()?.close()
	}

	/** [builder]'s quads drawn (their vertices already turned by the camera: the model view left plain), through [projection]. */
	private fun upload(builder: com.mojang.blaze3d.vertex.BufferBuilder, projection: Matrix4f) {
		val mesh = builder.build() ?: return
		val saved = Matrix4f(RenderSystem.getProjectionMatrix())
		val sorting = RenderSystem.getVertexSorting()
		val stack = RenderSystem.getModelViewStack()
		stack.pushMatrix()
		stack.identity()
		RenderSystem.applyModelViewMatrix()
		RenderSystem.setProjectionMatrix(projection, sorting)
		BufferUploader.drawWithShader(mesh)
		RenderSystem.setProjectionMatrix(saved, sorting)
		stack.popMatrix()
		RenderSystem.applyModelViewMatrix()
	}

	/** A body's day (seconds): its own, from its path, a few to twenty minutes. */
	private fun day(body: PlayBody): Double = 180.0 + (body.path.hashCode().toLong() and 0xFFFF) % 1020

	// ---------------------------------------------------------------------------------------------------------------
	// Looks.

	private var whiteMade: ResourceLocation? = null

	private fun white(): ResourceLocation = whiteMade ?: CreateAstronautics.id("globe/white").also { id ->
		val image = NativeImage(1, 1, false)
		image.setPixelRGBA(0, 0, -1)
		Minecraft.getInstance().textureManager.register(id, DynamicTexture(image))
		whiteMade = id
	}

	/**
	 * [body]'s look (made once a body): longitude across, north up. A world with a map from its generator (GlobeMaps):
	 * painted from that once it's come (asked for when first seen), its made-up look till then.
	 */
	private fun texture(play: PlaySystem, body: PlayBody): ResourceLocation {
		val name = "${play.system.star.id}/${body.path}"
		val planet = body.body
		if (planet != null && GlobeMaps.mapped(planet)) {
			GlobeMaps.clientMap(play.system.star.id, body.path)?.let { map -> return mapTexture(name, map) }
		}
		textures[name]?.let { return it }
		val image = NativeImage(WIDE, HIGH, false)
		val seed = (play.system.star.id * 31 + body.path.hashCode()).toInt()
		for (y in 0 until HIGH) for (x in 0 until WIDE) {
			val phi = PI / 2 - PI * (y + 0.5) / HIGH
			val lambda = 2 * PI * (x + 0.5) / WIDE
			val n = doubleArrayOf(cos(phi) * cos(lambda), sin(phi), cos(phi) * sin(lambda))
			val rgb = if (planet == null) 0x808080 else look(planet, n, phi, seed)
			// (NativeImage is ABGR.)
			image.setPixelRGBA(x, y, (0xFF shl 24) or ((rgb and 0xFF) shl 16) or (rgb and 0xFF00) or ((rgb shr 16) and 0xFF))
		}
		val id = CreateAstronautics.id("globe/${name.replace(Regex("[^a-z0-9/._-]"), "_").lowercase()}")
		// (Smooth between texels: a globe close up shows its map's texels large.)
		Minecraft.getInstance().textureManager.register(id, DynamicTexture(image).also { it.setFilter(true, false) })
		textures[name] = id
		return id
	}

	/**
	 * A texture painted from [map]'s biomes, by what their tags say they are (so a mod's biomes are painted too, as
	 * their tags have it): oceans and rivers water in their own colour (darker over deeper floors, pale where icy);
	 * land sand, red sand, snow, bare rock or mycelium where it's that, else its own grass, darker under forest. Its
	 * heights give it relief: rock then snow up high, slopes shaded against light from the north-west.
	 */
	private fun mapTexture(name: String, map: GlobeMaps.Map): ResourceLocation {
		textures["$name#map"]?.let { return it }
		val registry = Minecraft.getInstance().level?.registryAccess()?.registryOrThrow(Registries.BIOME)
		val texels = map.texels()
		val w = map.width
		val h = map.height
		val sea = map.seaLevel
		fun y(u: Int, v: Int): Int = map.y(texels[((v.coerceIn(0, h - 1)) * w + Math.floorMod(u, w)) * 2 + 1])
		/** A biome's look: its colour, and whether it's water. */
		class Look(val rgb: Int, val water: Boolean)
		val looks = map.palette.map { key ->
			val biome = registry?.getHolder(ResourceKey.create(Registries.BIOME, ResourceLocation.parse(key)))?.orElse(null)
				?: return@map Look(0x8A8A86, false)
			val b = biome.value()
			val icy = biome.`is`(Tags.Biomes.IS_ICY) || biome.`is`(Tags.Biomes.IS_SNOWY) || b.baseTemperature < 0.15f
			when {
				biome.`is`(Tags.Biomes.IS_OCEAN) || biome.`is`(Tags.Biomes.IS_RIVER) ->
					Look(if (icy) mix(b.waterColor, 0xDCE8F0, 0.6) else b.waterColor, true)
				biome.`is`(Tags.Biomes.IS_BADLANDS) -> Look(0xB5652E, false)
				biome.`is`(Tags.Biomes.IS_SANDY) || biome.`is`(Tags.Biomes.IS_DESERT) || biome.`is`(Tags.Biomes.IS_BEACH) -> Look(0xDBCFA3, false)
				icy -> Look(0xEEF2F6, false)
				biome.`is`(Tags.Biomes.IS_STONY_SHORES) || biome.`is`(Tags.Biomes.IS_MOUNTAIN_PEAK) -> Look(0x8A8A86, false)
				biome.`is`(Tags.Biomes.IS_MUSHROOM) -> Look(0x6F6265, false)
				biome.`is`(Tags.Biomes.IS_FOREST) || biome.`is`(Tags.Biomes.IS_JUNGLE) || biome.`is`(Tags.Biomes.IS_TAIGA) ||
					biome.`is`(Tags.Biomes.IS_DENSE_VEGETATION) -> Look(shade(mix(b.getGrassColor(0.0, 0.0), b.foliageColor, 0.5), 0.8), false)
				else -> Look(b.getGrassColor(0.0, 0.0), false)
			}
		}
		val image = NativeImage(w, h, false)
		for (v in 0 until h) for (u in 0 until w) {
			val look = looks.getOrElse(texels[(v * w + u) * 2].toInt() and 0xFF) { Look(0x8A8A86, false) }
			val top = y(u, v)
			val rgb = if (look.water) {
				mix(mix(look.rgb, 0x0E2A5A, ((sea - top) / 40.0).coerceIn(0.0, 1.0)), 0x0A1E44, 0.15)
			} else {
				// (Mountains: rock, then snow, the higher; the slope's light and shade.)
				val high = mix(look.rgb, if (top > sea + 97) 0xF4F6F8 else 0x8A8A86, ((top - sea - 57) / 60.0).coerceIn(0.0, 1.0))
				val slope = ((y(u - 1, v) - y(u + 1, v)) + (y(u, v - 1) - y(u, v + 1))) / 24.0
				shade(high, (1.0 + slope).coerceIn(0.65, 1.3))
			}
			image.setPixelRGBA(u, v, (0xFF shl 24) or ((rgb and 0xFF) shl 16) or (rgb and 0xFF00) or ((rgb shr 16) and 0xFF))
		}
		val id = CreateAstronautics.id("globe/map/${name.replace(Regex("[^a-z0-9/._-]"), "_").lowercase()}")
		Minecraft.getInstance().textureManager.register(id, DynamicTexture(image).also { it.setFilter(true, false) })
		textures["$name#map"] = id
		return id
	}

	private fun shade(rgb: Int, by: Double): Int {
		fun ch(s: Int) = (((rgb shr s) and 0xFF) * by).toInt().coerceIn(0, 255) shl s
		return ch(16) or ch(8) or ch(0)
	}

	/** A body's colour where its surface points along [n] (latitude [phi]). */
	private fun look(planet: Body, n: DoubleArray, phi: Double, seed: Int): Int {
		val lat = abs(phi) / (PI / 2)
		if (planet.build.giant) {
			// (Bands by latitude, wavering with longitude: tan and orange for gas, cyan and blue for ice.)
			val wobble = fbm(n[0] * 3, n[1] * 3, n[2] * 3, seed, 3) * 0.6
			val band = 0.5 + 0.5 * sin(phi * 14.0 + wobble * 3.0 + (seed and 7))
			val (a, b) = if (planet.build == BodyBuild.ICE_GIANT) 0x9FD8E6 to 0x4A78C8 else 0xE8D2A8 to 0xB0703C
			return mix(a, b, band)
		}
		val height = fbm(n[0] * 2.2, n[1] * 2.2, n[2] * 2.2, seed, 5)
		val detail = fbm(n[0] * 9, n[1] * 9, n[2] * 9, seed + 1, 3)
		return when (planet.planetClass) {
			PlanetClass.M, PlanetClass.O, PlanetClass.L -> {
				val sea = when (planet.planetClass) { PlanetClass.O -> 0.35; PlanetClass.L -> -0.25; else -> 0.05 }
				when {
					lat > 0.86 + 0.06 * detail -> 0xF2F6FA
					height < sea -> mix(0x1E4E8C, 0x2C6CB0, (height - sea + 0.6).coerceIn(0.0, 1.0))
					planet.planetClass == PlanetClass.L -> mix(0x8C7A4A, 0x6C7A3A, detail * 0.5 + 0.5)
					// (Green, drier toward the tropics where the noise says so: a desert belt that fades in and out.)
					else -> {
						val dry = (1.0 - abs(lat - 0.2) / 0.15).coerceIn(0.0, 1.0) * (detail * 0.5 + 0.6).coerceIn(0.0, 1.0)
						mix(mix(0x3C7A2E, 0x5E8C3A, detail * 0.5 + 0.5), 0xC8B070, dry)
					}
				}
			}
			PlanetClass.H -> mix(0xD8B878, 0xA87848, height * 0.5 + 0.5)
			PlanetClass.K -> mix(0xA05A3C, 0xC88A5A, height * 0.5 + 0.5).let { if (lat > 0.9) 0xE8E4E0 else it }
			PlanetClass.P -> mix(0xE6F0F8, 0xA8C4DC, (detail * 0.5 + 0.5) * 0.6)
			PlanetClass.N -> mix(0xE8D9A0, 0xC8B070, 0.5 + 0.5 * sin(phi * 6 + detail * 2))
			PlanetClass.Y -> mix(0x5A1E14, 0xC0481C, (height * 0.5 + 0.5).let { it * it })
			else -> mix(0x6E6A66, 0x9A9690, height * 0.5 + 0.5).let { c -> if (detail > 0.55) mix(c, 0x4A4744, 0.5) else c }
		}
	}

	private fun mix(a: Int, b: Int, t: Double): Int {
		val u = t.coerceIn(0.0, 1.0)
		fun ch(s: Int) = (((a shr s) and 0xFF) * (1 - u) + ((b shr s) and 0xFF) * u).toInt() shl s
		return ch(16) or ch(8) or ch(0)
	}

	/** Fractal value noise in 3D, roughly −1..1. */
	private fun fbm(x: Double, y: Double, z: Double, seed: Int, octaves: Int): Double {
		var sum = 0.0
		var amp = 0.5
		var f = 1.0
		for (o in 0 until octaves) {
			sum += amp * value(x * f, y * f, z * f, seed + o * 1013)
			amp *= 0.5
			f *= 2.0
		}
		// (Its octaves' amplitudes add to 1 − 2·amp: scaled back up to −1..1.)
		return sum / (1.0 - amp * 2.0)
	}

	private fun value(x: Double, y: Double, z: Double, seed: Int): Double {
		val xi = floor(x).toInt(); val yi = floor(y).toInt(); val zi = floor(z).toInt()
		val xf = x - xi; val yf = y - yi; val zf = z - zi
		fun s(t: Double) = t * t * (3 - 2 * t)
		fun h(a: Int, b: Int, c: Int): Double {
			var v = a * 374761393 + b * 668265263 + c * 1274126177 + seed * 1442695041
			v = (v xor (v ushr 13)) * 1274126177
			return ((v xor (v ushr 16)) and 0xFFFF) / 32767.5 - 1.0
		}
		fun lerp(a: Double, b: Double, t: Double) = a + (b - a) * t
		val u = s(xf); val v = s(yf); val w = s(zf)
		return lerp(
			lerp(lerp(h(xi, yi, zi), h(xi + 1, yi, zi), u), lerp(h(xi, yi + 1, zi), h(xi + 1, yi + 1, zi), u), v),
			lerp(lerp(h(xi, yi, zi + 1), h(xi + 1, yi, zi + 1), u), lerp(h(xi, yi + 1, zi + 1), h(xi + 1, yi + 1, zi + 1), u), v), w)
	}

	private fun normalise(v: DoubleArray) {
		val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
		if (l > 0) for (k in 0..2) v[k] /= l
	}

	private fun distance(a: DoubleArray, b: DoubleArray) = sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]))
}
