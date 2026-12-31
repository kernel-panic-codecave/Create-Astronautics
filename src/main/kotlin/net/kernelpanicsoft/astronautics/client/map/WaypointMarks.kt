package net.kernelpanicsoft.astronautics.client.map

import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.minecraft.client.DeltaTracker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Component
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.RenderLevelStageEvent
import org.joml.Matrix4f
import org.joml.Vector4f
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Waypoints as they're seen in the world: a mark over each, on the screen where it is, its name too as you look at it. */
object WaypointMarks {
	/** How near the screen's middle (the map's pixels) one's named. */
	private const val LOOKED_AT = 24.0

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
		if (!known || Minimap.hidden || game.options.hideGui || game.screen is MapScreen || !AstronauticsConfig.Client.Map.waypoints) return
		val scale = MapLook.scale()
		val w = graphics.guiWidth(); val h = graphics.guiHeight()
		for (waypoint in here.waypoints.all) {
			if (!waypoint.shown) continue
			val (x, z) = MapClient.nearest(waypoint, from.x, from.z)
			val dx = x - from.x; val dy = waypoint.y + 1.0 - from.y; val dz = z - from.z
			val away = sqrt(dx * dx + dy * dy + dz * dz)
			// (Drawn along the way to it, near enough to be in front of the far plane.)
			val p = view.transform(Vector4f((dx / away).toFloat(), (dy / away).toFloat(), (dz / away).toFloat(), 0f))
			if (p.w <= 0f) continue
			val sx = (p.x / p.w * 0.5 + 0.5) * w; val sy = (0.5 - p.y / p.w * 0.5) * h
			if (sx < -8 || sx > w + 8 || sy < -8 || sy > h + 8) continue
			MapLook.scaled(graphics, sx, sy, scale) {
				MapLook.diamond(graphics, 0, 0, waypoint.colour)
				if (hypot(sx - w / 2.0, sy - h / 2.0) < LOOKED_AT * scale)
					MapLook.strip(graphics, 0, 9, Component.translatable("map.astronautics.waypoint.away", waypoint.name, distance(away)))
			}
		}
	}

	/** [blocks] as it's told: m, or km past a thousand (whole ones, past ten thousand of those). */
	fun distance(blocks: Double): String = if (blocks < 1000.0) "${blocks.roundToInt()} m" else if (blocks < 1e7) "%.1f km".format(blocks / 1000.0) else "%,.0f km".format(blocks / 1000.0)
}
