package net.kernelpanicsoft.astronautics.client.flight

import com.simibubi.create.content.contraptions.actors.seat.SeatEntity
import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.sublevel.ClientSubLevel
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.flight.CockpitBlock
import net.kernelpanicsoft.astronautics.content.flight.CockpitBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.PilotInput
import net.kernelpanicsoft.astronautics.physics.toDegrees
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.AABB
import org.joml.Quaternionf
import org.joml.Vector3d
import org.joml.Vector3f
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.exp

/** A cockpit drawn: its look (CockpitLook: body, stick, throttle) and its effects (holograms; a cockpit's canopy and lights). */
class CockpitRenderer(@Suppress("UNUSED_PARAMETER") context: BlockEntityRendererProvider.Context) : FlareBlockRenderer<CockpitBlockEntity>(CockpitLook) {
	override fun template(entity: CockpitBlockEntity): ResourceLocation? = (entity.blockState.block as? CockpitBlock)?.let { CreateAstronautics.id("cockpit/${it.model}") }
}

/**
 * A cockpit's values. Its stick's: `stick_pitch` and `stick_roll` (degrees: pulled back nose up, over with the roll);
 * its throttle's: `throttle` (degrees: pushed with the pilot's forward thrust); from the local player's own input if they fly it (no lag),
 * else its block entity's (sent from the server). Its holograms': `pitch`, `roll`, `heading` (degrees: the cockpit's
 * attitude as its ship's turned, heading 0 north), `move_x/y/z` (−1..1), `speed` (0..1 of [FULL_SPEED]), `dampeners`
 * and `sas` (0, 1) and `power` (0..1: on while it's sat in, fading).
 */
class CockpitEffect(entity: CockpitBlockEntity) : FlareEffect<CockpitBlockEntity>(entity) {
	private val move = Vector3f()
	private val turn = Vector3f()
	private var dampeners = 1f
	private var sas = 1f
	private var power = 0f
	private var pitch = 0f
	private var roll = 0f
	private var heading = 0f
	private var speed = 0f
	private val lastPosition = Vector3d()
	private var placed = false

	override fun advance(dt: Float, partialTick: Float) {
		val minecraft = Minecraft.getInstance()
		val player = minecraft.player
		val local = player != null && PilotInput.cockpit(player) == entity.blockPos
		val input = FlightClient.lastInput.takeIf { local }
		val targetMove = input?.let { Vector3f(it.move.x.toFloat(), it.move.y.toFloat(), it.move.z.toFloat()) } ?: entity.move
		val targetTurn = input?.let { Vector3f(it.turn.x.toFloat(), it.turn.y.toFloat(), it.turn.z.toFloat()) } ?: entity.turn
		val follow = 1f - exp(-dt / CONTROL_TIME)
		move.lerp(targetMove, follow)
		turn.lerp(targetTurn, follow)
		dampeners = if (input?.dampeners ?: entity.dampeners) 1f else 0f
		sas = if (input?.sas ?: entity.sas) 1f else 0f
		val level = entity.level ?: return
		val seated = level.getEntitiesOfClass(SeatEntity::class.java, AABB(entity.blockPos)).any { it.isVehicle }
		power += ((if (seated) 1f else 0f) - power) * (1f - exp(-dt / POWER_TIME))
		// (Its attitude: its forward and right as its ship has turned them.)
		val ship = Sable.HELPER.getContaining(entity) as? ClientSubLevel
		val orientation = ship?.renderPose()?.orientation()?.let { Quaternionf(it.x().toFloat(), it.y().toFloat(), it.z().toFloat(), it.w().toFloat()) } ?: Quaternionf()
		val facing = CockpitBlock.forward(entity.blockState)
		val forward = orientation.transform(Vector3f(facing.stepX.toFloat(), 0f, facing.stepZ.toFloat()))
		val right = orientation.transform(Vector3f(-facing.stepZ.toFloat(), 0f, facing.stepX.toFloat()))
		pitch = toDegrees(asin(forward.y.coerceIn(-1f, 1f).toDouble())).toFloat()
		roll = toDegrees(-asin(right.y.coerceIn(-1f, 1f).toDouble())).toFloat()
		heading = ((toDegrees(atan2(forward.x.toDouble(), -forward.z.toDouble())).toFloat() + 360f) % 360f)
		// (Its speed: how far it's come since last frame.)
		val position = ship?.renderPose()?.position()?.let { Vector3d(it) } ?: Vector3d(entity.blockPos.x.toDouble(), entity.blockPos.y.toDouble(), entity.blockPos.z.toDouble())
		if (placed && dt > 0f) speed += ((position.distance(lastPosition) / dt / FULL_SPEED).toFloat().coerceIn(0f, 1f) - speed) * (1f - exp(-dt / CONTROL_TIME))
		lastPosition.set(position)
		placed = true
	}

	override fun value(name: String): Float = when (name) {
		"stick_pitch" -> turn.x * 20f
		"stick_roll" -> -turn.z * 25f
		"throttle" -> -move.z * 30f
		"pitch" -> pitch
		"roll" -> roll
		"heading" -> heading
		"move_x" -> move.x
		"move_y" -> move.y
		"move_z" -> move.z
		"speed" -> speed
		"dampeners" -> dampeners
		"sas" -> sas
		"power" -> power
		else -> 0f
	}

	private companion object {
		const val CONTROL_TIME = 0.1f
		const val POWER_TIME = 0.6f
		/** Speed shown full (blocks a second). */
		const val FULL_SPEED = 40.0
	}
}
