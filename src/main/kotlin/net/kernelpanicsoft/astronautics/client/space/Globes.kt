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
import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import net.kernelpanicsoft.astronautics.space.GlobeMaps
import net.kernelpanicsoft.astronautics.space.LodTiles
import net.kernelpanicsoft.astronautics.space.SurfaceCrossing
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.client.Camera
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.GameRenderer
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.tags.FluidTags
import net.minecraft.resources.ResourceKey
import net.neoforged.neoforge.common.Tags
import net.minecraft.resources.ResourceLocation
import org.joml.Matrix4f
import org.lwjgl.opengl.GL11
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
 * Looks, for now: made here from what the galaxy says of each body (gas and ice giants banded; rocky worlds by class:
 * oceans and continents, deserts, ice, clouds, bare rock), 3D noise on the sphere so they've no seam.
 *
 * Near enough to make out ([MAP_FROM]), a world with a surface is its surface itself: its far terrain's own voxels
 * (VoxelLod.globe), drawn from the place on its map its chart has under the camera, so coming down through its boundary
 * (SurfaceCrossing) what was its globe is the ground, where it was. With far terrain off (the client's config), it's
 * painted from a small map of its generator's heights and biomes (GlobeMaps), its relief raised.
 */
object Globes {
	/** Where globes are put in scaled space: this far from the camera (inside SpaceSky's dome, 100). */
	private const val SKY = 90.0

	/**
	 * How near the camera a globe's nearest point may be put at the least (blocks): past the near clipping plane. From low
	 * over a globe (a sphere at its true size, the camera a few hundred of its blocks up: a fraction of one of its
	 * system's) it's put farther than [SKY] to keep it so, as big as it must be.
	 */
	private const val NEAREST = 1.0

	/**
	 * How big a globe must look (its angular radius, radians) for its map to be asked for: twice the full Moon's from
	 * Earth. Smaller, its painted look shows all there is to see; and a new world's maps are made only as they're needed.
	 */
	private const val MAP_FROM = 0.02

	/** Smaller than this (its angular radius, radians) a planet or moon's drawn as a point of light. */
	private const val POINT = 0.0015

	/** The sphere's divisions: latitude bands (and twice as many longitude ones). */
	private const val BANDS = 24

	/** A texture's size: longitude by latitude. */
	private const val WIDE = 256
	private const val HIGH = 128

	private val textures = HashMap<String, ResourceLocation>()

	/** Draws the globes round the camera (in SpaceSky's sky pass: [modelView] the camera's turn only). */
	fun render(level: ClientLevel, camera: Camera, modelView: Matrix4f, projection: Matrix4f, partialTick: Float) {
		val galaxy = GalaxyWorld.client ?: return
		val t = net.kernelpanicsoft.astronautics.space.SpaceClock.seconds(level, partialTick)
		// (The camera in the system's blocks: carried out through its frames and spheres of influence (nested, each its own
		// grid: SphereFrames.outward).)
		val (key, cam) = SphereFrames.outward(level, t, doubleArrayOf(camera.position.x, camera.position.y, camera.position.z)) ?: return
		val star = SystemDimensions.starOf(key)?.let { galaxy.star(it) } ?: return
		draw(level, SystemDimensions.play(galaxy.system(star)), cam, modelView, projection, t)
	}

	/**
	 * [play]'s bodies at play time [t] round a camera at [cam] (the system's blocks; [modelView] its turn from the
	 * system's axes): all but [under], the one it's on the ground of; its stars' light as much as comes [through] the air.
	 */
	fun draw(level: ClientLevel, play: PlaySystem, cam: DoubleArray, modelView: Matrix4f, projection: Matrix4f, t: Double, under: PlayBody? = null, through: DoubleArray? = null) {
		// (A new level, new charts: each started at the true place under the camera there, as the server's are under what
		// arrives (SurfaceCrossing), so the two agree.)
		if (level.dimension() != chartsIn) {
			charts.clear()
			chartsIn = level.dimension()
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
			// (Not from inside it. Only inside: a sphere's at its true size, a system block hundreds of its own, so a margin
			// here would hide it from anything in low orbit.)
			if (d <= body.radius || body.path == under?.path) continue
			val k = maxOf(SKY / d, NEAREST / (d - body.radius))
			val centre = DoubleArray(3) { (at[it] - cam[it]) * k }
			val radius = body.radius * k
			if (body.star >= 0) {
				drawStar(play, body, centre, radius, modelView, projection, through)
				continue
			}
			// (Too small to have a shape: a point of light, as planets are to the eye, by how much of its lit side's seen.)
			if (body.radius / d < POINT) {
				val lit = DoubleArray(3) { sun[it] - at[it] }.also { normalise(it) }
				val seen = 0.5 - 0.5 * (lit[0] * centre[0] + lit[1] * centre[1] + lit[2] * centre[2]) / sqrt(centre.sumOf { it * it })
				val colour = body.body?.let { look(it, lit, 0.3, 0) } ?: 0x909090
				halo(centre, SKY * POINT * 1.6, mix(colour, 0xFFFFFF, 0.5), (0.25 + 0.75 * seen).toFloat(), modelView, projection)
				continue
			}
			// (Lit from the primary star: its direction from the body; turned as it turns in its sphere (SphereFrames.spin),
			// seen from there or anywhere.)
			val light = DoubleArray(3) { sun[it] - at[it] }.also { normalise(it) }
			val spin = SphereFrames.spin(play, body, t)
			RenderSystem.defaultBlendFunc()
			val name = "${play.system.star.id}/${body.path}"
			// (Finer the bigger it looks: from a few degrees across, its relief shows.)
			val across = body.radius / d
			val voxels = VoxelLod.on
			val chart = charts.getOrPut(name) { GlobeChart() }
			val toCamera = DoubleArray(3) { cam[it] - at[it] }
			chart.follow(toCamera, spin)
			val globe = if (voxels && across > MAP_FROM) voxels(level, play, body, name, toCamera, spin, light, modelView, projection) else null
			// (Under its voxels, painted a little smaller: seen where they're still to come. All there, only coarsely: just after
			// a jump the GPU's choice of them is a moment behind, and the stars would show through.)
			run {
				RenderSystem.setShaderTexture(0, texture(play, body, across > MAP_FROM && !voxels))
				val bands = when { globe?.covered == true -> BANDS; across > 0.05 -> 128; across > 0.01 -> 64; else -> BANDS }
				// (A world mapped from its generator: its map charted round the camera ([GlobeChart]); else as it's painted.)
				val mapped = !voxels && textures.containsKey("$name#map")
				drawSphere(centre, if (globe == null) radius else radius * 0.97, light, spin, ambient = 0.04, modelView, projection, rgb = 0xFFFFFF,
					relief = if (mapped) reliefs[name] else null, bands = bands, chart = if (mapped) chart else null)
			}
			if (globe != null) {
				RenderSystem.enableDepthTest()
				RenderSystem.depthFunc(GL11.GL_LEQUAL)
				RenderSystem.depthMask(true)
				RenderSystem.disableBlend()
				globe.draw()
				// (What's nearer drawn over it, whatever its depth.)
				farthest()
				RenderSystem.depthMask(false)
				RenderSystem.disableCull()
				RenderSystem.enableBlend()
			}
			SpaceAir.over(play.system.star.id, body, DoubleArray(3) { toCamera[it] * SphereFrames.SYSTEM_GRID / SphereFrames.trueRadius(body) }, light, modelView, projection)
		}
		RenderSystem.defaultBlendFunc()
		RenderSystem.disableBlend()
		RenderSystem.enableCull()
		RenderSystem.depthMask(true)
	}

	/**
	 * [body]'s globe as its surface's voxels, the camera [toCamera] from its middle (its system's blocks, the level's axes),
	 * charted there; null if it has no surface (or it isn't known yet), or its voxels are still to come.
	 */
	private fun voxels(level: ClientLevel, play: PlaySystem, body: PlayBody, name: String, toCamera: DoubleArray, spin: Double, light: DoubleArray,
			modelView: Matrix4f, projection: Matrix4f): VoxelLod.Globe? {
		if (body.body?.let(GlobeMaps::mapped) != true) return null
		val star = play.system.star.id
		val surface = LodTiles.clientSurface(star, body.path) ?: return null
		// (Its chart as the server has it, which it's carried down by: ours put right if it's not the same.)
		SurfaceCrossing.told?.takeIf { it !== heard && it.star == star && it.path == body.path && it.level == level.dimension().location().toString() }?.let { told ->
			heard = told
			val theirs = told.chart().also { it.follow(toCamera, spin, PI) }
			if (theirs.apart(charts.getValue(name)) > SAME) charts[name] = theirs
		}
		val chart = charts.getValue(name)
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
		return VoxelLod.globe(surface, shape, turned, projection, shape.centreX - shape.half + chart.u * shape.side, shape.centreZ - shape.halfZ + chart.v * shape.sideZ,
			height, radius, along(f, light, 1f))
	}

	/** [light] (along the level's axes) along a chart's [frame]'s east, up and south, and [much] (LodGpu.View.sun). */
	private fun along(frame: DoubleArray, light: DoubleArray, much: Float): FloatArray {
		fun dot(at: Int) = (frame[at] * light[0] + frame[at + 1] * light[1] + frame[at + 2] * light[2]).toFloat()
		return floatArrayOf(dot(3), dot(0), -dot(6), much)
	}

	/** Its star's way from [planet], over ([x], [z]) on its surface [level], as [voxels] lights its globe there; [much] of the light by it. */
	fun sunOver(level: ClientLevel, planet: net.kernelpanicsoft.astronautics.space.PlanetGravity.Planet, x: Double, z: Double, partialTick: Float, much: Float): FloatArray {
		val galaxy = GalaxyWorld.client ?: return floatArrayOf(0f, 1f, 0f, 0f)
		val play = SystemDimensions.play(galaxy.system(galaxy.star(planet.star) ?: return floatArrayOf(0f, 1f, 0f, 0f)))
		val t = net.kernelpanicsoft.astronautics.space.SpaceClock.seconds(level, partialTick)
		val at = DoubleArray(3).also { play.position(planet.body, t, it) }
		val sun = DoubleArray(3).also { play.position(play.bodies[0], t, it) }
		val light = DoubleArray(3) { sun[it] - at[it] }.also { normalise(it) }
		val chart = GlobeChart().also { it.startAt((x - (planet.shape.centreX - planet.shape.half)) / planet.shape.side, (z - (planet.shape.centreZ - planet.shape.halfZ)) / planet.shape.sideZ) }
		return along(DoubleArray(9).also { chart.frame(SphereFrames.spin(play, planet.body, t), it) }, light, much)
	}

	/** The chart last heard from the server. */
	private var heard: SurfaceCrossing.Chart? = null

	/** How near alike two charts are the same (radians: some two blocks round Earth). */
	private const val SAME = 2e-6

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

	/** A star: its globe in its colour, unshaded, and a halo round it (added). */
	private fun drawStar(play: PlaySystem, body: PlayBody, centre: DoubleArray, radius: Double, modelView: Matrix4f, projection: Matrix4f, through: DoubleArray?) {
		val own = if (body.star == 0) play.system.star.colour else play.system.star.companions[body.star - 1].colour
		// (Reddened by the air it comes through; what's left of it still too bright to look at.)
		val most = through?.max()?.coerceAtLeast(1.0e-6)
		fun part(shift: Int, k: Int) = (((own shr shift) and 0xFF) * (if (through == null) 1.0 else (through[k] / most!!).pow(0.45))).toInt().coerceIn(0, 255) shl shift
		val colour = part(16, 0) or part(8, 1) or part(0, 2)
		RenderSystem.defaultBlendFunc()
		RenderSystem.setShaderTexture(0, white())
		drawSphere(centre, radius, null, 0.0, ambient = 1.0, modelView, projection, rgb = colour)
		// (The halo: a soft sprite four times its size.)
		halo(centre, radius * 4.0, colour, 0.8f, modelView, projection)
	}

	/** A soft light at [centre], [h] about it, facing the camera, added. */
	private fun halo(centre: DoubleArray, h: Double, colour: Int, alpha: Float, modelView: Matrix4f, projection: Matrix4f) {
		RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE)
		RenderSystem.setShaderTexture(0, SpaceSky.spriteTexture())
		RenderSystem.setShader { GameRenderer.getPositionTexColorShader() }
		val n = DoubleArray(3) { centre[it] }.also { normalise(it) }
		val ax = if (abs(n[1]) < 0.9) doubleArrayOf(-n[2], 0.0, n[0]) else doubleArrayOf(0.0, n[2], -n[1])
		normalise(ax)
		val ay = doubleArrayOf(n[1] * ax[2] - n[2] * ax[1], n[2] * ax[0] - n[0] * ax[2], n[0] * ax[1] - n[1] * ax[0])
		val r = ((colour shr 16) and 0xFF) / 255f; val g = ((colour shr 8) and 0xFF) / 255f; val b = (colour and 0xFF) / 255f
		val builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR)
		for ((su, sv) in listOf(-1.0 to -1.0, 1.0 to -1.0, 1.0 to 1.0, -1.0 to 1.0)) {
			builder.addVertex(modelView, (centre[0] + (ax[0] * su + ay[0] * sv) * h).toFloat(), (centre[1] + (ax[1] * su + ay[1] * sv) * h).toFloat(),
				(centre[2] + (ax[2] * su + ay[2] * sv) * h).toFloat()).setUv(((su + 1) / 2).toFloat(), ((sv + 1) / 2).toFloat()).setColor(r, g, b, alpha)
		}
		upload(builder, projection)
	}

	/**
	 * A globe at [centre] of [radius] (scaled space) in [bands] latitude bands (twice as many in longitude), its texture
	 * (longitude across, north at the top) turned [spin] about the up axis, and its ground raised by [relief] if it has
	 * one; each vertex's colour [rgb] times its light: [ambient] plus the sun's ([light]: its direction, null for none:
	 * full) on the ground there (its slope's, where it's bumpy). Only the quads facing the camera (at the origin) drawn.
	 */
	private fun drawSphere(
		centre: DoubleArray, radius: Double, light: DoubleArray?, spin: Double, ambient: Double, modelView: Matrix4f, projection: Matrix4f,
		rgb: Int, relief: Relief? = null, bands: Int = BANDS, chart: GlobeChart? = null,
	) {
		RenderSystem.setShader { GameRenderer.getPositionTexColorShader() }
		val cr = ((rgb shr 16) and 0xFF) / 255.0; val cg = ((rgb shr 8) and 0xFF) / 255.0; val cb = (rgb and 0xFF) / 255.0
		val lon = 2 * bands
		val across = lon + 1
		val grid = grids.getOrPut(bands) { Grid(bands) }
		// (Each grid point's place on a globe of radius 1 (raised by the relief), and its light.)
		val at = grid.at
		val lit = grid.lit
		val uv = grid.uv
		val full = grid.full
		// (Each grid point's way out, and its texture's place: by the planet's own latitude and longitude; or charted, by
		// the chart's, its middle under the camera and its poles at the top and bottom as the camera sees it. Either's
		// a·A + b·B + h·C, from its latitude's and longitude's cosines and sines, A, B and C the frame's axes along the
		// level's: the planet's own x, z and y turned by its spin; or the chart's s, e and n.)
		val frame = DoubleArray(9)
		if (chart == null) {
			val c = cos(spin); val sn = sin(spin)
			frame[0] = c; frame[2] = -sn; frame[3] = sn; frame[5] = c; frame[7] = 1.0
		} else chart.frame(spin, frame)
		val lambdaCos = if (chart == null) grid.paintedCos else grid.chartedCos
		val lambdaSin = if (chart == null) grid.paintedSin else grid.chartedSin
		// (Only what can be seen is worked out in full: the cap the camera sees over the globe's horizon, and a few cells
		// past it. Beyond, a plain sphere, unlit: its quads face away, and aren't drawn.)
		val distance = sqrt(centre[0] * centre[0] + centre[1] * centre[1] + centre[2] * centre[2]).coerceAtLeast(1e-9)
		val reach = kotlin.math.acos((radius / distance).coerceIn(-1.0, 1.0)) + HORIZON_CELLS * PI / bands
		val seen = if (reach >= PI) -2.0 else cos(reach)
		val tx = -centre[0] / distance; val ty = -centre[1] / distance; val tz = -centre[2] / distance
		for (i in 0..bands) for (j in 0..lon) {
			val p = i * across + j
			val a = grid.latitudeCos[i] * lambdaCos[j]; val b = grid.latitudeCos[i] * lambdaSin[j]; val h = grid.latitudeSin[i]
			val wx = a * frame[0] + b * frame[3] + h * frame[6]
			val wy = a * frame[1] + b * frame[4] + h * frame[7]
			val wz = a * frame[2] + b * frame[5] + h * frame[8]
			if (chart == null) { uv[p * 2] = j.toDouble() / lon; uv[p * 2 + 1] = i.toDouble() / bands }
			else { uv[p * 2] = chart.u - 0.5 + j.toDouble() / lon; uv[p * 2 + 1] = chart.v - 0.5 + i.toDouble() / bands }
			full[p] = wx * tx + wy * ty + wz * tz > seen
			val raise = if (full[p]) 1.0 + (relief?.at(uv[p * 2], uv[p * 2 + 1]) ?: 0.0) else 1.0
			val k = p * 3
			at[k] = wx * raise; at[k + 1] = wy * raise; at[k + 2] = wz * raise
		}
		val n = DoubleArray(3)
		for (i in 0..bands) for (j in 0..lon) {
			val k = (i * across + j) * 3
			if (!full[i * across + j]) { lit[i * across + j] = 0.0; continue }
			// (The ground's way up: plainly outward, or on a bumpy globe across its neighbours (east-west by north-south;
			// at the poles, where they meet in a point, outward).)
			for (c in 0..2) n[c] = at[k + c]
			if (relief != null && i in 1 until bands) {
				val east = (i * across + (if (j == lon) 1 else j + 1)) * 3
				val west = (i * across + (if (j == 0) lon - 1 else j - 1)) * 3
				val north = ((i - 1) * across + j) * 3
				val south = ((i + 1) * across + j) * 3
				val ex = at[east] - at[west]; val ey = at[east + 1] - at[west + 1]; val ez = at[east + 2] - at[west + 2]
				val nx = at[north] - at[south]; val ny = at[north + 1] - at[south + 1]; val nz = at[north + 2] - at[south + 2]
				n[0] = ey * nz - ez * ny; n[1] = ez * nx - ex * nz; n[2] = ex * ny - ey * nx
				if (n[0] * at[k] + n[1] * at[k + 1] + n[2] * at[k + 2] < 0) for (c in 0..2) n[c] = -n[c]
			}
			normalise(n)
			lit[i * across + j] = if (light == null) 1.0 else ambient + (1.0 - ambient) * maxOf(0.0, n[0] * light[0] + n[1] * light[1] + n[2] * light[2])
		}
		val builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR)
		var drawn = 0
		for (i in 0 until bands) for (j in 0 until lon) {
			// (Facing the camera: its middle's way out against the way from it to the camera.)
			if (!full[i * across + j] && !full[(i + 1) * across + j] && !full[i * across + j + 1] && !full[(i + 1) * across + j + 1]) continue
			var mx = 0.0; var my = 0.0; var mz = 0.0
			for ((a, b) in CORNERS) { val p = ((i + a) * across + j + b) * 3; mx += at[p]; my += at[p + 1]; mz += at[p + 2] }
			val ml = sqrt(mx * mx + my * my + mz * mz).coerceAtLeast(1e-9); mx /= ml; my /= ml; mz /= ml
			if (-(mx * (centre[0] + mx * radius) + my * (centre[1] + my * radius) + mz * (centre[2] + mz * radius)) <= 0.0) continue
			for ((a, b) in CORNERS) {
				val p = (i + a) * across + j + b
				val l = lit[p]
				builder.addVertex(modelView, (centre[0] + at[p * 3] * radius).toFloat(), (centre[1] + at[p * 3 + 1] * radius).toFloat(), (centre[2] + at[p * 3 + 2] * radius).toFloat())
					.setUv(uv[p * 2].toFloat(), uv[p * 2 + 1].toFloat()).setColor((cr * l).toFloat(), (cg * l).toFloat(), (cb * l).toFloat(), 1f)
			}
			drawn++
		}
		if (drawn > 0) upload(builder, projection) else builder.build()?.close()
	}

	/** Each mapped world's chart, by name (star and path), and the level they were made in. */
	private val charts = HashMap<String, GlobeChart>()
	private var chartsIn: net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level>? = null

	/**
	 * A sphere's grid in [bands] latitude bands (twice as many in longitude): its latitudes' and longitudes' cosines and
	 * sines (longitude painted, from 0 west round; or charted, from a half turn back, the chart's middle at its middle),
	 * and room for its points' places, light, texture places and whether each is worked out in full, kept from frame to
	 * frame (drawn on the render thread alone).
	 */
	private class Grid(bands: Int) {
		private val lon = 2 * bands
		private val points = (bands + 1) * (lon + 1)
		val latitudeCos = DoubleArray(bands + 1) { cos(PI / 2 - PI * it / bands) }
		val latitudeSin = DoubleArray(bands + 1) { sin(PI / 2 - PI * it / bands) }
		val paintedCos = DoubleArray(lon + 1) { cos(-2 * PI * it / lon) }
		val paintedSin = DoubleArray(lon + 1) { sin(-2 * PI * it / lon) }
		val chartedCos = DoubleArray(lon + 1) { cos(-PI + 2 * PI * it / lon) }
		val chartedSin = DoubleArray(lon + 1) { sin(-PI + 2 * PI * it / lon) }
		val at = DoubleArray(points * 3)
		val lit = DoubleArray(points)
		val uv = DoubleArray(points * 2)
		val full = BooleanArray(points)
	}

	private val grids = HashMap<Int, Grid>()

	/** How many cells past a globe's horizon it's worked out in full (its relief stands a little over it). */
	private const val HORIZON_CELLS = 3

	/** A quad's corners, as (band, longitude) steps from its first. */
	private val CORNERS = listOf(0 to 0, 1 to 0, 1 to 1, 0 to 1)

	/**
	 * How far a globe's ground (or the fluid on it) stands above its sea (below it, negative), by a fraction of its radius ([bump], a map's texels: longitude
	 * across, north at the top), sampled smoothly.
	 */
	private class Relief(val width: Int, val height: Int, val bump: FloatArray) {
		/**
		 * At [u] round (0..1 from longitude 0) and [v] down (0 north, 1 south); either past its ends wrapping round, as
		 * its world does (a planet's surface wraps both ways).
		 */
		fun at(u: Double, v: Double): Double {
			val x = u * width - 0.5
			val y = v * height - 0.5
			val x0 = floor(x).toInt(); val y0 = floor(y).toInt()
			val fx = x - x0; val fy = y - y0
			fun b(px: Int, py: Int) = bump[Math.floorMod(py, height) * width + Math.floorMod(px, width)].toDouble()
			return (b(x0, y0) * (1 - fx) + b(x0 + 1, y0) * fx) * (1 - fy) + (b(x0, y0 + 1) * (1 - fx) + b(x0 + 1, y0 + 1) * fx) * fy
		}
	}

	/** How far a relief's blurred (its Gaussian's standard deviation, in map texels). */
	private const val RELIEF_BLUR = 1.0

	/** [field] ([w] by [h]) blurred by a Gaussian of standard deviation [sigma] texels, across then down, wrapping round both ways. */
	private fun blur(field: FloatArray, w: Int, h: Int, sigma: Double): FloatArray {
		val reach = kotlin.math.ceil(3 * sigma).toInt()
		val weights = DoubleArray(2 * reach + 1) { kotlin.math.exp(-((it - reach) * (it - reach)) / (2 * sigma * sigma)) }
		val total = weights.sum()
		val across = FloatArray(w * h)
		for (y in 0 until h) for (x in 0 until w) {
			var sum = 0.0
			for (k in weights.indices) sum += weights[k] * field[y * w + Math.floorMod(x + k - reach, w)]
			across[y * w + x] = (sum / total).toFloat()
		}
		val out = FloatArray(w * h)
		for (y in 0 until h) for (x in 0 until w) {
			var sum = 0.0
			for (k in weights.indices) sum += weights[k] * across[Math.floorMod(y + k - reach, h) * w + x]
			out[y * w + x] = (sum / total).toFloat()
		}
		return out
	}

	/** The worlds' reliefs, by name (made with their maps' textures). */
	private val reliefs = HashMap<String, Relief>()

	/**
	 * How much a globe's relief is raised: its ground's height over its sea, in blocks, times this, by a fraction of
	 * its radius. (True to scale, a mountain on an Earth-sized world is a ten-thousandth of it: unseen. This many times
	 * that: its highest peaks a few hundredths.)
	 */
	private const val BUMP = 0.04 / 256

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
	private fun texture(play: PlaySystem, body: PlayBody, near: Boolean): ResourceLocation {
		val name = "${play.system.star.id}/${body.path}"
		val planet = body.body
		// (Its map once it's near enough to show it (made on the server the first time it's asked for); else painted.)
		if (planet != null && GlobeMaps.mapped(planet) && (near || textures.containsKey("$name#map"))) {
			GlobeMaps.clientMap(play.system.star.id, body.path)?.let { map -> return mapTexture(name, map) }
		}
		textures[name]?.let { return it }
		val image = NativeImage(WIDE, HIGH, false)
		val seed = (play.system.star.id * 31 + body.path.hashCode()).toInt()
		for (y in 0 until HIGH) for (x in 0 until WIDE) {
			val phi = PI / 2 - PI * (y + 0.5) / HIGH
			val lambda = -2 * PI * (x + 0.5) / WIDE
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
	 * A texture painted from [map]: where a fluid lies, that (water in its biome's own colour, darker the deeper, pale
	 * where icy; lava glowing; any other its block's map colour); elsewhere the ground by what its biome's tags say it is
	 * (so a mod's biomes are painted too, as their tags have it): sand, red sand, snow, bare rock or mycelium where it's
	 * that, a dry sea's or river's bed, else its own grass, darker under forest. Its heights give it relief: rock then
	 * snow up high, slopes shaded against light from the north-west; and the globe its bumps (the [reliefs]).
	 */
	private fun mapTexture(name: String, map: GlobeMaps.Map): ResourceLocation {
		textures["$name#map"]?.let { return it }
		val registry = Minecraft.getInstance().level?.registryAccess()?.registryOrThrow(Registries.BIOME)
		val texels = map.texels()
		val w = map.width
		val h = map.height
		val sea = map.seaLevel
		val t = GlobeMaps.TEXEL
		fun y(u: Int, v: Int): Int = map.y(texels[((v.coerceIn(0, h - 1)) * w + Math.floorMod(u, w)) * t + 1])
		/** A biome's look: its ground's colour, and its water's. */
		class Look(val rgb: Int, val waterRgb: Int)
		val looks = map.palette.map { key ->
			val biome = registry?.getHolder(ResourceKey.create(Registries.BIOME, ResourceLocation.parse(key)))?.orElse(null)
				?: return@map Look(0x8A8A86, 0x3F76E4)
			val b = biome.value()
			val icy = biome.`is`(Tags.Biomes.IS_ICY) || biome.`is`(Tags.Biomes.IS_SNOWY) || b.baseTemperature < 0.15f
			val water = if (icy) mix(b.waterColor, 0xDCE8F0, 0.6) else b.waterColor
			when {
				biome.`is`(Tags.Biomes.IS_OCEAN) || biome.`is`(Tags.Biomes.IS_RIVER) -> Look(0xA89C80, water)
				biome.`is`(Tags.Biomes.IS_BADLANDS) -> Look(0xB5652E, water)
				biome.`is`(Tags.Biomes.IS_SANDY) || biome.`is`(Tags.Biomes.IS_DESERT) || biome.`is`(Tags.Biomes.IS_BEACH) -> Look(0xDBCFA3, water)
				icy -> Look(0xEEF2F6, water)
				biome.`is`(Tags.Biomes.IS_STONY_SHORES) || biome.`is`(Tags.Biomes.IS_MOUNTAIN_PEAK) -> Look(0x8A8A86, water)
				biome.`is`(Tags.Biomes.IS_MUSHROOM) -> Look(0x6F6265, water)
				biome.`is`(Tags.Biomes.IS_FOREST) || biome.`is`(Tags.Biomes.IS_JUNGLE) || biome.`is`(Tags.Biomes.IS_TAIGA) ||
					biome.`is`(Tags.Biomes.IS_DENSE_VEGETATION) -> Look(shade(mix(b.getGrassColor(0.0, 0.0), b.foliageColor, 0.5), 0.8), water)
				else -> Look(b.getGrassColor(0.0, 0.0), water)
			}
		}
		// (The fluids: water by its biome (null here), lava glowing, others in their blocks' map colours.)
		val fluids = map.fluids.map { key ->
			val block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(key))
			when {
				block.defaultBlockState().fluidState.`is`(FluidTags.WATER) -> null
				block.defaultBlockState().fluidState.`is`(FluidTags.LAVA) -> 0xE8641E
				else -> block.defaultMapColor().col
			}
		}
		val colours = IntArray(w * h)
		val bump = FloatArray(w * h)
		for (v in 0 until h) for (u in 0 until w) {
			val texel = (v * w + u) * t
			val look = looks.getOrElse(texels[texel].toInt() and 0xFF) { Look(0x8A8A86, 0x3F76E4) }
			val top = y(u, v)
			val fluid = texels[texel + 2].toInt() and 0xFF
			// (A fluid's flat at its top; ground stands as high as it is (a dry basin sunk below the sea).)
			val surface = if (fluid != 0) map.y(texels[texel + 3]) else top
			bump[v * w + u] = ((surface - sea).coerceAtLeast(-64) * BUMP).toFloat()
			val rgb = if (fluid != 0) {
				val own = fluids.getOrNull(fluid - 1)
				if (own != null) own else mix(mix(look.waterRgb, 0x0E2A5A, ((surface - top) / 40.0).coerceIn(0.0, 1.0)), 0x0A1E44, 0.15)
			} else {
				// (Mountains: rock, then snow, the higher; the slope's light and shade.)
				val high = mix(look.rgb, if (top > sea + 97) 0xF4F6F8 else 0x8A8A86, ((top - sea - 57) / 60.0).coerceIn(0.0, 1.0))
				val slope = ((y(u - 1, v) - y(u + 1, v)) + (y(u, v - 1) - y(u, v + 1))) / 24.0
				shade(high, (1.0 + slope).coerceIn(0.65, 1.3))
			}
			colours[v * w + u] = rgb
		}
		// (Its colours crisp, each texel a cell, its edges smoothed (EdgeScaler); its relief blurred smooth.)
		val big = EdgeScaler.scale(colours, w, h)
		val bw = w * EdgeScaler.SCALE
		val image = NativeImage(bw, h * EdgeScaler.SCALE, false)
		for (k in big.indices) {
			val rgb = big[k]
			image.setPixelRGBA(k % bw, k / bw, (0xFF shl 24) or ((rgb and 0xFF) shl 16) or (rgb and 0xFF00) or ((rgb shr 16) and 0xFF))
		}
		val id = CreateAstronautics.id("globe/map/${name.replace(Regex("[^a-z0-9/._-]"), "_").lowercase()}")
		Minecraft.getInstance().textureManager.register(id, DynamicTexture(image).also { it.setFilter(false, false) })
		// (Its world wraps both ways, and a chart's texture places run past its ends: repeated.)
		Minecraft.getInstance().textureManager.getTexture(id).bind()
		RenderSystem.texParameter(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_S, org.lwjgl.opengl.GL11.GL_REPEAT)
		RenderSystem.texParameter(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_T, org.lwjgl.opengl.GL11.GL_REPEAT)
		textures["$name#map"] = id
		reliefs[name] = Relief(w, h, blur(bump, w, h, RELIEF_BLUR))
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
