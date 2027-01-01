package net.kernelpanicsoft.astronautics.client.map

import com.mojang.blaze3d.systems.RenderSystem
import net.kernelpanicsoft.astronautics.client.space.NovaFlash
import net.kernelpanicsoft.astronautics.client.OrbitTracker
import net.kernelpanicsoft.astronautics.client.galaxy.GalaxyMapScreen
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.map.Satellites
import net.kernelpanicsoft.astronautics.physics.galaxy.Star
import net.kernelpanicsoft.astronautics.space.GlobeMaps
import net.kernelpanicsoft.astronautics.space.Grid
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.world.MapMove
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.PlayerFaceRenderer
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import org.lwjgl.opengl.GL11
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The ground's map, full screen (docs/space.md: The ground's map): true north up; dragged about, scrolled in and out toward the mouse;
 * right-clicked for a waypoint. It follows the player till it's dragged. Scrolled out past the ground it's the planet's globe and its star's
 * system round it (SystemView), and past that the galaxy (GalaxyMapScreen), each a view of this screen; scrolled in, the same back: to the ground
 * where you've some ([here]; in space, none, and it opens on the system).
 */
class MapScreen(private val here: MapClient.Here?) : Screen(Component.translatable("screen.astronautics.map")) {
	private val config get() = AstronauticsConfig.Client.Map
	private var x = 0.0
	private var z = 0.0
	private var following = true

	/** Blocks a pixel now, and what it's going to: the map's pixels (MapLook.pixels), so the interface's scale doesn't change what's seen. */
	private var blocks = last
	private var toBlocks = last
	/** Where the zoom's held to (GUI pixels). */
	private var heldX = 0.0
	private var heldY = 0.0
	private var dragging = false
	private var dialing = false
	/** The right button held: whether it's turned the map since (else it's a click). */
	private var turning: Boolean? = null

	/** The ground itself, zoomed right in. */
	val closeUp = here?.let { CloseUp(it.map) }
	private var compass: MapCompass? = null

	private var listing = false
	private var listed = 0

	@Volatile private var under: MapSpot? = null
	private var askedX = 0
	private var askedZ = 0
	private var asked = 0L

	/** The galaxy, while that's what's shown; and when the view last changed (ms: each comes up out of the dark). */
	var galaxy: GalaxyMapScreen? = null
		private set
	private var changed = 0L

	/** The star's system, while that's what's shown; where the player is in it. */
	var system: SystemView? = null
		private set
	/** The ores of the world it's looked at, once satellites have found them. */
	val list = OreList()
	private var you: InSystem? = null
	/** Zoomed on past where the view shown ends (doublings), for the next one, once this has come to its end. */
	private var extra = 0.0
	/** Between the ground and its globe: the globe that's gone from, and when (ms), each fading into the other. */
	private var left: SystemView? = null
	private var crossed = 0L
	/** The star whose system was last looked at. */
	private var star: Star? = null
	private var pressX = 0.0
	private var pressY = 0.0

	init { follow() }

	/** Out to the galaxy, [distance] light years from the star that was looked at, or where the player is; nothing if the server's not sent it. */
	fun toGalaxy(distance: Double) {
		if (galaxy != null) return
		val view = GalaxyMapScreen(GalaxyWorld.client ?: return).also { it.inset = BAR }
		galaxy = view
		system = null
		changed = Util.getMillis()
		rebuildWidgets()
		val star = star?.takeIf { it !== you?.play?.system?.star }
		if (star == null) galaxyToYou(distance) else view.place(star).let { view.look(it[0], it[1], it[2], distance, 0.6) }
	}

	/** Where the player is in their star's system, now. */
	private fun find(partial: Float): InSystem? {
		val level = minecraft?.level ?: return null
		return InSystem.now(level, minecraft!!.player!!.getPosition(partial), SpaceClock.seconds(level, partial)).also { you = it }
	}

	private fun planet() = minecraft?.level?.let { PlanetGravity.of(it) }

	/**
	 * To the system [of] a star (null: the player's, or home's from where there's none): from the ground, over the same place as high; from the galaxy
	 * ([far]), all of it; else round the body you're by.
	 */
	fun toSystem(of: Star? = null, far: Boolean = false) {
		val world = GalaxyWorld.client ?: return
		val you = find(1f)
		val play = if (of == null && you != null) you.play else SystemDimensions.play(world.system(of ?: world.home))
		val mine = you?.takeIf { it.play === play }
		val level = minecraft!!.level!!
		val t = SpaceClock.seconds(level, 1f)
		val body = if (mine != null) mine.ground ?: play.dominant(mine.at, t) else play.bodies.firstOrNull { of == null && it.body?.overworld == true } ?: play.bodies[0]
		val view = SystemView(play, body)
		val planet = planet()
		if (planet != null && mine?.ground != null) { view.home(planet, x, z); view.ground = here?.let { it.textures to planet.shape } }
		when {
			far -> { view.start(Double.MAX_VALUE); changed = Util.getMillis() }
			galaxy == null && system == null && mine?.ground != null && planet != null -> { view.over(highOf(blocks)); crossed = Util.getMillis() }
			else -> {
				// (In space, with where you are in sight.)
				val at = DoubleArray(3).also { play.position(body, t, it) }
				val off = mine?.let { m -> sqrt((0..2).sumOf { (m.at[it] - at[it]).pow(2) }) } ?: 0.0
				view.start(maxOf(5.0 * body.radius, 3.0 * off))
				changed = Util.getMillis()
			}
		}
		galaxy?.removed()
		galaxy = null
		left = null
		system = view
		star = play.system.star
		extra = 0.0
		rebuildWidgets()
	}

