package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The way somewhere at impulse (docs/space.md: the impulse engine): straight there, pushed hard till it's time to turn round, or it's at [CRUISES] of
 * light, past which what it costs isn't worth it; then slowed as hard, to come to a stop by it. A push adds to momentum, so what a stop takes is
 * by energy: (γ − 1)c² over how hard it's pushed ([Relativity]).
 *
 * If a world's in the way it goes round by it; if that's the one it's by, out to the side first, slowly, till it's clear of it.
 *
 * Asked each tick for what's to be done ([next]), so that what's gone wrong is put right as it goes. [light] is light's speed, in blocks a second.
 */
class Dash(private val light: Double) {
	enum class Stage { ASIDE, GO, TURN, BRAKE, THERE }

	/** What's to be done now: pushed that [way] (a unit vector), so hard (blocks a second squared; 0: only turned to it); [left] seconds to go, about. */
	class Order(val stage: Stage, val way: DoubleArray, val push: Double, val left: Double)

	/** A world that may be in the way: its middle from the ship, how near that it's not to go, and how near it's to pass if it has to go round it; [by] it: the ship's in its orbit. */
	class Round(val at: DoubleArray, val keep: Double, val wide: Double, val by: Boolean)

	var stage = Stage.GO
		private set

	/** As hard as it's pushed for a short way (blocks a second squared), so that it isn't thrown there in a moment, before it could be steered. */
	private var gentle = 0.0
	private fun gently(far: Double, turns: Double) = far / (turns * GENTLY)
	private var aside: DoubleArray? = null
	private var way = doubleArrayOf(1.0, 0.0, 0.0)

	/**
	 * For a ship with the place it's going [off] from it, going [v] against that, engines that push it [hardest] at the most, that takes [turns] seconds to
	 * turn round, asked each [tick] seconds; there within [near].
	 */
	fun next(off: DoubleArray, v: DoubleArray, hardest: Double, turns: Double, rounds: List<Round>, near: Double, tick: Double = 0.05): Order {
		val far = length(off)
		if (gentle == 0.0) gentle = gently(far, turns)
		return next(off, far, v, min(hardest, gentle), turns, rounds, near, tick)
	}

	private fun next(off: DoubleArray, far: Double, v: DoubleArray, hardest: Double, turns: Double, rounds: List<Round>, near: Double, tick: Double): Order {
		val speed = length(v)
		// (What's left to stop can be done at once.)
		if (speed <= min(hardest, STOPS) * tick && far <= max(2.0 * speed * tick, near)) return Order(Stage.THERE.also { stage = it }, way, 0.0, 0.0)
		val straight = unit(off)
		// (What's in the way, the nearest of them, and which way it goes past it.)
		var to = straight
		var ahead: Round? = null
		var soonest = far
		for (round in rounds) {
			val on = dot(round.at, straight)
			if (on <= 0.0 || on >= soonest) continue
			val out = DoubleArray(3) { straight[it] * on - round.at[it] }
			val misses = length(out)
			if (misses >= round.keep) continue
			soonest = on
			ahead = round
			val aside = if (misses > 1e-6 * round.keep) unit(out) else across(straight)
			to = unit(DoubleArray(3) { round.at[it] + aside[it] * round.wide })
		}
		val blocked = ahead
		if (blocked != null && blocked.by && stage <= Stage.GO) {
			val out = unit(DoubleArray(3) { -blocked.at[it] })
			val way = aside ?: DoubleArray(3) { straight[it] - dot(straight, out) * out[it] }
				.let { if (length(it) > 1e-6) unit(it) else across(out) }.let { t -> unit(DoubleArray(3) { t[it] + OUT * out[it] }) }.also { aside = it }
			stage = Stage.ASIDE
			val goes = dot(v, way)
			val left = left(far, 0.0, hardest, turns) + blocked.keep / SIDLES
			// (Fast enough aside: turned to where it's going meanwhile.)
			if (goes >= SIDLES) return Order(stage, straight, 0.0, left)
			return Order(stage, way, min((SIDLES * 1.05 - goes) / EVENS, hardest), left)
		}
		if (stage == Stage.ASIDE || stage == Stage.THERE) stage = Stage.GO
		val beta = min(speed / light, Relativity.NEAREST)
		val gamma = Relativity.gamma(beta)
		val along = dot(v, to)
		val brakes = SHARE * min(hardest, STOPS)
		val stop = Relativity.energy(beta) * light * light / brakes
		val across = DoubleArray(3) { v[it] - along * to[it] }
		// (Gone past, or hardly going: on again.)
		if (stage != Stage.GO && (along <= 0.0 || far > speed * turns * SLOW + stop)) { stage = Stage.GO; gentle = min(gentle, gently(far, turns)) }
		if (stage == Stage.GO && along > 0.95 * speed && (beta >= CRUISES || stop + speed * turns >= far)) stage = Stage.TURN
		if (stage == Stage.TURN && beta < CRUISES * 0.98 && stop + speed * turns < 0.9 * far) stage = Stage.GO
		if (stage == Stage.TURN && stop >= far) stage = Stage.BRAKE
		val left = left(far, along, hardest, turns)
		fun pushed(ahead: Double, evens: Double, most: Double): Order {
			val aside = DoubleArray(3) { -gamma * across[it] / evens }
			val l = length(aside)
			val k = if (l > most) most / l else 1.0
			val push = DoubleArray(3) { ahead * to[it] + k * aside[it] }
			way = unit(push)
			return Order(stage, way, min(length(push), hardest), left)
		}
		return when (stage) {
			Stage.GO -> pushed(GOES * hardest, EVENS, 0.5 * GOES * hardest)
			Stage.BRAKE -> {
				val needs = Relativity.energy(beta) * light * light / far
				val takes = 2.0 * far / speed
				if (takes < LAST) Order(stage, way, min(needs, hardest), takes) else pushed(-needs, takes / STEERS, LEANS * needs)
			}
			else -> Order(stage, unit(DoubleArray(3) { -v[it] }).also { way = it }, 0.0, left)
		}
	}

