package net.kernelpanicsoft.astronautics.client.space

import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.BufferBuilder
import com.mojang.blaze3d.vertex.BufferUploader
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexFormat
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.lens.look.SkyLenses
import net.kernelpanicsoft.astronautics.client.lod.BlockColours
import net.kernelpanicsoft.astronautics.client.map.Profile
import net.kernelpanicsoft.astronautics.physics.toRadians
import net.kernelpanicsoft.astronautics.space.GlobeFaces
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Body
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.physics.galaxy.StellarKind
import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import net.kernelpanicsoft.astronautics.space.GlobeMaps
import net.kernelpanicsoft.astronautics.space.LodTiles
import net.kernelpanicsoft.astronautics.space.NaturalWormholes
import net.kernelpanicsoft.astronautics.spacetime.Wormholes
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.SurfaceCrossing
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.core.Registry
import net.minecraft.world.level.biome.Biome
import net.minecraft.client.Camera
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.GameRenderer
import net.minecraft.client.renderer.ShaderInstance
import net.minecraft.client.renderer.texture.AbstractTexture
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.BlockPos
import net.minecraft.world.level.EmptyBlockGetter
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.block.Blocks
import net.neoforged.neoforge.common.Tags
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.packs.resources.ResourceManager
import net.neoforged.neoforge.client.event.RegisterShadersEvent
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import org.lwjgl.opengl.GL30
import org.lwjgl.system.MemoryUtil
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A star system's bodies seen from inside it (a system's dimension, or a local frame falling through one): each star,
 * planet and moon as a globe where it is on its rails now, drawn in the sky in scaled space (moved toward the camera
 * and shrunk by the same factor: the same direction and apparent size, inside the sky dome), farthest first, so nearer
 * ones cover them; planets lit by the system's primary star (a little light on their night sides), turning on their
 * own day; stars glowing in their own colour with a halo.
 *
 * A world with a surface is painted from a map of it, its generator's heights and biomes (GlobeMaps); till that's come, in
 * its class's one colour ([plain]): nothing's shown that isn't there. Giants, which have none, are all air ([Giants]).
 *
 * Near enough to make out ([VOXELS_FROM]), it's its surface itself: its far terrain's own voxels
 * (VoxelLod.globe), drawn from the place on its map its chart has under the camera, so coming down through its boundary
 * (SurfaceCrossing) what was its globe is the ground, where it was. With far terrain off (the client's config), it's the
 * painted one from near too: a smooth ball, its ground's relief in its light alone ([Slopes]).
 */
object Globes {
	/** How the map has globes: what of them's not been seen, and what has. */
	interface Apart {
		/** How much of [body] is in its unseen ground's greys, 0 to 1. */
		fun unseen(body: PlayBody): Double
		/** What's been seen of [body]'s ground drawn over those, [alpha] of it: at [centre], [radius] across (scaled space), turned [spin], [light]'s way to its star. */
		fun seen(body: PlayBody, centre: DoubleArray, radius: Double, spin: Double, light: DoubleArray, alpha: Double, modelView: Matrix4f, projection: Matrix4f)
	}

	/** Where globes are put in scaled space: this far from the camera (inside SpaceSky's dome, 100). */
	private const val SKY = 90.0

	/**
	 * How near the camera a globe's nearest point may be put at the least (blocks): past the near clipping plane. From low
	 * over a globe (a sphere at its true size, the camera a few hundred of its blocks up: a fraction of one of its
	 * system's) it's put farther than [SKY] to keep it so, as big as it must be.
	 */
	private const val NEAREST = 1.0

	/**
	 * How big a globe must look (its angular radius, radians) to be drawn in voxels: twice the full Moon's from Earth.
	 * Smaller, its painted map shows all there is to see.
	 */
	private const val VOXELS_FROM = 0.02

	/** Smaller than this (its angular radius, radians) a planet or moon's drawn as a point of light. */
	const val POINT = 0.0015

	/** How wide a black hole's shadow is, in its horizon's radii: √27 / 2. */
	private const val SHADOW = 2.598

	/** How wide a white dwarf's or neutron star's glare is at the least (radians): a point of light, whatever its size. */
	private const val GLINT = 0.012

	/** How wide a natural wormhole's glint is (radians), and its colour: the light it gathers from the far side. */
	private const val MOUTH_GLINT = 0.006
	private const val MOUTH_COLOUR = 0xB0C8FF

	/** The sphere's divisions: latitude bands (and twice as many longitude ones). */
	private const val BANDS = 24

	private val textures = HashMap<String, ResourceLocation>()

	/** What a globe painted from its map is drawn with (globe.fsh: lit pixel by pixel, by the lie of its ground), once loaded. */
	private var SHADER: ShaderInstance? = null

	/** Loads [SHADER] with the game's others. */
	fun registerShaders(event: RegisterShadersEvent) {
		event.registerShader(ShaderInstance(event.resourceProvider, CreateAstronautics.id("globe"), DefaultVertexFormat.POSITION_TEX_COLOR)) { SHADER = it }
	}

	/** Drawn instead of the system the camera's in (for tests: a kind of star too rare to be found). */
	@Volatile
	var posing: PlaySystem? = null

	/** Draws the globes round the camera (in SpaceSky's sky pass: [modelView] the camera's turn only). */
	fun render(level: ClientLevel, camera: Camera, modelView: Matrix4f, projection: Matrix4f, partialTick: Float) {
		Giants.within = null
		val galaxy = GalaxyWorld.client ?: return
		val t = SpaceClock.seconds(level, partialTick)
		// (The camera in the system's blocks: carried out through its frames and spheres of influence (nested, each its own
		// grid: SphereFrames.outward).)
		val (key, cam) = SphereFrames.outward(level, t, doubleArrayOf(camera.position.x, camera.position.y, camera.position.z)) ?: return
		val star = SystemDimensions.starOf(key)?.let { galaxy.star(it) } ?: return
		draw(level, posing ?: SystemDimensions.play(galaxy.system(star)), cam, modelView, projection, t)
	}

	/**
	 * [play]'s bodies at play time [t] round a camera at [cam] (the system's blocks; [modelView] its turn from the
	 * system's axes): all but [under], the one it's on the ground of; its stars' light as much as comes [through] the air.
	 * [apart]: seen from somewhere else than the world is (the map's), its voxels chosen by themselves, and no lens over it.
	 */
	fun draw(level: ClientLevel, play: PlaySystem, cam: DoubleArray, modelView: Matrix4f, projection: Matrix4f, t: Double, under: PlayBody? = null, through: DoubleArray? = null,
			apart: Apart? = null) {
		val places = play.bodies.map { body -> DoubleArray(3).also { play.position(body, t, it) } }
		val sun = places[0]
		val order = play.bodies.indices.sortedByDescending { i -> distance(places[i], cam) }
		// (The maps of those big enough to have a shape asked for, the nearest first: they're made one at a time.)
		for (i in order.asReversed()) {
			val planet = play.bodies[i].body ?: continue
			if (GlobeMaps.mapped(planet) && play.bodies[i].body != under?.body && play.bodies[i].radius >= POINT * distance(places[i], cam))
				GlobeMaps.clientMap(play.system.star.id, play.bodies[i].path)
		}
		RenderSystem.depthMask(false)
		RenderSystem.disableCull()
		RenderSystem.enableBlend()
		if (under == null) {
			BeltView.draw(play, cam, modelView, projection, t, SKY)
			drawMouths(level, play, cam, modelView, projection, t)
		}
		for (i in order) {
			val body = play.bodies[i]
			val at = places[i]
			val d = distance(at, cam)
			// (Not from inside it, but a giant, all air. Only inside: a sphere's at its true size, a system block hundreds of its own, so a margin
			// here would hide it from anything in low orbit.)
			if ((d <= body.radius && body.body?.build?.giant != true) || body.path == under?.path) continue
			val k = maxOf(SKY / d, NEAREST / maxOf(d - body.radius, NEAREST / SKY))
			val centre = DoubleArray(3) { (at[it] - cam[it]) * k }
			val radius = body.radius * k
			if (body.star >= 0) {
				// (A black hole or neutron star near enough to bend what's seen round it: the lens's to draw, over all this.)
				if (body.star == 0 && under == null) StarView.disk(play, cam, modelView, projection, t)
				if (apart != null || !SkyLenses.draws(body, d * SphereFrames.SYSTEM_GRID)) drawStar(play, body, centre, radius, modelView, projection, through, t)
				continue
			}
			// (Too small to have a shape: a point of light, as planets are to the eye, by how much of its lit side's seen.)
			if (body.radius / d < POINT) {
				val lit = DoubleArray(3) { sun[it] - at[it] }.also { normalise(it) }
				val seen = 0.5 - 0.5 * (lit[0] * centre[0] + lit[1] * centre[1] + lit[2] * centre[2]) / sqrt(centre.sumOf { it * it })
				val colour = Giants.of(play, body)?.plain ?: body.body?.let { plain(it) } ?: 0x909090
				halo(centre, SKY * POINT * 1.6, mix(colour, 0xFFFFFF, 0.5), (0.25 + 0.75 * seen).toFloat(), modelView, projection)
				continue
			}
			// (Lit from the primary star: its direction from the body; turned as it turns in its sphere (SphereFrames.spin),
			// seen from there or anywhere.)
			val light = (litAside?.let { aside(DoubleArray(3) { k -> cam[k] - at[k] }, it) } ?: DoubleArray(3) { sun[it] - at[it] }).also { normalise(it) }
			val spin = SphereFrames.spin(play, body, t)
			// (A giant: no ball, all air.)
			if (body.body?.build?.giant == true) {
				Giants.draw(play, body, DoubleArray(3) { (cam[it] - at[it]) / body.radius }, light, spin, t, modelView, projection)
				RenderSystem.enableBlend()
				continue
			}
			RenderSystem.defaultBlendFunc()
			val name = "${play.system.star.id}/${body.path}"
			// (Finer the bigger it looks: its edge round.)
			val across = body.radius / d
			val voxels = VoxelLod.on && !SwiftSky.drawing
			val chart = GlobeChart(GlobeMaps.shapeOf(body).globe)
			val toCamera = DoubleArray(3) { cam[it] - at[it] }
			chart.follow(toCamera, spin)
			// (On the map, near by, the grey of what's not been seen; all that, and there's nothing of itself to draw.)
			val grey = apart?.unseen(body) ?: 0.0
			val globe = if (voxels && across > VOXELS_FROM && grey < 1.0) voxels(play, body, chart, toCamera, spin, light, modelView, projection, apart != null) else null
			// (Under its voxels, painted, as big as it is, its air lying on it: seen where they're still to come, and never over them (it writes no depth). All there, only coarsely: just after
			// a jump the GPU's choice of them is a moment behind, and the stars would show through.)
			fun painted(texture: ResourceLocation, covered: Boolean, alpha: Double = 1.0) {
				RenderSystem.setShaderTexture(0, texture)
				RenderSystem.setShaderColor(1f, 1f, 1f, alpha.toFloat())
				val bands = when { covered -> BANDS; across > 0.05 -> 128; across > 0.01 -> 64; else -> BANDS }
				val slopes = slopes[name]
				if (slopes == null) drawSphere(centre, radius, light, spin, ambient = if (body.body?.planetClass == PlanetClass.E) 0.8 else 0.04, modelView, projection, rgb = 0xFFFFFF, bands = bands)
				else drawFaces(centre, radius, light, spin, ambient = 0.04, modelView, projection, bands / 2, slopes)
				RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
			}
			if (grey < 1.0) painted(texture(play, body), globe?.covered == true)
			fun clouds(depth: Matrix4f?) = CloudShell.over(level, play.system.star.id, body, name, chart, toCamera, spin, light, modelView, projection, depth)
			if (globe != null) {
				RenderSystem.enableDepthTest()
				RenderSystem.depthFunc(GL11.GL_LEQUAL)
				RenderSystem.depthMask(true)
				RenderSystem.disableBlend()
				globe.draw()
				clouds(globe.projection)
				// (What's nearer drawn over it, whatever its depth.)
				farthest()
				RenderSystem.depthMask(false)
				RenderSystem.disableCull()
				RenderSystem.enableBlend()
			} else if (grey < 1.0) clouds(null)
			SpaceAir.over(play.system.star.id, body, DoubleArray(3) { toCamera[it] * SphereFrames.SYSTEM_GRID / SphereFrames.trueRadius(body) }, light, modelView, projection)
			// (Over its air and clouds too: they'd colour it.)
			if (grey > 0.0) {
				RenderSystem.disableDepthTest()
				RenderSystem.enableBlend()
				RenderSystem.defaultBlendFunc()
				painted(unseen(play, body), false, grey)
				apart!!.seen(body, centre, radius, spin, light, grey, modelView, projection)
				RenderSystem.enableDepthTest()
			}
		}
		RenderSystem.disableDepthTest()
		FarShipView.points(level, play, cam, modelView, projection, t, SKY)
		RenderSystem.enableDepthTest()
		RenderSystem.defaultBlendFunc()
		RenderSystem.disableBlend()
		RenderSystem.enableCull()
		RenderSystem.depthMask(true)
	}

	/**
	 * [body]'s globe as its surface's voxels, the camera [toCamera] from its middle (its system's blocks, the level's axes),
	 * over the place [chart] has; null if it has no surface (or it isn't known yet), or its voxels are still to come.
	 */
	private fun voxels(play: PlaySystem, body: PlayBody, chart: GlobeChart, toCamera: DoubleArray, spin: Double, light: DoubleArray,
			modelView: Matrix4f, projection: Matrix4f, apart: Boolean): VoxelLod.Globe? {
		if (body.body?.let(GlobeMaps::mapped) != true) return null
		val star = play.system.star.id
		val surface = LodTiles.clientSurface(star, body.path) ?: return null
		val shape = GlobeMaps.shapeOf(body)
		val radius = SphereFrames.trueRadius(body)
		val height = sqrt(toCamera[0] * toCamera[0] + toCamera[1] * toCamera[1] + toCamera[2] * toCamera[2]) * SphereFrames.SYSTEM_GRID - radius
		if (height <= surface.top - surface.sea) return null
		val f = DoubleArray(9).also { chart.frame(spin, it) }
		// (The map's axes there, east, up and south, along the level's, then the view's: SurfaceCrossing.shellToPlane's way back.)
		val turned = Matrix4f(modelView).mul(Matrix4f(
			f[3].toFloat(), f[4].toFloat(), f[5].toFloat(), 0f,
			f[0].toFloat(), f[1].toFloat(), f[2].toFloat(), 0f,
			-f[6].toFloat(), -f[7].toFloat(), -f[8].toFloat(), 0f,
			0f, 0f, 0f, 1f))
		return VoxelLod.globe(surface, shape, turned, projection, (chart.u - 0.5) * shape.side, (chart.v - 0.5) * shape.sideZ,
			height, radius, along(f, light, 1f), apart)
	}

	/** [light] (along the level's axes) along a chart's [frame]'s east, up and south, and [much] (LodGpu.View.sun). */
	private fun along(frame: DoubleArray, light: DoubleArray, much: Float): FloatArray {
		fun dot(at: Int) = (frame[at] * light[0] + frame[at + 1] * light[1] + frame[at + 2] * light[2]).toFloat()
		return floatArrayOf(dot(3), dot(0), -dot(6), much)
	}

	/** Its star's way from [planet], over ([x], [z]) on its surface [level], as [voxels] lights its globe there; [much] of the light by it. */
	fun sunOver(level: ClientLevel, planet: PlanetGravity.Planet, x: Double, z: Double, partialTick: Float, much: Float): FloatArray {
		val galaxy = GalaxyWorld.client ?: return floatArrayOf(0f, 1f, 0f, 0f)
		val play = SystemDimensions.play(galaxy.system(galaxy.star(planet.star) ?: return floatArrayOf(0f, 1f, 0f, 0f)))
		val t = SpaceClock.seconds(level, partialTick)
		val at = DoubleArray(3).also { play.position(planet.body, t, it) }
		val sun = DoubleArray(3).also { play.position(play.bodies[0], t, it) }
		val light = DoubleArray(3) { sun[it] - at[it] }.also { normalise(it) }
		val chart = GlobeChart(planet.shape.globe).also { it.startAt((x + planet.shape.half) / planet.shape.side, (z + planet.shape.halfZ) / planet.shape.sideZ) }
		return along(DoubleArray(9).also { chart.frame(SphereFrames.spin(play, planet.body, t), it) }, light, much)
	}

	/** How far (degrees) to the side of where they're seen from globes are lit from, not by their star (for tests: a pole's never well lit); null: by it. */
	@Volatile
	var litAside: Double? = null

	/** The way [out] (a globe's middle to the camera), [by] degrees round toward a side of it. */
	private fun aside(out: DoubleArray, by: Double): DoubleArray {
		normalise(out)
		val side = (if (abs(out[1]) < 0.9) doubleArrayOf(-out[2], 0.0, out[0]) else doubleArrayOf(1.0, 0.0, 0.0)).also { normalise(it) }
		val c = cos(toRadians(by)); val s = sin(toRadians(by))
		return DoubleArray(3) { out[it] * c + side[it] * s }
	}

	/** The depth all the view over put back to the farthest: over the view alone (in a portal's, its stencil), not cleared. */
	private fun farthest() {
		RenderSystem.enableDepthTest()
		RenderSystem.depthMask(true)
		RenderSystem.depthFunc(GL11.GL_ALWAYS)
		RenderSystem.colorMask(false, false, false, false)
		RenderSystem.disableCull()
		GL11.glDepthRange(1.0, 1.0)
		RenderSystem.setShader { GameRenderer.getPositionColorShader() }
		val builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR)
		for ((x, y) in listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f)) builder.addVertex(x, y, 0f).setColor(1f, 1f, 1f, 1f)
		upload(builder, Matrix4f())
		GL11.glDepthRange(0.0, 1.0)
		RenderSystem.colorMask(true, true, true, true)
		RenderSystem.depthFunc(GL11.GL_LEQUAL)
	}

	/** A star: its face and its glow ([StarView]), or too far off for one, a point in its colour with a halo round it (added). */
	private fun drawStar(play: PlaySystem, body: PlayBody, centre: DoubleArray, radius: Double, modelView: Matrix4f, projection: Matrix4f, through: DoubleArray?, t: Double) {
		// (A black hole, with no lens to show it: its shadow, black.)
		if (body.kind === StellarKind.BLACK_HOLE) {
			RenderSystem.defaultBlendFunc()
			RenderSystem.setShaderTexture(0, white())
			drawSphere(centre, radius * SHADOW, null, 0.0, ambient = 1.0, modelView, projection, rgb = 0)
			return
		}
		if (StarView.draw(play, body, centre, radius, modelView, projection, through, t)) {
			RenderSystem.enableBlend()
			return
		}
		val own = if (body.star == 0) play.system.star.colour else play.system.star.companions[body.star - 1].colour
		// (Reddened by the air it comes through; what's left of it still too bright to look at.)
		val most = through?.max()?.coerceAtLeast(1.0e-6)
		fun part(shift: Int, k: Int) = (((own shr shift) and 0xFF) * (if (through == null) 1.0 else (through[k] / most!!).pow(0.45))).toInt().coerceIn(0, 255) shl shift
		val colour = part(16, 0) or part(8, 1) or part(0, 2)
		RenderSystem.defaultBlendFunc()
		RenderSystem.setShaderTexture(0, white())
		drawSphere(centre, radius, null, 0.0, ambient = 1.0, modelView, projection, rgb = colour)
		// (The halo: a soft sprite four times its size.)
		halo(centre, maxOf(radius * 4.0, if (body.kind?.remnant == true) SKY * GLINT else 0.0), colour, 0.8f, modelView, projection)
	}

	/** A soft light at [centre], [h] about it, facing the camera, added. */
	/** [play]'s natural wormholes' mouths ([NaturalWormholes]), a glint each, but one near enough for the lens to draw it. */
	private fun drawMouths(level: ClientLevel, play: PlaySystem, cam: DoubleArray, modelView: Matrix4f, projection: Matrix4f, t: Double) {
		val shown = Wormholes.mouths(level).isNotEmpty()
		val at = DoubleArray(3)
		for (link in play.system.wormholes) {
			if (!NaturalWormholes.at(play.system.galaxy, link, play.system.star.id, t, at, null)) continue
			val d = distance(at, cam)
			if (d <= 0.0 || shown && d * SphereFrames.SYSTEM_GRID < NaturalWormholes.LEAVE) continue
			halo(DoubleArray(3) { (at[it] - cam[it]) * SKY / d }, SKY * MOUTH_GLINT, MOUTH_COLOUR, 0.7f, modelView, projection)
		}
	}

	/** A soft glow round [centre], [h] out: its light in its colour, not its alpha (the game's shader leaves out what's under a tenth opaque: a hard rim, close by). */
	fun halo(centre: DoubleArray, h: Double, colour: Int, alpha: Float, modelView: Matrix4f, projection: Matrix4f) {
		RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE)
		RenderSystem.setShaderTexture(0, SpaceSky.glowTexture())
		RenderSystem.setShader { GameRenderer.getPositionTexColorShader() }
		val n = DoubleArray(3) { centre[it] }.also { normalise(it) }
		val ax = if (abs(n[1]) < 0.9) doubleArrayOf(-n[2], 0.0, n[0]) else doubleArrayOf(0.0, n[2], -n[1])
		normalise(ax)
		val ay = doubleArrayOf(n[1] * ax[2] - n[2] * ax[1], n[2] * ax[0] - n[0] * ax[2], n[0] * ax[1] - n[1] * ax[0])
		val r = ((colour shr 16) and 0xFF) / 255f; val g = ((colour shr 8) and 0xFF) / 255f; val b = (colour and 0xFF) / 255f
		val builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR)
		for ((su, sv) in listOf(-1.0 to -1.0, 1.0 to -1.0, 1.0 to 1.0, -1.0 to 1.0)) {
			builder.addVertex(modelView, (centre[0] + (ax[0] * su + ay[0] * sv) * h).toFloat(), (centre[1] + (ax[1] * su + ay[1] * sv) * h).toFloat(),
				(centre[2] + (ax[2] * su + ay[2] * sv) * h).toFloat()).setUv(((su + 1) / 2).toFloat(), ((sv + 1) / 2).toFloat()).setColor(r * alpha, g * alpha, b * alpha, 1f)
		}
		upload(builder, projection)
	}

	/**
	 * A ball at [centre] of [radius] (scaled space) in [bands] latitude bands (twice as many in longitude), its texture
	 * (longitude across, north at the top) turned [spin] about the up axis; each vertex's colour [rgb] times its light:
	 * [ambient] plus the sun's ([light]: its direction, null for none: full).
	 */
	private fun drawSphere(
		centre: DoubleArray, radius: Double, light: DoubleArray?, spin: Double, ambient: Double, modelView: Matrix4f, projection: Matrix4f, rgb: Int, bands: Int = BANDS,
	) {
		val lon = 2 * bands
		drawPatch(centre, radius, light, spin, ambient, modelView, projection, rgb, bands, lon, null) { i, j, n, uv ->
			val phi = PI / 2 - PI * i / bands
			val lambda = -2 * PI * j / lon
			n[0] = cos(phi) * cos(lambda); n[1] = sin(phi); n[2] = cos(phi) * sin(lambda)
			uv[0] = j.toDouble() / lon; uv[1] = i.toDouble() / bands
		}
	}

	/** A globe as [drawSphere]'s, its texture its map's faces' (GlobeFaces, [mapTexture]), each [cells] a side, lit by the lie of its ground ([slopes]: its [Slopes]). */
	private fun drawFaces(
		centre: DoubleArray, radius: Double, light: DoubleArray?, spin: Double, ambient: Double, modelView: Matrix4f, projection: Matrix4f, cells: Int, slopes: ResourceLocation,
	) {
		val shader = SHADER.takeIf { light != null }
		if (shader != null) {
			RenderSystem.setShaderTexture(1, slopes)
			val c = cos(spin); val s = sin(spin)
			val middle = modelView.transformPosition(Vector3f(centre[0].toFloat(), centre[1].toFloat(), centre[2].toFloat()))
			val seen = modelView.transformDirection(Vector3f(light!![0].toFloat(), light[1].toFloat(), light[2].toFloat()))
			// (The star's way along the globe's own axes: turned back as it's turned.)
			shader.safeGetUniform("Light").set((light[0] * c - light[2] * s).toFloat(), light[1].toFloat(), (light[2] * c + light[0] * s).toFloat())
			shader.safeGetUniform("LightSeen").set(seen.x, seen.y, seen.z)
			shader.safeGetUniform("Middle").set(middle.x, middle.y, middle.z)
			shader.safeGetUniform("Ambient").set(ambient.toFloat())
		}
		for (face in 0 until GlobeFaces.FACES) drawPatch(centre, radius, if (shader != null) null else light, spin, ambient, modelView, projection, 0xFFFFFF, cells, cells, shader) { i, j, n, uv ->
			val p = 2.0 * j / cells - 1.0; val q = 2.0 * i / cells - 1.0
			GlobeFaces.out(face, p, q, n)
			uv[0] = ((p + 1.0) * 0.5 * GlobeFaces.SIZE + EDGE) / WITH_EDGE
			uv[1] = (face + ((q + 1.0) * 0.5 * GlobeFaces.SIZE + EDGE) / WITH_EDGE) / GlobeFaces.FACES
		}
	}

	/**
	 * A piece of a ball, [down] cells by [across]: each corner's way out along the ball's own axes and its texture's place
	 * told by [place] (its row and column), drawn with [shader] (the game's own for a textured, coloured face without one). Only the cells facing the camera (at the origin) drawn.
	 */
	private inline fun drawPatch(
		centre: DoubleArray, radius: Double, light: DoubleArray?, spin: Double, ambient: Double, modelView: Matrix4f, projection: Matrix4f, rgb: Int,
		down: Int, across: Int, shader: ShaderInstance?, place: (Int, Int, DoubleArray, DoubleArray) -> Unit,
	) {
		RenderSystem.setShader { shader ?: GameRenderer.getPositionTexColorShader() }
		val cr = ((rgb shr 16) and 0xFF) / 255.0; val cg = ((rgb shr 8) and 0xFF) / 255.0; val cb = (rgb and 0xFF) / 255.0
		val points = (down + 1) * (across + 1)
		val at = DoubleArray(points * 3)
		val lit = DoubleArray(points)
		val uvs = DoubleArray(points * 2)
		val n = DoubleArray(3); val uv = DoubleArray(2)
		val c = cos(spin); val s = sin(spin)
		for (i in 0..down) for (j in 0..across) {
			val k = i * (across + 1) + j
			place(i, j, n, uv)
			// (Turned with the planet, about its axis.)
			at[k * 3] = n[0] * c + n[2] * s; at[k * 3 + 1] = n[1]; at[k * 3 + 2] = n[2] * c - n[0] * s
			uvs[k * 2] = uv[0]; uvs[k * 2 + 1] = uv[1]
			lit[k] = if (light == null) 1.0
				else ambient + (1.0 - ambient) * maxOf(0.0, at[k * 3] * light[0] + at[k * 3 + 1] * light[1] + at[k * 3 + 2] * light[2])
		}
		val builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR)
		var drawn = 0
		for (i in 0 until down) for (j in 0 until across) {
			val first = i * (across + 1) + j
			val corners = intArrayOf(first, first + across + 1, first + across + 2, first + 1)
			// (Facing the camera: its middle's way out against the way from it to the camera.)
			var mx = 0.0; var my = 0.0; var mz = 0.0
			for (p in corners) { mx += at[p * 3]; my += at[p * 3 + 1]; mz += at[p * 3 + 2] }
			val ml = sqrt(mx * mx + my * my + mz * mz).coerceAtLeast(1e-9); mx /= ml; my /= ml; mz /= ml
			if (-(mx * (centre[0] + mx * radius) + my * (centre[1] + my * radius) + mz * (centre[2] + mz * radius)) <= 0.0) continue
			for (p in corners) {
				val l = lit[p]
				builder.addVertex(modelView, (centre[0] + at[p * 3] * radius).toFloat(), (centre[1] + at[p * 3 + 1] * radius).toFloat(), (centre[2] + at[p * 3 + 2] * radius).toFloat())
					.setUv(uvs[p * 2].toFloat(), uvs[p * 2 + 1].toFloat()).setColor((cr * l).toFloat(), (cg * l).toFloat(), (cb * l).toFloat(), 1f)
			}
			drawn++
		}
		if (drawn > 0) upload(builder, projection) else builder.build()?.close()
	}

	/**
	 * Which way a globe's ground is up at each texel of its map's faces (their edges with them), along the globe's own axes, as a
	 * texture: its normal map, from its ground's (or the fluid on it's) [heights] in blocks, and how much each [glows], on a world [radius] blocks to its middle. Its slopes [STEEPER] than they are, as the voxels' are from afar.
	 */
	private class Slopes(heights: FloatArray, glows: FloatArray, radius: Double) : AbstractTexture() {
		init {
			val pixels = MemoryUtil.memAllocFloat(WITH_EDGE * WITH_EDGE * GlobeFaces.FACES * 4)
			val n = DoubleArray(3); val a = DoubleArray(3); val b = DoubleArray(3)
			val step = 2.0 / GlobeFaces.SIZE
			for (face in 0 until GlobeFaces.FACES) for (j in 0 until WITH_EDGE) for (i in 0 until WITH_EDGE) {
				fun at(i: Int, j: Int) = heights[(face * WITH_EDGE + j) * WITH_EDGE + i].toDouble()
				val i0 = maxOf(i - 1, 0); val i1 = minOf(i + 1, WITH_EDGE - 1)
				val j0 = maxOf(j - 1, 0); val j1 = minOf(j + 1, WITH_EDGE - 1)
				val rise = (at(i1, j) - at(i0, j)) / (i1 - i0)
				val fall = (at(i, j1) - at(i, j0)) / (j1 - j0)
				// (How far along the globe a texel's step goes either way, not quite square to each other but at a face's middle.)
				val p = GlobeFaces.middle(i - EDGE); val q = GlobeFaces.middle(j - EDGE)
				GlobeFaces.out(face, p + step, q, a); GlobeFaces.out(face, p, q + step, b)
				GlobeFaces.out(face, p - step, q, n); for (k in 0..2) a[k] = (a[k] - n[k]) / 2.0
				GlobeFaces.out(face, p, q - step, n); for (k in 0..2) b[k] = (b[k] - n[k]) / 2.0
				GlobeFaces.out(face, p, q, n)
				val aa = a[0] * a[0] + a[1] * a[1] + a[2] * a[2]; val bb = b[0] * b[0] + b[1] * b[1] + b[2] * b[2]
				val ab = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
				val by = STEEPER / radius / (aa * bb - ab * ab)
				val alongA = (bb * rise - ab * fall) * by; val alongB = (aa * fall - ab * rise) * by
				for (k in 0..2) n[k] -= alongA * a[k] + alongB * b[k]
				normalise(n)
				for (k in 0..2) pixels.put(n[k].toFloat())
				pixels.put(glows[(face * WITH_EDGE + j) * WITH_EDGE + i])
			}
			pixels.flip()
			bind()
			GlStateManager._pixelStore(GL11.GL_UNPACK_ROW_LENGTH, 0)
			GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_ROWS, 0)
			GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_PIXELS, 0)
			GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, 4)
			GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA16F, WITH_EDGE, WITH_EDGE * GlobeFaces.FACES, 0, GL11.GL_RGBA, GL11.GL_FLOAT, pixels)
			MemoryUtil.memFree(pixels)
			smaller(GL11.GL_LINEAR)
		}

		override fun load(manager: ResourceManager) {}
	}

	/** Each mapped world's [Slopes], by name (made with their maps' textures). */
	private val slopes = HashMap<String, ResourceLocation>()

	/** How much steeper than they are a painted globe's slopes are lit as. */
	private const val STEEPER = 12.0

	/**
	 * The texture that's bound given its smaller sizes, for when it's seen small (the Moon from the ground, a few pixels
	 * across, would sparkle with whichever of its texels they fell on); seen large, as [large] has it.
	 */
	private fun smaller(large: Int) {
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 8)
		GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D)
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR)
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, large)
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE)
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE)
	}

	/** How many of its neighbours' texels a face has all round in a texture (as far as EdgeScaler looks, and one), and its side with them. */
	private const val EDGE = 3
	private const val WITH_EDGE = GlobeFaces.SIZE + 2 * EDGE

	/** Each texel of the faces with their edges (as [WITH_EDGE] lays them), told with the map's texel that's there. */
	private inline fun eachWithEdge(put: (Int, Int, Int) -> Unit) {
		val n = DoubleArray(3); val on = DoubleArray(2)
		for (face in 0 until GlobeFaces.FACES) for (j in 0 until WITH_EDGE) for (i in 0 until WITH_EDGE) {
			var f = face; var x = i - EDGE; var y = j - EDGE
			if (x !in 0 until GlobeFaces.SIZE || y !in 0 until GlobeFaces.SIZE) {
				GlobeFaces.out(face, GlobeFaces.middle(x), GlobeFaces.middle(y), n)
				f = GlobeFaces.on(n, on)
				x = on[0].toInt().coerceIn(0, GlobeFaces.SIZE - 1); y = on[1].toInt().coerceIn(0, GlobeFaces.SIZE - 1)
			}
			put(i, face * WITH_EDGE + j, (f * GlobeFaces.SIZE + y) * GlobeFaces.SIZE + x)
		}
	}

	/** [builder]'s quads drawn (their vertices already turned by the camera: the model view left plain), through [projection]. */
	internal fun upload(builder: BufferBuilder, projection: Matrix4f) {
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
	 * [body]'s look (made once a body). A world with a map from its generator (GlobeMaps):
	 * painted from that once it's come ([draw] asks), one plain colour till then.
	 */
	private fun texture(play: PlaySystem, body: PlayBody): ResourceLocation {
		val name = "${play.system.star.id}/${body.path}"
		val planet = body.body
		if (planet != null && GlobeMaps.mapped(planet)) GlobeMaps.clientMap(play.system.star.id, body.path)?.let { map -> return mapTexture(name, map, SphereFrames.trueRadius(body)) }
		textures[name]?.let { return it }
		val rgb = if (planet == null) 0x808080 else plain(planet)
		val image = NativeImage(1, 1, false)
		// (NativeImage is ABGR.)
		image.setPixelRGBA(0, 0, (0xFF shl 24) or ((rgb and 0xFF) shl 16) or (rgb and 0xFF00) or ((rgb shr 16) and 0xFF))
		val id = CreateAstronautics.id("globe/${name.replace(Regex("[^a-z0-9/._-]"), "_").lowercase()}")
		Minecraft.getInstance().textureManager.register(id, DynamicTexture(image))
		textures[name] = id
		return id
	}

	/**
	 * A texture painted from [map], its faces one under another, each with an edge of its neighbours' texels: the block on
	 * top of the ground, or the fluid over it, in the colour the voxels have it from afar (BlockColours), its biome's; under
	 * trees, half their leaves'. Crisp, each texel a cell, its edges smoothed (EdgeScaler). And from its heights, for a
	 * world [radius] blocks to its middle, its [slopes].
	 */
	private fun mapTexture(name: String, map: GlobeMaps.Map, radius: Double): ResourceLocation {
		textures["$name#map"]?.let { return it }
		val texels = map.texels()
		val t = GlobeMaps.TEXEL
		val colour = colours(map, texels)
		val colours = Array(GlobeFaces.FACES) { IntArray(WITH_EDGE * WITH_EDGE) }
		val heights = FloatArray(WITH_EDGE * WITH_EDGE * GlobeFaces.FACES)
		val glows = FloatArray(heights.size)
		val fluids = states(map.fluids)
		val blocks = states(map.blocks)
		eachWithEdge { i, j, texel ->
			val lies = fluids.getOrNull((texels[texel * t + 2].toInt() and 0xFF) - 1) ?: blocks.getOrNull((texels[texel * t + 4].toInt() and 0xFF) - 1)
			glows[j * WITH_EDGE + i] = (lies?.let { it.getLightEmission(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) } ?: 0) / 15f
			colours[j / WITH_EDGE][(j % WITH_EDGE) * WITH_EDGE + i] = colour(texel)
			// (A fluid's flat at its top; ground stands as high as it is (a dry basin sunk below the sea).)
			val surface = map.y(texels[texel * t + if (texels[texel * t + 2].toInt() != 0) 3 else 1])
			heights[j * WITH_EDGE + i] = surface.toFloat()
		}
		val side = WITH_EDGE * EdgeScaler.SCALE
		val image = NativeImage(side, side * GlobeFaces.FACES, false)
		for ((face, own) in colours.withIndex()) for ((k, rgb) in EdgeScaler.scale(own, WITH_EDGE, WITH_EDGE).withIndex())
			image.setPixelRGBA(k % side, face * side + k / side, (0xFF shl 24) or ((rgb and 0xFF) shl 16) or (rgb and 0xFF00) or ((rgb shr 16) and 0xFF))
		val id = CreateAstronautics.id("globe/map/${name.replace(Regex("[^a-z0-9/._-]"), "_").lowercase()}")
		Minecraft.getInstance().textureManager.register(id, DynamicTexture(image).also { it.bind(); smaller(GL11.GL_NEAREST) })
		textures["$name#map"] = id
		val lie = CreateAstronautics.id("globe/slopes/${name.replace(Regex("[^a-z0-9/._-]"), "_").lowercase()}")
		Minecraft.getInstance().textureManager.register(lie, Slopes(heights, glows, radius))
		slopes[name] = lie
		return id
	}

	private fun states(names: List<String>) = names.map { BuiltInRegistries.BLOCK.get(ResourceLocation.parse(it)).defaultBlockState() }

	/** What colour each of [map]'s [texels] is, by its place among them (RGB). */
	fun colours(map: GlobeMaps.Map, texels: ByteArray, biomes: Registry<Biome> = Minecraft.getInstance().level!!.registryAccess().registryOrThrow(Registries.BIOME)): (Int) -> Int {
		val t = GlobeMaps.TEXEL
		val palette = map.palette.map { key -> biomes.getHolder(ResourceKey.create(Registries.BIOME, ResourceLocation.parse(key))).orElse(null) ?: biomes.holders().findFirst().get() }
		val fluids = states(map.fluids)
		val blocks = states(map.blocks)
		val wooded = palette.map { b -> listOf(Tags.Biomes.IS_FOREST, Tags.Biomes.IS_JUNGLE, Tags.Biomes.IS_TAIGA, Tags.Biomes.IS_DENSE_VEGETATION).any { b.`is`(it) } }
		val known = HashMap<Int, Int>()
		return { texel ->
			val biome = texels[texel * t].toInt() and 0xFF
			val fluid = texels[texel * t + 2].toInt() and 0xFF
			val block = texels[texel * t + 4].toInt() and 0xFF
			known.getOrPut((biome shl 16) or (fluid shl 8) or block) {
				val at = palette[biome]
				// (Water's seen through, to its dark floor: that much darker, as the voxels have it.)
				if (fluid != 0) return@getOrPut BlockColours.above(fluids[fluid - 1], at).let { if (fluids[fluid - 1].`is`(Blocks.WATER)) shade(it, WATER_OVER_DARK) else it }
				val ground = blocks.getOrNull(block - 1)?.let { BlockColours.above(it, at) } ?: 0x7F7F7F
				if (wooded[biome]) mix(ground, shade(at.value().foliageColor, 0.45), 0.5) else ground
			}
		}
	}

	/** How bright water is over its floor, too deep for light, against its own colour (measured from the voxels'). */
	private const val WATER_OVER_DARK = 0.8

	private fun shade(rgb: Int, by: Double): Int = mix(0, rgb, by)

	/** [body]'s look with nobody having seen it: its ground's lie (Profile), in greys; plain grey till its map's come. */
	private fun unseen(play: PlaySystem, body: PlayBody): ResourceLocation {
		val name = "${play.system.star.id}/${body.path}"
		val map = GlobeMaps.clientMap(play.system.star.id, body.path)
		// (With its slopes: made with its own look.)
		if (map != null) mapTexture(name, map, SphereFrames.trueRadius(body))
		val key = if (map == null) "$name#blank" else "$name#unseen"
		return textures.getOrPut(key) {
			val plain = Profile.grey(0.0, 0.0).toInt()
			val image = if (map == null) NativeImage(1, 1, false).also { it.setPixelRGBA(0, 0, (0xFF shl 24) or plain * 0x010101) }
				else NativeImage(WITH_EDGE * FINER, WITH_EDGE * FINER * GlobeFaces.FACES, false).also { image ->
					val texels = map.texels(); val t = GlobeMaps.TEXEL
					val high = FloatArray(WITH_EDGE * WITH_EDGE * GlobeFaces.FACES); val wet = FloatArray(high.size)
					eachWithEdge { i, j, texel ->
						high[j * WITH_EDGE + i] = (map.y(texels[texel * t + 1]) - map.seaLevel).toFloat()
						wet[j * WITH_EDGE + i] = if (texels[texel * t + 2].toInt() != 0) 1f else 0f
					}
					// (Its cells' corners rounded off, as the painted ground's are: a cubic B-spline through them.)
					val by = Array(FINER) { k -> val f = ((k + 0.5) / FINER + 0.5) % 1.0
						doubleArrayOf((1 - f).pow(3) / 6, (3 * f * f * f - 6 * f * f + 4) / 6, (-3 * f * f * f + 3 * f * f + 3 * f + 1) / 6, f * f * f / 6) }
					for (face in 0 until GlobeFaces.FACES) for (y in 0 until WITH_EDGE * FINER) for (x in 0 until WITH_EDGE * FINER) {
						val x0 = floor((x + 0.5) / FINER - 0.5).toInt() - 1; val y0 = floor((y + 0.5) / FINER - 0.5).toInt() - 1
						val bx = by[x % FINER]; val bz = by[y % FINER]
						var h = 0.0; var w = 0.0
						for (l in 0..3) for (k in 0..3) {
							val at = (face * WITH_EDGE + (y0 + l).coerceIn(0, WITH_EDGE - 1)) * WITH_EDGE + (x0 + k).coerceIn(0, WITH_EDGE - 1)
							h += bx[k] * bz[l] * high[at]; w += bx[k] * bz[l] * wet[at]
						}
						image.setPixelRGBA(x, face * WITH_EDGE * FINER + y, (0xFF shl 24) or Profile.grey(h, Profile.shore(w)).toInt().coerceIn(0, 255) * 0x010101)
					}
				}
			CreateAstronautics.id("globe/unseen/${key.replace(Regex("[^a-z0-9/._-]"), "_").lowercase()}").also { id ->
				Minecraft.getInstance().textureManager.register(id, DynamicTexture(image).also { it.bind(); smaller(GL11.GL_LINEAR) })
			}
		}
	}

	/** How many texels of its unseen ground's greys one of a globe's map's is across. */
	private const val FINER = 3

	/** The one colour [body] is told by on a map. */
	fun colour(play: PlaySystem, body: PlayBody): Int = when {
		body.star == 0 -> play.system.star.colour
		body.star > 0 -> play.system.star.companions[body.star - 1].colour
		else -> Giants.of(play, body)?.plain ?: body.body?.let(::plain) ?: 0x909090
	} and 0xFFFFFF

	/** The one colour [planet] is as a point of light, or till its map's come: what its class looks like from afar. */
	private fun plain(planet: Body): Int = SpaceAir.style(planet)?.colour ?: 0x84807B

	private fun mix(a: Int, b: Int, t: Double): Int {
		val u = t.coerceIn(0.0, 1.0)
		fun ch(s: Int) = (((a shr s) and 0xFF) * (1 - u) + ((b shr s) and 0xFF) * u).toInt() shl s
		return ch(16) or ch(8) or ch(0)
	}

	private fun normalise(v: DoubleArray) {
		val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
		if (l > 0) for (k in 0..2) v[k] /= l
	}

	private fun distance(a: DoubleArray, b: DoubleArray) = sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]))
}
