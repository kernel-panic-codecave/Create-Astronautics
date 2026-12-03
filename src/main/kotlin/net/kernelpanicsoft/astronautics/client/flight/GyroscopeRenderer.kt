package net.kernelpanicsoft.astronautics.client.flight

import net.kernelpanicsoft.astronautics.content.flight.GyroscopeBlockEntity
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.resources.ResourceLocation
import kotlin.math.abs
import kotlin.math.exp

/** A gyroscope drawn: its look (GyroscopeLook: base, gimbal, rotor); it has no effects. */
class GyroscopeRenderer(@Suppress("UNUSED_PARAMETER") context: BlockEntityRendererProvider.Context) : FlareBlockRenderer<GyroscopeBlockEntity>(GyroscopeLook) {
	override fun template(entity: GyroscopeBlockEntity): ResourceLocation? = null
}

/**
 * A gyroscope's values: `spin` (degrees: its rotor, always spinning, faster as it works) and `gimbal` (degrees: swung
 * the way it's giving torque, as a control moment gyro's gimbal turns to give it, easing back as it rests).
 */
class GyroscopeEffect(entity: GyroscopeBlockEntity) : FlareEffect<GyroscopeBlockEntity>(entity) {
	private var effort = 0f
	private var spin = 0f
	private var gimbal = 0f

	override fun advance(dt: Float, partialTick: Float) {
		effort += (entity.effort - effort) * (1f - exp(-dt / EFFORT_TIME))
		spin = (spin + (IDLE_SPIN + abs(effort) * WORK_SPIN) * dt) % 360f
		gimbal += (effort * GIMBAL_RATE - gimbal * GIMBAL_RETURN) * dt
		gimbal = gimbal.coerceIn(-GIMBAL_LIMIT, GIMBAL_LIMIT)
	}

	override fun value(name: String): Float = when (name) {
		"spin" -> spin
		"gimbal" -> gimbal
		else -> 0f
	}

	private companion object {
		const val EFFORT_TIME = 0.15f
		const val IDLE_SPIN = 540f
		const val WORK_SPIN = 900f
		/** How fast it swings at full effort (degrees a second), how fast it eases back (a second's share). */
		const val GIMBAL_RATE = 120f
		const val GIMBAL_RETURN = 0.8f
		const val GIMBAL_LIMIT = 75f
	}
}
