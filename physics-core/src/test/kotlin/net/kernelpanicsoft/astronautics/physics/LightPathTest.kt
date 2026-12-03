package net.kernelpanicsoft.astronautics.physics

import kotlinx.coroutines.runBlocking
import net.kernelpanicsoft.astronautics.physics.compile.FieldCompiler
import net.kernelpanicsoft.astronautics.physics.compile.FieldSet
import net.kernelpanicsoft.astronautics.physics.field.KerrHole
import net.kernelpanicsoft.astronautics.physics.field.SourceInstance
import net.kernelpanicsoft.astronautics.physics.geodesic.HamiltonianRay
import net.kernelpanicsoft.astronautics.physics.geodesic.NullRay
import net.kernelpanicsoft.astronautics.physics.integrate.LightPath
import net.kernelpanicsoft.astronautics.physics.spacetime.field.ComposedSpacetime
import net.kernelpanicsoft.astronautics.physics.spacetime.field.KerrSource
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertTrue

/** The light integrator on compiled fields, against the one on hand-written metrics it replaces. */
class LightPathTest {
	private val m = 1.0
	private val a = 0.9

	private val field = FieldSet(listOf(SourceInstance(KerrHole, doubleArrayOf(0.0, 0.0, 0.0), doubleArrayOf(m, 0.0, 0.0, a))), FieldCompiler::compile)
	private val light = LightPath(field)
	private val reference = HamiltonianRay(ComposedSpacetime(listOf(KerrSource(0.0, 0.0, 0.0, m, a))))

