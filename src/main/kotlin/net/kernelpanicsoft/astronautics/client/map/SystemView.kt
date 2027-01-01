package net.kernelpanicsoft.astronautics.client.map

import net.kernelpanicsoft.astronautics.world.PlanetNoise
import net.kernelpanicsoft.astronautics.space.GlobeMaps
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.BufferUploader
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexFormat
import net.kernelpanicsoft.astronautics.client.OrbitTracker
import net.kernelpanicsoft.astronautics.client.space.Globes
import net.kernelpanicsoft.astronautics.client.space.SpaceSky
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.map.Satellites
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.physics.toRadians
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.space.ShipOrbits
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.Util
import net.kernelpanicsoft.astronautics.throat.Throats
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.GameRenderer
import net.minecraft.network.chat.Component
import net.minecraft.world.phys.Vec3
import org.joml.Matrix4f
import org.lwjgl.opengl.GL11
import java.util.UUID
import kotlin.math.IEEErem
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Where the player is in a star's system: its map's blocks, and the planet whose ground they're on (null: out in it). */
class InSystem(val play: PlaySystem, val at: DoubleArray, val ground: PlayBody?) {
	companion object {
		fun now(level: ClientLevel, pos: Vec3, t: Double): InSystem? {
			val galaxy = GalaxyWorld.client ?: return null
			PlanetGravity.of(level)?.let { planet ->
				val play = SystemDimensions.play(galaxy.system(galaxy.star(planet.star) ?: return null))
				val out = DoubleArray(9)
				GlobeChart(planet.shape.globe).also { it.startAt((pos.x + planet.shape.half) / planet.shape.side, (pos.z + planet.shape.halfZ) / planet.shape.sideZ) }
					.frame(SphereFrames.spin(play, planet.body, t), out)
				val at = DoubleArray(3).also { play.position(planet.body, t, it) }
				for (k in 0..2) at[k] += out[k] * planet.body.radius * (1.0 + (pos.y - planet.sea) / planet.radius)
				return InSystem(play, at, play.body(planet.body.path))
			}
			val (key, at) = SphereFrames.outward(level, t, doubleArrayOf(pos.x, pos.y, pos.z)) ?: return null
			return InSystem(SystemDimensions.play(galaxy.system(galaxy.star(SystemDimensions.starOf(key) ?: return null) ?: return null)), at, null)
		}
	}
}

/**
 * A star's system on the map (docs/space.md: The map, the system's): its star, planets and moons as they are now, the very globes seen from
 * space (Globes) in their star's light, and their orbits; looked at round one of them ([focus]), from just over its ground out to all
 * of it, where it's the star it's round. Near a globe it's turned with it, so the ground under it stays; clicked, another's looked at.
 * Distances are the system's map's blocks (SphereFrames.SYSTEM_GRID true ones each).
 */
class SystemView(val play: PlaySystem, focus: PlayBody) {
	var focus = focus
		private set
	/** Where it's come down over when it's zoomed in on that body, turned by nobody: its own axes' ([round] and [up] there). */
	private var home: Triple<PlayBody, Double, Double>? = null
	/** Where it's looked at from: round it (east) and up it (north), radians, along the system's axes, or its own turning ones ([fixed]); and how far off its middle. */
	private var round = 0.6
	private var up = 0.5
	private var fixed = false
	var distance = 4.0 * focus.radius
		private set
	private var toDistance = distance

	/** The ships in space in it, with their orbits, as last told (ShipOrbits), asked for again every second; and the one picked. */
	var ships: List<ShipOrbits.Track> = emptyList()
		private set
	private var asked = 0L
	private var picked: UUID? = null

	/** The flight plan of the ship you're aboard. */
	val plan = PlanView(this)

	/** Satellites planned round what's looked at. */
	val satellites = ConstellationView(this)

	/** The places known on the ground of what's looked at. */
	val spots = Spots(this)

	/** The body looked at before, and since when it hasn't been (ms): gone from it in a while. */
	private var before: DoubleArray? = null
	private var since = 0L
	/** Whether the way it's looked at from was chosen by hand since it was opened: else it's raised over the orbits as it's backed off. */
	private var byHand = false

	private var t = Minecraft.getInstance().level?.let { SpaceClock.seconds(it) } ?: 0.0
	private val places = HashMap<PlayBody, DoubleArray>()
	private val cam = DoubleArray(3)
	private val look = DoubleArray(3)
	private val right = DoubleArray(3)
	private val above = DoubleArray(3)
	private var width = 1
	private var height = 1
	private var focal = 1.0

