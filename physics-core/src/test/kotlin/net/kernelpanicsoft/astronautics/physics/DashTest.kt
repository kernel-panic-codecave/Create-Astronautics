package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.galaxy.Dash
import net.kernelpanicsoft.astronautics.physics.galaxy.Relativity
import kotlin.math.acos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.cos
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertTrue

/** Going somewhere at impulse (Dash), flown by a ship that turns as slowly as one does and points a little off. */
class DashTest {
	private val light = 3e8
	private val tick = 0.05

	private class World(val at: DoubleArray, val radius: Double, val keep: Double, val wide: Double)
	private class Flown(val seconds: Double, val fastest: Double, val off: Double, val speed: Double, val nearest: Double, val guessed: Double)

	private fun fly(name: String, from: DoubleArray, to: DoubleArray, moves: DoubleArray, hardest: Double, near: Double, worlds: List<World> = emptyList(), round: World? = null): Flown {
		val dash = Dash(light)
		val r = from.copyOf()
		var v = DoubleArray(3)
		val nose = doubleArrayOf(0.0, 1.0, 0.0)
		val at = to.copyOf()
		var t = 0.0
		var fastest = 0.0
		var nearest = Double.POSITIVE_INFINITY
		var guessed = 0.0
		var stage: Dash.Stage? = null
		while (t < 40_000) {
			val off = DoubleArray(3) { at[it] - r[it] }
			val going = DoubleArray(3) { v[it] - moves[it] }
			val order = dash.next(off, going, hardest, 60.0, worlds.map { w -> DoubleArray(3) { w.at[it] - r[it] }.let { Dash.Round(it, w.keep, w.wide, length(it) < 10 * w.radius) } }, near)
			if (order.stage != stage) println("$name: ${order.stage} at ${"%.1f".format(t)} s, ${"%.3e".format(length(off))} off going ${"%.3e".format(length(going))}, ${"%.0f".format(order.left)} s left").also { stage = order.stage }
			if (t == 0.0) guessed = order.left
			if (order.stage == Dash.Stage.THERE) return Flown(t, fastest, length(off), length(going), nearest, guessed)
			// (Turned as far as it can in a tick, nearly there more slowly; a hair off.)
			val angle = acos(dot(nose, order.way).coerceIn(-1.0, 1.0))
			if (angle > 1e-9) {
				val by = min(min(0.12 * tick, angle * tick / 0.4), angle)
				val square = DoubleArray(3) { order.way[it] - dot(nose, order.way) * nose[it] }.let { s -> if (length(s) < 1e-9) doubleArrayOf(nose[1], -nose[0], 0.0) else s }.let { s -> val l = length(s); DoubleArray(3) { s[it] / l } }
				for (k in 0..2) nose[k] = nose[k] * cos(by) + square[k] * sin(by)
				length(nose).let { l -> for (k in 0..2) nose[k] /= l }
			}
			val wobble = 0.003 * sin(t / 7.0)
			val points = doubleArrayOf(nose[0] + wobble * nose[1], nose[1] - wobble * nose[0], nose[2] + wobble).let { p -> val l = length(p); DoubleArray(3) { p[it] / l } }
			if (order.push > 0.0 && dot(points, order.way) > 0.9) v = Relativity.pushed(DoubleArray(3) { v[it] / light }, points, min(order.push, hardest) * tick / light).let { b -> DoubleArray(3) { b[it] * light } }
			for (w in worlds) {
				// (Where it's nearest it on its way this tick.)
				val a = DoubleArray(3) { r[it] - w.at[it] }
				val s = (-dot(a, v) / dot(v, v).coerceAtLeast(1e-9)).coerceIn(0.0, tick)
				nearest = min(nearest, length(DoubleArray(3) { a[it] + v[it] * s }) / w.radius)
			}
			for (k in 0..2) { r[k] += v[k] * tick; at[k] += moves[k] * tick }
			t += tick
			fastest = kotlin.math.max(fastest, length(v) / light)
		}
		error("$name never got there: ${dash.stage}, ${length(DoubleArray(3) { at[it] - r[it] })} off going ${length(v)}")
	}

	private fun check(name: String, flown: Flown, near: Double, within: Double) {
		println("$name: ${"%.0f".format(flown.seconds)} s (guessed ${"%.0f".format(flown.guessed)}), at most ${"%.3f".format(flown.fastest)} of light, ${"%.0f".format(flown.off)} blocks off, going ${"%.0f".format(flown.speed)}, no nearer than ${flown.nearest} radii")
		assertTrue(flown.off <= near && flown.nearest > 1.03 && flown.seconds < within && flown.fastest < 0.92, name)
	}

	private val earth = World(doubleArrayOf(0.0, 0.0, 0.0), 1.27e6, 1.05 * 1.27e6, 2.0 * 1.27e6)

	@Test
	fun toMars() {
		val far = 7e10
		check("Mars", fly("Mars", doubleArrayOf(1.4e6, 0.0, 0.0), doubleArrayOf(0.8 * far, 0.01 * far, 0.6 * far), doubleArrayOf(-4000.0, 0.0, 5000.0), 2.9e6, 3e4, listOf(earth)), 3e4, 900.0)
	}

	@Test
	fun toTheMoonFromBehindTheEarth() {
		val moon = doubleArrayOf(-7.7e7, 0.0, 0.0)
		val worlds = listOf(earth, World(moon, 3.5e5, 0.97 * 3.9e5, 0.7e6))
		check("Moon", fly("Moon", doubleArrayOf(1.35e6, 0.0, 1e3), DoubleArray(3) { moon[it] + (if (it == 2) 3.9e5 else 0.0) }, doubleArrayOf(0.0, 0.0, 700.0), 2.9e6, 1.5e4, worlds), 1.5e4, 500.0)
	}

	@Test
	fun pastTheSunToNeptune() {
		val sun = World(doubleArrayOf(1.4e11, 0.0, 1e7), 1.39e8, 3.0 * 1.39e8, 5.0 * 1.39e8)
		check("Neptune", fly("Neptune", doubleArrayOf(-1.4e6, 0.0, 0.0), doubleArrayOf(4.2e12, 1e10, 0.0), doubleArrayOf(0.0, 0.0, 1000.0), 2.9e6, 1e5, listOf(earth, sun)), 1e5, 17_000.0)
	}

	@Test
	fun weakAndStrongEngines() {
		for (hardest in listOf(1.5e5, 3e7)) check("$hardest", fly("$hardest", doubleArrayOf(1.4e6, 0.0, 0.0), doubleArrayOf(3e10, 0.0, 2e10), doubleArrayOf(0.0, 3000.0, 0.0), hardest, 3e4, listOf(earth)), 3e4, 4000.0)
	}

	private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
	private fun length(a: DoubleArray) = sqrt(dot(a, a))
}
