package net.kernelpanicsoft.astronautics.client.flight

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.flight.ThrusterBlockEntity
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.resources.ResourceLocation
import kotlin.math.exp

/**
 * A thruster drawn: its look (ThrusterLook: casing, nozzle, fan) and its kind's effects (flame, emitter, heat glow).
 * Kinds drawn as plain block models (no [model][net.kernelpanicsoft.astronautics.content.flight.ThrusterKind.model])
 * aren't drawn here.
 */
class ThrusterRenderer(@Suppress("UNUSED_PARAMETER") context: BlockEntityRendererProvider.Context) : FlareBlockRenderer<ThrusterBlockEntity>(ThrusterLook) {
	override fun template(entity: ThrusterBlockEntity): ResourceLocation? = entity.kind.takeIf { it.model != null }?.let { CreateAstronautics.id("thruster/${it.id}") }

	// (Its flame reaches well past its block.)
	override val reach = 8.0
}

/**
 * A thruster's values, smoothed frame to frame from its block entity's throttle: `throttle` and `flame` (0..1,
 * following it quickly), `heat` (0..1, climbing over a few seconds as it's run, cooling slower), `spin` (degrees: a
 * turbine's fan, turning with the throttle), and the gimbal's: `gimbal_pitch`, `gimbal_yaw` (degrees) and the flame's
 * base moved by it, `flame_x/y/z` (blocks): none until thrusters gimbal.
 */
class ThrusterEffect(entity: ThrusterBlockEntity) : FlareEffect<ThrusterBlockEntity>(entity) {
	private var throttle = 0f
	private var heat = 0f
	private var spin = 0f

	override fun advance(dt: Float, partialTick: Float) {
		val target = entity.throttle.toFloat()
		throttle += (target - throttle) * (1f - exp(-dt / THROTTLE_TIME))
		val heatTime = if (throttle > heat) HEAT_RISE else HEAT_FALL
		heat += (throttle - heat) * (1f - exp(-dt / heatTime))
		spin = (spin + throttle * SPIN_RATE * dt) % 360f
	}

	override fun value(name: String): Float = when (name) {
		"throttle", "flame" -> throttle
		"heat" -> heat
		"spin" -> spin
		else -> 0f
	}

	private companion object {
		const val THROTTLE_TIME = 0.08f
		const val HEAT_RISE = 2.5f
		const val HEAT_FALL = 6f
		const val SPIN_RATE = 1080f
	}
}
