package net.kernelpanicsoft.astronautics.client.space

import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.BufferBuilder
import com.mojang.blaze3d.vertex.BufferUploader
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexFormat
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.pack.PackSky
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Atmosphere
import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.physics.galaxy.Star
import net.kernelpanicsoft.astronautics.space.LocalTime
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.Grid
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.client.Camera
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.GameRenderer
import net.minecraft.client.renderer.ShaderInstance
import net.minecraft.util.CubicSampler
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.level.material.FogType
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.RegisterShadersEvent
import net.neoforged.neoforge.client.event.ViewportEvent
import org.joml.Matrix4f
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import org.lwjgl.opengl.GL30
import java.util.WeakHashMap
import java.util.concurrent.CompletableFuture
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The sky on a planet's surface (docs/space.md: the sky), in place of the game's: what's really there, the stars
 * ([SpaceSky]) and the system's star, moons and planets ([Globes]) as they lie over the place, turned with the ground;
 * and in front of them the planet's air ([Atmosphere]), lit by its star, tinted as the biome's sky is against the
 * plains'. The fog takes its colour from it too. With no air, only what's there. Levels that don't go round a planet,
 * and those under a shader pack (whose sky's its own), keep the game's.
 */
object SurfaceSky {
	/** The plains' sky, that the air's own blue stands for: other biomes' are tints of it. */
	private val PLAINS = Vec3.fromRGB24(0x78A7FF)

	/** How bright the sky's taken by day, and how many times that as eyes open to the dusk. */
	private const val EXPOSURE = 16.0
	private const val OPENED = 3.0

	/** How many times that again by the end of twilight. */
	private const val DARK = 25.0

	private const val DOME = 100f

	var SHADER: ShaderInstance? = null
		private set

	fun registerShaders(event: RegisterShadersEvent) {
		event.registerShader(ShaderInstance(event.resourceProvider, CreateAstronautics.id("sky"), DefaultVertexFormat.POSITION)) { SHADER = it }
	}

	/** An air's view as worked out for a height and its star's (radians over the level). */
	private class View(val air: Atmosphere, val height: Double, val sun: Double, val table: FloatArray)

	/** A level's sky: its planet's air ([body], [air]; none: airless), its view as last worked out, and what's drawn of it. */
	private class Sky(val body: String, val air: Atmosphere?) {
		var view: View? = null
		var making: CompletableFuture<View>? = null
		var texture = 0
		var drawn: Drawn? = null
	}

	/** Each level's seen lately (a portal's view may be of another's). */
	private val skies = WeakHashMap<ClientLevel, Sky>()

	/** The sky as shaders take it (sky.fsh's uniforms and its table), for what's hazed into it. */
	class Seen(val texture: Int, val sun: FloatArray, val tint: FloatArray, val rain: FloatArray)

	/** What it's drawn with this frame. */
	private class Drawn(val view: View, val sunX: Double, val sunZ: Double, val horizon: Double, val exposure: Double, val tint: Vec3, val rain: Double) {
		val sun = floatArrayOf(sunX.toFloat(), sunZ.toFloat(), horizon.toFloat(), exposure.toFloat())
		val tints = floatArrayOf(tint.x.toFloat(), tint.y.toFloat(), tint.z.toFloat(), (0.6 + 0.4 * smooth(view.height / 2000.0)).toFloat())
		val rains = grey(this).let { floatArrayOf(it.x.toFloat(), it.y.toFloat(), it.z.toFloat(), rain.toFloat()) }
	}

	/** Whether the sky's air is as it should be for where the camera is (tests). */
	fun ready(level: ClientLevel): Boolean = skies[level]?.let { it.air == null || (it.drawn != null && it.making == null) } == true

	/** [level]'s sky as last drawn, for shaders; null if it's not ours, or it has no air. */
	fun seen(level: ClientLevel): Seen? = skies[level]?.let { sky -> sky.drawn?.let { Seen(sky.texture, it.sun, it.tints, it.rains) } }

	/** What of its star's light comes through [level]'s air to [height] over its sea, as its sky was last drawn (red, green, blue); null if it's not ours, or it has no air. */
	fun sunlight(level: ClientLevel, height: Double): DoubleArray? = skies[level]?.drawn?.view?.let { view ->
		DoubleArray(3) { 1.0 }.also { view.air.through(view.air.radius + height, sin(view.sun), it) }
	}

	/** Whether [level]'s under a sky of ours with no air in it: no haze, however far. */
	fun airless(level: ClientLevel): Boolean = skies[level]?.let { it.air == null } == true

	/** Whether a shader pack's in use (Iris's own answer, if it's here): the sky's the pack's. */
	internal val packed: () -> Boolean = runCatching {
		val api = Class.forName("net.irisshaders.iris.api.v0.IrisApi")
		val iris = api.getMethod("getInstance").invoke(null)
		val inUse = api.getMethod("isShaderPackInUse");
		{ inUse.invoke(iris) as Boolean }
	}.getOrElse { { false } }

	/** Which way the body [name] of [level]'s planet's system is from [pos]: east, up and south, and how wide it looks (radians), for tests. */
	fun wayTo(level: ClientLevel, pos: Vec3, name: String): List<Double>? = wayTo(level, pos, SpaceClock.seconds(level)) { it.name == name }

	/** Which way [level]'s planet's star is from [pos] at play time [t], and how wide it looks: as [wayTo]. */
	fun wayToStar(level: ClientLevel, pos: Vec3, t: Double): List<Double>? = wayTo(level, pos, t) { it.star == 0 }

	/** Which way (east, up, south) [way], along the galaxy's axes, is from [pos] on [level]'s planet at play time [t] (tests). */
	fun wayOut(level: ClientLevel, pos: Vec3, t: Double, way: DoubleArray): List<Double>? {
		val planet = PlanetGravity.of(level) ?: return null
		val galaxy = GalaxyWorld.client ?: return null
		val f = frame(planet, SystemDimensions.play(galaxy.system(galaxy.star(planet.star) ?: return null)), pos, t)
		val far = sqrt(way.sumOf { it * it })
		fun along(k: Int) = (way[0] * f[k] + way[1] * f[k + 1] + way[2] * f[k + 2]) / far
		return listOf(along(3), along(0), -along(6))
	}

	private fun wayTo(level: ClientLevel, pos: Vec3, t: Double, which: (PlayBody) -> Boolean): List<Double>? {
		val planet = PlanetGravity.of(level) ?: return null
		val galaxy = GalaxyWorld.client ?: return null
		val play = SystemDimensions.play(galaxy.system(galaxy.star(planet.star) ?: return null))
		val body = play.bodies.firstOrNull(which) ?: return null
		val f = frame(planet, play, pos, t)
		val at = DoubleArray(3).also { play.position(planet.body, t, it) }
		val to = DoubleArray(3).also { play.position(body, t, it) }
		val way = DoubleArray(3) { to[it] - at[it] - f[it] * planet.radius / SphereFrames.SYSTEM_GRID }
		val far = sqrt(way.sumOf { it * it })
		fun along(k: Int) = (way[0] * f[k] + way[1] * f[k + 1] + way[2] * f[k + 2]) / far
		return listOf(along(3), along(0), -along(6), 2.0 * asin(body.radius / far))
	}

	/** Up, east and north at [pos] on [planet], along its system's axes (GlobeChart.frame). */
	private fun frame(planet: PlanetGravity.Planet, play: PlaySystem, pos: Vec3, t: Double): DoubleArray {
		val shape = planet.shape
		val chart = GlobeChart(shape.globe).also { it.startAt((pos.x + shape.half) / shape.side, (pos.z + shape.halfZ) / shape.sideZ) }
		return DoubleArray(9).also { chart.frame(SphereFrames.spin(play, planet.body, t), it) }
	}

	private fun skyOf(level: ClientLevel, planet: PlanetGravity.Planet): Sky {
		val body = "${planet.star} ${planet.body.path}"
		skies[level]?.let { if (it.body == body) return it }
		drop(level)
		return Sky(body, SpaceAir.of(planet.star, planet.body)).also { skies[level] = it }
	}

	private fun drop(level: ClientLevel) {
		skies.remove(level)?.let { if (it.texture != 0) RenderSystem.deleteTexture(it.texture) }
	}

	/** How strong [star]'s light is at [body], beside the Sun's at Earth: by its true orbit (its planet's, a moon's), not the played one. */
	private fun strength(star: Star, body: PlayBody): Double {
		val planet = generateSequence(body) { it.parent }.last { it.star < 0 }
		val far = planet.body?.orbit?.a ?: return 1.0
		// (Just exploded, by its glare.)
		val glare = GalaxyWorld.client?.let { galaxy -> galaxy.deaths.of(star.id)?.glare(galaxy.years - galaxy.deaths.of(star.id)!!.years) } ?: 0.0
		return (star.totalLuminosity + glare) / (far * far)
	}

	/** What light stars exploding cast on the ground, and in which level: as its sky was last drawn. */
	private var cast: Pair<ClientLevel, Float>? = null

	/** The sky's light in [level] (its shade by the time of day, [own]) with that of stars exploding. */
	@JvmStatic
	fun lit(level: ClientLevel, own: Float): Float = cast?.takeIf { it.first === level }?.let { minOf(1f, maxOf(own, NIGHT + it.second)) } ?: own

	/** The game's sky's light by night. */
	private const val NIGHT = 0.2f

	/** The sky drawn round [camera] in [level] ([modelView] the camera's turn only); false if it's the game's to draw. */
	@JvmStatic
	fun render(level: ClientLevel, partialTick: Float, modelView: Matrix4f, projection: Matrix4f, camera: Camera): Boolean {
		val shader = SHADER
		// (A shader pack's, unless it takes ours.)
		val pack = packed()
		if (pack && PackSky.takes()) PackSky.none()
		if (shader == null || !LocalTime.has(level) || pack && !PackSky.takes()) { drop(level); return false }
		// (Under a ceiling, as the Nether's: no sky.)
		if (level.dimensionType().hasCeiling() && camera.position.y < level.minBuildHeight + level.dimensionType().logicalHeight()) { drop(level); return false }
		val planet = PlanetGravity.of(level) ?: return false
		val galaxy = GalaxyWorld.client ?: return false
		val star = galaxy.star(planet.star) ?: return false
		val play = SystemDimensions.play(galaxy.system(star))
		val t = SpaceClock.seconds(level, partialTick)
		val f = frame(planet, play, camera.position, t)
		val height = maxOf(camera.position.y - planet.sea, 1.0)
		val at = DoubleArray(3).also { play.position(planet.body, t, it) }
		val sun = DoubleArray(3).also { play.position(play.bodies[0], t, it) }
		// (Out from the planet's middle, up over the place: the camera in the system's blocks.)
		val out = (planet.radius + height) / SphereFrames.SYSTEM_GRID
		val cam = DoubleArray(3) { at[it] + f[it] * out }
		// (The system's axes along the level's east, up and south: the way back of Globes' voxels'.)
		val turned = Matrix4f(modelView).mul(Matrix4f(
			f[3].toFloat(), f[0].toFloat(), -f[6].toFloat(), 0f,
			f[4].toFloat(), f[1].toFloat(), -f[7].toFloat(), 0f,
			f[5].toFloat(), f[2].toFloat(), -f[8].toFloat(), 0f,
			0f, 0f, 0f, 1f))
		val way = DoubleArray(3) { sun[it] - cam[it] }
		val far = sqrt(way[0] * way[0] + way[1] * way[1] + way[2] * way[2])
		fun along(k: Int) = (way[0] * f[k] + way[1] * f[k + 1] + way[2] * f[k + 2]) / far
		val sunX = along(3); val sunY = along(0); val sunZ = -along(6)
		val high = asin(sunY.coerceIn(-1.0, 1.0))
		val sky = skyOf(level, planet)
		val now = sky.air?.let { seen(sky, it, height, high) }
		// (Stars outshone by how bright it is overhead.)
		// (Eyes make up for some of a far star's weaker light, not all; and in dust, bright all about a low star, open less.)
		val rust = now?.air?.rust ?: 0.0
		val strong = strength(star, planet.body)
		val under = EXPOSURE * sqrt(strong).coerceIn(0.4, 1.5) * (1.0 + (OPENED - 1.0) * (1.0 - 0.7 * rust) * smooth(0.5 - high / 0.35)) * DARK.pow(smooth((-0.01 - high) / 0.22))
		// (From high up, as it's taken from space: the same either side of its boundary.)
		val exposure = under + (SpaceAir.EXPOSURE - under) * above(planet, height)
		val overhead = now?.let { val k = ((Atmosphere.HIGH - 1) * Atmosphere.WIDE + Atmosphere.WIDE / 2) * 4; (it.table[k] + it.table[k + 1] + it.table[k + 2]) / 3.0 * exposure } ?: 0.0
		val rain = if (now == null) 0.0 else level.getRainLevel(partialTick).toDouble()
		// (And by its star, while it's up: under air, however thin, eyes are closed to them. Not from over most of it.)
		val day = if (now == null) 0.0 else smooth((high + 0.06) / 0.10) * (1.0 - smooth(height / (6.0 * now.air.scale)))
		// (Where this is, to its place in its system: an exploding star's fireball comes at it.)
		val here = galaxy.position(star, 0.0).also { for (k in 0..2) it[k] += cam[k] * SphereFrames.SYSTEM_GRID / Grid.LIGHT_YEAR }
		val shine = (1.0 - rain) * (1.0 - day) / (1.0 + (overhead * 60.0).pow(2))
		cast = level to (SpaceSky.cast(galaxy, here, doubleArrayOf(f[0], f[1], f[2])) * (1.0 - 0.8 * rain)).toFloat()
		val passed = doubleArrayOf(1.0, 1.0, 1.0)
		now?.air?.through(now.air.radius + height, sunY, passed)
		val beyond = {
			black()
			if (shine > 0.004) SpaceSky.stars(galaxy, here, turned, projection, shine.toFloat())
			if (shine < 0.99) SpaceSky.byDay(galaxy, here, turned, projection, shine, 1.0 - rain)
			Globes.draw(level, play, cam, turned, projection, t, planet.body, passed)
			ShipLods.beyond(level, camera.position, modelView, projection)
		}
		if (pack) PackSky.beyond(beyond) else beyond()
		if (now == null) { if (pack) PackSky.draw(null, sunY, 1.0, modelView, projection, strong); return true }
		val flat = sqrt(sunX * sunX + sunZ * sunZ).coerceAtLeast(1.0e-9)
		val drawn = Drawn(now, sunX / flat, sunZ / flat, now.air.horizon(now.height), exposure,
			// (The biome's say over what's near it: none from well up.)
			tint(level, camera.position, rust).lerp(Vec3(1.0, 1.0, 1.0), smooth(height / (4.0 * now.air.scale))), rain * RAINY)
		sky.drawn = drawn
		if (pack) {
			val clear = ((Atmosphere.HIGH - 1) * Atmosphere.WIDE + Atmosphere.WIDE / 2) * 4 + 3
			PackSky.draw(Seen(sky.texture, drawn.sun, drawn.tints, drawn.rains), sunY, now.table[clear].toDouble(), modelView, projection, strong)
			return true
		}
		shader.safeGetUniform("SkySun").set(drawn.sun)
		shader.safeGetUniform("SkyTint").set(drawn.tints)
		shader.safeGetUniform("SkyRain").set(drawn.rains)
		RenderSystem.setShader { shader }
		RenderSystem.setShaderTexture(0, sky.texture)
		RenderSystem.depthMask(false)
		RenderSystem.disableDepthTest()
		RenderSystem.disableCull()
		RenderSystem.enableBlend()
		// (Its light, and through it as much of what's behind as comes.)
		RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.SRC_ALPHA, GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE)
		cube(modelView, projection)
		RenderSystem.defaultBlendFunc()
		RenderSystem.disableBlend()
		RenderSystem.enableCull()
		RenderSystem.enableDepthTest()
		RenderSystem.depthMask(true)
		return true
	}

	/** How much of the sky the rain's grey hides at its hardest. */
	private const val RAINY = 0.95

	/** [air]'s view from [height], its star [high]: the last worked out, another begun if that's not near enough. */
	private fun seen(sky: Sky, air: Atmosphere, height: Double, high: Double): View {
		sky.making?.takeIf { it.isDone }?.let { sky.making = null; take(sky, it.join()) }
		val last = sky.view
		if (last != null && abs(last.sun - high) <= 5.0e-4 && abs(last.height - height) <= maxOf(0.01 * height, 8.0)) return last
		// (The first of a level's waited for: a moment, not a black sky.)
		if (last == null) return air.view(height, high).let { View(air, height, high, it) }.also { take(sky, it) }
		if (sky.making == null) sky.making = GalaxyWorld.async { View(air, height, high, air.view(height, high)) }
		return last
	}

	private fun take(sky: Sky, view: View) {
		sky.view = view
		sky.texture = table(sky.texture, view.table, Atmosphere.WIDE, Atmosphere.HIGH, 4)
	}

	/** [values] ([parts] to a texel) as a [wide] by [high] texture, smooth between texels, none past its edges: [into], or a new one (0). */
	internal fun table(into: Int, values: FloatArray, wide: Int, high: Int, parts: Int): Int {
		val buffer = BufferUtils.createFloatBuffer(values.size).put(values).flip()
		val texture = if (into != 0) into else GL11.glGenTextures()
		RenderSystem.bindTexture(texture)
		GlStateManager._pixelStore(GL11.GL_UNPACK_ROW_LENGTH, 0)
		GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_ROWS, 0)
		GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_PIXELS, 0)
		GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, 4)
		GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA16F, wide, high, 0, if (parts == 4) GL11.GL_RGBA else GL11.GL_RGB, GL11.GL_FLOAT, buffer)
		RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR)
		RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR)
		RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE)
		RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE)
		return texture
	}

	/** How the biomes' skies round [at] differ from the plains', blended as the game blends them; less of it in air already coloured by its [rust]. */
	private fun tint(level: ClientLevel, at: Vec3, rust: Double): Vec3 {
		val biomes = level.biomeManager
		val sky = CubicSampler.gaussianSampleVec3(at.subtract(2.0, 2.0, 2.0).scale(0.25)) { x, y, z -> Vec3.fromRGB24(biomes.getNoiseBiomeAtQuart(x, y, z).value().skyColor) }
		fun part(a: Double, b: Double) = ((a + 0.02) / (b + 0.02)).pow(2.2).coerceIn(0.05, 6.0).pow(1.0 - 0.7 * rust)
		return Vec3(part(sky.x, PLAINS.x), part(sky.y, PLAINS.y), part(sky.z, PLAINS.z))
	}

	/** The sky's colour [turn] of the way round from towards the star (0) to away (1), and [up] from the horizon (0) to overhead (1) (sky.fsh's sum). */
	private fun colour(of: Drawn, turn: Double, up: Double): Vec3 {
		val i = turn.coerceIn(0.0, 1.0) * (Atmosphere.WIDE - 1); val j = up.coerceIn(0.0, 1.0) * (Atmosphere.HIGH - 1)
		val i0 = minOf(i.toInt(), Atmosphere.WIDE - 2); val j0 = minOf(j.toInt(), Atmosphere.HIGH - 2)
		val a = i - i0; val b = j - j0
		val table = of.view.table
		fun part(c: Int, tint: Double): Double {
			fun v(x: Int, y: Int) = table[(y * Atmosphere.WIDE + x) * 4 + c].toDouble()
			val l = (v(i0, j0) * (1 - a) + v(i0 + 1, j0) * a) * (1 - b) + (v(i0, j0 + 1) * (1 - a) + v(i0 + 1, j0 + 1) * a) * b
			return (1.0 - exp(-l * of.exposure * tint)).pow(1.0 / 2.2)
		}
		return Vec3(part(0, of.tint.x), part(1, of.tint.y), part(2, of.tint.z))
	}

	/** The grey a full rain has the sky. */
	private fun grey(of: Drawn): Vec3 {
		val c = colour(of, 0.5, 0.35)
		val l = (0.3 * c.x + 0.59 * c.y + 0.11 * c.z) * 0.62
		return Vec3(l * 0.96, l, l * 1.06)
	}

	/** On a surface under this sky, the fog's colour is the horizon's, the way the camera looks. */
	fun fogColour(event: ViewportEvent.ComputeFogColor) {
		val sky = Minecraft.getInstance().level?.let { skies[it] } ?: return
		if (event.camera.fluidInCamera != FogType.NONE) return
		(event.camera.entity as? LivingEntity)?.let { if (it.hasEffect(MobEffects.BLINDNESS) || it.hasEffect(MobEffects.DARKNESS)) return }
		if (sky.air == null) { event.red = 0f; event.green = 0f; event.blue = 0f; return }
		val here = sky.drawn ?: return
		val look = event.camera.lookVector
		val flat = sqrt((look.x * look.x + look.z * look.z).toDouble()).coerceAtLeast(1.0e-6)
		val turn = acos(((look.x * here.sunX + look.z * here.sunZ) / flat).coerceIn(-1.0, 1.0)) / PI
		val low = colour(here, turn, 0.04).add(0.010, 0.014, 0.030)
		val c = low.lerp(grey(here), here.rain)
		event.red = c.x.toFloat()
		event.green = c.y.toFloat()
		event.blue = c.z.toFloat()
	}

	/** How far up it is from [planet]'s ground, for what's seen, to space (0 to 1, at its boundary). */
	fun above(planet: PlanetGravity.Planet, height: Double): Double = smooth((height / planet.boundary - 0.3) / 0.6)

	private fun smooth(x: Double): Double = x.coerceIn(0.0, 1.0).let { it * it * (3.0 - 2.0 * it) }

	/** All the view black, behind everything (in a portal's, its stencil: not cleared). */
	private fun black() {
		RenderSystem.depthMask(false)
		RenderSystem.disableDepthTest()
		RenderSystem.disableBlend()
		RenderSystem.disableCull()
		RenderSystem.setShader { GameRenderer.getPositionColorShader() }
		val builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR)
		for ((x, y) in listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f)) builder.addVertex(x, y, 0f).setColor(0f, 0f, 0f, 1f)
		with(Matrix4f()) { drawn(builder, this, this) }
		RenderSystem.enableDepthTest()
		RenderSystem.enableCull()
	}

	internal fun cube(modelView: Matrix4f, projection: Matrix4f) {
		val builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION)
		for (axis in 0..2) for (side in listOf(-DOME, DOME)) for ((a, b) in listOf(-DOME to -DOME, DOME to -DOME, DOME to DOME, -DOME to DOME)) when (axis) {
			0 -> builder.addVertex(side, a, b)
			1 -> builder.addVertex(a, side, b)
			else -> builder.addVertex(a, b, side)
		}
		drawn(builder, modelView, projection)
	}

	internal fun drawn(builder: BufferBuilder, modelView: Matrix4f, projection: Matrix4f) {
		val mesh = builder.build() ?: return
		val saved = Matrix4f(RenderSystem.getProjectionMatrix())
		val sorting = RenderSystem.getVertexSorting()
		val stack = RenderSystem.getModelViewStack()
		stack.pushMatrix()
		stack.set(modelView)
		RenderSystem.applyModelViewMatrix()
		RenderSystem.setProjectionMatrix(projection, sorting)
		BufferUploader.drawWithShader(mesh)
		RenderSystem.setProjectionMatrix(saved, sorting)
		stack.popMatrix()
		RenderSystem.applyModelViewMatrix()
	}
}
