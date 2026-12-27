package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A planet's map charted round a viewer (docs/space.md: the planet ↔ space boundary): the map's place under it ([u]
 * east round, [v] south, each 0 to 1 over the map, as GlobeMaps lays it out: x and z over the planet's square) and its
 * frame there on the globe, [s] out, [e] east, [n] north (right-handed: e × n = s), in the planet's own frame (turned with
 * it, y its axis, north). As the viewer moves it's carried along: each step along the great circle from where it was to
 * where it is, the map's place moved by how far east and north that went (a turn the map's width, a half turn its
 * height) and its frame turned with it, so its east and north are where they were across the step. The same way on
 * both sides, client (the camera, drawing the globe: client/space/Globes) and server (an entity, crossing to the surface
 * there: SurfaceCrossing), each started at the true latitude and longitude under it: so the two agree whatever the steps
 * (along a great circle the carrying's exact).
 *
 * Longitude λ is atan2(z, x) in the planet's frame; east is the way it falls (seen from over the north pole, anticlockwise),
 * so u is −λ / 2π. The planet turns east: its frame is the level's turned back by its spin ([toPlanet]).
 *
 * Over a planet whose ground folds ([globe]: its ground is a map of all of its globe) nothing's carried: the map's place is
 * the one that's really there, east and north the ground's own, so any two charts there are alike however they came.
 */
class GlobeChart(val globe: GuyouMap? = null) {
	/** Out from the planet's centre to under the viewer; east; north (the planet's frame). */
	val s = DoubleArray(3)
	val e = DoubleArray(3)
	val n = DoubleArray(3)

	/** The map's place under the viewer (each wrapped into 0 to 1). */
	var u = 0.0
		private set
	var v = 0.0
		private set

	/** Whether it's been started (a first [follow], or [startAt]). */
	var started = false
		private set

	/**
	 * Moved to the viewer [toViewer] (from the planet's centre, along the level's axes; any length), the planet turned
	 * [spin]. The first time, started at the true latitude and longitude under it; and so again after a jump (a step of
	 * more than [jump] radians: a teleport, not a flight), so two charts that sampled a jump differently agree after it.
	 */
	fun follow(toViewer: DoubleArray, spin: Double, jump: Double = JUMP) {
		val now = toPlanet(toViewer, spin)
		if (!normalise(now)) return
		if (globe != null) {
			val at = DoubleArray(2)
			globe.toGround(-now[0], now[2], now[1], at)
			return over(globe, at[0], at[1])
		}
		if (!started || acos(dot(s, now).coerceIn(-1.0, 1.0)) > jump) {
			val lambda = atan2(now[2], now[0])
			val phi = asin(now[1].coerceIn(-1.0, 1.0))
			set(now, lambda, -lambda / (2 * PI), 0.5 - phi / PI)
			return
		}
		val cosine = dot(s, now).coerceIn(-1.0, 1.0)
		val angle = acos(cosine)
		if (angle < 1e-12) return
		// (The step's way at s: toward now, across s.)
		val way = DoubleArray(3) { now[it] - cosine * s[it] }
		if (!normalise(way)) return
		u += angle * dot(way, e) / (2 * PI)
		v -= angle * dot(way, n) / PI
		u -= floor(u); v -= floor(v)
		// (Its frame turned along the great circle: s to now, way on to its turned self; what's across the circle kept.)
		val c = cos(angle); val sn = sin(angle)
		val wayAfter = DoubleArray(3) { way[it] * c - s[it] * sn }
		for (f in arrayOf(e, n)) {
			val along = dot(f, way)
			for (k in 0..2) f[k] += along * (wayAfter[k] - way[k])
		}
		for (k in 0..2) s[k] = now[k]
		orthonormalise()
	}

	/** A chart as this one is now, carried on by itself (to where a thing's going: SurfaceCrossing, BoundaryPatches). */
	fun copy(): GlobeChart = GlobeChart(globe).also { c ->
		for (k in 0..2) { c.s[k] = s[k]; c.e[k] = e[k]; c.n[k] = n[k] }
		c.u = u; c.v = v; c.started = started
	}

	/** As another was: the map's place ([u], [v]) under it, [s] out and [e] east there (the planet's frame). */
	fun take(u: Double, v: Double, s: DoubleArray, e: DoubleArray) {
		for (k in 0..2) { this.s[k] = s[k]; this.e[k] = e[k] }
		this.u = u; this.v = v
		normalise(this.s)
		orthonormalise()
		started = true
	}

	/** How far this chart is from [other], both of the same viewer (radians): the map's place under it, or its turn there. */
	fun apart(other: GlobeChart): Double {
		fun round(a: Double) = abs(a - a.roundToLong())
		return maxOf(2 * PI * round(u - other.u), PI * round(v - other.v), sqrt((0..2).sumOf { (e[it] - other.e[it]) * (e[it] - other.e[it]) }))
	}

	/** Started at the map's place ([u], [v]): its true latitude and longitude, east and north true there. */
	fun startAt(u: Double, v: Double) {
		val uu = u - floor(u)
		val vv = v - floor(v)
		if (globe != null) return over(globe, (uu - 0.5) * 2.0 * globe.half, (vv - 0.5) * globe.half)
		val lambda = -2 * PI * uu
		val phi = PI / 2 - PI * vv
		val out = doubleArrayOf(cos(phi) * cos(lambda), sin(phi), cos(phi) * sin(lambda))
		set(out, lambda, uu, vv)
	}

	/** Over ([x], [z]) on the ground of [globe]. */
	private fun over(globe: GuyouMap, x: Double, z: Double) {
		val f = DoubleArray(9)
		globe.frame(x, z, f)
		// (Its axes, x out through the ground's middle, y east of it and z north, as the planet's: the ground's middle half way round.)
		for ((at, to) in listOf(0 to s, 3 to e, 6 to n)) { to[0] = -f[at]; to[1] = f[at + 2]; to[2] = f[at + 1] }
		u = x / (2.0 * globe.half) + 0.5
		v = z / globe.half + 0.5
		u -= floor(u); v -= floor(v)
		started = true
	}

	private fun set(out: DoubleArray, lambda: Double, u: Double, v: Double) {
		for (k in 0..2) s[k] = out[k]
		e[0] = sin(lambda); e[1] = 0.0; e[2] = -cos(lambda)
		this.u = u - floor(u); this.v = v - floor(v)
		orthonormalise()
		started = true
	}

	/** [e] kept at right angles to [s], [n] made from them: s × e (at longitude 0, (1, 0, 0) × (0, 0, −1) is up). */
	private fun orthonormalise() {
		val d = dot(e, s)
		for (k in 0..2) e[k] -= d * s[k]
		if (!normalise(e)) {
			// (Right over a pole: any way round will do for east.)
			e[0] = 1.0; e[1] = 0.0; e[2] = 0.0
			val d2 = dot(e, s)
			for (k in 0..2) e[k] -= d2 * s[k]
			normalise(e)
		}
		n[0] = s[1] * e[2] - s[2] * e[1]; n[1] = s[2] * e[0] - s[0] * e[2]; n[2] = s[0] * e[1] - s[1] * e[0]
	}

	/**
	 * Grid point ([i] of [bands] from the chart's north, [j] of [lon] round from behind) charted: its way out (along the
	 * level's axes, the planet turned [spin]) into [way], its map's place into [uv] at [at] (past the map's ends: it
	 * repeats). Its middle's under the viewer, its poles at the top and bottom as the viewer sees it.
	 */
	fun point(i: Int, bands: Int, j: Int, lon: Int, spin: Double, way: DoubleArray, uv: DoubleArray, at: Int) {
		val phi = PI / 2 - PI * i / bands
		val lambda = -PI + 2 * PI * j / lon
		val a = cos(phi) * cos(lambda); val b = cos(phi) * sin(lambda); val h = sin(phi)
		val own = DoubleArray(3) { a * s[it] + b * e[it] + h * n[it] }
		toLevel(own, spin, way)
		uv[at] = u + lambda / (2 * PI)
		uv[at + 1] = v - phi / PI
	}

	/** [s], [e] and [n] along the level's axes (the planet turned [spin]), into [out] (9: s, then e, then n). */
	fun frame(spin: Double, out: DoubleArray) {
		val t = DoubleArray(3)
		for ((at, f) in listOf(0 to s, 3 to e, 6 to n)) {
			toLevel(f, spin, t)
			for (k in 0..2) out[at + k] = t[k]
		}
	}

	companion object {
		/**
		 * A step this long (radians round the planet) is a jump, not a flight: a thousandth, over a kilometre round
		 * Earth's globe; a tick of low orbit's some fifty blocks.
		 */
		const val JUMP = 1e-3

		/** [v] (along the level's axes) in the planet's own frame, the planet turned [spin] east. */
		fun toPlanet(v: DoubleArray, spin: Double): DoubleArray {
			val c = cos(spin); val sn = sin(spin)
			return doubleArrayOf(v[0] * c - v[2] * sn, v[1], v[0] * sn + v[2] * c)
		}

		/** [v] (in the planet's own frame) along the level's axes, the planet turned [spin] east, into [out]. */
		fun toLevel(v: DoubleArray, spin: Double, out: DoubleArray) {
			val c = cos(spin); val sn = sin(spin)
			val x = v[0] * c + v[2] * sn
			val z = -v[0] * sn + v[2] * c
			out[0] = x; out[1] = v[1]; out[2] = z
		}

		/**
		 * The way out from a planet's centre at its map's place ([u], [v]; its own latitude and longitude, not a
		 * chart's), along the level's axes, the planet turned [spin], into [out].
		 */
		fun wayAt(u: Double, v: Double, spin: Double, out: DoubleArray) {
			val lambda = -2 * PI * u
			val phi = PI / 2 - PI * v
			toLevel(doubleArrayOf(cos(phi) * cos(lambda), sin(phi), cos(phi) * sin(lambda)), spin, out)
		}

		private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

		private fun normalise(v: DoubleArray): Boolean {
			val l = sqrt(dot(v, v))
			if (l < 1e-12 || !l.isFinite()) return false
			for (k in 0..2) v[k] /= l
			return true
		}
	}
}
