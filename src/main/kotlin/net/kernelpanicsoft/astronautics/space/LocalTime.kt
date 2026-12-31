package net.kernelpanicsoft.astronautics.space

import dev.ryanhcode.sable.Sable
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.Mth
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The time of day at a place on a planet (docs/space.md: day and night by place): its star's true height over it, the
 * planet turned as the space clock has it ([SpaceClock]). Where the game asks a level its time, it's told that of the
 * place that's ticking ([enter]: a creature, a block, a chunk), so whatever goes by it, another mod's too, goes by its
 * own; with nothing ticking, the camera's on a client, the level's spawn's on a server. Only levels that go round
 * their planet: others keep the game's day.
 */
object LocalTime {
	/** The place that's asking: a block or creature's (a ship's own blocks' in its plot: taken out to the world when it's asked). */
	class Place(val level: Level, val x: Double, val y: Double, val z: Double)

	private val asking = ThreadLocal<Place?>()

	/** Whatever asks [level] the time from here on is at ([x], [y], [z]), till [leave] is given what this gives back. */
	@JvmStatic
	fun enter(level: Level, x: Double, y: Double, z: Double): Place? = asking.get().also { asking.set(Place(level, x, y, z)) }

	@JvmStatic
	fun leave(before: Place?) = asking.set(before)

	/** Where a client's camera is, or null (set by the client). */
	@Volatile
	var camera: () -> Vec3? = { null }

	/** A level's planet and which way its star is (in the planet's own frame, turning with it) at a time. */
	private class Sun(val planet: PlanetGravity.Planet, val play: PlaySystem) {
		@Volatile
		var at: Pair<Double, DoubleArray>? = null

		val solar = SphereFrames.solarDay(planet.body)