	/** About how long it is for a ship [far] from where it's going, that goes [speed] that way already. */
	fun left(far: Double, speed: Double, hardest: Double, turns: Double): Double {
		val hardest = min(hardest, if (gentle == 0.0) gently(far, turns) else gentle)
		val c2 = light * light
		val goes = GOES * hardest; val brakes = SHARE * min(hardest, STOPS)
		val now = Relativity.energy(min(max(speed, 0.0) / light, Relativity.NEAREST))
		// (The fastest it gets to.)
		fun takes(beta: Double) = Relativity.energy(beta).let { it * c2 / brakes + max(it - now, 0.0) * c2 / goes } + beta * light * turns
		var low = 0.0; var high = max(CRUISES, min(speed / light, Relativity.NEAREST))
		if (takes(high) > far) repeat(50) { val m = (low + high) / 2; if (takes(m) < far) low = m else high = m }
		fun momentum(beta: Double) = Relativity.gamma(beta) * beta * light
		val fast = max(high, 1e-12)
		return max(momentum(fast) - momentum(min(max(speed, 0.0) / light, Relativity.NEAREST)), 0.0) / goes + momentum(fast) / brakes + turns + max(far - takes(fast), 0.0) / (fast * light)
	}

	companion object {
		/** As fast as it goes, of light. */
		const val CRUISES = 0.9

		/** How much momentum, for its mass and of [light]'s speed, going [far] from standing at [hardest] takes at the most, stopping there. */
		fun spends(far: Double, hardest: Double, light: Double): Double {
			val gamma = min(1.0 + hardest * far / (light * light) / (1.0 / GOES + 1.0 / SHARE), Relativity.gamma(CRUISES))
			return 2.0 * sqrt(gamma * gamma - 1.0)
		}

		/** How much of its push it goes with, and how much its stop's planned with: what's over is for what goes wrong. */
		private const val GOES = 0.95
		private const val SHARE = 0.6

		/** As hard as it slows, however strong its engines (blocks a second squared): harder, the last of it would be over within a tick, wherever it was. */
		private const val STOPS = 8e6

		/** How fast it goes aside to be clear of the world it's by (blocks a second), and how much of that is outward. */
		private const val SIDLES = 4e4
		private const val OUT = 0.3

		/** How soon it's to be going straight (seconds). */
		private const val EVENS = 8.0

		/** A short way's pushed for this long at least, about (seconds). */
		private const val GENTLY = 15.0

		/** Slowing, how much sooner than it's there; how far it leans for it; and how long before (seconds) it's left as it is. */
		private const val STEERS = 6.0
		private const val LEANS = 0.4
		private const val LAST = 0.6

		/** So many times as long to go as it takes to turn, it's going too slowly to be left at it. */
		private const val SLOW = 3.0

		private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
		private fun length(a: DoubleArray) = sqrt(dot(a, a))
		private fun unit(a: DoubleArray) = length(a).let { l -> if (l > 0.0) DoubleArray(3) { a[it] / l } else doubleArrayOf(1.0, 0.0, 0.0) }

		/** Some way square to [a]. */
		private fun across(a: DoubleArray): DoubleArray = (if (abs(a[1]) < 0.9) doubleArrayOf(-a[2], 0.0, a[0]) else doubleArrayOf(0.0, a[2], -a[1])).let(::unit)
	}
}
