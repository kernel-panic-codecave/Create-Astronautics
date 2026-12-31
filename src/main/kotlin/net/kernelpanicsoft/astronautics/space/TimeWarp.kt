package net.kernelpanicsoft.astronautics.space

import dev.ryanhcode.sable.sublevel.ServerSubLevel
import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.archie.networking.ServerboundPacket
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.content.flight.Flight
import net.kernelpanicsoft.astronautics.content.flight.ThrusterBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputers
import net.kernelpanicsoft.astronautics.content.flight.plan.Voyages
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.throat.Throats
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.Level
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import kotlin.math.max
import kotlin.math.sqrt

/**
 * A coasting ship run along its way faster than anything else goes (docs/space.md: time warp), for those aboard: its frame's pace
 * ([LocalFrames.Frame.pace]), and for them all that's in space with it ([LocalFrames.Frame.own]); for everyone else nothing but where it
 * is. It stays as far ahead as it's got till its journey's done (nothing planned, and in some body's pull), and then goes back to
 * everyone's time. It stops of itself ahead of a planned burn, in time to turn to
 * it, and at an engine lit or a hand on the yoke; slows to the game's own pace where the ship crosses into another body's reach, then goes
 * on; and goes no faster than lets a low orbit be followed round, nor than [LIGHT] of light altogether.
 */
object TimeWarp {
	/** How many times the game's pace it may be asked for, a step at a time, as far as [most] lets it. */
	val STEPS = doubleArrayOf(1.0, 5.0, 10.0, 50.0, 100.0, 500.0, 1000.0, 5000.0, 10_000.0)

	/** As fast as this, ships are let keep the way they're turned: what they'd turn to goes round faster than they. */
	private const val FROZEN = 20.0

	/** The most of light's speed a ship gets on by, run fast and all: past that's for the impulse engine. */
	private const val LIGHT = 0.1

	/** How much faster it gets in a tick, and how much of what's left till a burn goes by in one. */
	private const val QUICKENS = 1.15
	private const val EASE = 0.15

	/** The most of its way round (radians) something falls in a tick, past [LEAST_CAP]. */
	private const val ROUND = 0.13
	private const val LEAST_CAP = 50.0

	/** A yoke moved further than this is a hand on it. */
	private const val HANDS = 0.3

	/** How often what's drifting in a frame is settled in it, while it runs (ticks); and how long slowing's told of after. */
	private const val SETTLES = 20
	private const val TELLS = 20

	/** How often a frame that's ahead is looked at, whether its journey's done (ticks). */
	private const val LOOKS = 10

	/** Why it's not run, or not as fast as asked. */
	enum class Held { NONE, GROUND, ENGINES, HANDS, THROAT, ROCKS, BURN, LIMIT, EDGE, LOW, AIR, SHIP }

	/** A frame run fast: how many times the game's pace is asked for, and why it's slower. */
	private class Run(var asked: Double, var held: Held = Held.NONE, var edge: Int = 0)

	private val runs = HashMap<Long, Run>()

	/** Why each frame last run was stopped. */
	private val stops = HashMap<Long, Held>()

	/** The most a ship may be run at, by the config (the server's). */
	private fun most(): Double = AstronauticsConfig.Server.Flight.timeWarp.let { if (it.isFinite()) max(it, 1.0) else 1.0 }

	/** How many times the game's pace [frame]'s asked to be run at (1: none; the server's). */
	fun asked(frame: LocalFrames.Frame): Double = runs[frame.id]?.asked ?: 1.0

	/** Whether what's in [level] is run too fast to turn after anything. */
	fun frozen(level: ServerLevel): Boolean = (LocalFrames.frame(level.server, level.dimension())?.pace ?: 1.0) * (1.0 + SpaceClock.rate) >= FROZEN

	/** What the server last told of it: of the frame the player's in (the client's). */
	@Volatile
	var told = Told(0L, 1.0, Held.NONE.ordinal, 1.0)
		private set

	/** When it last was (ms). */
	@Volatile
	var toldAt = 0L
		private set

	/** To those in [frame]: how many times the game's pace is asked for, why it's held back ([Held]), and the most that may be. */
	@Serializable
	data class Told(val frame: Long, val asked: Double, val why: Int, val most: Double) : ClientboundPacket {
		val held: Held get() = Held.entries.getOrElse(why) { Held.NONE }

		override fun handleOnClient(context: IPacketContext) {
			told = this
			toldAt = System.currentTimeMillis()
		}
	}