		/** What's biggest in its sky by night: of its moons and, if it's one itself, its planet. None if there's neither. */
		private val moon = (play.bodies.filter { it.parent?.path == planet.body.path } + listOfNotNull(planet.body.parent?.takeIf { it.star < 0 }))
			.map { it to it.radius / rel(it, 0.0).let { d -> sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]) } }.maxByOrNull { it.second }?.first

		@Volatile
		private var phase: Pair<Double, Int>? = null

		private fun rel(body: PlayBody, t: Double): DoubleArray {
			val at = DoubleArray(3).also { play.position(body, t, it) }
			val from = DoubleArray(3).also { play.position(planet.body, t, it) }
			return DoubleArray(3) { at[it] - from[it] }
		}

		/** Its moon's phase at play time [t], as the game counts them: 0 full, 2 the last quarter, 4 new, 6 the first; always new if it has none. */
		fun phase(t: Double): Int {
			val moon = moon ?: return NEW
			phase?.let { (then, phase) -> if (then == t) return phase }
			val m = rel(moon, t)
			val on = rel(moon, t + 1.0)
			val s = rel(play.bodies[0], t)
			// (Round from the star to it, the way it goes round: measured about its orbit's axis.)
			val h = doubleArrayOf(m[1] * on[2] - m[2] * on[1], m[2] * on[0] - m[0] * on[2], m[0] * on[1] - m[1] * on[0])
			val far = sqrt(h[0] * h[0] + h[1] * h[1] + h[2] * h[2])
			val across = ((s[1] * m[2] - s[2] * m[1]) * h[0] + (s[2] * m[0] - s[0] * m[2]) * h[1] + (s[0] * m[1] - s[1] * m[0]) * h[2]) / far
			val gone = atan2(across, s[0] * m[0] + s[1] * m[1] + s[2] * m[2]) / (2.0 * PI)
			return (round((gone - 0.5) * 8.0).toInt()).mod(8).also { phase = t to it }
		}

		fun way(t: Double): DoubleArray {
			at?.let { (then, way) -> if (then == t) return way }
			val body = DoubleArray(3).also { play.position(planet.body, t, it) }
			val star = DoubleArray(3).also { play.position(play.bodies[0], t, it) }
			val d = DoubleArray(3) { star[it] - body[it] }
			val far = sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2])
			for (k in 0..2) d[k] /= far
			return GlobeChart.toPlanet(d, SphereFrames.spin(play, planet.body, t)).also { at = t to it }
		}
	}

	/** Each level's, or none, looked for again every [LOOK] ticks (its edges and galaxy may not have come yet). */
	private class Looked(val tick: Long, val sun: Sun?)

	private const val LOOK = 40L

	private val looked = Collections.synchronizedMap(WeakHashMap<Level, Looked>())

	private fun sun(level: Level): Sun? {
		val now = level.levelData.gameTime
		val last = looked[level]
		if (last != null && now - last.tick in 0 until LOOK) return last.sun
		val sun = find(level).let { found -> if (found != null && last?.sun?.planet === found.planet) last.sun else found }
		looked[level] = Looked(now, sun)
		return sun
	}

	/** [level]'s edges have been made: whether its places have their own time looked for afresh. */
	fun forget(level: Level) {
		looked.remove(level)
	}

	private fun find(level: Level): Sun? {
		if (level.dimensionType().hasFixedTime() || !level.dimensionType().hasSkyLight()) return null
		val planet = PlanetGravity.of(level) ?: return null
		if (!PlanetSurfaces.wraps(level)) return null
		val galaxy = if (level is ServerLevel) GalaxyWorld.of(level.server) else GalaxyWorld.client ?: return null
		return Sun(planet, SystemDimensions.play(galaxy.system(galaxy.star(planet.star) ?: return null)))
	}

	/** The planet whose turning [level]'s places have their own time by, if they do. */
	fun planet(level: Level): PlanetGravity.Planet? = sun(level)?.planet

	/** Whether [level]'s places each have their own time. */
	@JvmStatic
	fun has(level: Level): Boolean = sun(level) != null

	/** A place's time: [clock], its hour (a share of a day from its sunrise at the equator's); [angle], how the game has its Sun (0 overhead, a half underfoot, so as high as it truly is); [day], which day it is there. */
	class Time(val clock: Double, val angle: Double, val day: Long) {
		/** Whether it's night, as the game has it for sleeping (Level.isDay), in clear weather. */
		val dark: Boolean get() = darkness(angle, 1.0) >= 4

		/** As the game counts it: its days, 24 000 to one, and how far through this one. */
		val ticks: Long get() = day * 24000L + floor(clock * 24000.0).toLong()
	}

	/** The time in [level] at ([x], [z]), [partialTick] into its tick, or null if it goes by the game's day. */
	fun at(level: Level, x: Double, z: Double, partialTick: Float = 0f): Time? = at(level, x, z, SpaceClock.seconds(level, partialTick))

	/** The time in [level] at ([x], [z]) at play time [t], or null if it goes by the game's day. */
	fun at(level: Level, x: Double, z: Double, t: Double): Time? {
		val sun = sun(level) ?: return null
		val way = sun.way(t)
		// (Longitude as the planet's own frame has it: GlobeChart's λ, the ground's middle half way round.)
		val lambda = -PI - sun.planet.longitude(x, z)
		val phi = sun.planet.latitude(x, z)
		// (The star's way against the equator's way out at its longitude, and against east there.)
		val out = way[0] * cos(lambda) + way[2] * sin(lambda)
		val east = way[0] * sin(lambda) - way[2] * cos(lambda)
		val high = (out * cos(phi) + way[1] * sin(phi)).coerceIn(-1.0, 1.0)
		val down = acos(high) / (2.0 * PI)
		val clock = (0.25 - atan2(east, out) / (2.0 * PI)).let { it - floor(it) }
		return Time(clock, if (east > 0.0 && down > 0.0) 1.0 - down else down, round(t / abs(sun.solar) - clock).toLong().coerceAtLeast(0L))
	}

	/** Which way [level]'s star is from ([x], [z]) now, by the level's own axes (x, up, z), or null if it goes by the game's day. */
	fun toward(level: Level, x: Double, z: Double): Vec3? {
		val sun = sun(level) ?: return null
		val way = sun.way(SpaceClock.seconds(level))
		val lambda = -PI - sun.planet.longitude(x, z)
		val phi = sun.planet.latitude(x, z)
		val out = way[0] * cos(lambda) + way[2] * sin(lambda)
		val east = way[0] * sin(lambda) - way[2] * cos(lambda)
		val north = way[1] * cos(phi) - out * sin(phi)
		val turned = sun.planet.north(x, z)
		return Vec3(east * cos(turned) + north * sin(turned), out * cos(phi) + way[1] * sin(phi), east * sin(turned) - north * cos(turned))
	}

	/** When it's next day at ([x], [z]) in [level], no storm over it (play time, to a second), or null if it isn't within [within] seconds. */
	fun morning(level: Level, x: Double, z: Double, within: Double): Double? {
		val now = SpaceClock.seconds(level)
		fun dark(t: Double) = at(level, x, z, t)?.dark == true || Weather.storms(level, x, z, t)
		var before = now
		if (!dark(before)) return now
		while (before < now + within) {
			var after = before + LOOK_AHEAD
			if (!dark(after)) {
				while (after - before > 1.0) (0.5 * (before + after)).let { if (dark(it)) before = it else after = it }
				return after
			}
			before = after
		}
		return null
	}

	/** When night next falls at ([x], [z]) in [level] (play time, to a second), whatever its weather, or null if it doesn't within [within] seconds. */
	fun nightfall(level: Level, x: Double, z: Double, within: Double): Double? {
		val now = SpaceClock.seconds(level)
		fun dark(t: Double) = at(level, x, z, t)?.dark == true
		var before = now
		if (dark(before)) return now
		while (before < now + within) {
			var after = before + LOOK_AHEAD
			if (dark(after)) {
				while (after - before > 1.0) (0.5 * (before + after)).let { if (dark(it)) after = it else before = it }
				return after
			}
			before = after
		}
		return null
	}

	/** How far on (play time, seconds) it's [clock] at ([x], [z]) in [level], or null where that never comes, or not within a year of days. */
	fun until(level: Level, x: Double, z: Double, clock: Double): Double? {
		val solar = sun(level)?.solar?.takeIf { it.isFinite() } ?: return null
		val now = SpaceClock.seconds(level)
		var on = 0.0
		// (The first time on to it, then to and fro: an orbit isn't quite even.)
		for (n in 0..4) {
			var share = (clock - at(level, x, z, now + on)!!.clock) * sign(solar)
			share -= if (n == 0) floor(share) else round(share)
			on += share * abs(solar)
		}
		return maxOf(on, 0.0)
	}

	private const val LOOK_AHEAD = 120.0

	/** Where whatever's asking [level] is, out in the world if it's aboard a ship; null if nothing's said so ([enter]). */
	fun asker(level: Level): Vec3? {
		val place = asking.get()?.takeIf { it.level === level } ?: return null
		return Sable.HELPER.projectOutOfSubLevel(level, Vec3(place.x, place.y, place.z))
	}

	/** The time where [level]'s being asked from, or null if it goes by the game's day. */
	private fun here(level: Level, partialTick: Float = 0f): Time? {
		if (sun(level) == null) return null
		asker(level)?.let { return at(level, it.x, it.z, partialTick) }
		(if (level.isClientSide) camera() else null)?.let { return at(level, it.x, it.z, partialTick) }
		val spawn = level.levelData.spawnPos
		return at(level, spawn.x.toDouble(), spawn.z.toDouble(), partialTick)
	}

	/** The new moon, of the game's phases. */
	private const val NEW = 4

	/** The last day time told on each thread, and by which level: weakly, since the game's worker threads outlive a world. */
	private val told = ThreadLocal<Pair<Long, WeakReference<Level>>?>()

	/** [level]'s day time for whoever's asking, [time] the game's own. */
	@JvmStatic
	fun dayTime(level: Level, time: Long): Long = here(level)?.ticks?.also { ticks ->
		val last = told.get()
		val same = last?.second?.takeIf { it.refersTo(level) }
		if (same == null || last?.first != ticks) told.set(ticks to (same ?: WeakReference(level)))
	} ?: time

	/**
	 * [level]'s moon's phase, as the game counts them (0 full, 4 new), or [own] if it goes by the game's day: where its moon really
	 * is (on a moon, its planet), so what goes by it, slimes and cats and other mods', goes by the one in the sky.
	 */
	@JvmStatic
	fun moonPhase(level: Level, own: Int): Int = sun(level)?.phase(SpaceClock.seconds(level)) ?: own

	/** The phase a dimension's type, which knows no level, makes of the day time [time] ([own]): its level's, if [time]'s what that was just told. */
	@JvmStatic
	fun moonPhase(time: Long, own: Int): Int = told.get()?.takeIf { it.first == time }?.second?.get()?.let { moonPhase(it, own) } ?: own

	/** How the game has the Sun's angle in [level] for whoever's asking ([Time.angle]), or [own] if it goes by the game's day. */
	@JvmStatic
	fun angle(level: Level, partialTick: Float, own: Float): Float = here(level, partialTick)?.angle?.toFloat() ?: own

	/** How much of the sky's light is gone (0 to 11) in [level] for whoever's asking: as the game reckons its own, [own], by the place's Sun. */
	@JvmStatic
	fun skyDarken(level: Level, own: Int): Int {
		val time = here(level) ?: return own
		val rain = 1.0 - level.getRainLevel(1f) * 5f / 16.0
		val thunder = 1.0 - level.getThunderLevel(1f) * 5f / 16.0
		return darkness(time.angle, rain * thunder)
	}

	/** The game's sky darkness (Level.updateSkyBrightness) with its Sun at [angle], the weather letting [through] its light. */
	private fun darkness(angle: Double, through: Double): Int {
		val light = 0.5 + 2.0 * Mth.clamp(cos(2.0 * PI * angle), -0.25, 0.25)
		return ((1.0 - light * through) * 11.0).toInt()
	}

	/** /time on a planet: it's turned on (all of space with it) till it's [ticks] of a day at ([x], [z]) in [level]; whether it goes by that. */
	@JvmStatic
	fun set(level: ServerLevel, x: Double, z: Double, ticks: Long): Boolean {
		if (!has(level)) return false
		until(level, x, z, ticks.mod(24000L) / 24000.0)?.let { SpaceClock.skip(level.server, it * 20.0) }
		return true
	}

	/** Whether it's night enough at ([x], [z]) in [level] for phantoms (the game's own: five of the sky's light gone). */
	@JvmStatic
	fun phantoms(level: Level, x: Double, z: Double): Boolean = at(level, x, z)?.let { darkness(it.angle, 1.0) >= 5 } ?: true
}
