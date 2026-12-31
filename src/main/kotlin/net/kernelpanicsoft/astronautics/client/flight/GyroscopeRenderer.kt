package net.kernelpanicsoft.astronautics.client.flight

import net.kernelpanicsoft.astronautics.content.flight.GyroscopeBlockEntity
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.core.Direction
import net.minecraft.resources.ResourceLocation
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sign

/** A gyroscope drawn: its look (GyroscopeLook: casing, wheels); it has no effects. */
class GyroscopeRenderer(@Suppress("UNUSED_PARAMETER") context: BlockEntityRendererProvider.Context) : FlareBlockRenderer<GyroscopeBlockEntity>(GyroscopeLook) {
	override fun template(entity: GyroscopeBlockEntity): ResourceLocation? = null
}

/**
 * A gyroscope's values: how far round (degrees) each axis's wheels are, `spin_x`, `spin_y` and `spin_z` ([spin]). They
 * idle slowly, and speed up with the turn they give their ship about their axis, the other way round from it, as what
 * turns the one turns the other back; gone still, they idle on the way they last went.
 */
class GyroscopeEffect(entity: GyroscopeBlockEntity) : FlareEffect<GyroscopeBlockEntity>(entity) {
	private val spins = FloatArray(3)
	private val speeds = FloatArray(3) { IDLE_SPIN }
	private val ways = FloatArray(3) { 1f }

	override fun advance(dt: Float, partialTick: Float) {
		for (i in 0..2) {
			val effort = entity.effort.get(i)
			if (abs(effort) > STILL) ways[i] = -sign(effort)
			speeds[i] += (ways[i] * (IDLE_SPIN + abs(effort) * WORK_SPIN) - speeds[i]) * (1f - exp(-dt / SPIN_TIME))
			spins[i] = (spins[i] + speeds[i] * dt) % 360f
		}
	}

	override fun value(name: String): Float = NAMES.indexOf(name).let { if (it < 0) 0f else spins[it] }

	/** How fast [axis]'s wheels spin now (degrees a second). */
	fun speed(axis: Direction.Axis): Float = speeds[axis.ordinal]

	companion object {
		private val NAMES = listOf("spin_x", "spin_y", "spin_z")

		/** The name of [axis]'s wheels' value. */
		fun spin(axis: Direction.Axis): String = NAMES[axis.ordinal]

		// (At most a wheel's quarter turn, its spokes all alike, in four frames at 40 a second: never seen to go backward.)
		private const val IDLE_SPIN = 60f
		private const val WORK_SPIN = 840f
		/** How long they take to come up to speed (seconds, to within a third). */
		private const val SPIN_TIME = 0.4f
		/** The least effort that says which way they go. */
		private const val STILL = 0.02f
	}
}
