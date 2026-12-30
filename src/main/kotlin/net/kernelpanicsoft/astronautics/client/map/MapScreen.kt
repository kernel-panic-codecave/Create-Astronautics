package net.kernelpanicsoft.astronautics.client.map

import com.mojang.blaze3d.systems.RenderSystem
import net.kernelpanicsoft.astronautics.client.galaxy.GalaxyMapScreen
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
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

/**
 * The ground's map, full screen (docs/space.md: The ground's map): true north up; dragged about, scrolled in and out toward the mouse;
 * right-clicked for a waypoint. It follows the player till it's dragged. Scrolled out past the ground it's the galaxy (GalaxyMapScreen, a view
 * of this screen), and scrolled in on where you are, the ground again; in space, where there's none ([here] null), the galaxy.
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

	init { follow() }

	/** Out to the galaxy, [distance] light years from where the player is; nothing if the server's not sent it. */
	fun toGalaxy(distance: Double) {
		if (galaxy != null) return
		val view = GalaxyMapScreen(GalaxyWorld.client ?: return).also { it.inset = BAR }
		galaxy = view
		changed = Util.getMillis()
		rebuildWidgets()
		galaxyToYou(distance)
	}

	private fun galaxyToYou(distance: Double) = galaxy?.let { view -> view.you()?.let { view.look(it[0], it[1], it[2], distance, 0.6) } }

	/** Back in to the ground round the player. */
	fun toGround() {
		if (here == null) return
		galaxy?.removed()
		galaxy = null
		changed = Util.getMillis()
		rebuildWidgets()
	}

	override fun removed() { galaxy?.removed(); closeUp?.close() }

	private fun follow() {
		val player = Minecraft.getInstance().player ?: return
		following = true
		x = player.x; z = player.z
	}

	/** Looks at ([x], [z]), [blocks] blocks a pixel, from now (tests too). */
	fun look(x: Double, z: Double, blocks: Double = this.blocks) {
		following = false
		this.x = x; this.z = z
		this.blocks = blocks; toBlocks = blocks
	}

	override fun isPauseScreen() = false
	override fun renderBackground(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {}

	override fun init() {
		if (here == null && galaxy == null) return toGalaxy(GALAXY_NEAR)
		fun button(x: Int, y: Int, icon: String, on: () -> Boolean = { false }, press: () -> Unit) =
			addRenderableWidget(MapButton(x, y, icon, Component.translatable("map.astronautics.$icon"), on, press))
		val s = MapButton.SIZE
		val view = galaxy
		view?.init(minecraft!!, width, height)
		// (How high it's seen from, on the left: the dial, the ground at its foot and the galaxy at its head.)
		button(4, MapDial.top() - s - 4, "galaxy", { galaxy != null }) { if (galaxy == null) GalaxyWorld.client?.let { toGalaxy(2.4 * it.radius) } }
		if (here != null) button(4, height - s - 4, "ground", { galaxy == null }) { if (galaxy == null) follow() else toGround() }
		button(width - s - 4, 4, "close") { onClose() }
		if (view != null) {
			// (Beside the navball, in space.)
			button(if (here == null) width / 2 + ((BALL + 8) * MapLook.scale()).toInt() + 4 else (width - s) / 2, height - s - 4, "follow") { galaxyToYou(GALAXY_NEAR) }
			return
		}
		compass = addRenderableWidget(MapCompass(width - s - 4, height - s - 4, { closeUp?.eye?.let { it.turn + MapClient.north(x, z) } ?: 0.0 }) { closeUp?.set(0.0, null) }.also { it.visible = false })
		// (What's on the map, on the right, bowed as the dial is.)
		fun toggle(at: Int, icon: String, get: () -> Boolean, set: (Boolean) -> Unit) {
			val u = at / 2.5 - 1.0
			button(width - s - 5 - (13 * (1 - u * u)).roundToInt(), height / 2 - s / 2 + ((at - 2.5) * (s + 3)).roundToInt(), icon, get) { set(!get()); AstronauticsConfig.Client.save() }
		}
		toggle(0, "relief", { config.relief }) { config.relief = it }
		toggle(1, "player", { config.players }) { config.players = it }
		toggle(2, "way", { config.waypoints }) { config.waypoints = it }
		toggle(3, "grid", { config.grid }) { config.grid = it }
		toggle(4, "degrees", { config.degrees }) { config.degrees = it }
		toggle(5, "close_up", { config.closeUp }) { config.closeUp = it }
		button(width / 2 - s / 2 - s - 3, height - s - 4, "follow", { following }) { follow() }
		addRenderableWidget(MapButton(width / 2 - s / 2, height - s - 7, "list", Component.translatable("map.astronautics.waypoints"), { listing }) { listing = !listing })
		button(width / 2 + s / 2 + 3, height - s - 4, "options") { minecraft?.setScreen(MapOptionsScreen(this)) }
	}

	/** Where the dial's needle is: the zoom's place on the ground's part, or how far off the galaxy's seen from on the other. */
	private fun height(): Double = galaxy?.let {
		MapDial.GALAXY + (1 - MapDial.GALAXY) * (ln(it.distance / GALAXY_IN) / ln(farthest() / GALAXY_IN)).coerceIn(0.0, 1.0)
	} ?: (MapDial.GROUND * log2(blocks / NEAREST) / DOUBLINGS)

	private fun farthest() = 6.0 * (GalaxyWorld.client?.radius ?: 1.0)

	/** The needle dragged to [at]: to the ground or out to the galaxy, whichever's nearer in the gap between them (tests too). */
	fun raise(at: Double) {
		if (at < (MapDial.GROUND + MapDial.GALAXY) / 2 && here != null) {
			if (galaxy != null) toGround()
			toBlocks = (NEAREST * 2.0.pow(DOUBLINGS * at / MapDial.GROUND)).coerceIn(NEAREST, FARTHEST)
			heldX = width / 2.0; heldY = height / 2.0
			return
		}
		val far = GALAXY_IN * (farthest() / GALAXY_IN).pow(((at - MapDial.GALAXY) / (1 - MapDial.GALAXY)).coerceIn(0.0, 1.0))
		val view = galaxy ?: return toGalaxy(far)
		view.mouseScrolled(0.0, 0.0, 0.0, -ln(far / view.distance) / ln(1.2))
	}

	private fun dial(graphics: GuiGraphics) {
		val view = galaxy
		MapDial.draw(graphics, height, height(), if (view == null) zoomName() else (if (view.distance < 1000.0) "%.3g ly" else "%,.0f ly").format(view.distance), DOUBLINGS, here != null, dialing)
	}

	/** The galaxy scrolled; in as far as it goes on where the player is, it's the ground. */
	private fun scrollGalaxy(by: Double) {
		val view = galaxy ?: return
		if (by > 0.0 && here != null && view.distance <= GALAXY_IN && view.atYou()) toGround() else view.mouseScrolled(0.0, 0.0, 0.0, by)
	}

	private fun GalaxyMapScreen.atYou(): Boolean = you()?.let { looksAt(it, GALAXY_IN) } == true

	private fun zoom(by: Double, px: Double, py: Double) {
		if (by > 1.0 && toBlocks >= FARTHEST) return toGalaxy(GALAXY_IN)
		toBlocks = (toBlocks * by).coerceIn(NEAREST, FARTHEST)
		heldX = px; heldY = py
	}

	/** Where on the ground screen point ([px], [py]) is, for dragging it and zooming in on it: on the level of the middle, close up. */
	private fun place(px: Double, py: Double): Pair<Double, Double> = closeUp?.eye?.level(px, py) ?: view().let { it.worldX(px, py) to it.worldZ(px, py) }

	/** Where ([wx], [wy], [wz]) is on the screen (null: out of sight behind it). */
	private fun screen(view: MapView, wx: Double, wy: Double, wz: Double): Pair<Double, Double>? {
		val eye = closeUp?.eye ?: return view.screenX(wx, wz) to view.screenY(wx, wz)
		return eye.screen(wx, wy, wz)
	}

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
		galaxy?.let {
			it.render(graphics, mouseX, mouseY, partialTick)
			graphics.flush()
			dial(graphics)
			if (here == null) Navball.attitude()?.let { at ->
				val scale = MapLook.scale()
				MapLook.scaled(graphics, width / 2.0, height - (BALL + 36) * scale, scale) { Navball.draw(graphics, at, BALL, true) }
			}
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
		graphics.fill(0, 0, width, height, MapLook.EMPTY)
		val w = width.toDouble(); val h = height.toDouble()
		closeUp?.draw(graphics, game.level!!, mouseX.toDouble(), mouseY.toDouble())
		if (painted > 0.0) view.draw(graphics, here.textures, doubleArrayOf(0.0, 0.0, w, 0.0, w, h, 0.0, h), MapClient.shape(), painted, closeUp?.light ?: 1.0)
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
		if (config.waypoints) for (waypoint in here.waypoints.all) {
			if (!waypoint.shown) continue
			val (px, py) = placeOf(waypoint, view) ?: continue
			MapLook.scaled(graphics, px, py, scale) {
				MapLook.diamond(graphics, 0, 0, waypoint.colour, 5)
				MapLook.strip(graphics, 0, 11, Component.literal(waypoint.name))
			}
		}
		val at = player.getPosition(partialTick)
		val (ax, az) = MapClient.shape()?.near(at.x, at.z, x, z)?.let { it.x(at.x) to it.z(at.z) } ?: (at.x to at.z)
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
		val spot = under
		MapLook.strip(graphics, width / 2, height - 41, if (spot != null && spot.x == askedX && spot.z == askedZ)
			Component.translatable("map.astronautics.under", askedX, spot.height, askedZ, spot.block.block.name, MapClient.biomeName(spot.biome))
			else Component.translatable("map.astronautics.unseen", askedX, askedZ))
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

	/** The dark a view's come up out of, as it goes. */
	private fun dawn(graphics: GuiGraphics) {
		val left = 1.0 - (Util.getMillis() - changed) / DAWN
		if (left > 0.0) graphics.fill(0, 0, width, height, (left * 255).toInt() shl 24)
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
	private val listX get() = 74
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

	private fun edit(waypoint: Waypoint) = here?.let { minecraft?.setScreen(WaypointScreen(this, it.waypoints, waypoint, waypoint)) }

	override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
		dragging = false
		if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) MapDial.at(mouseX, mouseY, height)?.let { dialing = true; raise(it); return true }
		if (super.mouseClicked(mouseX, mouseY, button)) return true
		galaxy?.let { return it.mouseClicked(mouseX, mouseY, button) }
		if (inList(mouseX, mouseY)) {
			val waypoint = rowAt(mouseX, mouseY)?.let { marks[it] } ?: return true
			if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) edit(waypoint) else MapClient.nearest(waypoint, x, z).let { (wx, wz) -> following = false; x = wx; z = wz; home() }
			return true
		}
		if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) { dragging = true; return true }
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
		dragging = false
		if (dialing) { dialing = false; return true }
		if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) turning?.let { turned -> turning = null; if (!turned) mark(mouseX, mouseY); return true }
		galaxy?.let { it.mouseReleased(mouseX, mouseY, button) }
		return super.mouseReleased(mouseX, mouseY, button)
	}

	override fun mouseDragged(mouseX: Double, mouseY: Double, button: Int, dragX: Double, dragY: Double): Boolean {
		if (dialing) { raise(MapDial.along(mouseY, height)); return true }
		galaxy?.let { return it.mouseDragged(mouseX, mouseY, button, dragX, dragY) }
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
		if (inList(mouseX, mouseY)) { listed -= scrollY.roundToInt(); return true }
		zoom(2.0.pow(-scrollY / 2), mouseX, mouseY)
		return true
	}

	override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
		galaxy?.let { view ->
			// (Its search box has the keys while it's typed in.)
			val typing = (view.focused as? EditBox)?.isFocused == true
			if (keyCode == GLFW.GLFW_KEY_ESCAPE || !typing && MapClient.MAP.matches(keyCode, scanCode)) onClose() else view.keyPressed(keyCode, scanCode, modifiers)
			return true
		}
		when {
			MapClient.MAP.matches(keyCode, scanCode) -> onClose()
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
		const val ASK_AGAIN = 500L
		const val ROW = 14
		const val LIST = 160
		/** The navball's middle to its edge, in space (the map's pixels). */
		const val BALL = 42

		/** The zoom it was last left at. */
		var last = 1.0
	}
}
