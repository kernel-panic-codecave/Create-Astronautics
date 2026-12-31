package net.kernelpanicsoft.astronautics.client.flight

import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.sublevel.ClientSubLevel
import net.kernelpanicsoft.astronautics.client.OrbitTracker
import net.kernelpanicsoft.astronautics.client.map.Navball
import net.kernelpanicsoft.astronautics.content.flight.FlightMark
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlChannel
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlChannels
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlPanelBlock
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlPanelBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.panel.FittedModule
import net.kernelpanicsoft.astronautics.physics.galaxy.OrbitState
import net.kernelpanicsoft.astronautics.physics.toDegrees
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import org.joml.Vector3d
import org.joml.Vector3f
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * A control panel's values, eased: its ship's settings ([channel]), its yoke's turn ([turn]: as this player's own hands have it,
 * else as the server tells), which way its ship's turned and how it moves ([attitude]), and its dials' needles ([needle]).
 */
class PanelEffect(entity: ControlPanelBlockEntity) : FlareEffect<ControlPanelBlockEntity>(entity) {
	val panel: ControlPanelBlockEntity get() = entity
	val turn = Vector3f()
	private val channels = HashMap<ResourceLocation, Float>()
	private val needles = HashMap<ResourceLocation, Float>()
	private val scales = HashMap<ResourceLocation, Double>()

	/** How far in its button is (0..1). */
	var pressed = 0f
		private set
	private var throttle = 0f
	private val velocity = Vector3d()
	private val last = Vector3d()
	private var placed = false

	/** Worked out once a frame, if anything asks. */
	private var known: Navball.Attitude? = null
	val attitude: Navball.Attitude
		get() = known ?: Navball.attitude(entity.level!!, entity.blockPos, ControlPanelBlock.forward(entity.blockState), velocity).also { known = it }

	/** The mark SAS holds its ship to, if it does. */
	val holding: FlightMark? get() = entity.settings.let { if (it.on(ControlChannels.SAS.get())) FlightMark.of(it[ControlChannels.SAS_MODE.get()]) else null }

	override fun advance(dt: Float, partialTick: Float) {
		known = null
		val mine = FlightClient.lastInput.takeIf { FlightClient.helm == entity.blockPos }
		val hands = mine?.turn?.let { Vector3f(it.x.toFloat(), it.y.toFloat(), it.z.toFloat()) } ?: entity.turn
		turn.lerp(hands, 1f - exp(-dt / HANDS_TIME))
		val follow = 1f - exp(-dt / LEVER_TIME)
		for (fitted in entity.modules) for (id in fitted.channels) {
			val channel = ControlChannels.REGISTRY.get(id) ?: continue
			if (channel.kind == ControlChannel.Kind.READING) continue
			val now = entity.settings[channel]
			val was = channels.getOrPut(id) { now }
			channels[id] = was + (now - was) * follow
		}
		// (Its throttle gone to nothing: its button's been pressed, if it's there.)
		val set = entity.settings[ControlChannels.THROTTLE.get()]
		if (set == 0f && throttle > 0f) pressed = 1f
		throttle = set
		pressed = max(0f, pressed - dt / BUTTON_TIME)
		// (How it moves: how far its ship's come since last frame; not carried from one place to another.)
		val at = (Sable.HELPER.getContaining(entity) as? ClientSubLevel)?.renderPose()?.position()?.let { Vector3d(it) } ?: Vector3d()
		if (dt > 0f) {
			val v = Vector3d(at).sub(last).div(dt.toDouble())
			if (placed && v.length() < CARRIED) velocity.lerp(v, (1f - exp(-dt / SPEED_TIME)).toDouble())
			last.set(at)
			placed = true
		}
		val turning = 1f - exp(-dt / NEEDLE_TIME)
		for (fitted in entity.modules) if (PanelLook.look(fitted) is DialLook) fitted.channel(0)?.let { channel ->
			val to = place(channel)
			needles[channel.id] = needles.getOrDefault(channel.id, to).let { it + (to - it) * turning }
		}
	}

	/** [fitted]'s [area]'s channel as it's shown now. */
	fun channel(fitted: FittedModule, area: Int): Float = fitted.channels.getOrNull(area)?.let { channels[it] ?: fitted.channel(area)?.let(entity.settings::get) } ?: 0f

	/** [channel]'s value now: a setting, or a reading (null: there's none here). */
	fun reading(channel: ControlChannel): Double? =
		if (channel.kind == ControlChannel.Kind.READING) PanelReadings.of(channel, this) else entity.settings[channel].toDouble()