	/** Where a polyline first gets [radius] from the origin, or null. */
	private fun crossing(points: List<DoubleArray>, radius: Double): DoubleArray? {
		for (i in 1 until points.size) {
			val p = points[i]
			if (sqrt(p[0] * p[0] + p[1] * p[1] + p[2] * p[2]) < radius) continue
			val q = points[i - 1]
			val rq = sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2])
			val rp = sqrt(p[0] * p[0] + p[1] * p[1] + p[2] * p[2])
			val t = ((radius - rq) / (rp - rq)).coerceIn(0.0, 1.0)
			return DoubleArray(3) { q[it] + (p[it] - q[it]) * t }
		}
		return null
	}

	private fun points(path: LightPath.Path): List<DoubleArray> = List(path.size) { path.point(it, DoubleArray(3)) }

	@Test
	fun matchesTheHamiltonianRayThroughKerr() {
		// Light sent out from 30 M past the hole, at impact parameters through its photon orbits: the same point on a
		// sphere of 60 M as the old tracer's (through the hand-written Kerr metric), or both dark.
		val origin = doubleArrayOf(-30.0, 0.0, 0.0)
		var worst = 0.0
		var compared = 0
		var dark = 0
		var borderline = 0
		// (Light that loops by a photon orbit magnifies any difference exponentially: reported, not held to it.)
		var looping = 0.0
		var loopingCount = 0
		for (k in 0 until 40) {
			val b = 1.0 + 0.2 * k
			for (plane in planes) {
				val d = direction(b, plane)
				val mine = light.trace(LightPath.Trace(origin, d), maxLength = 200.0, maxSegment = 0.2)
				val theirs = reference.trace(origin, d, 200.0, maxSegment = 0.2)
				val mineDark = mine.end != LightPath.End.LENGTH
				val theirsDark = theirs.end != NullRay.End.LENGTH
				// (Right at a critical impact parameter, by the photon orbits, two tracers can tell dark from escaped
				// differently: allowed there, counted.)
				if (mineDark != theirsDark) {
					assertTrue(mine.closest[0] < 4.5, "b $b, plane ${plane.toList()}: dark here $mineDark, by the old tracer $theirsDark, not by a photon orbit (closest ${mine.closest[0]})")
					borderline++
					continue
				}
				if (mineDark) { dark++; continue }
				val x = crossing(points(mine), 60.0)
				val y = crossing(theirs.points, 60.0)
				if (x == null || y == null) continue
				val apart = sqrt((0..2).sumOf { (x[it] - y[it]) * (x[it] - y[it]) })
				// (Turned more than 1.3π round the hole, strongly bent by a critical impact parameter: looping.)
				if (mine.winding[0] > 1.3 * PI) { looping = max(looping, apart); loopingCount++; continue }
				worst = max(worst, apart)
				compared++
			}
		}
		println("Light paths vs HamiltonianRay: $compared compared, $dark dark in both, $borderline borderline, worst $worst blocks apart at 60 M; $loopingCount by the photon orbits, up to $looping apart")
		assertTrue(borderline <= 3, "$borderline rays dark in one tracer and not the other")
		assertTrue(compared + loopingCount > 70 && worst < 1e-4 && looping < 1e-3, "light paths differ from HamiltonianRay's by up to $worst at 60 M ($compared compared)")
	}

	@Test
	fun arrivingLightRetracesToTheCamera() {
		// Light seen from 30 M, followed back to where it came from far away; light sent out from there along its
		// momentum comes back to the camera (the same chart both ways: no coordinate assumptions).
		val origin = doubleArrayOf(-30.0, 0.0, 0.0)
		var worst = 0.0
		var escaped = 0
		var dark = 0
		for (k in 0 until 40) {
			val b = 1.0 + 0.2 * k
			for (plane in planes) {
				val back = light.trace(LightPath.Trace(origin, direction(b, plane), arriving = true), maxLength = 120.0, maxSegment = 0.2)
				if (back.end != LightPath.End.LENGTH) { dark++; continue }
				val from = back.point(back.size - 1, DoubleArray(3))
				val forward = light.trace(LightPath.Trace(from, back.direction), maxLength = back.length + 20.0, maxSegment = 0.2)
				val nearest = points(forward).minOf { p -> sqrt((0..2).sumOf { (p[it] - origin[it]) * (p[it] - origin[it]) }) }
				worst = max(worst, nearest)
				escaped++
			}
		}
		println("Arriving light retraced: $escaped escaped (worst ${worst} blocks from the camera on the way back), $dark dark")
		assertTrue(escaped > 60 && worst < 0.2, "arriving light doesn't retrace to the camera: up to $worst blocks off ($escaped escaped)")
	}

	private val planes = listOf(doubleArrayOf(0.0, 1.0, 0.0), doubleArrayOf(0.0, -1.0, 0.0), doubleArrayOf(0.0, 0.0, 1.0), doubleArrayOf(0.0, -0.6, 0.8))

	private fun direction(b: Double, plane: DoubleArray) =
		doubleArrayOf(30.0, b * plane[1], b * plane[2]).let { v -> val n = sqrt(v.sumOf { it * it }); DoubleArray(3) { v[it] / n } }

	@Test
	fun windingCountsTheTurns() {
		// Far from the hole light barely turns round it (π: from one side to the other); by the photon orbit it goes
		// round once more (about 3π) before escaping.
		val origin = doubleArrayOf(-40.0, 0.0, 0.0)
		val far = light.trace(LightPath.Trace(origin, doubleArrayOf(1.0, 0.0, 0.0).let { doubleArrayOf(40.0, 15.0, 0.0) }.let { v -> val n = sqrt(v.sumOf { it * it }); DoubleArray(3) { v[it] / n } }), 300.0)
		assertTrue(abs(far.winding[0] - PI) < 0.6, "far light turned ${far.winding[0]} round the hole, expected about π")
		// (Just outside the critical impact parameter the light loops: scanning in, the last escaping ray winds most.)
		var most = 0.0
		for (k in 0 until 200) {
			val b = 2.0 + k * 0.03
			val d = doubleArrayOf(40.0, b, 0.0).let { v -> val n = sqrt(v.sumOf { it * it }); DoubleArray(3) { v[it] / n } }
			val path = light.trace(LightPath.Trace(origin, d), 300.0)
			if (path.end == LightPath.End.LENGTH) most = max(most, path.winding[0])
		}
		assertTrue(most > 2.2 * PI, "no ray near the photon orbit wound more than ${most / PI} π")
	}

	@Test
	fun tracesInParallel() = runBlocking {
		val origin = doubleArrayOf(-30.0, 0.0, 0.0)
		val traces = List(64) { k -> LightPath.Trace(origin, doubleArrayOf(30.0, 1.0 + 0.3 * k, 0.5).let { v -> val n = sqrt(v.sumOf { it * it }); DoubleArray(3) { v[it] / n } }, arriving = true) }
		val all = light.traceAll(traces, 150.0)
		for ((k, path) in all.withIndex()) {
			val one = light.trace(traces[k], 150.0)
			assertTrue(path.end == one.end && path.size == one.size, "trace $k differs in parallel")
		}
	}
}
