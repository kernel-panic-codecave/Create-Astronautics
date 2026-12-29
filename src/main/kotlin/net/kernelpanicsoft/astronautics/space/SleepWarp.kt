package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.stats.Stats
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.GameRules
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.player.CanContinueSleepingEvent
import net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * Sleeping on a planet (docs/space.md: day and night by place): no jump to the morning, which isn't everyone's, but the
 * space clock run fast ([SpaceClock.run]) till it's morning where the first of the sleepers is. A bed's for any hour, days being
 * as long as they are: with nobody's night to sleep through, it runs till the first of the sleepers' nightfall. One in
 * daylight may so lie down to help another through their night; then it's the other way about. Slowed to the game's own pace while a ship on
 * its orbit is about to meet a planet or cross into another's reach, so that's met as it would be awake.
 */
object SleepWarp {
	/** The fastest the clock's run (its ticks for each of the game's). */
	const val FASTEST = 1000.0

	/** The longest night slept through (seconds of play); in a longer one, or one without end, a bed's only a rest. */
	const val LONGEST = 86_400.0

	/** How much of what's left till morning goes by in a tick: slower and slower to it. */
	private const val EASE = 0.08

	/** Whether the clock's running for sleepers. */
	var running = false
		private set

	/** Whether it's running for players' sleep, last looked. */
	private var kept = false

	/** What's being slept to: whether it's a morning or a nightfall, of whom, and when it comes (play time): looked for once for each set of sleepers. */
	private class Till(val morning: Boolean, val of: List<Vec3>, val at: Double?)

	private var till: Till? = null