	/** Which way its ship heads: whole degrees from north, 0 to 359. */
	fun heading(): Int = attitude.let { toDegrees(atan2(it.forward.dot(it.east), it.forward.dot(it.north))).roundToInt().mod(360) }

	/** Where [fitted]'s needle is, 0 to 1 round its dial. */
	fun needle(fitted: FittedModule): Float = fitted.channels.firstOrNull()?.let(needles::get) ?: 0f

	/** Where round its dial [channel]'s value is, its dial reading up to 1, 2 or 5 and noughts, whichever's over it. */
	private fun place(channel: ControlChannel): Float {
		val value = reading(channel)?.takeIf { it.isFinite() } ?: return if (channel.format.signed) 0.5f else 0f
		if (channel.format == ControlChannel.Format.PERCENT) return value.toFloat().coerceIn(0f, 1f)
		val size = abs(value)
		val was = scales[channel.id]
		val scale = if (was != null && size <= was && size >= was * STAY) was else over(size)
		scales[channel.id] = scale
		val part = (value / scale).toFloat()
		return if (channel.format.signed) (0.5f + part / 2f).coerceIn(0f, 1f) else part.coerceIn(0f, 1f)
	}

	private fun over(size: Double): Double {
		val least = max(size, LEAST)
		val tens = 10.0.pow(floor(log10(least)))
		return tens * (listOf(1.0, 2.0, 5.0, 10.0).first { it * tens >= least * 0.999 })
	}

	override fun value(name: String): Float = 0f

	private companion object {
		const val HANDS_TIME = 0.06f
		const val LEVER_TIME = 0.07f
		const val BUTTON_TIME = 0.25f
		const val SPEED_TIME = 0.15f
		const val NEEDLE_TIME = 0.2f

		/** Faster than this (blocks a second) it's been put somewhere, not flown there. */
		const val CARRIED = 5000.0

		/** A dial's scale stays while its needle's past this much of it; and the least it reads up to. */
		const val STAY = 0.3
		const val LEAST = 10.0
	}
}

/** A look with a needle: its first channel's is worked out. */
interface DialLook

/** What a panel's readings are, from its ship as this client sees it; another mod's channels' put in with ours. */
object PanelReadings {
	private val readings = HashMap<ResourceLocation, (PanelEffect) -> Double?>()

	fun put(channel: ControlChannel, reading: (PanelEffect) -> Double?) {
		readings[channel.id] = reading
	}

	fun of(channel: ControlChannel, effect: PanelEffect): Double? {
		if (readings.isEmpty()) ours()
		return readings[channel.id]?.invoke(effect)
	}

	private fun ours() {
		put(ControlChannels.ALTITUDE.get()) { it.attitude.altitude }
		put(ControlChannels.SPEED.get()) { it.attitude.velocity?.length() }
		put(ControlChannels.VERTICAL_SPEED.get()) { effect -> effect.attitude.let { it.velocity?.dot(it.sky) } }
		put(ControlChannels.APOAPSIS.get()) { orbit { it.apoapsis.takeIf { _ -> it.e < 1.0 } } }
		put(ControlChannels.PERIAPSIS.get()) { orbit { it.periapsis } }
	}

	/** [height] of the orbit you're on, from the middle of what it's round: above its ground, in true blocks. */
	private fun orbit(height: (OrbitState) -> Double?): Double? {
		val state = OrbitTracker.state() ?: return null
		val body = state.system.dominant(state.x, state.t)
		val at = DoubleArray(3).also { state.system.position(body, state.t, it) }
		val drift = DoubleArray(3).also { state.system.velocity(body, state.t, it) }
		return height(OrbitState(DoubleArray(3) { state.x[it] - at[it] }, DoubleArray(3) { state.v[it] - drift[it] }, body.gm))?.let { it * SphereFrames.SYSTEM_GRID - SphereFrames.trueRadius(body) }
	}

	/** [value] of [channel], short enough for a dial's face. */
	fun words(channel: ControlChannel, value: Double?): Component = when {
		value == null || !value.isFinite() -> Component.literal("—")
		channel.format == ControlChannel.Format.PERCENT -> Component.literal("${(value * 100).roundToInt()}%")
		else -> Component.literal(number(value))
	}

	/** A number in four figures or so: thousands as k, millions as M. */
	fun number(value: Double): String = when {
		abs(value) >= 1e10 -> "%.0fG".format(value / 1e9)
		abs(value) >= 1e7 -> "%.1fM".format(value / 1e6)
		abs(value) >= 1e4 -> "%.1fk".format(value / 1e3)
		abs(value) >= 100.0 -> "%.0f".format(value)
		else -> "%.1f".format(value + 0.0).let { if (it == "-0.0") "0.0" else it }
	}
}
