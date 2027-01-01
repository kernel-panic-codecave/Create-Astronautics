package net.kernelpanicsoft.astronautics.client.map

import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.minecraft.client.DeltaTracker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Component
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.RenderLevelStageEvent
import org.joml.Matrix4f
import org.joml.Vector4f
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Waypoints as they're seen in the world: a mark over each, on the screen where it is, its name too as you look at it. */
object WaypointMarks {
	/** How near the screen's middle (the map's pixels) one's named. */
	private const val LOOKED_AT = 24.0

	/** How far ahead the way along the land is marked on the ground, and how far apart (blocks). */
	private const val AHEAD = 48.0
	private const val APART = 3.0

	private val view = Matrix4f()
	private var from = Vec3.ZERO
	private var known = false

	/** The view the world was last drawn from (the player's own: not one through a portal, drawn in the midst of it). */
	fun seen(event: RenderLevelStageEvent) {
		if (event.stage != RenderLevelStageEvent.Stage.AFTER_LEVEL) return
		val game = Minecraft.getInstance()
		if (game.level !== game.player?.level()) return
		view.set(event.projectionMatrix).mul(event.modelViewMatrix)
		from = event.camera.position
		known = true
	}

	fun render(graphics: GuiGraphics, delta: DeltaTracker) {
		val game = Minecraft.getInstance()
		val here = MapClient.here ?: return
		if (!known || Minimap.hidden || game.options.hideGui || game.screen is MapScreen) return
		val scale = MapLook.scale()
		val w = graphics.guiWidth(); val h = graphics.guiHeight()
		/** One [colour]ed at ([x], [y], [z]), named if it's looked at or [always]. */
		fun mark(name: Component, colour: Int, x: Double, y: Double, z: Double, always: Boolean) {
			val dx = x - from.x; val dy = y - from.y; val dz = z - from.z
			val away = sqrt(dx * dx + dy * dy + dz * dz)
			// (Drawn along the way to it, near enough to be in front of the far plane.)
			val p = view.transform(Vector4f((dx / away).toFloat(), (dy / away).toFloat(), (dz / away).toFloat(), 0f))
			if (p.w <= 0f) return
			val sx = (p.x / p.w * 0.5 + 0.5) * w; val sy = (0.5 - p.y / p.w * 0.5) * h
			if (sx < -8 || sx > w + 8 || sy < -8 || sy > h + 8) return
			MapLook.scaled(graphics, sx, sy, scale) {
				MapLook.diamond(graphics, 0, 0, colour)
				if (always || hypot(sx - w / 2.0, sy - h / 2.0) < LOOKED_AT * scale)
					MapLook.strip(graphics, 0, 9, Component.translatable("map.astronautics.waypoint.away", name, distance(away)))
			}
		}
		// (The way along the land: the next of it on the ground, where it's in sight.)
		val player = game.player ?: return
		val ahead = Routes.ahead(AHEAD, APART)
		for ((n, it) in ahead.withIndex()) {
			val dx = it.x - from.x; val dy = it.y + 0.15 - from.y; val dz = it.z - from.z
			val p = view.transform(Vector4f(dx.toFloat(), dy.toFloat(), dz.toFloat(), 1f))
			if (p.w <= 0.5f) continue
			val sx = (p.x / p.w * 0.5 + 0.5) * w; val sy = (0.5 - p.y / p.w * 0.5) * h
			if (sx < 0 || sx > w || sy < 0 || sy > h) continue
			val hit = player.level().clip(ClipContext(from, Vec3(it.x, it.y + 0.15, it.z), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player))
			if (hit.type != HitResult.Type.MISS) continue
			val alpha = (0xE0 * (1.0 - n / ahead.size.toDouble() * 0.7)).toInt() shl 24
			// (As big as it is there: flat on the ground.)
			val size = (h * 0.16 / p.w).coerceIn(1.0, 12.0)
			val flat = (abs(dy) / sqrt(dx * dx + dy * dy + dz * dz)).coerceIn(0.35, 1.0)
			MapLook.line(graphics, sx - size - 0.5, sy, sx + size + 0.5, sy, (2 * size * flat + 1).toFloat(), alpha)
			MapLook.line(graphics, sx - size, sy, sx + size, sy, (2 * size * flat).toFloat(), alpha or 0xFFB84D)
		}
		if (AstronauticsConfig.Client.Map.waypoints) for (waypoint in here.waypoints.all) {
			if (!waypoint.shown && !Guide.isTo(waypoint)) continue
			val (x, z) = MapClient.nearest(waypoint, from.x, from.z)
			mark(Component.literal(waypoint.name), waypoint.colour, x, waypoint.y + 1.0, z, Guide.isTo(waypoint))
		}
		Lines.going?.takeIf { !it.aboard }?.on?.let { stop -> Lines.near(stop.x, stop.z, from.x, from.z).let { (x, z) -> mark(Component.literal(stop.name), 0xFFB84D, x, stop.y + 2.0, z, true) } }
		// (By GPS: one who's near enough to be seen has their own name over them.)
		if (AstronauticsConfig.Client.Map.players) for (it in Guide.shown(from.x, from.z)) if (it.rough == 0.0) mark(it.name, it.colour, it.at.x, it.at.y + 1.0, it.at.z, Guide.isTo(it.id))
	}

	/** [blocks] as it's told: m, or km past a thousand (whole ones, past ten thousand of those). */
	fun distance(blocks: Double): String = if (blocks < 1000.0) "${blocks.roundToInt()} m" else if (blocks < 1e7) "%.1f km".format(blocks / 1000.0) else "%,.0f km".format(blocks / 1000.0)
}