	private val star = play.bodies[0]
	/** The farthest there is to see: all of it. */
	val farthest = maxOf(OUT * play.bodies.maxOf { b -> if (b.star < 0 && b.parent!!.star < 0) 0.0 else b.orbit?.let { it.a * (1 + it.e) } ?: 0.0 }, 40.0 * star.radius)
	/** As near as [body]'s looked at from. */
	private fun nearest(body: PlayBody) = body.radius * if (body.star >= 0 || body.body?.build?.giant == true) 1.6 else 1.0 + LOW

	private fun spin() = if (focus.star >= 0) 0.0 else SphereFrames.spin(play, focus, t)

	/** Zoomed in on [planet], it comes down over ([x], [z]) on its ground. */
	fun home(planet: PlanetGravity.Planet, x: Double, z: Double) {
		val chart = GlobeChart(planet.shape.globe).also { it.startAt((x + planet.shape.half) / planet.shape.side, (z + planet.shape.halfZ) / planet.shape.sideZ) }
		home = Triple(play.body(planet.body.path) ?: return, atan2(-chart.s[2], chart.s[0]), asin(chart.s[1].coerceIn(-1.0, 1.0)).coerceIn(-MOST, MOST))
	}

	/** What's been seen of its [home]'s ground, and how that's laid out (null: nothing's kept). */
	var ground: Pair<MapTextures, PlanetNoise.Shape>? = null

	/** Near by, a world's what's been seen of it, and the rest its profile (Profile); from farther off it's as anyone sees it in the sky. */
	private val apart = object : Globes.Apart {
		override fun unseen(body: PlayBody): Double = if (body.body?.let(GlobeMaps::mapped) != true) 0.0
			else 1.0 - ease(ln(maxOf(distance(places[body]!!) / body.radius - 1.0, 1e-6) / GREY) / ln(COLOUR / GREY))

		override fun seen(body: PlayBody, centre: DoubleArray, radius: Double, spin: Double, light: DoubleArray, alpha: Double, modelView: Matrix4f, projection: Matrix4f) {
			val off = distance(places[body]!!) - body.radius
			val pixel = focal * Minecraft.getInstance().window.guiScale / (off / body.radius * SphereFrames.trueRadius(body))
			val planet = Satellites.Planet(play.system.star.id, body.path)
			val whole = GlobeMaps.shapeOf(body)
			Profile.of(planet, whole, true)
			Surveyed.of(planet, whole)?.let { layer ->
				Profile.land(planet, whole, layer.survey)?.let { Profile.whole(it, centre, radius, spin, light, alpha, modelView, projection) }
				Profile.seen(layer.textures, whole, centre, radius, spin, light, alpha, pixel, modelView, projection, SurveyMap.LEVELS)
			}
			val (textures, shape) = ground?.takeIf { home?.first === body } ?: return
			Profile.seen(textures, shape, centre, radius, spin, light, alpha, pixel, modelView, projection)
		}
	}

	/** Over its [home], [high] times its radius up. */
	fun over(high: Double) {
		val (body, round, up) = home ?: return
		focus = body
		fixed = true
		this.round = round; this.up = up
		start(focus.radius * (1 + high))
	}

	/** Looked at from [distance] off, from now. */
	fun start(distance: Double) { if (!fixed && home?.first !== focus) round = lit(focus); this.distance = distance.coerceIn(nearest(focus), farthest); toDistance = this.distance; before = null }

	/** Where on [planet]'s ground it's straight over. */
	fun under(planet: PlanetGravity.Planet): Pair<Double, Double> {
		val chart = GlobeChart(planet.shape.globe)
		val way = way()
		chart.follow(way, spin())
		return (chart.u - 0.5) * planet.shape.side to (chart.v - 0.5) * planet.shape.sideZ
	}

	/** The place on its focus's ground in the middle of the view: a way out from its middle, turning with it. */
	fun middleGround(): DoubleArray = GlobeChart.toPlanet(way(), spin())

