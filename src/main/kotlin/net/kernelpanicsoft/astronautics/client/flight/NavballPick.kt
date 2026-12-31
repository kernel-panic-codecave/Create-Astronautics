package net.kernelpanicsoft.astronautics.client.flight

import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.sublevel.ClientSubLevel
import net.kernelpanicsoft.astronautics.content.flight.FlightMark
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlPanelBlock
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlPanelBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.panel.FittedModule
import net.kernelpanicsoft.astronautics.content.flight.panel.NavballModule
import net.kernelpanicsoft.astronautics.content.flight.panel.PanelSlots
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.minecraft.client.Minecraft
import net.minecraft.world.phys.Vec3
import org.joml.Matrix4f
import org.joml.Vector3d
import org.joml.Vector3f
import kotlin.math.cos
import kotlin.math.sqrt

/** Which mark on a panel's navball is clicked: the ball's where it's drawn, and the click the way whoever clicks looks. */
object NavballPick {
	/** How far round the ball from a mark is still on it (radians). */
	private const val NEAR = 0.42f

	fun init() {
		NavballModule.onClick = { panel, fitted, at ->
			mark(panel, fitted, at)?.let { mark -> AstronauticsNetwork.toServer(NavballModule.Hold(panel.blockPos.asLong(), if (effect(panel).holding == mark) 0 else mark.mode)) }
		}
	}

	private fun effect(panel: ControlPanelBlockEntity) = FlightEffects.of(panel, PanelLook) as PanelEffect

	/** The ball's frame ([fitted]'s, on [panel]) in the panel's block's. */
	private fun frame(panel: ControlPanelBlockEntity, fitted: FittedModule): Matrix4f =
		Matrix4f().translate(0.5f, 0.5f, 0.5f).also { PanelLook.orient(panel, it) }.translate(-0.5f, -0.5f, -0.5f)
			.mul(PanelLook.NavballLook.ball(PanelSlots.frame(panel.blockState.getValue(ControlPanelBlock.SHAPE), fitted.slot, fitted.wide)))

	/** Where [mark] is on it, on the ball's face (the level's place, or its ship's plot's); null if it's round the back, or there's none. */
	fun where(panel: ControlPanelBlockEntity, fitted: FittedModule, mark: FlightMark): Vec3? {
		val at = effect(panel).attitude
		val way = at.marks.firstOrNull { it.first == mark }?.second?.let { PanelLook.NavballLook.shown(at, it) }?.takeIf { it.z > 0.1f } ?: return null
		val p = frame(panel, fitted).transformPosition(way.normalize(PanelLook.NavballLook.RADIUS))
		return Vec3.atLowerCornerOf(panel.blockPos).add(p.x.toDouble(), p.y.toDouble(), p.z.toDouble())
	}

	/** The mark clicked, from this player's eye toward [at]; null for none near there. */
	private fun mark(panel: ControlPanelBlockEntity, fitted: FittedModule, at: Vec3): FlightMark? {
		val eye = Minecraft.getInstance().player?.getEyePosition(1f)?.let { Vector3d(it.x, it.y, it.z) } ?: return null
		(Sable.HELPER.getContaining(panel) as? ClientSubLevel)?.renderPose()?.transformPositionInverse(eye)
		val into = frame(panel, fitted).invert()
		val pos = panel.blockPos
		fun its(x: Double, y: Double, z: Double) = into.transformPosition(Vector3f((x - pos.x).toFloat(), (y - pos.y).toFloat(), (z - pos.z).toFloat()))
		val from = its(eye.x, eye.y, eye.z)
		val way = its(at.x, at.y, at.z).sub(from).normalize()
		// (Where that meets the ball first.)
		val r = PanelLook.NavballLook.RADIUS
		val b = from.dot(way)
		val inside = b * b - from.lengthSquared() + r * r
		if (inside < 0f) return null
		val on = Vector3f(from).fma(-b - sqrt(inside), way).normalize()
		val attitude = effect(panel).attitude
		return attitude.marks.map { (mark, its) -> mark to PanelLook.NavballLook.shown(attitude, its).normalize().dot(on) }.maxByOrNull { it.second }?.takeIf { it.second > cos(NEAR) }?.first
	}
}
