package net.kernelpanicsoft.astronautics.client.map

import net.kernelpanicsoft.astronautics.space.PlanetGravity
import com.mojang.blaze3d.platform.NativeImage
import net.kernelpanicsoft.astronautics.CreateAstronautics
import org.joml.Vector3d
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig.MinimapCorner
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig.MinimapShape
import net.minecraft.client.DeltaTracker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.PlayerFaceRenderer
import net.minecraft.client.player.LocalPlayer
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.network.chat.Component
import net.minecraft.util.Mth
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/** The map in a corner of the screen, the player at its middle: framed, square or round, turned as they turn or its north up. */
object Minimap {
	/** Not drawn at all (the tests' pictures of other things). */
	@JvmField
	@Volatile
	var hidden = false

	private const val FRAME = 5
	private const val MARGIN = 10
	private const val SIDES = 64
	private val WINDS = listOf("N", "E", "S", "W")
	private val frameId = CreateAstronautics.id("minimap_frame")
	private var framed: Pair<Int, MinimapShape>? = null

	/** Blocks a pixel of its own (MapLook.pixels). */
	var blocks = 1.0
		private set

	fun zoom(by: Double) { blocks = (blocks * by).coerceIn(0.25, 32.0) }

	fun render(graphics: GuiGraphics, delta: DeltaTracker) {
		val game = Minecraft.getInstance()
		val here = MapClient.here
		val player = game.player ?: return
		val config = AstronauticsConfig.Client.Map
		here?.textures?.take()
		if (hidden || !config.minimap || game.options.hideGui || game.debugOverlay.showDebugScreen() || game.screen is MapScreen) return
		// (In space there's no ground: the navball.)
		val attitude = if (here == null) Navball.attitude() ?: return else null
		// (In its own pixels, not the interface's.)
		val pixels = MapLook.pixels()
		MapLook.scaled(graphics, 0.0, 0.0, MapLook.scale()) {
			val width = (game.window.width / pixels).toInt(); val height = (game.window.height / pixels).toInt()
			if (here != null) draw(graphics, delta, here, player, pixels, width, height)
			else {
				val (x, y) = middle(player, pixels, width, height, config.minimapSize / 2, if (config.minimapText) 2 else 0)
				graphics.pose().pushPose()
				graphics.pose().translate(x.toFloat(), y.toFloat(), 0f)
				Navball.draw(graphics, attitude!!, config.minimapSize / 2, config.minimapText)
				graphics.pose().popPose()
			}
			graphics.flush()
		}
	}

	/** Where its middle is, [r] pixels from it to its edge and [lines] of words under it, in the corner it's kept in. */
	private fun middle(player: LocalPlayer, pixels: Double, width: Int, height: Int, r: Int, lines: Int): Pair<Int, Int> {
		val game = Minecraft.getInstance()
		val corner = AstronauticsConfig.Client.Map.minimapCorner
		val left = corner == MinimapCorner.TOP_LEFT || corner == MinimapCorner.BOTTOM_LEFT
		val top = corner == MinimapCorner.TOP_LEFT || corner == MinimapCorner.TOP_RIGHT
		val x = if (left) MARGIN + r else width - MARGIN - r
		// (Under the effects' icons, where they share its corner.)
		val icons = if (corner == MinimapCorner.TOP_RIGHT) player.activeEffects.filter { it.showIcon() }.let { all ->
			(if (all.any { it.effect.value().isBeneficial }) 26 else 0).let { if (all.any { e -> !e.effect.value().isBeneficial }) 52 else it } }.let { (it * game.window.guiScale / pixels).roundToInt() } else 0
		val y = if (top) MARGIN + r + icons else height - MARGIN - r - lines * 11 - 4
		return x to y
	}