	/** How high over its focus's ground it is, in its radii. */
	val high: Double get() = distance / focus.radius - 1.0
	/** Whether it's come as near as it goes, or as far. */
	val low: Boolean get() = distance - focus.radius <= 1.05 * (nearest(focus) - focus.radius)
	/** Whether it's over its [home], coming down on it with nobody's hand on it; so too with none to come down to. */
	val overHome: Boolean get() = byHand || home?.takeIf { it.first === focus }?.let { (_, east, north) -> fixed && abs((east - round).IEEErem(2 * PI)) < 0.002 && abs(north - up) < 0.002 } != false
	val far: Boolean get() = distance >= 0.95 * farthest

	/** Where between those it is, 0 to 1, by doublings (the dial's); put there. */
	var raised: Double
		get() = (ln(distance / nearest(focus)) / ln(farthest / nearest(focus))).coerceIn(0.0, 1.0)
		set(value) { toDistance = nearest(focus) * (farthest / nearest(focus)).pow(value.coerceIn(0.0, 1.0)) }

	/** Out (or in) [by] doublings, near a globe of how high over it; what's left of that once it's as far (or near) as it goes. */
	fun zoom(by: Double): Double {
		val r = focus.radius
		val was = toDistance
		val wanted = if (was < 3 * r) r + (was - r) * 2.0.pow(by) else was * 2.0.pow(by)
		toDistance = wanted.coerceIn(nearest(focus), farthest)
		return if (wanted > toDistance) log2(wanted / toDistance) else if (wanted < toDistance) minOf(0.0, log2((wanted - r).coerceAtLeast(1e-6 * r) / (toDistance - r))) else 0.0
	}

	/** To [to] (its map's blocks off), or as near as it goes. */
	fun back(to: Double) { toDistance = to.coerceIn(nearest(focus), farthest) }

	/** [body] looked at, from [from] its middle (null: where it's a fair size on the screen). */
	fun go(body: PlayBody, from: Double? = null) {
		if (from == null) picked = null
		if (body !== focus) {
			before = middle(); since = Util.getMillis()
			unfix()
			focus = body
			toLit = if (byHand || home?.first === body) null else lit(body)
		}
		toDistance = (from ?: (body.radius * 5)).coerceIn(nearest(body), farthest)
	}

	private fun unfix() { if (fixed) { round += spin(); fixed = false } }

	/** The way round to look at [body] from, its day side mostly toward it; and where it's going round to, just gone to one. */
	private fun lit(body: PlayBody): Double {
		if (body.star >= 0) return round
		val at = DoubleArray(3).also { play.position(body, t, it) }
		return atan2(at[2], -at[0]) + 0.7
	}
	private var toLit: Double? = null

	/** Turned by hand, the mouse dragged so far. */
	fun turn(dx: Double, dy: Double) {
		toLit = null
		byHand = true
		// (Near a globe its ground goes with the mouse.)
		val by = minOf(TURN, maxOf(distance - focus.radius, 0.0) / focal / focus.radius)
		round -= dx * by / maxOf(cos(up), 0.2).let { if (by < TURN) it else 1.0 }
		up = (up + dy * by).coerceIn(-MOST, MOST)
	}

	/** [focus] looked at from there (tests). */
	fun look(body: PlayBody, round: Double, up: Double, distance: Double) { unfix(); focus = body; byHand = true; this.round = round; this.up = up; start(distance) }

	/** The way from its middle to where it's looked at from, along the system's axes. */
	private fun way(): DoubleArray {
		val east = if (fixed) round + spin() else round
		return doubleArrayOf(cos(up) * cos(east), sin(up), -cos(up) * sin(east))
	}

	/** What's in the middle: its focus; backed off past its orbit, the star that's round. */
	private fun middle(): DoubleArray {
		val at = places[focus] ?: DoubleArray(3).also { play.position(focus, t, it) }
		var top = focus
		while (top.parent != null && top.parent!!.star < 0) top = top.parent!!
		val a = top.orbit?.a ?: return at
		val away = ease(ln(distance / (0.5 * a)) / ln(8.0))
		val sun = places[star] ?: DoubleArray(3)
		var out = DoubleArray(3) { at[it] + (sun[it] - at[it]) * away }
		before?.let { was ->
			val gone = ease((Util.getMillis() - since) / GOING)
			if (gone >= 1.0) before = null
			val now = out
			out = DoubleArray(3) { was[it] + (now[it] - was[it]) * gone }
		}
		return out
	}

	private fun ease(v: Double): Double { val c = v.coerceIn(0.0, 1.0); return c * c * (3 - 2 * c) }

