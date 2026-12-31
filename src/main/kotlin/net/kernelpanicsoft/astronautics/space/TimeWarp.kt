package net.kernelpanicsoft.astronautics.space

import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.archie.networking.ServerboundPacket
import net.kernelpanicsoft.astronautics.content.flight.Flight
import net.kernelpanicsoft.astronautics.content.flight.ThrusterBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputers
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The space clock run fast ([SpaceClock.run]) for ships coasting between worlds (docs/space.md: time warp), while nobody's anywhere
 * it'd matter to: every player's falling in space, no engine burning and no hand on a yoke, or asleep. It stops of itself ahead of a planned
 * burn, in time to turn to it; slows to the game's own pace where a ship crosses into another body's reach, then goes on; and goes no
 * faster than lets one low round a planet be followed round.
 */
object TimeWarp {
	/** How many times the game's pace it may be asked for, a step at a time. */
	val STEPS = doubleArrayOf(1.0, 10.0, 100.0, 1000.0, 10_000.0, 100_000.0)

	/** As fast as this, ships are let keep the way they're turned: what they'd turn to goes round faster than they. */
	const val FROZEN = 20.0

	/** How much of what's left till a burn goes by in a tick. */
	private const val EASE = 0.15

	/** The most of its way round (radians) something falls in a tick, past [SleepWarp.FASTEST]. */
	private const val ROUND = 0.13

	/** A yoke moved further than this is a hand on it. */
	private const val HANDS = 0.3

	/** How often what's drifting in a frame is settled in it, while it runs (ticks); and how long slowing's told of after. */
	private const val SETTLES = 20
	private const val TELLS = 20

	/** Why it's not run, or not as fast as asked. */
	enum class Held { NONE, GROUND, ENGINES, HANDS, THROAT, BURN, EDGE, LOW }

	/** How many times the game's pace is asked for (1: none), and why it's slower or has stopped. The server's. */
	var asked = 1.0
		private set
	private var held = Held.NONE
	private var edge = 0

	/** What the server last told of it (the client's). */
	@Volatile
	var told = Told(1.0, Held.NONE.ordinal)
		private set

	/** When it last was (ms). */
	@Volatile
	var toldAt = 0L
		private set

	@Serializable
	data class Told(val asked: Double, val why: Int) : ClientboundPacket {
		val held: Held get() = Held.entries.getOrElse(why) { Held.NONE }

		override fun handleOnClient(context: IPacketContext) {
			told = this
			toldAt = System.currentTimeMillis()
		}
	}

	/** From a player in space: run it [times] the game's pace. */
	@Serializable
	data class Ask(val times: Double) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			if (player.isSpectator || !times.isFinite() || LocalFrames.frame(player.server, player.level().dimension()) == null) return
			ask(player.server, times)
		}
	}

	/** Runs it [times] the game's pace from here on, if it may be: 1, no faster. */
	fun ask(server: MinecraftServer, times: Double) {
		val to = times.coerceIn(1.0, STEPS.last())
		if (to <= 1.0) return stop(server, Held.NONE)
		val why = refused(server)
		if (why != Held.NONE) return stop(server, why)
		if (asked <= 1.0) LocalFrames.settle(server)
		tell(server, to, Held.NONE)
	}

	/** Back at the game's pace, for [why]. */
	fun stop(server: MinecraftServer, why: Held) {
		if (asked > 1.0 && !SleepWarp.running) SpaceClock.run(server, 0.0)
		// (Told again though nothing's changed: it's been asked for, and refused.)
		asked = 0.0
		tell(server, 1.0, why)
	}

	private fun tell(server: MinecraftServer, asked: Double, held: Held) {
		if (this.asked == asked && this.held == held) return
		this.asked = asked
		this.held = held
		AstronauticsNetwork.toPlayers(server.playerList.players, Told(asked, held.ordinal))
	}

	/** Why it mayn't be run now ([Held.NONE]: it may). */
	private fun refused(server: MinecraftServer): Held {
		for (player in server.playerList.players) {
			if (player.isSpectator || player.isSleeping) continue
			val frame = LocalFrames.frame(server, player.level().dimension()) ?: return Held.GROUND
			if (frame.passage != null) return Held.THROAT
		}
		if (FlightComputers.flying(server)) return Held.BURN
		for (frame in LocalFrames.frames(server)) {
			val level = server.getLevel(frame.key) ?: continue
			for (pos in Flight.loaded(level)) if ((level.getBlockEntity(pos) as? ThrusterBlockEntity)?.let { !it.kind.rcs && it.throttle > 0.0 } == true) return Held.ENGINES
			for (ship in LocalFrames.ships(level)) {
				val hands = Flight.controls(ship.uniqueId, level.gameTime)
				if (hands.piloted && (hands.turn.length() > HANDS || hands.move.length() > HANDS)) return Held.HANDS
			}
		}
		return if (FlightComputers.next(server)?.let { it <= SpaceClock.now(server) } == true) Held.BURN else Held.NONE
	}

	private fun tick(server: MinecraftServer) {
		if (asked <= 1.0) return
		val why = refused(server)
		if (why != Held.NONE) return stop(server, why)
		// (Asleep, some of them: theirs is run for them.)
		if (SleepWarp.running) return
		if (server.tickCount % SETTLES == 0) LocalFrames.settle(server)
		val now = SpaceClock.now(server)
		val left = FlightComputers.next(server)?.let { (it - now) * 20.0 } ?: Double.POSITIVE_INFINITY
		val cap = max(SleepWarp.FASTEST, low(server, now))
		val want = min(asked - 1.0, cap)
		var rate = minOf(SpaceClock.rate * 1.15 + 1.0, want, left * EASE)
		edge--
		while (rate >= 1.0 && !SleepWarp.clear(server, now, rate)) { rate *= 0.5; edge = TELLS }
		SpaceClock.run(server, if (rate < 1.0) 0.0 else rate)
		tell(server, asked, if (edge > 0) Held.EDGE else if (cap < asked - 1.0) Held.LOW else Held.NONE)
	}

	/** As fast as lets what's nearest in round anything be followed round it (ticks for each of the game's). */
	private fun low(server: MinecraftServer, now: Double): Double {
		var most = Double.POSITIVE_INFINITY
		val r = DoubleArray(3)
		for (frame in LocalFrames.frames(server)) {
			if (!SleepWarp.carries(server, frame) || frame.fall.gm <= 0.0) continue
			frame.at(now, r, null)
			val far = sqrt(r.sumOf { it * it })
			most = min(most, ROUND * 20.0 * sqrt(far * far * far / frame.fall.gm))
		}
		return most
	}

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { tick(it.server) }
		NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerLoggedInEvent> { event -> (event.entity as? ServerPlayer)?.let { AstronauticsNetwork.toPlayer(it, Told(asked, held.ordinal)) } }
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> {
			asked = 1.0
			held = Held.NONE
			told = Told(1.0, Held.NONE.ordinal)
		}
	}
}
