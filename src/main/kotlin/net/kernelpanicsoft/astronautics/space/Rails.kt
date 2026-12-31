package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.physics.galaxy.DebrisField
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.RingRocks
import org.joml.Quaterniond
import org.joml.Vector3d
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Rocks' rails as one level has them: where each is in it now, or a little on. By the rails alone, so the same on either side.
 */
interface Rails {
	val icy: Boolean

	/** One rock's: its blocks' middle [at] so many ticks from now, and how it's turned then ([facing]). */
	class Rail(val rock: DebrisField.Rock, val at: (Double) -> Vector3d, val facing: (Double) -> Quaterniond)

	/** Rock [index]'s; null if there's none such. */
	fun of(index: Long): Rail?

	/** Those within [reach] (their own radius more) of any of [spots]. */
	fun near(spots: List<Vector3d>, reach: Double): List<Rail>

	/** [field]'s, its middle at [middle], at [ticks] of the level's time. */
	class OfField(private val field: DebrisField, private val middle: Vector3d, private val ticks: Double) : Rails {
		override val icy get() = field.icy
		private val now = Debris.turned(field, ticks)

		private fun rail(rock: DebrisField.Rock): Rail {
			fun turned(ahead: Double) = if (ahead == 0.0) now else Debris.turned(field, ticks + ahead)
			return Rail(rock, { turned(it).transform(Vector3d(rock.at)).add(middle) }, { Quaterniond(turned(it)).mul(Quaterniond(rock.turn[0], rock.turn[1], rock.turn[2], rock.turn[3])) })
		}

		override fun of(index: Long): Rail? = field.rocks.getOrNull(index.toInt())?.let(::rail)

		val all: List<Rail> get() = this.field.rocks.map(::rail)

		override fun near(spots: List<Vector3d>, reach: Double): List<Rail> {
			if (spots.none { it.distance(middle) < field.outer + reach + field.biggest }) return emptyList()
			return field.rocks.filter { rock -> now.transform(Vector3d(rock.at)).add(middle).let { at -> spots.any { it.distance(at) < reach + rock.radius } } }.map(::rail)
		}
	}

	/** Those of a giant's rings, [rocks], in a frame falling round it whose origin's [from] the giant's middle (true blocks, at a time), at [t] of play time. */
	class OfRings(private val rocks: RingRocks, private val from: (Double) -> DoubleArray, val t: Double) : Rails {
		override val icy get() = rocks.rings.icy
		private val origin = from(t)

		/** Where a place [at] from the giant's middle at [then] has got to by now, going round with them. */
		fun carried(at: Vector3d, then: Double): Vector3d {
			val p = rocks.rings.pole
			return Vector3d(at).rotateAxis(rocks.rate(at.length()) * (t - then), p[0], p[1], p[2])
		}

		/** [spot]'s place from the giant's middle. */
		fun out(spot: Vector3d): Vector3d = Vector3d(origin[0] + spot.x, origin[1] + spot.y, origin[2] + spot.z)

		/** The rocks within [reach] of [spot], wherever they've gone since. */
		fun placed(spot: Vector3d, reach: Double): List<RingRocks.Placed> {
			val p = rocks.rings.own(out(spot).let { doubleArrayOf(it.x, it.y, it.z) })
			return rocks.near(sqrt(p[0] * p[0] + p[2] * p[2]), atan2(-p[2], p[0]), p[1], reach, t)
		}

		fun rail(placed: RingRocks.Placed): Rail {
			val turn = Quaterniond(placed.rock.turn[0], placed.rock.turn[1], placed.rock.turn[2], placed.rock.turn[3])
			return Rail(placed.rock, { ahead ->
				val then = t + ahead / 20.0
				val o = if (ahead == 0.0) origin else from(then)
				rocks.at(placed, then).let { Vector3d(it[0] - o[0], it[1] - o[1], it[2] - o[2]) }
			}, { Quaterniond(turn) })
		}

		override fun of(index: Long): Rail? = rocks.rock(index)?.let(::rail)

		override fun near(spots: List<Vector3d>, reach: Double): List<Rail> {
			val found = LinkedHashMap<Long, Rail>()
			for (spot in spots) {
				for (placed in placed(spot, reach + RingRocks.LANE)) {
					if (placed.index in found) continue
					val rail = rail(placed)
					if (rail.at(0.0).distance(spot) < reach + placed.rock.radius) found[placed.index] = rail
				}
			}
			return found.values.toList()
		}
	}

	companion object {
		/** How much faster or slower than the rings round it a frame may go for their rocks to be there for it (blocks a second). */
		const val PACE = 60.0

		/** How far over or under rings a frame has their rocks to be looked for. */
		private const val OVER = 6000.0

		/** The rings' rocks round what [frame] falls round, as it has them at [t]; null if it's by none, or not going round with them, or it's ahead of everyone's time. */
		fun ofRings(galaxy: Galaxy, frame: LocalFrames.Frame, t: Double): Pair<LocalFrames.Rings, OfRings>? {
			if (frame.ahead != 0.0) return null
			val (star, path) = SphereFrames.mapOf(frame.parent) ?: return null
			val rocks = PlanetRings.rocks(galaxy, star, path) ?: return null
			val grid = Grid.scale(galaxy, frame.parent)
			val r = DoubleArray(3)
			val v = DoubleArray(3)
			frame.at(t, r, v)
			val at = rocks.rings.own(DoubleArray(3) { r[it] * grid })
			val out = sqrt(at[0] * at[0] + at[2] * at[2])
			if (abs(at[1]) > OVER || out < rocks.rings.inner * rocks.radius - OVER || out > rocks.rings.outer * rocks.radius + OVER) return null
			// (Going round east: from x toward −z.)
			val going = rocks.rings.own(DoubleArray(3) { v[it] * grid })
			val speed = rocks.rate(out)
			if (Vector3d(going[0] - speed * at[2], going[1], going[2] + speed * at[0]).length() > PACE) return null
			return LocalFrames.Rings(star, path) to OfRings(rocks, { then -> DoubleArray(3).also { frame.at(then, it, null) }.also { for (k in 0..2) it[k] *= grid } }, t)
		}
	}
}
