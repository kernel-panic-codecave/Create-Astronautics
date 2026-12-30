package net.kernelpanicsoft.astronautics.client.map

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
import net.minecraft.util.Mth
import org.lwjgl.glfw.GLFW
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt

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

	/** Blocks a GUI pixel now, and what it's going to. */
	private var blocks = last
	private var toBlocks = last
	/** Where the zoom's held to (GUI pixels). */
	private var heldX = 0.0
	private var heldY = 0.0
	private var dragging = false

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

	override fun removed() { galaxy?.removed() }

	private fun follow() {
		val player = Minecraft.getInstance().player ?: return
		following = true
		x = player.x; z = player.z
	}

	/** Looks at ([x], [z]), [blocks] blocks a GUI pixel, from now (tests too). */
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
		// (Along the top: which map, then what's on it.)
		val view = galaxy
		view?.init(minecraft!!, width, height)
		val top = width / 2 - (if (view == null) 7 * s + 3 else 2 * s) / 2
		if (here != null) button(top, 4, "ground", { galaxy == null }) { if (galaxy == null) follow() else toGround() }
		button(top + s, 4, "galaxy", { galaxy != null }) { if (galaxy == null) GalaxyWorld.client?.let { toGalaxy(2.4 * it.radius) } }
		button(width - s - 4, 4, "close") { onClose() }
		if (view != null) {
			button(4, height / 2 - 3 * s / 2, "follow") { galaxyToYou(GALAXY_NEAR) }
			button(4, height / 2 - s / 2, "plus") { scrollGalaxy(3.0) }
			button(4, height / 2 + s / 2, "minus") { scrollGalaxy(-3.0) }
			return
		}
		fun toggle(at: Int, icon: String, get: () -> Boolean, set: (Boolean) -> Unit) =
			button(top + at * s + 3, 4, icon, get) { set(!get()); AstronauticsConfig.Client.save() }
		toggle(2, "relief", { config.relief }) { config.relief = it }
		toggle(3, "player", { config.players }) { config.players = it }
		toggle(4, "way", { config.waypoints }) { config.waypoints = it }
		toggle(5, "grid", { config.grid }) { config.grid = it }
		toggle(6, "degrees", { config.degrees }) { config.degrees = it }
		button(4, height / 2 - 3 * s / 2, "follow", { following }) { follow() }
		button(4, height / 2 - s / 2, "plus") { zoom(0.5, width / 2.0, height / 2.0) }
		button(4, height / 2 + s / 2, "minus") { zoom(2.0, width / 2.0, height / 2.0) }
		addRenderableWidget(MapButton(width / 2 - s, height - s - 4, "way", Component.translatable("map.astronautics.waypoints"), { listing }) { listing = !listing })
		button(width / 2, height - s - 4, "options") { minecraft?.setScreen(MapOptionsScreen(this)) }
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

	private fun view() = MapView(x, z, blocks, -MapClient.north(x, z), width / 2.0, height / 2.0)

	/** The zoom eased on, the place under where it's held kept there. */
	private fun ease(partial: Float) {
		if (following) { val at = minecraft!!.player!!.getPosition(partial); x = at.x; z = at.z }
		if (blocks == toBlocks) return
		val before = view()
		val wx = before.worldX(heldX, heldY); val wz = before.worldZ(heldX, heldY)
		blocks = if (abs(blocks / toBlocks - 1.0) < 0.01) toBlocks else blocks * (toBlocks / blocks).pow(0.35)
		if (following) return
		val after = view()
		x += wx - after.worldX(heldX, heldY); z += wz - after.worldZ(heldX, heldY)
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
			super.render(graphics, mouseX, mouseY, partialTick)
			dawn(graphics)
			return
		}
		if (here == null) { onClose(); return }
		here.textures.take()
		ease(partialTick)
		last = blocks
		val view = view()
		graphics.fill(0, 0, width, height, MapLook.EMPTY)
		val w = width.toDouble(); val h = height.toDouble()
		view.draw(graphics, here.textures, doubleArrayOf(0.0, 0.0, w, 0.0, w, h, 0.0, h), MapClient.shape())
		if (config.grid) grid(graphics, view)
		val shape = MapClient.shape()
		if (config.degrees && shape != null) MapDegrees.draw(graphics, view, shape, width, height)

		if (config.players) for (other in game.level!!.players()) {
			if (other === player || other.isInvisibleTo(player)) continue
			val px = view.screenX(other.x, other.z).toInt(); val py = view.screenY(other.x, other.z).toInt()
			PlayerFaceRenderer.draw(graphics, other.skin, px - 4, py - 4, 8)
			MapLook.strip(graphics, px, py + 8, other.displayName ?: other.name)
		}
		if (config.waypoints) for (waypoint in here.waypoints.all) {
			if (!waypoint.shown) continue
			val (px, py) = placeOf(waypoint, view)
			MapLook.diamond(graphics, px, py, waypoint.colour, 5)
			MapLook.strip(graphics, px, py + 11, Component.literal(waypoint.name))
		}
		val at = player.getPosition(partialTick)
		val (ax, az) = MapClient.shape()?.near(at.x, at.z, x, z)?.let { it.x(at.x) to it.z(at.z) } ?: (at.x to at.z)
		MapLook.arrow(graphics, view.screenX(ax, az), view.screenY(ax, az), MapClient.facing(player.getViewYRot(partialTick)) + view.turn, 7.0)

		ask(floor(view.worldX(mouseX.toDouble(), mouseY.toDouble())).toLong(), floor(view.worldZ(mouseX.toDouble(), mouseY.toDouble())).toLong())
		val biome = game.level!!.getBiome(player.blockPosition()).unwrapKey().map { MapClient.biomeName(it.location().toString()) }.orElse(Component.empty())
		MapLook.strip(graphics, width / 2, 29, Component.translatable("map.astronautics.you", player.blockX, player.blockY, player.blockZ, biome, zoomName()))
		if (shape != null) {
			MapLook.strip(graphics, width / 2, 41, Component.literal(MapDegrees.name(shape, player.blockX, player.blockZ, PLACES)))
			MapLook.strip(graphics, width / 2, height - 48, Component.literal(MapDegrees.name(shape, askedX, askedZ, PLACES)))
		}
		val spot = under
		MapLook.strip(graphics, width / 2, height - 36, if (spot != null && spot.x == askedX && spot.z == askedZ)
			Component.translatable("map.astronautics.under", askedX, spot.height, askedZ, spot.block.block.name, MapClient.biomeName(spot.biome))
			else Component.translatable("map.astronautics.unseen", askedX, askedZ))
		if (listing) list(graphics, mouseX, mouseY)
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

	private fun placeOf(waypoint: Waypoint, view: MapView): Pair<Int, Int> {
		val (wx, wz) = MapClient.nearest(waypoint, x, z)
		return Mth.floor(view.screenX(wx, wz)) to Mth.floor(view.screenY(wx, wz))
	}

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
		while (step / blocks < GRID) step *= 2.0
		val reach = hypot(width.toDouble(), height.toDouble()) / 2 * blocks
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
	private val listX get() = 30
	private val listY get() = 44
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
		return marks.lastOrNull { it.shown && placeOf(it, view).let { (sx, sy) -> abs(sx - px) + abs(sy - py) <= 7 } }
	}

	private fun edit(waypoint: Waypoint) = here?.let { minecraft?.setScreen(WaypointScreen(this, it.waypoints, waypoint, waypoint)) }

	override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
		dragging = false
		if (super.mouseClicked(mouseX, mouseY, button)) return true
		galaxy?.let { return it.mouseClicked(mouseX, mouseY, button) }
		if (inList(mouseX, mouseY)) {
			val waypoint = rowAt(mouseX, mouseY)?.let { marks[it] } ?: return true
			if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) edit(waypoint) else MapClient.nearest(waypoint, x, z).let { (wx, wz) -> following = false; x = wx; z = wz; home() }
			return true
		}
		if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) { dragging = true; return true }
		if (button != GLFW.GLFW_MOUSE_BUTTON_RIGHT) return false
		waypointAt(mouseX, mouseY)?.let { edit(it); return true }
		val view = view()
		val wx = floor(view.worldX(mouseX, mouseY)).toLong(); val wz = floor(view.worldZ(mouseX, mouseY)).toLong()
		val move = MapClient.shape()?.onto(wx, wz)
		val ax = (move?.blockX(wx) ?: wx).toInt(); val az = (move?.blockZ(wz) ?: wz).toInt()
		val y = under?.takeIf { it.x == ax && it.z == az }?.height?.plus(1) ?: minecraft!!.player!!.blockY
		if (here != null) minecraft?.setScreen(WaypointScreen(this, here.waypoints, null, Waypoint("", ax, y, az, MapClient.nextColour())))
		return true
	}

	override fun mouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean {
		dragging = false
		galaxy?.let { it.mouseReleased(mouseX, mouseY, button) }
		return super.mouseReleased(mouseX, mouseY, button)
	}

	override fun mouseDragged(mouseX: Double, mouseY: Double, button: Int, dragX: Double, dragY: Double): Boolean {
		galaxy?.let { return it.mouseDragged(mouseX, mouseY, button, dragX, dragY) }
		if (!dragging) return super.mouseDragged(mouseX, mouseY, button, dragX, dragY)
		val view = view()
		following = false
		x -= view.worldX(view.atX + dragX, view.atY + dragY) - view.x
		z -= view.worldZ(view.atX + dragX, view.atY + dragY) - view.z
		home()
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
		/** As near and far as it goes (blocks a GUI pixel): the farthest, a pixel of the coarsest picture. */
		const val NEAREST = 0.0625
		const val FARTHEST = (1 shl GroundMap.TOP).toDouble()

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

		/** The zoom it was last left at. */
		var last = 1.0
	}
}
