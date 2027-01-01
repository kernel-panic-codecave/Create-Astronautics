package net.kernelpanicsoft.astronautics.content.flight.trip

import com.simibubi.create.Create
import com.simibubi.create.content.redstone.link.IRedstoneLinkable
import com.simibubi.create.content.redstone.link.RedstoneLinkNetworkHandler.Frequency
import net.createmod.catnip.data.Couple
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlChannels
import net.kernelpanicsoft.astronautics.content.flight.panel.ShipPanels
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputerBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputers
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import org.joml.Vector3d
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What a craft's to do this moment: [turn] right (−1..1: left), [climb] (its nose up, −1..1: down), its engine's [power] and its [brake] (0..1 each); and, for
 * one that can be pointed outright, the [way] its front's to face and what's to hold it up ([lift], blocks a second a second), both the level's.
 */
class Held(val turn: Double, val climb: Double, val power: Double, val brake: Double, val way: Vector3d? = null, val lift: Vector3d? = null)

/** What a craft's steered by: whatever does as it's [Held] to. How the pilots (Driving, Flying) have it go and what it's done with are apart, so another way to steer one is another of these. */
interface Hands {
	fun hold(held: Held)

	/** Nothing held any more. */
	fun release()
}

/** A computer's signals on redstone links' frequencies: what its builder's wired them to is theirs. */
class LinkHands(private val computer: FlightComputerBlockEntity) : Hands {
	private inner class Sender(val signal: Signal) : IRedstoneLinkable {
		var key: Couple<Frequency>? = null
		var strength = 0
		/** The level it's in the network of. */
		var on: Level? = null

		override fun getTransmittedStrength() = strength
		override fun setReceivedStrength(power: Int) {}
		override fun isListening() = false
		override fun isAlive() = !computer.isRemoved && computer.level === on
		override fun getNetworkKey(): Couple<Frequency> = key!!
		override fun getLocation(): BlockPos = computer.blockPos

		fun send(strength: Int) {
			val level = computer.level ?: return
			val key = computer.signals.on(signal)
			if (on != null && (on !== level || key != this.key)) leave()
			if (key == null || strength == this.strength && on != null || strength == 0 && on == null) return
			this.strength = strength
			if (on == null) { this.key = key; on = level; Create.REDSTONE_LINK_NETWORK_HANDLER.addToNetwork(level, this) } else Create.REDSTONE_LINK_NETWORK_HANDLER.updateNetworkOf(level, this)
			if (strength == 0) leave()
		}

		fun leave() {
			strength = 0
			on?.let { Create.REDSTONE_LINK_NETWORK_HANDLER.removeFromNetwork(it, this) }
			on = null
		}
	}

	private val senders = Signal.entries.map(::Sender)

	/** What [signal] is sent at (0 to 15). */
	fun sent(signal: Signal) = senders[signal.ordinal].strength

	/** [signal] sent at [share] of full: what's wired to it is put together again each time it changes (Create's shafts), so not for less than two's difference, but to none or full. */
	private fun send(signal: Signal, share: Double) {
		val sender = senders[signal.ordinal]
		val to = (share.coerceIn(0.0, 1.0) * FULL).roundToInt()
		if (to == 0 || to == FULL || abs(to - sender.strength) >= STEP || sender.on == null) sender.send(to)
	}

	override fun hold(held: Held) {
		send(Signal.LEFT, -held.turn); send(Signal.RIGHT, held.turn)
		send(Signal.UP, held.climb); send(Signal.DOWN, -held.climb)
		send(Signal.FASTER, held.power); send(Signal.BRAKE, held.brake)
	}

	override fun release() = senders.forEach { it.leave() }

	private companion object {
		const val FULL = 15
		const val STEP = 2
	}
}

/** A ship's own engines, gyroscopes and antigravity drives, by its panel at [panel]: nothing to wire. Its engines push it along [nose] (its own axes). */
class OwnHands(private val level: ServerLevel, private val ship: UUID, private val panel: BlockPos, private val nose: Vector3d) : Hands {
	override fun hold(held: Held) {
		held.way?.let { FlightComputers.turn(ship, FlightComputers.Steering(nose, it, level.gameTime, held.lift)) }
		val set = ShipPanels.of(level, panel)
		val power = held.power.toFloat()
		if (!set.on(ControlChannels.ENGINES.get())) ShipPanels.set(level, panel, ControlChannels.ENGINES.get(), 1f)
		if (abs(power - set[ControlChannels.THROTTLE.get()]) > 0.02f || power == 0f) ShipPanels.set(level, panel, ControlChannels.THROTTLE.get(), power)
	}

	override fun release() = ShipPanels.set(level, panel, ControlChannels.THROTTLE.get(), 0f)
}