	/** As far out as the ground's map goes: where its globe's shown instead (blocks a pixel). */
	private fun farthestGround(): Double = planet()?.takeIf { GalaxyWorld.client != null }
		?.let { minOf(FARTHEST, SystemView.LOW / highOf(1.0)) } ?: FARTHEST

	/** How high (its planet's radii) the ground's seen from at [blocks] blocks a pixel, by an eye as the system's is. */
	private fun highOf(blocks: Double): Double = blocks * height / MapLook.scale() / 2 / SystemView.TAN / (planet()?.radius ?: 1.0)

	private fun galaxyToYou(distance: Double) = galaxy?.let { view -> view.you()?.let { view.look(it[0], it[1], it[2], distance, 0.6) } }

	/** Back in to the ground: where the globe's looked at from over it ([down]), else round the player. */
	fun toGround(down: Boolean = false) {
		if (here == null) return
		val planet = planet()
		val view = system?.takeIf { down && planet != null && it.focus === you?.ground }
		if (view != null) {
			val (ux, uz) = view.under(planet!!)
			look(ux, uz, farthestGround())
			toBlocks = (blocks * 2.0.pow(minOf(extra, 0.0))).coerceIn(NEAREST, blocks)
			heldX = width / 2.0; heldY = height / 2.0
			crossed = Util.getMillis()
		} else { follow(); changed = Util.getMillis() }
		left = view
		galaxy?.removed()
		galaxy = null
		system = null
		star = null
		extra = 0.0
		rebuildWidgets()
	}

	/** On to the next view, the one shown zoomed past its end. */
	private fun onward() {
		if (extra == 0.0 || galaxy != null) return
		val view = system
		val more = extra
		when {
			view == null -> if (more > 0.0) { if (blocks >= 0.97 * farthestGround()) { toSystem(); if (system != null) extra = system!!.zoom(more) } } else extra = 0.0
			more > 0.0 -> if (view.far) { extra = 0.0; toGalaxy(GALAXY_IN * 1.05); galaxy?.mouseScrolled(0.0, 0.0, 0.0, -more * ln(2.0) / ln(1.2)) }
			here == null || view.focus !== you?.ground -> extra = 0.0
			view.low && view.overHome -> toGround(true)
		}
	}

	override fun removed() { galaxy?.removed(); closeUp?.close(); OrbitTracker.asked = false }

	private fun follow() {
		val player = Minecraft.getInstance().player ?: return
		following = true
		x = player.x; z = player.z
	}

	/** What's in the middle (tests). */
	val middle: Pair<Double, Double> get() = x to z

	/** Looks at ([x], [z]), [blocks] blocks a pixel, from now (tests too). */
	fun look(x: Double, z: Double, blocks: Double = this.blocks) {
		following = false
		this.x = x; this.z = z
		this.blocks = blocks; toBlocks = blocks
	}

	/** Whether the game's held still while the map's looked at (by its button, or Space): only where nobody else is in it. */
	var paused = false
		private set
	private val alone get() = minecraft?.singleplayerServer?.isPublished == false

	/** Held still, or let on again (tests too). */
	fun pause(on: Boolean = !paused) { paused = on && alone }

