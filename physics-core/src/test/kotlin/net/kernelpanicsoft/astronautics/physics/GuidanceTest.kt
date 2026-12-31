package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.galaxy.Conic
import net.kernelpanicsoft.astronautics.physics.galaxy.Guidance
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Up to orbit and down again round Earth as the game has it (its radius a fifth of the real one's, a day of nine hours), flown a twentieth of a second at a time. */
class GuidanceTest {
	private val radius = 1.274e6
	private val gm = 9.81 * radius * radius
	private val turn = 2 * PI / (9 * 3600.0)
	private val guidance = Guidance(gm, turn)
	private val shell = 1.025 * radius

	private fun length(a: DoubleArray) = sqrt(a.sumOf { it * it })

	private fun fly(r: DoubleArray, v: DoubleArray, push: Guidance.Push) = fly(r, v, DoubleArray(3) { push.thrust[it] + push.lift * r[it] / length(r) })

	private fun fly(r: DoubleArray, v: DoubleArray, thrust: DoubleArray) {
		val dt = 0.05
		val d = length(r)
		for (k in 0..2) v[k] += dt * (thrust[k] - gm * r[k] / (d * d * d))
		for (k in 0..2) r[k] += dt * v[k]
	}

	private fun at(latitude: Double, longitude: Double, d: Double) = doubleArrayOf(d * cos(latitude) * cos(longitude), d * sin(latitude), -d * cos(latitude) * sin(longitude))

	@Test
	fun risesToOrbit() {
		// (With no more than a third of its weight to push with, but for antigravity to carry it.)
		for ((most, carry) in listOf(12.0 to 0.0, 20.0 to 0.0, 40.0 to 0.0, 3.0 to 12.0, 6.0 to 7.0, 20.0 to 12.0)) for (latitude in listOf(0.0, 0.8, 1.5)) {
			val guidance = Guidance(gm, turn, carry)
			val r = at(latitude, 1.0, radius)
			val v = guidance.ground(r)
			val to = 1.04 * radius
			var t = 0.0
			val north = guidance.round(r, v)
			while (t < 6000.0) {
				val push = guidance.rise(r, v, most, to, 1.002 * shell, north) ?: break
				assertTrue(push.lift in 0.0..minOf(carry, gm / length(r).let { it * it }) + 1e-9, "held up by ${push.lift}")
				assertTrue(length(push.thrust) < 1.05 * most, "pushed ${length(push.thrust)} of $most")
				if (push.left < 0.05) break
				fly(r, v, push)
				assertTrue(length(r) > 0.9999 * radius, "into the ground after $t s")
				t += 0.05
			}
			val conic = Conic(r, v, gm, 0.0)
			println("risen with $most and $carry from $latitude in $t s: ${conic.periapsis / radius} to ${conic.apoapsis / radius}")
			assertTrue(conic.periapsis > 1.03 * radius && conic.apoapsis < 1.05 * radius, "${conic.periapsis / radius} to ${conic.apoapsis / radius} after $t")
		}
	}

	@Test
	fun plansTheOrbitItRisesTo() {
		// (Flown askew too, always a little to the north of where it's to push.)
		for ((most, askew) in listOf(15.0 to 0.0, 24.5 to 0.0, 40.0 to 0.0, 24.5 to 0.07)) for (latitude in listOf(0.0, 0.8)) {
			val r = at(latitude, 1.0, radius)
			val to = 1.04 * radius
			val (after, there, going) = guidance.risen(r, 24.5, to, 1.002 * shell)
			val planned = Conic(there, going, gm, after)
			val v = guidance.ground(r)
			var t = 0.0
			val north = guidance.round(r, v)
			while (t < 3000.0) {
				val push = guidance.rise(r, v, most, to, 1.002 * shell, north) ?: break
				if (push.left < 0.05) break
				fly(r, v, DoubleArray(3) { cos(askew) * push.thrust[it] + sin(askew) * length(push.thrust) * north[it] })
				t += 0.05
			}
			val conic = Conic(r, v, gm, t)
			val p = DoubleArray(3); val q = DoubleArray(3)
			// (Where it'd be then, a lap on: ahead of or behind where it is, and out of its plane.)
			planned.at(t, p, q)
			val apart = length(DoubleArray(3) { p[it] / length(p) - r[it] / length(r) })
			println("with $most from $latitude, $askew askew: planned in $after s, there in $t; $apart round")
			assertTrue(apart < if (most == 24.5) 0.05 else 0.35, "$apart")
			// (A burn planned a lap and a bit on is over the same place.)
			val burn = after + 1.3 * planned.period
			planned.at(burn, p, null)
			val again = guidance.again(conic, p, t + 70.0, burn)
			conic.at(again, q, null)
			val off = length(DoubleArray(3) { p[it] / length(p) - q[it] / length(q) })
			println("   burn at $burn made at $again, $off off")
			assertTrue(off < 0.06 && abs(again - burn) < 0.1 * planned.period && again > t + 70.0)
			// (One so soon that it'd be past goes a lap on.)
			assertTrue(guidance.again(conic, r, t + 70.0, t) > t + 0.9 * conic.period)
		}
	}

	@Test
	fun comesDownOverItsPlace() {
		for ((most, carry) in listOf(13.0 to 0.0, 20.0 to 0.0, 40.0 to 0.0, 5.0 to 12.0, 13.0 to 12.0)) for ((latitude, tilt) in listOf(0.0 to 0.0, 0.3 to 0.5, 0.9 to 0.2)) {
			val guidance = Guidance(gm, turn, carry)
			val d = 1.04 * radius
			val speed = sqrt(gm / d)
			var conic = Conic(doubleArrayOf(d, 0.0, 0.0), doubleArrayOf(0.0, speed * sin(tilt), -speed * cos(tilt)), gm, 0.0)
			val high = 1.0015 * shell
			val site = at(latitude, 4.0, high)
			val r = DoubleArray(3); val v = DoubleArray(3)
			val (burn, _, over) = assertNotNull(guidance.over(conic, 0.0, 100.0, site, 14))
			conic.at(burn.time, r, v)
			val turned = burn.change(r, v).let { d -> DoubleArray(3) { v[it] + d[it] } }
			conic = Conic(r.copyOf(), turned, gm, burn.time)
			val from = burn.time
			val (start, takes) = assertNotNull(guidance.start(conic, from, guidance.turned(site, from), 100.0, most, over - from + 0.1 * conic.period), "nowhere to start braking with $most")
			conic.at(start, r, v)
			var t = start
			var hardest = 0.0
			var lowest = 10.0
			val end = start + takes
			while (t < end - 0.5) {
				val push = guidance.brake(r, v, guidance.turned(site, t), 100.0, end - t)
				hardest = maxOf(hardest, length(push.thrust))
				fly(r, v, push)
				lowest = minOf(lowest, length(r) / shell)
				t += 0.05
			}
			while (t < end) { val g = gm / length(r).let { it * it }; fly(r, v, DoubleArray(3) { g * r[it] / length(r) }); t += 0.05 }
			val there = guidance.turned(site, end)
			val off = length(DoubleArray(3) { r[it] - there[it] })
			val ground = guidance.ground(r)
			val drift = length(DoubleArray(3) { v[it] - ground[it] + 100.0 * r[it] / length(r) })
			println("down with $most and $carry to $latitude, tilt $tilt: turned by ${burn.size}, started ${over - start} before it, for $takes s; hardest ${hardest / most}, lowest $lowest; $off off, drifting $drift")
			assertTrue(off < 300.0 && drift < 0.5 * most + 5.0 && hardest < most && lowest > 1.0)
		}
	}
}