	/** Who lay down by day (to be left asleep in it). */
	private val byDay = Collections.newSetFromMap(WeakHashMap<Player, Boolean>())

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { tick(it.server) }
		// (Asked with the sleeper's own time: LocalTimePlayerMixin. By day too, on a planet.)
		NeoForge.EVENT_BUS.addListener<CanPlayerSleepEvent> { event ->
			val player = event.entity
			if (event.problem == Player.BedSleepingProblem.NOT_POSSIBLE_NOW && LocalTime.has(player.serverLevel())) {
				event.problem = null
				byDay.add(player)
			}
		}
		NeoForge.EVENT_BUS.addListener<CanContinueSleepingEvent> { event ->
			val player = event.entity as? ServerPlayer ?: return@addListener
			if (event.problem == Player.BedSleepingProblem.NOT_POSSIBLE_NOW && LocalTime.has(player.serverLevel()) && (player in byDay || othersNight(player))) event.setContinueSleeping(true)
		}
	}

	/** Whether somebody else is asleep in [player]'s level where it's night. */
	private fun othersNight(player: ServerPlayer): Boolean =
		player.serverLevel().players().any { it !== player && it.isSleeping && LocalTime.at(it.serverLevel(), it.x, it.z)?.dark == true }

	private fun tick(server: MinecraftServer) {
		var asleep = false
		byDay.removeIf { !it.isSleeping }
		for (level in server.allLevels) {
			if (level.players().none { it.isSleeping } || !LocalTime.has(level)) continue
			// (What they slept to has come: a morning's sleeper may be up already, of themselves; whoever kept them company gets up too.)
			if (running && kept && till?.at?.let { SpaceClock.now(server) >= it - 1.0 } == true) {
				wake(level.players().filter { it.isSleeping })
				continue
			}
			val awake = level.players().filter { !it.isSpectator }
			val asked = level.gameRules.getInt(GameRules.RULE_PLAYERS_SLEEPING_PERCENTAGE)
			val sleepers = awake.filter { it.isSleepingLongEnough }
			if (sleepers.size < maxOf(1, ceil(awake.size * asked / 100.0).toInt())) continue
			// (Weather given by a command goes, as the game's does when it's slept through; a storm of the planet's own by
			// day is dark enough to sleep, and slept through as a night is.)
			if (level.gameRules.getBoolean(GameRules.RULE_WEATHER_CYCLE)) Weather.ungive(level)
			val nights = sleepers.filter { LocalTime.at(level, it.x, it.z)?.dark == true || Weather.storms(level, it.x, it.z, SpaceClock.now(server)) }
			val on = level.gameRules.getBoolean(GameRules.RULE_DAYLIGHT) &&
				if (nights.isEmpty()) toNight(level, sleepers.map { it.position() }) else toMorning(level, nights.map { it.position() })
			if (!on) {
				wake(sleepers)
				continue
			}
			asleep = true
			break
		}
		if (!asleep && kept) stop(server)
		kept = asleep
	}

	private fun wake(sleepers: List<ServerPlayer>) {
		for (sleeper in sleepers) {
			sleeper.resetStat(Stats.CUSTOM.get(Stats.TIME_SINCE_REST))
			sleeper.stopSleepInBed(false, true)
		}
	}

	/**
	 * Runs the clock on toward the first morning at any of [places] in [level] (a tick's worth: called each tick, till it's
	 * day there); whether there's one to wait for.
	 */
	fun toMorning(level: ServerLevel, places: List<Vec3>): Boolean = run(level, places, true)

	/** The same toward the first nightfall at any of [places], where it's day. */
	fun toNight(level: ServerLevel, places: List<Vec3>): Boolean = run(level, places, false)

	private fun run(level: ServerLevel, places: List<Vec3>, morning: Boolean): Boolean {
		val now = SpaceClock.now(level.server)
		val known = till?.takeIf { it.morning == morning && it.of == places && (it.at == null || it.at > now - 1.0) }
		val at = (known ?: Till(morning, places, places.mapNotNull {
			if (morning) LocalTime.morning(level, it.x, it.z, LONGEST) else LocalTime.nightfall(level, it.x, it.z, LONGEST)
		}.minOrNull()).also { till = it }).at
		if (at == null) {
			stop(level.server)
			return false
		}
		running = true
		val left = (at - now) * 20.0
		var rate = minOf(SpaceClock.rate * 1.15 + 1.0, left * EASE, FASTEST)
		while (rate >= 1.0 && !clear(level.server, now, rate)) rate *= 0.5
		SpaceClock.run(level.server, if (rate < 1.0) 0.0 else rate)
		return true
	}

	/** The clock back at the game's pace. */
	fun stop(server: MinecraftServer) {
		if (running) SpaceClock.run(server, 0.0)
		running = false
		till = null
	}

	/** How many ticks ahead at a pace nothing in flight may meet anything, looked at [LOOKS] times. */
	private const val AHEAD = 6
	private const val LOOKS = 12

	/** Whether every frame with something in it goes on clear of planets, and of the edges of their reach, for [AHEAD] ticks at [rate]. */
	private fun clear(server: MinecraftServer, now: Double, rate: Double): Boolean {
		val galaxy = GalaxyWorld.of(server)
		val r = DoubleArray(3)
		val b = DoubleArray(3)
		for (frame in LocalFrames.frames(server)) {
			val level = server.getLevel(frame.key) ?: continue
			if (LocalFrames.ships(level).isEmpty() && LocalFrames.loose(level).isEmpty() && level.players().isEmpty()) continue
			// (Not while something's in a wormhole: its way through's felt out a tick at a time.)
			if (frame.passage != null) return false
			val grid = Grid.scale(galaxy, frame.parent)
			val round = SphereFrames.body(galaxy, frame.parent)?.second
			val star = SphereFrames.mapOf(frame.parent)?.first ?: SystemDimensions.starOf(frame.parent) ?: continue
			// (Its shell, the ground's; a giant's, its globe.)
			val low = round?.let { (SphereFrames.shell(server, star, it) ?: SphereFrames.trueRadius(it)) * 1.01 }
			val high = round?.let { SphereFrames.reachTrue(it) }
			val inside = SphereFrames.inside(galaxy, frame.parent)?.second.orEmpty()
			for (n in 1..LOOKS) {
				val t = now + AHEAD * (1.0 + rate) / 20.0 * n / LOOKS
				frame.at(t, r, null)
				val out = sqrt(r.sumOf { it * it }) * grid
				if (low != null && out < low || high != null && out > high) return false
				for (body in inside) {
					SphereFrames.origin(galaxy, { null }, SphereFrames.mapKey(star, body.path), t, b, null) ?: continue
					if (sqrt((0..2).sumOf { (r[it] - b[it]) * (r[it] - b[it]) }) * grid < SphereFrames.reachTrue(body)) return false
				}
			}
		}
		return true
	}
}
