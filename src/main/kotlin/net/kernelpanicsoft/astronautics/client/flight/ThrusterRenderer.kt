package net.kernelpanicsoft.astronautics.client.flight

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.flight.ThrusterBlockEntity
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.resources.ResourceLocation
import net.kernelpanicsoft.astronautics.physics.toRadians
import org.joml.Vector2f
import org.joml.Vector3f
import kotlin.math.exp

/**
 * A thruster drawn: its look (ThrusterLook: casing, machinery, nozzle, fan) and its kind's effects (flame, emitter,
 * heat glow).
 */
class ThrusterRenderer(@Suppress("UNUSED_PARAMETER") context: BlockEntityRendererProvider.Context) : FlareBlockRenderer<ThrusterBlockEntity>(ThrusterLook) {
	override fun template(entity: ThrusterBlockEntity): ResourceLocation = CreateAstronautics.id("thruster/${entity.kind.id}")

	// (Its flame reaches well past its block.)
	override val reach = 8.0
}

/**
 * A thruster's values, smoothed frame to frame from its block entity's throttle: `throttle` and `flame` (0..1,
 * following it quickly; of several nozzles, `throttle_0` and on, a nozzle each), `heat` (0..1, climbing over a few seconds as it's run, cooling slower), `spin` (degrees: a
 * turbine's fan, turning with the throttle), `beat` (0..1 over and over, faster with it: what shines pulses by it), and the gimbal's: `gimbal_pitch`, `gimbal_yaw` (degrees: its nozzle's
 * tilt) and how far that moves what's a block out from its pivot, `flame_x/y/z` (blocks: the flame's base).
 */
class ThrusterEffect(entity: ThrusterBlockEntity) : FlareEffect<ThrusterBlockEntity>(entity) {
	private val throttles = FloatArray(entity.kind.nozzles.size)
	private var heat = 0f
	private var spin = 0f
	private var beat = 0f
	private var fuel = 0f
	private val tilt = Vector2f()
	private val moved = Vector3f()

	override fun advance(dt: Float, partialTick: Float) {
		for (i in throttles.indices) throttles[i] += (entity.throttle(i).toFloat() - throttles[i]) * (1f - exp(-dt / THROTTLE_TIME))
		val throttle = throttles.max()
		val heatTime = if (throttle > heat) HEAT_RISE else HEAT_FALL
		heat += (throttle - heat) * (1f - exp(-dt / heatTime))
		tilt.lerp(entity.tilt, 1f - exp(-dt / TILT_TIME))
		moved.set(0f, 1f, 0f).rotateZ(toRadians(tilt.y.toDouble()).toFloat()).rotateX(toRadians(tilt.x.toDouble()).toFloat()).sub(0f, 1f, 0f)
		fuel += ((if (entity.fuel > 0.0) 1f else 0f) - fuel) * (1f - exp(-dt / FUEL_TIME))
		beat = (beat + (BEAT + throttle * BEATS) * dt) % 1f
		spin = (spin + throttle * SPIN_RATE * dt) % 360f
	}

	override fun value(name: String): Float = when (name) {
		"throttle", "flame" -> throttles[0]
		"heat" -> heat
		"spin" -> spin
		"beat" -> beat
		"fuel" -> fuel
		"gimbal_pitch" -> tilt.x
		"gimbal_yaw" -> tilt.y
		"flame_x" -> moved.x
		"flame_y" -> moved.y
		"flame_z" -> moved.z
		else -> if (name.startsWith("throttle_")) throttles.getOrElse(name.substringAfter('_').toInt()) { 0f } else 0f
	}

	private companion object {
		const val THROTTLE_TIME = 0.08f
		const val TILT_TIME = 0.15f
		const val FUEL_TIME = 0.5f
		const val HEAT_RISE = 2.5f
		const val HEAT_FALL = 6f
		const val SPIN_RATE = 1080f
		const val BEAT = 0.2f
		const val BEATS = 1.3f
	}
}