	/** The eye placed for a frame [width] by [height]. */
	private fun place(level: ClientLevel, partial: Float, width: Int, height: Int) {
		this.width = width; this.height = height
		focal = height / 2 / TAN
		t = SpaceClock.seconds(level, partial)
		for (body in play.bodies) play.position(body, t, places.getOrPut(body) { DoubleArray(3) })
		if (distance != toDistance) {
			// (By how far off its ground it is, near it; by how far off its middle, away.)
			val r = focus.radius * 0.999
			val h = (distance - r).coerceAtLeast(1e-9 * r); val to = (toDistance - r).coerceAtLeast(1e-9 * r)
			distance = if (abs(to / h - 1.0) < 0.005) toDistance else r + h * (to / h).pow(0.22)
		}
		// (Not turned by hand: raised over the orbits as it's backed off, and back over home as it's come in.)
		if (!byHand) {
			val home = home?.takeIf { it.first === focus && fixed && toDistance < 6 * focus.radius }
			if (home != null) { round += (home.second - round).IEEErem(2 * PI) * 0.12; up += (home.third - up) * 0.12 }
			else up += (maxOf(up, RAISED) - up) * 0.1 * ease(ln(distance / (15 * focus.radius)) / ln(10.0))
		}
		toLit?.let {
			val left = (it - round).IEEErem(2 * PI)
			round += left * 0.12
			if (abs(left) < 0.01) toLit = null
		}
		// (Turned with the globe it's near, and with none away from it.)
		if (focus.star >= 0 || distance > 14 * focus.radius) unfix()
		else if (!fixed && toLit == null && distance < 10 * focus.radius && before == null) { round -= spin(); fixed = true }
		val way = way()
		val at = middle()
		for (k in 0..2) { cam[k] = at[k] + way[k] * distance; look[k] = -way[k] }
		val l = hypot(look[0], look[2])
		right[0] = -look[2] / l; right[1] = 0.0; right[2] = look[0] / l
		above[0] = right[1] * look[2] - right[2] * look[1]; above[1] = right[2] * look[0] - right[0] * look[2]; above[2] = right[0] * look[1] - right[1] * look[0]
	}

	/** Where [p] is on the screen, x and y, and how far in front (into [out]); false if it's behind. */
	fun screen(p: DoubleArray, out: DoubleArray): Boolean {
		val dx = p[0] - cam[0]; val dy = p[1] - cam[1]; val dz = p[2] - cam[2]
		val depth = dx * look[0] + dy * look[1] + dz * look[2]
		if (depth <= 1e-4 * distance) return false
		out[0] = width / 2.0 + (dx * right[0] + dz * right[2]) * focal / depth
		out[1] = height / 2.0 - (dx * above[0] + dy * above[1] + dz * above[2]) * focal / depth
		out[2] = depth
		return true
	}

	/** Those big enough on the screen to hide what's behind them. */
	private var hiding: List<PlayBody> = emptyList()

	/** Where [body] is this frame, play time now, and how many pixels [size] is, [depth] off. */
	fun place(body: PlayBody): DoubleArray = places[body]!!
	val now: Double get() = t
	/** The way out from its focus's middle to where it's looked at from. */
	fun facing(): DoubleArray = way()
	fun pixels(size: Double, depth: Double): Double = size * focal / depth

	fun hidden(p: DoubleArray, own: PlayBody? = null): Boolean {
		val dx = p[0] - cam[0]; val dy = p[1] - cam[1]; val dz = p[2] - cam[2]
		val far = sqrt(dx * dx + dy * dy + dz * dz)
		for (body in hiding) {
			if (body === own) continue
			val c = places[body]!!
			val cx = c[0] - cam[0]; val cy = c[1] - cam[1]; val cz = c[2] - cam[2]
			val along = (cx * dx + cy * dy + cz * dz) / far
			val r2 = body.radius * body.radius * 0.998
			val off = cx * cx + cy * cy + cz * cz - along * along
			if (along > 0.0 && off < r2 && far > along - sqrt(r2 - off)) return true
		}
		return false
	}

	/** One of its bodies as it's marked: where, how big it is itself, and what in. */
	private class Mark(val body: PlayBody, val x: Double, val y: Double, val r: Double, val colour: Int, val named: Boolean)
	private var marks: List<Mark> = emptyList()