	override fun isPauseScreen() = paused && alone
	override fun renderBackground(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {}

	override fun init() {
		if (here == null && galaxy == null && system == null) { if (find(1f) != null) toSystem() else toGalaxy(GALAXY_NEAR); return }
		fun button(x: Int, y: Int, icon: String, on: () -> Boolean = { false }, press: () -> Unit) =
			addRenderableWidget(MapButton(x, y, icon, Component.translatable("map.astronautics.$icon"), on, press))
		val s = MapButton.SIZE
		val view = galaxy
		view?.init(minecraft!!, width, height)
		// (Its globe's painted map asked for now, to be there by the time it's gone out to.)
		planet()?.let { GlobeMaps.clientMap(it.star, it.body.path) }
		// (How high it's seen from, down the left: the galaxy, the system, the dial and the ground.)
		MapDial.ground = here != null
		fun rung(n: Int, icon: String, on: () -> Boolean, press: () -> Unit) = MapDial.rung(n, height).let { button(MapDial.inward(it, height), it, icon, on, press) }
		rung(0, "galaxy", { galaxy != null }) { if (galaxy == null) GalaxyWorld.client?.let { toGalaxy(2.4 * it.radius) } }
		rung(1, "system", { system != null }) { if (system == null) toSystem() }
		if (here != null) rung(2, "ground", { galaxy == null && system == null }) { if (galaxy == null && system == null) follow() else toGround() }
		button(width - s - 4, 4, "close") { onClose() }
		if (alone) button(width - 2 * s - 7, 4, "pause", { paused }) { pause() }
		if (view != null || system != null) {
			// (Beside the navball, in space.)
			button(if (here == null) width / 2 + ((BALL + 8) * MapLook.scale()).toInt() + 4 else (width - s) / 2, height - s - 4, "follow") { if (galaxy != null) galaxyToYou(GALAXY_NEAR) else toSystem() }
			if (system != null) button(if (here == null) width / 2 - ((BALL + 8) * MapLook.scale()).toInt() - 4 - s else (width - s) / 2 + s + 3, height - s - 4, "satellites", { system?.satellites?.open == true }) { system?.satellites?.toggle() }
			return
		}
		compass = addRenderableWidget(MapCompass(width - s - 4, height - s - 4, { closeUp?.eye?.let { it.turn + MapClient.north(x, z) } ?: 0.0 }) { closeUp?.set(0.0, null) }.also { it.visible = false })
		// (What's on the map, on the right, bowed as the left's are.)
		fun toggle(at: Int, icon: String, get: () -> Boolean, set: (Boolean) -> Unit) {
			val y = height / 2 - s / 2 + (2 * at - 7) * (s + 3) / 2
			button(width - s - MapDial.inward(y, 8.0 * (s + 3) - 3, height), y, icon, get) { set(!get()); AstronauticsConfig.Client.save() }
		}
		toggle(0, "relief", { config.relief }) { config.relief = it }
		toggle(1, "player", { config.players }) { config.players = it }
		toggle(2, "way", { config.waypoints }) { config.waypoints = it }
		toggle(3, "structures", { config.structures }) { config.structures = it }
		toggle(4, "trains", { config.trains }) { config.trains = it }
		toggle(5, "grid", { config.grid }) { config.grid = it }
		toggle(6, "degrees", { config.degrees }) { config.degrees = it }
		toggle(7, "close_up", { config.closeUp }) { config.closeUp = it }
		button(width / 2 - s / 2 - s - 3, height - s - 4, "follow", { following }) { follow() }
		addRenderableWidget(MapButton(width / 2 - s / 2, height - s - 7, "list", Component.translatable("map.astronautics.waypoints"), { listing }) { listing = !listing })
		button(width / 2 + s / 2 + 3, height - s - 4, "options") { minecraft?.setScreen(MapOptionsScreen(this)) }
	}

	/** Where the dial's needle is: the zoom's place on the ground's part, how far off the system's seen from on its own, or the galaxy on the last. */
	private fun height(): Double = galaxy?.let {
		MapDial.GALAXY + (1 - MapDial.GALAXY) * (ln(it.distance / GALAXY_IN) / ln(farthest() / GALAXY_IN)).coerceIn(0.0, 1.0)
	} ?: system?.let { MapDial.SYSTEM + (MapDial.SYSTEM_END - MapDial.SYSTEM) * it.raised } ?: (MapDial.GROUND * log2(blocks / NEAREST) / DOUBLINGS)

	private fun farthest() = 6.0 * (GalaxyWorld.client?.radius ?: 1.0)

	/** The needle dragged to [at]: to the ground, the system or the galaxy, whichever's nearest in the gaps between them (tests too). */
	fun raise(at: Double) {
		extra = 0.0
		if (at < (MapDial.GROUND + MapDial.SYSTEM) / 2 && here != null) {
			if (galaxy != null || system != null) toGround(true)
			toBlocks = (NEAREST * 2.0.pow(DOUBLINGS * at / MapDial.GROUND)).coerceIn(NEAREST, farthestGround())
			heldX = width / 2.0; heldY = height / 2.0
			return
		}
		if (at < (MapDial.SYSTEM_END + MapDial.GALAXY) / 2) {
			if (system == null) toSystem(star)
			system?.raised = (at - MapDial.SYSTEM) / (MapDial.SYSTEM_END - MapDial.SYSTEM)
			return
		}
		val far = GALAXY_IN * (farthest() / GALAXY_IN).pow(((at - MapDial.GALAXY) / (1 - MapDial.GALAXY)).coerceIn(0.0, 1.0))
		val view = galaxy ?: return toGalaxy(far)
		view.mouseScrolled(0.0, 0.0, 0.0, -ln(far / view.distance) / ln(1.2))
	}

	private fun dial(graphics: GuiGraphics) {
		val told = galaxy?.let { view -> (if (view.distance < 1000.0) "%.3g ly" else "%,.0f ly").format(view.distance) }
			?: system?.let { view -> far((view.distance - view.focus.radius) * SphereFrames.SYSTEM_GRID) } ?: zoomName()
		MapDial.draw(graphics, height, height(), told, DOUBLINGS, here != null, dialing)
	}

	/** [blocks] of a system's as told on the dial: thousands of kilometres, or astronomical units. */
	private fun far(blocks: Double): String = when {
		blocks >= 0.1 * Grid.AU -> "%.3g AU".format(blocks / Grid.AU)
		blocks >= 1e9 -> "%.3g million km".format(blocks / 1e9)
		else -> "%,.0f km".format(blocks / 1000.0)
	}

	/** The galaxy scrolled; in as far as it goes on a star that was picked, or the player's, it's that one's system. */
	private fun scrollGalaxy(by: Double) {
		val view = galaxy ?: return
		if (by > 0.0 && view.distance <= GALAXY_IN) {
			val picked = listOfNotNull(view.selectedStar, star).firstOrNull { view.looksAt(view.place(it), GALAXY_IN) }
			if (picked != null) return toSystem(picked, far = true)
			if (view.atYou()) return toSystem(far = true)
		}
		view.mouseScrolled(0.0, 0.0, 0.0, by)
	}

	private fun GalaxyMapScreen.atYou(): Boolean = you()?.let { looksAt(it, GALAXY_IN) } == true

	private fun zoom(by: Double, px: Double, py: Double) {
		val most = farthestGround()
		val wanted = toBlocks * by
		toBlocks = wanted.coerceIn(NEAREST, maxOf(most, NEAREST))
		// (With no star to go out to, it's as far as it goes.)
		if (wanted > most && GalaxyWorld.client != null) extra += log2(wanted / most) else extra = 0.0
		heldX = px; heldY = py
	}

	/** Where on the ground screen point ([px], [py]) is, for dragging it and zooming in on it: on the level of the middle, close up. */
	private fun place(px: Double, py: Double): Pair<Double, Double> = closeUp?.eye?.level(px, py) ?: view().let { it.worldX(px, py) to it.worldZ(px, py) }

	/** Where ([wx], [wy], [wz]) is on the screen (null: out of sight behind it). */
	private fun screen(view: MapView, wx: Double, wy: Double, wz: Double): Pair<Double, Double>? {
		val eye = closeUp?.eye ?: return view.screenX(wx, wz) to view.screenY(wx, wz)
		return eye.screen(wx, wy, wz)
	}

	/** Where a place is on the screen (tests). */
	fun on(wx: Double, wy: Double, wz: Double): Pair<Double, Double>? = screen(view(), wx, wy, wz)

	/** The close-up made ready for where it's looked at from now. */
	private fun aim() { closeUp?.frame(x, z, blocks / MapLook.scale(), blocks, -MapClient.north(x, z), width, height) }

	private fun view() = MapView(x, z, blocks / MapLook.scale(), -MapClient.north(x, z), width / 2.0, height / 2.0)

	/** The zoom eased on, the place under where it's held kept there. */
	private fun ease(partial: Float) {
		if (following) { val at = minecraft!!.player!!.getPosition(partial); x = at.x; z = at.z }
		if (blocks == toBlocks) return
		val (wx, wz) = place(heldX, heldY)
		blocks = if (abs(blocks / toBlocks - 1.0) < 0.01) toBlocks else blocks * (toBlocks / blocks).pow(0.35)
		if (following) return
		aim()
		val (nx, nz) = place(heldX, heldY)
		x += wx - nx; z += wz - nz
		home()
	}

	/** The middle brought back onto the map as it's gone past an edge. */
	private fun home() {
		val move = MapClient.shape()?.onto(floor(x).toLong(), floor(z).toLong()) ?: return
		x = move.x(x); z = move.z(z)
	}

	override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
		val game = minecraft ?: return
		val player = game.player ?: return
		if (MapClient.here !== here) { onClose(); return }
		onward()
		system?.let { return renderSystem(graphics, it, mouseX, mouseY, partialTick) }
		galaxy?.let {
			it.render(graphics, mouseX, mouseY, partialTick)
			graphics.flush()
			dial(graphics)
			navball(graphics)
			super.render(graphics, mouseX, mouseY, partialTick)
			dawn(graphics)
			return
		}
		if (here == null) { onClose(); return }
		here.textures.take()
		ease(partialTick)
		last = blocks
		aim()
		val view = view()
		val eye = closeUp?.eye
		val painted = closeUp?.painted ?: 1.0
		compass?.visible = eye != null
		// (Come down from its globe: coming up over it.)
		val come = left?.let { (Util.getMillis() - crossed) / CROSSING }?.coerceIn(0.0, 1.0) ?: 1.0
		if (come < 1.0) left!!.draw(graphics, game.level!!, partialTick, width, height, null) else left = null
		graphics.fill(0, 0, width, height, MapLook.EMPTY and 0xFFFFFF or ((come * 255).toInt() shl 24))
		val w = width.toDouble(); val h = height.toDouble()
		planet()?.let { view.profile(graphics, it, doubleArrayOf(0.0, 0.0, w, 0.0, w, h, 0.0, h), come, closeUp?.light ?: 1.0) }
		closeUp?.draw(graphics, game.level!!, mouseX.toDouble(), mouseY.toDouble())
		// (What's been seen from orbit as well, painted over its own ground till that's all there is.)
		if (painted > 0.0 && eye != null) planet()?.let { view.surveyed(graphics, it, doubleArrayOf(0.0, 0.0, w, 0.0, w, h, 0.0, h), painted * come, closeUp?.light ?: 1.0) }
		if (painted > 0.0) view.draw(graphics, here.textures, doubleArrayOf(0.0, 0.0, w, 0.0, w, h, 0.0, h), MapClient.shape(), painted * come, closeUp?.light ?: 1.0)
		// (Its lines are the painted map's: flat, they'd run through the hills.)
		if (config.grid && painted > 0.5) grid(graphics, view)
		val shape = MapClient.shape()
		if (config.degrees && shape != null && painted > 0.5) MapDegrees.draw(graphics, view, shape, width, height)

		val scale = MapLook.scale()
		if (config.players) for (other in game.level!!.players()) {
			if (other === player || other.isInvisibleTo(player)) continue
			val near = shape?.near(other.x, other.z, x, z)
			val (px, py) = screen(view, near?.x(other.x) ?: other.x, other.y + 1.0, near?.z(other.z) ?: other.z) ?: continue
			MapLook.scaled(graphics, px, py, scale) {
				PlayerFaceRenderer.draw(graphics, other.skin, -4, -4, 8)
				MapLook.strip(graphics, 0, 8, other.displayName ?: other.name)
			}
		}
		val at = player.getPosition(partialTick)
		val move = MapClient.shape()?.near(at.x, at.z, x, z) ?: MapMove.NONE
		val ax = move.x(at.x); val az = move.z(at.z)
		val frame = Lines.Frame(width / 2.0, height / 2.0, width / 2.0, height / 2.0)
		if (config.trains) Lines.draw(graphics, here.dimension.location().toString(), x, z, scale, frame) { wx, wy, wz -> screen(view, wx, wy, wz) }
		Guide.way(graphics, at.x, at.y, at.z, frame) { wx, wy, wz -> screen(view, move.x(wx), wy, move.z(wz)) }
		if (config.trains) Lines.marks(graphics, here.dimension.location().toString(), x, z, scale, frame, blocks <= NAMED) { wx, wy, wz -> screen(view, wx, wy, wz) }
		Sending.trip?.let { trip -> Sending.place()?.let { Guide.trip(graphics, trip, it) { wx, wy, wz -> screen(view, move.x(wx), wy, move.z(wz)) } } }
		if (config.players) for (it in Guide.shown(x, z)) {
			Guide.circle(graphics, it, (1.5 * scale).toFloat(), { wx, wy, wz -> screen(view, wx, wy, wz) })
			val (px, py) = screen(view, it.at.x, it.at.y + 1.0, it.at.z) ?: continue
			MapLook.scaled(graphics, px, py, scale) {
				Guide.mark(graphics, it)
				MapLook.strip(graphics, 0, 8, it.name)
			}
		}
		if (config.structures && blocks <= StructureMarks.FARTHEST) planet()?.let { StructureMarks.draw(graphics, it, blocks, width, height, mouseX, mouseY, ::place) { wx, wy, wz -> screen(view, wx, wy, wz) } }
		if (config.waypoints) for (waypoint in here.waypoints.all) {
			if (!waypoint.shown) continue
			val (px, py) = placeOf(waypoint, view) ?: continue
			MapLook.scaled(graphics, px, py, scale) {
				MapLook.diamond(graphics, 0, 0, waypoint.colour, 5)
				MapLook.strip(graphics, 0, 11, Component.literal(waypoint.name))
			}
		}
		val facing = MapClient.facing(player.getViewYRot(partialTick))
		screen(view, ax, at.y, az)?.let { (px, py) ->
			// (The way they face, as it's seen: from a place a little that way.)
			val ahead = screen(view, ax + sin(facing) * 0.5, at.y, az - cos(facing) * 0.5)
			MapLook.arrow(graphics, px, py, if (ahead == null) 0.0 else atan2(ahead.first - px, py - ahead.second), 7.0 * scale)
		}

		val (mx, mz) = pointed(mouseX.toDouble(), mouseY.toDouble())
		ask(floor(mx).toLong(), floor(mz).toLong())
		val biome = game.level!!.getBiome(player.blockPosition()).unwrapKey().map { MapClient.biomeName(it.location().toString()) }.orElse(Component.empty())
		MapLook.strip(graphics, width / 2, 7, Component.translatable("map.astronautics.you", player.blockX, player.blockY, player.blockZ, biome))
		if (shape != null) {
			MapLook.strip(graphics, width / 2, 20, Component.literal(MapDegrees.name(shape, player.blockX, player.blockZ, PLACES)))
			MapLook.strip(graphics, width / 2, height - 54, Component.literal(MapDegrees.name(shape, askedX, askedZ, PLACES)))
		}
		// (Not been to: as it's seen from orbit, if it is.)
		val spot = under?.takeIf { it.x == askedX && it.z == askedZ } ?: planet()?.let { Surveyed.spot(Satellites.Planet(it.star, it.body.path), askedX, askedZ) }
		MapLook.strip(graphics, width / 2, height - 41, if (spot != null)
			Component.translatable("map.astronautics.under", askedX, spot.height, askedZ, spot.block.block.name, MapClient.biomeName(spot.biome))
			else Component.translatable("map.astronautics.unseen", askedX, askedZ))
		Guide.told()?.let { MapLook.strip(graphics, width / 2, if (shape == null) 20 else 33, it, if (Guide.going) 0xFFB84D else 0xC0C0C0) }
		if (!listing) guided(mouseX.toDouble(), mouseY.toDouble())?.let { (to, _) -> MapLook.strip(graphics, mouseX, mouseY - 16, Component.translatable("map.astronautics.gps.${if (to) "stop" else if (Guide.exact) "guide" else if (Sending.goes) "pick" else "needs"}")) }
		if (sends()) sending(shape != null).let { (x, y) ->
			val words = Component.translatable("map.astronautics.gps.${if (Sending.sent) "sent" else "send"}")
			MapLook.plate(graphics, x - SEND / 2, y, SEND, 14, MapLook.STEEL)
			MapLook.plate(graphics, x - SEND / 2 + 1, y + 1, SEND - 2, 12, MapLook.HULL or (0xFF shl 24))
			graphics.drawCenteredString(font, words, x, y + 3, if (Sending.sent) 0xFFFF6050.toInt() else MapLook.AMBER)
		}
		Sending.told(graphics, width / 2, height - 67)
		dial(graphics)
		if (listing) {
			graphics.flush()
			// (None of the map's words through it: MapPanel.)
			RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX)
			list(graphics, mouseX, mouseY)
		}
		super.render(graphics, mouseX, mouseY, partialTick)
		dawn(graphics)
	}

	/** The system [view], its words and the navball; just come from the ground, that still going from over it. */
	private fun renderSystem(graphics: GuiGraphics, view: SystemView, mouseX: Int, mouseY: Int, partial: Float) {
		val level = minecraft!!.level!!
		find(partial)
		OrbitTracker.asked = true
		here?.textures?.take()
		view.draw(graphics, level, partial, width, height, you)
		val gone = 1.0 - (Util.getMillis() - crossed) / CROSSING
		val planet = planet()
		if (gone > 0.0 && here != null && planet != null && view.focus === you?.ground) {
			val (ux, uz) = view.under(planet)
			val painted = MapView(ux, uz, view.high / highOf(1.0) / MapLook.scale(), -MapClient.north(ux, uz), width / 2.0, height / 2.0)
			graphics.fill(0, 0, width, height, MapLook.EMPTY and 0xFFFFFF or ((gone * 255).toInt() shl 24))
			val w = width.toDouble(); val h = height.toDouble()
			painted.profile(graphics, planet, doubleArrayOf(0.0, 0.0, w, 0.0, w, h, 0.0, h), gone, 1.0)
			painted.draw(graphics, here.textures, doubleArrayOf(0.0, 0.0, w, 0.0, w, h, 0.0, h), MapClient.shape(), gone, 1.0)
		}
		view.satellites.marks(graphics, width, mouseX, mouseY)
		Sending.told(graphics, width / 2, height - 67)
		MapLook.strip(graphics, width / 2, 7, view.title())
		MapLook.strip(graphics, width / 2, 20, view.told())
		NovaFlash.warning(level, view.play.system.star.id)?.let { MapLook.strip(graphics, width / 2, 33, it, 0xFF6050) }
		// (What satellites have found of the world it's looked at.)
		val ores = Satellites.clientOres(Satellites.Planet(view.play.system.star.id, view.focus.body?.path ?: ""))
		if (ores.isNotEmpty() && !view.satellites.open) {
			// (Down the right, between the flight plan's panel and the time warp's; no room there, beside them.)
			val plan = view.plan.covers(width); val warp = WarpBar.covers(width, height)
			val high = list.high(height - 60, ores)
			val from = (plan?.get(3)?.toInt() ?: 28) + 4; val to = (warp?.get(1)?.toInt()?.minus(16) ?: (height - 26)) - 4
			if (to - from >= high) list.draw(graphics, width - OreList.WIDE - 5, (height / 2).coerceIn(from + high / 2, to - (high + 1) / 2), height - 60, ores, mouseX, mouseY)
			else list.draw(graphics, minOf(plan?.get(0) ?: width.toDouble(), warp?.get(0) ?: width.toDouble()).toInt() - OreList.WIDE - 5, 32 + high / 2, height - 60, ores, mouseX, mouseY)
		} else list.gone()
		graphics.flush()
		dial(graphics)
		WarpBar.draw(graphics, width, height, mouseX, mouseY)
		navball(graphics)
		super.render(graphics, mouseX, mouseY, partial)
		dawn(graphics)
	}

	/** The navball at the map's foot, in space. */
	private fun navball(graphics: GuiGraphics) {
		if (here != null) return
		val at = Navball.attitude() ?: return
		val scale = MapLook.scale()
		MapLook.scaled(graphics, width / 2.0, height - (BALL + 36) * scale, scale) { Navball.draw(graphics, at, BALL, true) }
	}

	/** The dark a view's come up out of, as it goes. */
	private fun dawn(graphics: GuiGraphics) {
		val left = 1.0 - (Util.getMillis() - changed) / DAWN
		if (left > 0.0) graphics.fill(0, 0, width, height, (left * 255).toInt() shl 24)
		if (isPauseScreen) Component.translatable("map.astronautics.paused").let { MapLook.strip(graphics, width - 2 * MapButton.SIZE - 14 - font.width(it) / 2, 11, it, 0xFFB84D) }
	}

	/** How far in it is: blocks a pixel past one, pixels a block under. */
	private fun zoomName(): String = if (blocks <= 1.0) "${(1.0 / blocks).roundToInt()}:1" else "1:${blocks.roundToInt()}"

	private fun placeOf(waypoint: Waypoint, view: MapView): Pair<Double, Double>? {
		val (wx, wz) = MapClient.nearest(waypoint, x, z)
		return screen(view, wx, waypoint.y + 0.5, wz)
	}

	/** What the mouse at ([px], [py]) is on: close up, the ground that's seen there. */
	private fun pointed(px: Double, py: Double): Pair<Double, Double> = closeUp?.takeIf { it.eye != null }?.pointed ?: place(px, py)

	/** What's at ([wx], [wz]) (past an edge or not) asked of the map: as the mouse moves there, and again now and then. */
	private fun ask(wx: Long, wz: Long) {
		val move = MapClient.shape()?.onto(wx, wz)
		val ax = (move?.blockX(wx) ?: wx).toInt(); val az = (move?.blockZ(wz) ?: wz).toInt()
		val now = Util.getMillis()
		if (ax == askedX && az == askedZ && now - asked < ASK_AGAIN) return
		askedX = ax; askedZ = az; asked = now
		here?.map?.ask(ax, az) { under = it }
	}

	/** Chunks' edges, or wider squares' farther out (the blocks' own north, so they lie as the ground's grid does). */
	private fun grid(graphics: GuiGraphics, view: MapView) {
		var step = 16.0
		while (step / view.blocks < GRID) step *= 2.0
		val reach = hypot(width.toDouble(), height.toDouble()) / 2 * view.blocks
		val thin = (1.0 / minecraft!!.window.guiScale).toFloat()
		var at = floor((x - reach) / step) * step
		while (at < x + reach) {
			MapLook.line(graphics, view.screenX(at, z - reach), view.screenY(at, z - reach), view.screenX(at, z + reach), view.screenY(at, z + reach), thin, GRID_COLOUR)
			at += step
		}
		at = floor((z - reach) / step) * step
		while (at < z + reach) {
			MapLook.line(graphics, view.screenX(x - reach, at), view.screenY(x - reach, at), view.screenX(x + reach, at), view.screenY(x + reach, at), thin, GRID_COLOUR)
			at += step
		}
	}

	// --- The list of waypoints ---

	private val marks: List<Waypoint> get() = here?.waypoints?.all ?: emptyList()
	private val listX get() = 96
	private val listY get() = 36
	private val rows get() = ((height - listY - 60) / ROW).coerceIn(1, 14)

	private fun list(graphics: GuiGraphics, mouseX: Int, mouseY: Int) {
		val all = marks
		listed = listed.coerceIn(0, maxOf(0, all.size - rows))
		val shown = minOf(rows, all.size)
		MapLook.panel(graphics, listX, listY, LIST, 22 + maxOf(1, shown) * ROW)
		graphics.drawString(font, Component.translatable("map.astronautics.waypoints"), listX + 7, listY + 7, 0xFFFFFFA0.toInt())
		if (all.isEmpty()) graphics.drawString(font, Component.translatable("map.astronautics.waypoints.none"), listX + 7, listY + 20, 0xFFA0A0A0.toInt())
		val player = minecraft!!.player!!
		for (n in 0 until shown) {
			val waypoint = all[listed + n]
			val y = listY + 18 + n * ROW
			if (rowAt(mouseX.toDouble(), mouseY.toDouble()) == listed + n) graphics.fill(listX + 3, y, listX + LIST - 3, y + ROW, 0xFF4A688A.toInt())
			MapLook.diamond(graphics, listX + 11, y + 7, if (waypoint.shown) waypoint.colour else 0x606060, 4)
			val (wx, wz) = MapClient.nearest(waypoint, player.x, player.z)
			val away = WaypointMarks.distance(hypot(wx - player.x, wz - player.z))
			graphics.drawString(font, font.plainSubstrByWidth(waypoint.name, LIST - 34 - font.width(away)), listX + 20, y + 3, 0xFFFFFFFF.toInt())
			graphics.drawString(font, away, listX + LIST - 7 - font.width(away), y + 3, 0xFFB0B0B0.toInt())
		}
	}

	private fun inList(px: Double, py: Double) = listing && px >= listX && px < listX + LIST && py >= listY && py < listY + 22 + maxOf(1, minOf(rows, marks.size)) * ROW

	private fun rowAt(px: Double, py: Double): Int? {
		if (!inList(px, py) || py < listY + 18) return null
		return (listed + ((py - listY - 18) / ROW).toInt()).takeIf { it in marks.indices }
	}

	// --- The mouse and keys ---

	private fun waypointAt(px: Double, py: Double): Waypoint? {
		if (!config.waypoints) return null
		val view = view()
		return marks.lastOrNull { it.shown && placeOf(it, view)?.let { (sx, sy) -> abs(sx - px) + abs(sy - py) <= 7 * MapLook.scale() } == true }
	}

	/** What's at ([px], [py]) that there's a way to be had to: whether it's already that that's told of, and what picks it. */
	private fun guided(px: Double, py: Double): Pair<Boolean, () -> Unit>? {
		waypointAt(px, py)?.let { return Guide.isTo(it) to { Guide.to(it) } }
		if (!config.players || here == null) return null
		val view = view()
		val it = Guide.shown(x, z, true).lastOrNull { it.at.let { at -> screen(view, at.x, at.y + 1.0, at.z) }?.let { (sx, sy) -> abs(sx - px) + abs(sy - py) <= 7 * MapLook.scale() } == true } ?: return null
		return Guide.isTo(it.id) to { Guide.to(it.id, it.name.string) }
	}

	/** Whether there's a ship here to be sent where the guide's to, or that's been; and where the button for that is: its middle, and its top. */
	private fun sends() = here != null && (if (Sending.sent) true else Sending.goes && Guide.going)
	private fun sending(round: Boolean) = width / 2 to (if (round) 46 else 33)

	/** That button's middle (tests). */
	fun sending(): Pair<Double, Double>? = if (sends()) sending(MapClient.shape() != null).let { (x, y) -> x + 0.0 to y + 7.0 } else null

	private fun edit(waypoint: Waypoint) = here?.let { minecraft?.setScreen(WaypointScreen(this, it.waypoints, waypoint, waypoint)) }

	override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
		dragging = false
		if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) MapDial.at(mouseX, mouseY, height)?.let { dialing = true; raise(it); return true }
		if (super.mouseClicked(mouseX, mouseY, button)) return true
		galaxy?.let { return it.mouseClicked(mouseX, mouseY, button) }
		if (system != null && (WarpBar.pressed(mouseX, mouseY) || list.clicked(mouseX, mouseY))) return true
		if (system?.satellites?.pressed(mouseX, mouseY) == true) return true
		system?.let { view -> pressX = mouseX; pressY = mouseY; dragging = view.satellites.open || !view.plan.pressed(mouseX, mouseY, button); return true }
		if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && sending()?.let { (x, y) -> abs(mouseX - x) <= SEND / 2 && abs(mouseY - y) <= 7 } == true) { Sending.guided(); return true }
		if (inList(mouseX, mouseY)) {
			val waypoint = rowAt(mouseX, mouseY)?.let { marks[it] } ?: return true
			if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) edit(waypoint) else MapClient.nearest(waypoint, x, z).let { (wx, wz) -> following = false; x = wx; z = wz; home() }
			return true
		}
		if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) { pressX = mouseX; pressY = mouseY; dragging = true; return true }
		if (button != GLFW.GLFW_MOUSE_BUTTON_RIGHT) return false
		// (Close up it turns the map, dragged: what it's a click on, once it's let go.)
		if (closeUp?.eye != null) turning = false else mark(mouseX, mouseY)
		return true
	}

	/** Right-clicked: the waypoint there changed, or a new one made. */
	private fun mark(mouseX: Double, mouseY: Double) {
		waypointAt(mouseX, mouseY)?.let { edit(it); return }
		val (px, pz) = pointed(mouseX, mouseY)
		val wx = floor(px).toLong(); val wz = floor(pz).toLong()
		val move = MapClient.shape()?.onto(wx, wz)
		val ax = (move?.blockX(wx) ?: wx).toInt(); val az = (move?.blockZ(wz) ?: wz).toInt()
		val y = under?.takeIf { it.x == ax && it.z == az }?.height?.plus(1) ?: minecraft!!.player!!.blockY
		if (here != null) minecraft?.setScreen(WaypointScreen(this, here.waypoints, null, Waypoint("", ax, y, az, MapClient.nextColour())))
	}

	override fun mouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean {
		if (system?.plan?.released() == true) return true
		// (A click on a body, not a drag: that's looked at.)
		if (dragging && button == GLFW.GLFW_MOUSE_BUTTON_LEFT && hypot(mouseX - pressX, mouseY - pressY) < 3) system?.let { view ->
			extra = 0.0
			if (view.satellites.pick(mouseX, mouseY) || !view.satellites.open && view.spots.pick(mouseX, mouseY)) return@let
			view.shipAt(mouseX, mouseY)?.let(view::go) ?: view.at(mouseX, mouseY)?.let { view.go(it) }
		} ?: if ((Guide.exact || Sending.goes) && galaxy == null) guided(mouseX, mouseY)?.second?.invoke() else Unit
		dragging = false
		if (dialing) { dialing = false; return true }
		if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) turning?.let { turned -> turning = null; if (!turned) mark(mouseX, mouseY); return true }
		galaxy?.let { it.mouseReleased(mouseX, mouseY, button) }
		return super.mouseReleased(mouseX, mouseY, button)
	}

	override fun mouseDragged(mouseX: Double, mouseY: Double, button: Int, dragX: Double, dragY: Double): Boolean {
		if (dialing) { raise(MapDial.along(mouseY, height)); return true }
		galaxy?.let { return it.mouseDragged(mouseX, mouseY, button, dragX, dragY) }
		system?.let { if (!it.plan.dragged(mouseX, mouseY, dragX, dragY) && dragging) it.turn(dragX, dragY); return true }
		if (turning != null) { turning = true; closeUp?.turn(dragX, -dragY); return true }
		if (!dragging) return super.mouseDragged(mouseX, mouseY, button, dragX, dragY)
		following = false
		val (tx, tz) = place(mouseX, mouseY); val (fx, fz) = place(mouseX - dragX, mouseY - dragY)
		x -= tx - fx; z -= tz - fz
		home()
		aim()
		return true
	}

	override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
		if (galaxy != null) { scrollGalaxy(scrollY); return true }
		system?.let { if (!it.satellites.scrolled(mouseX, mouseY, scrollY) && !list.scrolled(mouseX, mouseY, scrollY) && (it.satellites.open || !it.plan.scrolled(mouseX, mouseY, scrollY))) zoomSystem(-scrollY / 2); return true }
		if (inList(mouseX, mouseY)) { listed -= scrollY.roundToInt(); return true }
		zoom(2.0.pow(-scrollY / 2), mouseX, mouseY)
		return true
	}

	private fun zoomSystem(by: Double) {
		val rest = system!!.zoom(by)
		extra = if (rest == 0.0) 0.0 else extra + rest
	}

	override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
		galaxy?.let { view ->
			// (Its search box has the keys while it's typed in.)
			val typing = (view.focused as? EditBox)?.isFocused == true
			if (keyCode == GLFW.GLFW_KEY_ESCAPE || !typing && MapClient.MAP.matches(keyCode, scanCode)) onClose()
			else if (!typing && keyCode == GLFW.GLFW_KEY_SPACE && alone) pause() else view.keyPressed(keyCode, scanCode, modifiers)
			return true
		}
		when {
			MapClient.MAP.matches(keyCode, scanCode) -> onClose()
			keyCode == GLFW.GLFW_KEY_SPACE && alone -> pause()
			system != null && WarpBar.key(keyCode, scanCode) -> Unit
			system != null && (MapClient.ZOOM_IN.matches(keyCode, scanCode) || keyCode == GLFW.GLFW_KEY_KP_ADD) -> zoomSystem(-1.0)
			system != null && (MapClient.ZOOM_OUT.matches(keyCode, scanCode) || keyCode == GLFW.GLFW_KEY_KP_SUBTRACT) -> zoomSystem(1.0)
			MapClient.ZOOM_IN.matches(keyCode, scanCode) || keyCode == GLFW.GLFW_KEY_KP_ADD -> zoom(0.5, width / 2.0, height / 2.0)
			MapClient.ZOOM_OUT.matches(keyCode, scanCode) || keyCode == GLFW.GLFW_KEY_KP_SUBTRACT -> zoom(2.0, width / 2.0, height / 2.0)
			else -> return super.keyPressed(keyCode, scanCode, modifiers)
		}
		return true
	}

	override fun charTyped(codePoint: Char, modifiers: Int): Boolean = galaxy?.charTyped(codePoint, modifiers) ?: super.charTyped(codePoint, modifiers)

	private companion object {
		/** How many places of a degree are told: some twenty blocks on Earth. */
		private const val PLACES = 3
		/** As near and far as it goes (blocks a pixel): the farthest, a pixel of the coarsest picture. */
		const val NEAREST = 0.0625
		const val FARTHEST = (1 shl GroundMap.TOP).toDouble()
		/** Trains' stops are named so near (blocks a pixel). */
		const val NAMED = 2.0
		/** How many times over it doubles between them. */
		const val DOUBLINGS = GroundMap.TOP + 4

		/** The least a grid's square is across (GUI pixels), and its lines' colour. */
		const val GRID = 40.0
		val GRID_COLOUR = 0x90000000.toInt()
		/** The galaxy (light years off): as near as it goes before it's the ground, and where it opens in space. */
		const val GALAXY_IN = 0.3
		const val GALAXY_NEAR = 40.0

		/** How far the galaxy's words are under the bar (GUI pixels), and how long a view's coming up takes (ms). */
		const val BAR = 24
		const val DAWN = 350.0
		/** How long the ground and its globe take to fade into each other (ms). */
		const val CROSSING = 450.0
		const val ASK_AGAIN = 500L
		const val ROW = 14
		/** How wide the button that sends a ship is. */
		const val SEND = 92
		const val LIST = 160
		/** The navball's middle to its edge, in space (the map's pixels). */
		const val BALL = 42

		/** The zoom it was last left at. */
		var last = 1.0
	}
}