	private fun draw(graphics: GuiGraphics, delta: DeltaTracker, here: MapClient.Here, player: LocalPlayer, pixels: Double, width: Int, height: Int) {
		val game = Minecraft.getInstance()
		val config = AstronauticsConfig.Client.Map
		val partial = delta.getGameTimeDeltaPartialTick(true)
		val at = player.getPosition(partial)
		val r = config.minimapSize / 2
		val shape = MapClient.shape()
		val guide = Guide.told().takeIf { Guide.going || config.minimapText }
		val words = if (!config.minimapText) 0 else if (shape == null) 2 else 3
		// (On as many lines as it takes, there being more to tell by train.)
		val told = if (guide == null) emptyList() else game.font.split(guide, max(2 * r + 20, 150))
		val lines = words + told.size
		val (x, y) = middle(player, pixels, width, height, r, lines)
		val facing = MapClient.facing(player.getViewYRot(partial))
		val north = MapClient.north(at.x, at.z)
		val turn = if (config.minimapTurns) -facing else -north
		val view = MapView(at.x, at.z, blocks, turn, x.toDouble(), y.toDouble(), pixels)

		val round = config.minimapShape == MinimapShape.ROUND
		val edge = r + 0.5
		val outline = if (round) DoubleArray(SIDES * 2) { k ->
			val a = (k / 2) * 2.0 * PI / SIDES
			if (k and 1 == 0) x + edge * cos(a) else y + edge * sin(a)
		} else doubleArrayOf(x - edge, y - edge, x + edge, y - edge, x + edge, y + edge, x - edge, y + edge)
		frame(r, config.minimapShape)
		graphics.blit(frameId, x - r - FRAME, y - r - FRAME, 0f, 0f, 2 * (r + FRAME), 2 * (r + FRAME), 2 * (r + FRAME), 2 * (r + FRAME))
		PlanetGravity.of(game.level!!)?.let { view.profile(graphics, it, outline, ask = false) }
		view.draw(graphics, here.textures, outline, MapClient.shape())

		/** ([px], [py]) as it's shown, on the frame if it's past it. */
		fun held(px: Double, py: Double, most: Double): Pair<Int, Int> {
			val dx = px - x; val dy = py - y
			val far = if (round) hypot(dx, dy) else max(abs(dx), abs(dy))
			val k = if (far > most) most / far else 1.0
			return Mth.floor(x + dx * k) to Mth.floor(y + dy * k)
		}
		if (config.players) for (other in game.level!!.players()) {
			if (other === player || other.isInvisibleTo(player)) continue
			val px = view.screenX(other.x, other.z); val py = view.screenY(other.x, other.z)
			if (held(px, py, r - 5.0) != Mth.floor(px) to Mth.floor(py)) continue
			PlayerFaceRenderer.draw(graphics, other.skin, px.toInt() - 4, py.toInt() - 4, 8)
		}
		val within = { px: Double, py: Double -> (if (round) hypot(px - x, py - y) else max(abs(px - x), abs(py - y))) < r }
		val flat = { wx: Double, _: Double, wz: Double -> view.screenX(wx, wz) to view.screenY(wx, wz) }
		val frame = Lines.Frame(x.toDouble(), y.toDouble(), r.toDouble(), r.toDouble(), round)
		val level = game.level!!.dimension().location().toString()
		val along = { it: Routes.Route -> Guide.land(graphics, it, at.x, at.y, at.z, 1.0 / MapLook.scale(), flat, within) }
		if (config.trains) Lines.draw(graphics, level, at.x, at.z, 0.7, frame, flat)
		if (Guide.goal(at.x, at.z)?.let { Lines.way(graphics, level, Vector3d(at.x, at.y, at.z), it.at, 1.0, frame, along, flat) } != true) Routes.route?.takeIf { Guide.going }?.let { Guide.land(graphics, it, at.x, at.y, at.z, 1.0 / MapLook.scale(), { wx, _, wz -> view.screenX(wx, wz) to view.screenY(wx, wz) }, within) } ?: Guide.goal(at.x, at.z)?.let { goal ->
			val (gx, gy) = held(view.screenX(goal.at.x, goal.at.z), view.screenY(goal.at.x, goal.at.z), r - 1.0)
			for ((wide, colour) in listOf(3f to 0xA0000000.toInt(), 1.4f to MapLook.AMBER)) MapLook.line(graphics, x.toDouble(), y.toDouble(), gx.toDouble(), gy.toDouble(), wide, colour)
		}
		if (config.trains) Lines.marks(graphics, level, at.x, at.z, 0.7, frame, false, flat)
		if (config.players) for (it in Guide.shown(at.x, at.z)) {
			Guide.circle(graphics, it, 1f, { wx, _, wz -> view.screenX(wx, wz) to view.screenY(wx, wz) }, within)
			val (px, py) = held(view.screenX(it.at.x, it.at.z), view.screenY(it.at.x, it.at.z), r - 3.0)
			Guide.mark(graphics, it, px, py)
		}
		if (config.waypoints) for (waypoint in here.waypoints.all) {
			if (!waypoint.shown) continue
			val (wx, wz) = MapClient.nearest(waypoint, at.x, at.z)
			val (px, py) = held(view.screenX(wx, wz), view.screenY(wx, wz), r - 1.0)
			MapLook.diamond(graphics, px, py, waypoint.colour, 3)
		}
		MapLook.arrow(graphics, x.toDouble(), y.toDouble(), facing + turn, 5.0)
		// (The winds on its frame, by true north.)
		for ((k, wind) in WINDS.withIndex()) {
			val a = north + turn + k * PI / 2
			val dx = sin(a); val dy = -cos(a)
			val out = (r + 2.0) / if (round) 1.0 else max(abs(dx), abs(dy))
			graphics.drawString(game.font, wind, Mth.floor(x + dx * out - 2.5), Mth.floor(y + dy * out - 3.5), if (k == 0) 0xFFFF7050.toInt() else 0xFFFFFFFF.toInt())
		}
		for ((k, line) in told.withIndex()) graphics.drawCenteredString(game.font, line, (game.font.width(line) / 2 + 2).let { half -> x.coerceIn(half, max(half, width - half)) }, y + r + FRAME + 5 + 11 * (words + k), if (Guide.going) MapLook.AMBER else 0xFFA0A0A0.toInt())
		if (words > 0) {
			val below = y + r + FRAME + 5
			val middle = x
			graphics.drawCenteredString(game.font, "${player.blockX}, ${player.blockY}, ${player.blockZ}", middle, below, 0xFFFFFFFF.toInt())
			val biome = game.level!!.getBiome(player.blockPosition()).unwrapKey().map { MapClient.biomeName(it.location().toString()) }.orElse(Component.empty())
			graphics.drawCenteredString(game.font, biome, middle, below + 11 * (words - 1), 0xFFAADC96.toInt())
			if (shape != null) graphics.drawCenteredString(game.font, MapDegrees.name(shape, player.blockX, player.blockZ, 2), middle, below + 11, 0xFFD0D0D0.toInt())
		}
	}

	/** The frame's picture, for a map [r] pixels from its middle to its edge (its inside dark: ground not seen). */
	private fun frame(r: Int, shape: MinimapShape) {
		if (framed == r to shape) return
		framed = r to shape
		val n = 2 * (r + FRAME)
		val image = NativeImage(n, n, false)
		for (i in 0 until n) for (j in 0 until n) {
			val dx = i + 0.5 - n / 2; val dy = j + 0.5 - n / 2
			val q = if (shape == MinimapShape.ROUND) hypot(dx, dy) else max(abs(dx), abs(dy))
			// (Grey rings, the light one's in the middle: a bevel. The same either way round, being greys.)
			image.setPixelRGBA(i, j, when {
				q < r -> MapLook.EMPTY
				q < r + 1 -> 0xFF141414.toInt()
				q < r + 2 -> 0xFF5A5A5A.toInt()
				q < r + 3 -> 0xFFAAAAAA.toInt()
				q < r + 4 -> 0xFF6E6E6E.toInt()
				q < r + 5 -> MapLook.BLACK
				else -> 0
			})
		}
		Minecraft.getInstance().textureManager.register(frameId, DynamicTexture(image))
	}
}