	/** What the server's told of the ships in [told]'s system. */
	fun told(told: ShipOrbits.Told) { if (told.star == play.system.star.id) LocalFrames.looked().let { by -> ships = told.ships.map { ShipOrbits.Track(play, it, told.t, by) } } }

	/** Looked at: ship [track], from where its orbit's all in sight. */
	fun go(track: ShipOrbits.Track) {
		picked = track.ship.id
		val far = if (track.state.apoapsis.isFinite()) track.state.apoapsis else track.state.distance
		go(track.body, 4.5 * far)
	}

	/** All of it over the whole screen. */
	fun draw(graphics: GuiGraphics, level: ClientLevel, partial: Float, width: Int, height: Int, you: InSystem?) {
		place(level, partial, width, height)
		if (Util.getMillis() - asked > ASK) { asked = Util.getMillis(); AstronauticsNetwork.toServer(ShipOrbits.Ask(play.system.star.id)) }
		graphics.fill(0, 0, width, height, MapLook.BLACK)
		graphics.flush()
		val modelView = Matrix4f(
			right[0].toFloat(), above[0].toFloat(), -look[0].toFloat(), 0f,
			right[1].toFloat(), above[1].toFloat(), -look[1].toFloat(), 0f,
			right[2].toFloat(), above[2].toFloat(), -look[2].toFloat(), 0f,
			0f, 0f, 0f, 1f)
		val projection = Matrix4f().perspective((2 * HALF).toFloat(), width.toFloat() / height, 0.05f, 1000f)
		RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX)
		GalaxyWorld.client?.let { galaxy -> SpaceSky.stars(galaxy, galaxy.position(play.system.star, 0.0), modelView, projection, STARS) }
		Globes.draw(level, play, cam, modelView, projection, t, apart = apart)
		RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX)
		RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
		RenderSystem.enableBlend()
		RenderSystem.defaultBlendFunc()
		RenderSystem.enableDepthTest()

		fun seen(body: PlayBody) = body.radius * focal / maxOf(distance(places[body]!!), body.radius)
		hiding = play.bodies.filter { seen(it) > 1.5 }
		plan.update()
		satellites.update()
		orbits(graphics, you)
		mark(graphics, you, ::seen)
	}

	private fun distance(p: DoubleArray) = sqrt((p[0] - cam[0]).pow(2) + (p[1] - cam[1]).pow(2) + (p[2] - cam[2]).pow(2))

	// --- Orbits ---

	/** Each one's way round, brightest just behind it, where it's come from; a moon's once its planet's near enough to tell it by. */
	private fun orbits(graphics: GuiGraphics, you: InSystem?) {
		val pose = graphics.pose().last().pose()
		RenderSystem.setShader(GameRenderer::getPositionColorShader)
		RenderSystem.disableDepthTest()
		RenderSystem.disableCull()
		val buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR)
		val wide = 0.5 * MapLook.scale() * LINE
		var any = false
		fun quad(a: DoubleArray, b: DoubleArray, from: Int, to: Int) {
			if (maxOf(abs(a[0]), abs(a[1]), abs(b[0]), abs(b[1])) > 50.0 * width) return
			if (a[0] < 0 && b[0] < 0 || a[1] < 0 && b[1] < 0 || a[0] > width && b[0] > width || a[1] > height && b[1] > height) return
			val dx = b[0] - a[0]; val dy = b[1] - a[1]
			val l = hypot(dx, dy).coerceAtLeast(1e-6)
			val nx = (-dy / l * wide).toFloat(); val ny = (dx / l * wide).toFloat()
			buffer.addVertex(pose, a[0].toFloat() - nx, a[1].toFloat() - ny, 0f).setColor(from)
			buffer.addVertex(pose, a[0].toFloat() + nx, a[1].toFloat() + ny, 0f).setColor(from)
			buffer.addVertex(pose, b[0].toFloat() + nx, b[1].toFloat() + ny, 0f).setColor(to)
			buffer.addVertex(pose, b[0].toFloat() - nx, b[1].toFloat() - ny, 0f).setColor(to)
			any = true
		}
		val p = DoubleArray(3)
		for (body in play.bodies) {
			val orbit = body.orbit ?: continue
			// (Let go of, it goes round nothing.)
			if (play.adrift(body, t)) continue
			// (Round its parent, or a companion star's the middle of those before it: from where it is, back along its orbit.)
			orbit.position(t, p)
			val centre = DoubleArray(3) { places[body]!![it] - p[it] }
			val size = orbit.a * focal / maxOf(distance(centre), 1e-9)
			// (Too small to tell; or so near that it's a line across the globe it's the way of.)
			val shows = ease((size - 10) / 20) * ease(ln(maxOf(distance(places[body]!!), 1e-9) / (12 * body.radius)) / ln(5.0))
			if (shows <= 0.01) continue
			val rgb = Globes.colour(play, body)
			var last: DoubleArray? = null
			var lastColour = 0
			for (n in -STEPS..STEPS) {
				// (Closer together the nearer it: a line through it, however near it's seen.)
				val s = n / STEPS.toDouble()
				val part = 0.5 * s * s * s
				orbit.position(t + part * orbit.period, p)
				for (k in 0..2) p[k] += centre[k]
				val behind = if (part <= 0.0) 1.0 + part else part
				val colour = ((shows * (40 + 190 * behind * behind)).toInt().coerceIn(0, 255) shl 24) or rgb
				val now = DoubleArray(3)
				if (!screen(p, now) || hidden(p, body)) { last = null; continue }
				last?.let { quad(it, now, lastColour, colour) }
				last = now; lastColour = colour
			}
		}
		// (Ships', but the one you're by, whose way ahead is yours; brightest just ahead of them.)
		for (track in ships) {
			if (mine(track, you) || plan.draws(track.ship.id)) continue
			val centre = places[track.body]!!
			val size = track.points.maxOf { hypot(hypot(it[0], it[1]), it[2]) } * focal / maxOf(distance(centre), 1e-9)
			val shows = ease((size - 6) / 14) * if (track.ship.id == picked) 1.0 else 0.7
			if (shows <= 0.01) continue
			var last: DoubleArray? = null
			var lastColour = 0
			for ((n, point) in track.points.withIndex()) {
				for (k in 0..2) p[k] = centre[k] + point[k]
				val left = 1.0 - n / track.points.size.toDouble()
				val colour = ((shows * (60 + 195 * left * left)).toInt().coerceIn(0, 255) shl 24) or SHIP
				val now = DoubleArray(3)
				if (!screen(p, now) || hidden(p)) { last = null; continue }
				last?.let { quad(it, now, lastColour, colour) }
				last = now; lastColour = colour
			}
		}
		// (The way ahead of you: OrbitTracker's.)
		val ahead = OrbitTracker.current
		if (!plan.here && you != null && you.ground == null && you.play === play && ahead != null && ahead.reference in play.bodies) {
			val centre = places[ahead.reference]!!
			var last: DoubleArray? = null
			for (point in ahead.points) {
				for (k in 0..2) p[k] = centre[k] + point[k]
				val now = DoubleArray(3)
				if (!screen(p, now) || hidden(p)) { last = null; continue }
				last?.let { quad(it, now, YOU, YOU) }
				last = now
			}
		}
		satellites.lines(::quad)
		plan.lines(::quad)
		val mesh = buffer.build()
		if (any && mesh != null) BufferUploader.drawWithShader(mesh) else mesh?.close()
		RenderSystem.enableCull()
		RenderSystem.enableDepthTest()
	}

	// --- Marks ---

	private fun mark(graphics: GuiGraphics, you: InSystem?, seen: (PlayBody) -> Double) {
		val scale = MapLook.scale()
		val placed = ArrayList<Mark>()
		words.clear()
		if (!satellites.open) plan.covers(width)?.let(words::keep)
		satellites.covers()?.let(words::keep)
		WarpBar.covers(width, height)?.let(words::keep)
		val mine = DoubleArray(3).takeIf { you != null && you.play === play && screen(you.at, it) }
		mine?.let { words.claim(Component.translatable("map.astronautics.system.you").string, it[0], it[1] - 15 * scale, scale) }
		val at = DoubleArray(3)
		// (Each named unless it'd be over one that matters more: what's looked at, stars, planets, then their moons.)
		val order = play.bodies.sortedBy { body -> if (body === focus) 0 else if (body.star >= 0) 1 else if (body.parent!!.star >= 0) 2 else 3 }
		for (body in order) {
			val p = places[body]!!
			if (!screen(p, at) || at[0] < -40 || at[0] > width + 40 || at[1] < -40 || at[1] > height + 40) continue
			if (hidden(p, body)) continue
			if (placed.any { hypot(it.x - at[0], it.y - at[1]) < maxOf(it.r, 6 * scale) }) continue
			val r = seen(body)
			placed += Mark(body, at[0], at[1], r, Globes.colour(play, body), r <= height * 0.3 && words.claim(body.name, at[0], at[1] + r + 8 * scale, scale))
		}
		marks = placed
		for (mark in placed.asReversed()) {
			// (Big enough to see, it's its own mark; and filling the screen, it needs no name.)
			if (mark.r > height * 0.3) continue
			MapLook.scaled(graphics, mark.x, mark.y, scale) {
				if (mark.r < 3.5 * scale) { MapLook.disk(graphics, -4, -4, 8, MapLook.BLACK); MapLook.disk(graphics, -3, -3, 6, MapLook.BLACK or mark.colour) }
			}
			if (mark.named) MapLook.scaled(graphics, mark.x, mark.y + mark.r, scale) { MapLook.strip(graphics, 0, 8, Component.literal(mark.body.name), if (mark.body === focus) 0xFFB84D else 0xFFFFFF) }
		}
		graphics.flush()
		if (!satellites.open) spots.draw(graphics) { text, x, y -> words.claim(text, x, y, scale) }
		// (Ships: each named where there's room, those in a bunch by one.)
		val drawn = ArrayList<Moored>()
		for (track in ships.sortedBy { it.ship.id != picked }) {
			if (mine(track, you)) continue
			val p = DoubleArray(3).also { track.at(t, it) }
			for (k in 0..2) p[k] += places[track.body]!![k]
			if (!screen(p, at) || hidden(p) || drawn.any { hypot(it.x - at[0], it.y - at[1]) < 7 * scale }) continue
			// (Its body so far off that they're one mark: that's the body's.)
			if (placed.any { it.body.parent != null && hypot(it.x - at[0], it.y - at[1]) < 5 * scale + it.r * 0.5 && it.r < 6 * scale }) continue
			drawn += Moored(track, at[0], at[1])
			val chosen = track.ship.id == picked
			MapLook.scaled(graphics, at[0], at[1], scale) {
				MapLook.diamond(graphics, 0, 0, if (chosen) MapLook.AMBER and 0xFFFFFF else SHIP, 3)
				if (words.claim(called(track).string, at[0], at[1] + 8 * scale, scale) || chosen)
					MapLook.strip(graphics, 0, 8, called(track), if (chosen) 0xFFB84D else SHIP)
			}
		}
		moored = drawn
		if (you != null && you.play === play && screen(you.at, at) && !hidden(you.at, null)) MapLook.scaled(graphics, at[0], at[1], scale) {
			MapLook.diamond(graphics, 0, 0, YOU and 0xFFFFFF, 4)
			MapLook.strip(graphics, 0, -15, Component.translatable("map.astronautics.system.you"), YOU and 0xFFFFFF)
		}
		graphics.flush()
		// (Its panel's where the planner's is.)
		if (!satellites.open) plan.marks(graphics, width) { text, x, y -> words.claim(text, x, y, scale) }
	}

	/** A ship as it's marked. */
	private class Moored(val track: ShipOrbits.Track, val x: Double, val y: Double)
	private var moored: List<Moored> = emptyList()

	fun called(track: ShipOrbits.Track): Component = track.ship.name?.takeIf { it.isNotBlank() }?.let(Component::literal) ?: Component.translatable("map.astronautics.system.ship")

	/** Whether [track]'s the ship [you]'re on, or right by. */
	private fun mine(track: ShipOrbits.Track, you: InSystem?): Boolean {
		if (you == null || you.ground != null || you.play !== play) return false
		if (Minecraft.getInstance().player?.let(Throats::shipOf)?.uniqueId == track.ship.id) return true
		val p = DoubleArray(3).also { track.at(t, it) }
		val c = places[track.body] ?: return false
		return (0..2).sumOf { (p[it] + c[it] - you.at[it]).pow(2) } < (BY / SphereFrames.SYSTEM_GRID).pow(2)
	}

	/** Which ship's at ([px], [py]) (null: none), and where one is (tests). */
	fun shipAt(px: Double, py: Double): ShipOrbits.Track? = moored.filter { hypot(it.x - px, it.y - py) <= 7 * MapLook.scale() }.minByOrNull { hypot(it.x - px, it.y - py) }?.track
	fun shownShip(id: UUID): Pair<Double, Double>? = moored.firstOrNull { it.track.ship.id == id }?.let { it.x to it.y }

	/** Where words are already this frame: none's put over another. */
	private val words = object {
		private val taken = ArrayList<DoubleArray>()
		fun clear() = taken.clear()

		/** No words on [box]: its left and top, its right and bottom. */
		fun keep(box: DoubleArray) { taken += box }

		/** Whether there's room for [text], its middle at [x] and its top at [y], [scale] as big: it's its own if so. */
		fun claim(text: String, x: Double, y: Double, scale: Double): Boolean {
			val half = (Minecraft.getInstance().font.width(text) / 2 + 5) * scale
			val box = doubleArrayOf(x - half, y - 3 * scale, x + half, y + 11 * scale)
			if (taken.any { box[0] < it[2] && it[0] < box[2] && box[1] < it[3] && it[1] < box[3] }) return false
			taken += box
			return true
		}
	}

	/** Which of them is at ([px], [py]) (null: none). */
	fun at(px: Double, py: Double): PlayBody? = marks.filter { hypot(it.x - px, it.y - py) <= maxOf(it.r, 9 * MapLook.scale()) }.minByOrNull { hypot(it.x - px, it.y - py) }?.body

	/** Where [body] is on the screen, and how big (tests). */
	fun shown(body: PlayBody): Triple<Double, Double, Double>? = marks.firstOrNull { it.body === body }?.let { Triple(it.x, it.y, it.r) }

	/** What's looked at: the ship picked, or the body. */
	fun title(): Component = chosen()?.let(::called) ?: Component.literal(focus.name)

	fun chosen() = ships.firstOrNull { it.ship.id == picked && it.body === focus }

	/** What's told of what's looked at: a body's size, its day and its year; a ship's height at either end of its orbit, and its lap. */
	fun told(): Component {
		chosen()?.let { ship ->
			fun high(r: Double) = WaypointMarks.distance((r - ship.body.radius) * SphereFrames.SYSTEM_GRID)
			val s = ship.state
			return if (s.periapsis < ship.body.radius) Component.translatable("map.astronautics.system.falling", ship.body.name, high(s.distance))
				else if (s.apoapsis.isInfinite()) Component.translatable("map.astronautics.system.escaping", ship.body.name, high(s.periapsis))
				else Component.translatable("map.astronautics.system.orbit", ship.body.name, high(s.periapsis), high(s.apoapsis), time(s.period))
		}
		val size = WaypointMarks.distance(SphereFrames.trueRadius(focus))
		val round = focus.orbit ?: return Component.translatable("map.astronautics.system.star", size, play.bodies.count { it.star < 0 && it.parent!!.star >= 0 }.toString())
		return Component.translatable("map.astronautics.system." + if (focus.star < 0 && focus.parent!!.star < 0) "moon" else "body", size, time(abs(SphereFrames.day(focus))), time(round.period))
	}

	private fun time(seconds: Double): String = when {
		seconds < 3600 -> "%.0f min".format(seconds / 60)
		seconds < 48 * 3600 -> "%.1f h".format(seconds / 3600)
		seconds < 1000 * 24 * 3600.0 -> "%.1f d".format(seconds / 24 / 3600)
		else -> "%,.1f y".format(seconds / 365.25 / 24 / 3600)
	}

	companion object {
		private val HALF = toRadians(17.5)
		val TAN = tan(HALF)
		private val MOST = toRadians(89.0)
		/** How high over the orbits it's raised as it's backed off (radians). */
		private val RAISED = toRadians(38.0)
		/** How low it goes over a globe's ground, in its radii: where the ground's own map is shown instead, where there is one. */
		const val LOW = 0.35
		/** How far up (radii) a world's ground nobody's seen is all grey, and from how far it's in its colours. */
		const val GREY = 1.0
		const val COLOUR = 3.2
		/** How many times as far off as its farthest orbit is it goes. */
		private const val OUT = 4.5
		private const val TURN = 0.008
		private const val GOING = 700.0
		private const val STEPS = 90
		private const val LINE = 1.0
		private const val STARS = 0.6f
		private val YOU = 0xFF60FF80.toInt()
		private const val SHIP = 0x6FD3FF
		/** How often ships are asked after (ms), and how near one is the one you're on (blocks). */
		private const val ASK = 1000L
		private const val BY = 500.0
	}
}
