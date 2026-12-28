package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.exp
import kotlin.math.floor

/** What sort of remnant a dead star's left, beyond its [StellarKind]: some are far from quiet. */
class RemnantSort(val id: String, val description: String) {
	companion object {
		val QUIET = RemnantSort("quiet", "")

		/** A black hole feeding: a disk round it. */
		val FED = RemnantSort("fed", "a black hole with a glowing disk")

		/** One feeding hard: a disk, and jets out of it both ways along its axis. */
		val MICROQUASAR = RemnantSort("microquasar", "a microquasar: a black hole throwing out jets")

		/** A galaxy's core so. */
		val QUASAR = RemnantSort("quasar", "a quasar")

		/** A neutron star whose magnetic poles' beams sweep round as it turns. */
		val PULSAR = RemnantSort("pulsar", "a pulsar")

		/** One spun up by what it's taken from a companion: hundreds of turns a second, its beams a blur. */
		val MILLISECOND = RemnantSort("millisecond_pulsar", "a millisecond pulsar")

		/** One with a field a thousand times a pulsar's: slow, hot, and given to flares. */
		val MAGNETAR = RemnantSort("magnetar", "a magnetar")
	}
}

/**
 * What a dead star's remnant is besides its mass and size, from its system's seed: its [sort]; how fast it [spin]s (a hole's
 * a/M); how brightly a black hole's fed ([feeding]: of the most it can be, Eddington's; 0 for no disk); how long a neutron
 * star takes to turn ([turn], seconds) with its magnetic poles how far from those it turns about ([tilt], radians).
 */
class CompactBody(val sort: RemnantSort, val spin: Double, val feeding: Double, val turn: Double, val tilt: Double, private val seed: Long) {
	/**
	 * How strongly a magnetar's flaring at play time [t] (seconds), 0 to 1: once in every [FLARE_EVERY], at a moment and as
	 * strongly as its seed has it, up in a moment and dying away over some seconds. The same on server and client.
	 */
	fun flare(t: Double): Double {
		if (sort !== RemnantSort.MAGNETAR) return 0.0
		val n = floor(t / FLARE_EVERY).toLong()
		var most = 0.0
		// (The last one may not have died away yet.)
		for (k in n - 1..n) {
			val random = SeededRandom(Hash.of(seed, 0xF1A6EL, k))
			val since = t - (k + random.nextDouble()) * FLARE_EVERY
			val strength = random.range(0.4, 1.0)
			if (since >= 0.0) most = maxOf(most, strength * (1.0 - exp(-since / FLARE_RISE)) * exp(-since / FLARE_FALL))
		}
		return most
	}

	companion object {
		/**
		 * How many of each are lively: far more than real ones, which are so for a few million years of billions, or there'd be
		 * hardly any to find. Of black holes, those with a disk, and of those, with jets; of neutron stars, magnetars and
		 * pulsars, and of those with company, the ones spun up.
		 */
		const val FED = 0.25
		const val JETS = 0.4
		const val MAGNETARS = 0.12
		const val PULSARS = 0.45
		const val SPUN_UP = 0.4

		/** How many galaxies' cores are quasars. */
		const val QUASARS = 0.125

		/** The central black hole's spin, and its disk's light in most galaxies: turning fast, hardly fed. */
		const val CORE_SPIN = 0.9
		const val CORE_FEEDING = 0.08

		/** How often a magnetar flares, how long it takes to rise and to fall (seconds). */
		const val FLARE_EVERY = 45.0
		const val FLARE_RISE = 0.3
		const val FLARE_FALL = 5.0

		/** How big a neutron star is, or a black hole's horizon, in its Schwarzschild radii: as its star has it ([Star.radius] against 2GM/c²). */
		fun size(mass: Double, radius: Double): Double = radius / (Stellar.HORIZON_PER_SUN * mass)

		/** Whether [kind]'s as small as its horizon, or nearly: its size is by that, not by a star's. */
		fun near(kind: StellarKind): Boolean = kind === StellarKind.NEUTRON_STAR || kind === StellarKind.BLACK_HOLE

		/** Star [index] (0 the primary) of [star]'s system's. */
		fun of(galaxy: Galaxy, star: Star, index: Int = 0): CompactBody {
			val seed = Hash.of(galaxy.seed, 0xC0DEL, star.id, index.toLong())
			val random = SeededRandom(seed)
			if (star.id == StarId.CORE) {
				val quasar = random.chance(QUASARS)
				return CompactBody(if (quasar) RemnantSort.QUASAR else RemnantSort.QUIET, CORE_SPIN, if (quasar) 1.0 else CORE_FEEDING, 1.0, 0.0, seed)
			}
			val spin = random.range(0.0, 0.95)
			val roll = random.nextDouble()
			val much = random.nextDouble()
			val tilt = random.range(0.3, 1.2)
			val slow = random.nextDouble()
			val kind = if (index == 0) star.kind else star.companions[index - 1].kind
			if (kind === StellarKind.BLACK_HOLE) {
				val sort = if (roll < FED * JETS) RemnantSort.MICROQUASAR else if (roll < FED) RemnantSort.FED else RemnantSort.QUIET
				// (Jets come of a hole turning fast.)
				return CompactBody(sort, if (sort === RemnantSort.MICROQUASAR) maxOf(spin, 0.7) else spin,
					if (sort === RemnantSort.QUIET) 0.0 else if (sort === RemnantSort.FED) 0.15 + 0.45 * much else 0.6 + 0.4 * much, 1.0, 0.0, seed)
			}
			if (kind !== StellarKind.NEUTRON_STAR) return CompactBody(RemnantSort.QUIET, 0.0, 0.0, 1.0, tilt, seed)
			if (star.companions.isNotEmpty() && roll < SPUN_UP) return CompactBody(RemnantSort.MILLISECOND, 0.4, 0.0, 0.0015 + 0.008 * much, tilt, seed)
			if (much < MAGNETARS) return CompactBody(RemnantSort.MAGNETAR, 0.0, 0.0, 5.0 + 7.0 * slow, tilt, seed)
			if (much < MAGNETARS + PULSARS) return CompactBody(RemnantSort.PULSAR, 0.0, 0.0, 1.0 + 3.0 * slow, tilt, seed)
			return CompactBody(RemnantSort.QUIET, 0.0, 0.0, 4.0 + 8.0 * slow, tilt, seed)
		}

		/** What star [index] of [star]'s system is, in words. */
		fun describe(galaxy: Galaxy, star: Star, index: Int = 0): String =
			of(galaxy, star, index).sort.description.ifEmpty { (if (index == 0) star.kind else star.companions[index - 1].kind).description }
	}
}