	/** From a player aboard a ship in space: run it [times] the game's pace. */
	@Serializable
	data class Ask(val times: Double) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			if (!player.isSpectator && times.isFinite()) ask(player, times)
		}
	}

	private fun ask(player: ServerPlayer, times: Double) {
		val server = player.server
		val level = player.serverLevel()
		val frame = LocalFrames.frame(server, level.dimension()) ?: return AstronauticsNetwork.toPlayer(player, Told(0L, 1.0, Held.GROUND.ordinal, most()))
		if (times <= 1.0) return stop(server, frame, Held.NONE)
		if (asked(frame) > 1.0) { ask(server, frame, times); return }
		val ship = Throats.shipOf(player) as? ServerSubLevel ?: return tell(level, frame, 1.0, Held.GROUND)
		refused(server, frame, level).let { if (it != Held.NONE) return tell(level, frame, 1.0, it) }
		// (Those by it stay: only it goes.)
		ask(server, LocalFrames.alone(server, frame, level, ship) ?: return tell(level, frame, 1.0, Held.THROAT), times)
	}

	/** Runs [frame] [times] the game's pace from here on, if it may be; whether it is. */
	fun ask(server: MinecraftServer, frame: LocalFrames.Frame, times: Double): Boolean {
		val level = server.getLevel(frame.key) ?: return false
		val to = times.coerceIn(1.0, most())
		val why = refused(server, frame, level)
		if (to <= 1.0 || why != Held.NONE) { stop(server, frame, why); return false }
		if (runs[frame.id] == null) LocalFrames.settle(server, frame)
		runs[frame.id] = Run(to)
		tell(level, frame, to, Held.NONE)
		return true
	}

	/** [frame] back at the game's pace, for [why]. */
	fun stop(server: MinecraftServer, frame: LocalFrames.Frame, why: Held) {
		if (runs.remove(frame.id) != null) stops[frame.id] = why
		LocalFrames.run(server, frame, 1.0)
		tell(server.getLevel(frame.key) ?: return, frame, 1.0, why)
	}

	/** Why [frame], if it's not run, was last stopped. */
	fun stopped(frame: LocalFrames.Frame): Held = stops[frame.id] ?: Held.NONE

	/** Whether [frame] may be run now. */
	fun may(server: MinecraftServer, frame: LocalFrames.Frame): Boolean = server.getLevel(frame.key)?.let { refused(server, frame, it) } == Held.NONE

	/** How long (seconds, everyone's) [frame] takes to coast [far] seconds of its own to a burn's turn, asked to be run at [times], from standing: quickening, and easing to it. */
	fun takes(server: MinecraftServer, frame: LocalFrames.Frame, far: Double, times: Double): Double {
		val top = minOf(times, most(), fastest(server, frame), max(LEAST_CAP, low(frame, SpaceClock.now(server))))
		var left = far
		var pace = 1.0
		var took = 0.0
		while (left > 0.0) {
			val then = minOf(pace * QUICKENS + 0.2, top, max(left * 20.0 * EASE, 1.0)).coerceAtLeast(1.0)
			// (At its fastest till it's to ease: all at once.)
			if (then == pace) (left - top / (20.0 * EASE)).takeIf { it > 0.0 }?.let { took += it / top; left -= it }
			pace = then
			took += 0.05
			left -= pace * 0.05
		}
		return took
	}

	private fun tell(level: ServerLevel, frame: LocalFrames.Frame, asked: Double, held: Held) =
		AstronauticsNetwork.toPlayers(level.players(), Told(frame.id, asked, held.ordinal, most()))

	/** Why [frame] mayn't be run now ([Held.NONE]: it may). */
	private fun refused(server: MinecraftServer, frame: LocalFrames.Frame, level: ServerLevel): Held {
		if (frame.passage != null || frame.mouth != null) return Held.THROAT
		if (frame.field != null) return Held.ROCKS
		if (GiantAir.place(GalaxyWorld.of(server), frame, SpaceClock.now(server)) != null) return Held.AIR
		if (level.players().any { !it.isSpectator && Throats.shipOf(it) == null }) return Held.GROUND
		for (pos in Flight.loaded(level)) if ((level.getBlockEntity(pos) as? ThrusterBlockEntity)?.let { !it.kind.rcs && it.throttle > 0.0 } == true) return Held.ENGINES
		for (ship in LocalFrames.ships(level)) {
			if (FlightComputers.steering(ship.uniqueId, level.gameTime) != null || FlightComputers.left(ship.uniqueId)?.let { it <= 0.0 } == true) return Held.BURN
			if (Voyages.holds(ship.uniqueId)) return Held.SHIP
			val hands = Flight.controls(ship.uniqueId, level.gameTime)
			if (hands.piloted && (hands.turn.length() > HANDS || hands.move.length() > HANDS)) return Held.HANDS
		}
		return if (fastest(server, frame) <= 1.0) Held.LIMIT else Held.NONE
	}

	/** As fast as [frame] may be run by [LIGHT]. */
	private fun fastest(server: MinecraftServer, frame: LocalFrames.Frame): Double {
		val v = DoubleArray(3)
		frame.at(SpaceClock.now(server), null, v)
		return LIGHT * SystemDimensions.LIGHT / max(sqrt(v.sumOf { it * it }) * Grid.scale(GalaxyWorld.of(server), frame.parent), 1e-9)
	}

	private fun tick(server: MinecraftServer) {
		for (frame in LocalFrames.frames(server).toList()) {
			val run = runs[frame.id]
			if (run != null) run(server, frame, run)
			else if (frame.pace != 1.0) LocalFrames.run(server, frame, 1.0)
			else if (frame.settling) {
				if (SpaceClock.now(server) >= frame.since + LocalFrames.SETTLES) { LocalFrames.settled(frame); LocalFrames.changed(server) }
			} else if (frame.ahead != 0.0 && server.tickCount % LOOKS == 0) {
				// (On its way still between bodies, or with something planned: as far ahead as it is.)
				val body = SphereFrames.body(GalaxyWorld.of(server), frame.parent)?.second ?: continue
				val level = server.getLevel(frame.key) ?: continue
				if (LocalFrames.ships(level).none { FlightComputers.planning(level, it.uniqueId) }) LocalFrames.rejoin(server, frame, SphereFrames.day(body))
			}
		}
		stops.keys.retainAll { id -> LocalFrames.frames(server).any { it.id == id } }
		runs.keys.retainAll { id -> LocalFrames.frames(server).any { it.id == id } }
	}

	private fun run(server: MinecraftServer, frame: LocalFrames.Frame, run: Run) {
		val level = server.getLevel(frame.key) ?: return
		val why = refused(server, frame, level)
		if (why != Held.NONE) return stop(server, frame, why)
		if (server.tickCount % SETTLES == 0) LocalFrames.settle(server, frame)
		val now = SpaceClock.now(server)
		// (With somebody's sleep running the clock, no faster than that altogether.)
		val clock = 1.0 + SpaceClock.rate
		val left = LocalFrames.ships(level).mapNotNull { FlightComputers.left(it.uniqueId) }.minOrNull() ?: Double.POSITIVE_INFINITY
		val most = minOf(most() / clock, fastest(server, frame))
		val low = max(LEAST_CAP, low(frame, now)) / clock
		var pace = minOf(minOf(frame.pace * QUICKENS + 0.2, run.asked, most), low, max(left * 20.0 * EASE / clock, 1.0)).coerceAtLeast(1.0)
		run.edge--
		while (pace > 1.0 && !SleepWarp.clear(server, frame, now, SpaceClock.rate, pace)) { pace = (pace * 0.5).let { if (it < 1.5) 1.0 else it }; run.edge = TELLS }
		LocalFrames.run(server, frame, pace)
		val held = if (run.edge > 0) Held.EDGE else if (low < minOf(run.asked, most)) Held.LOW else Held.NONE
		if (held != run.held || server.tickCount % SETTLES == 0) { run.held = held; tell(level, frame, run.asked, held) }
	}

	/** As fast as lets [frame] be followed round what it's round. */
	private fun low(frame: LocalFrames.Frame, now: Double): Double {
		if (frame.fall.gm <= 0.0) return Double.POSITIVE_INFINITY
		val far = DoubleArray(3).also { frame.at(now, it, null) }.let { r -> sqrt(r.sumOf { it * it }) }
		return ROUND * 20.0 * sqrt(far * far * far / frame.fall.gm)
	}

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { tick(it.server) }
		NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerLoggedInEvent> { event -> (event.entity as? ServerPlayer)?.let { AstronauticsNetwork.toPlayer(it, Told(0L, 1.0, 0, most())) } }
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> {
			runs.clear()
			stops.clear()
			told = Told(0L, 1.0, Held.NONE.ordinal, 1.0)
		}
	}
}
