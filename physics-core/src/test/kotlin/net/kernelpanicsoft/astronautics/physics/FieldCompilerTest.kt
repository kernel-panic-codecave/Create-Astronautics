package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.compile.CompiledField
import net.kernelpanicsoft.astronautics.physics.compile.FieldCompiler
import net.kernelpanicsoft.astronautics.physics.field.CompactWarpBubble
import net.kernelpanicsoft.astronautics.physics.field.KerrHole
import net.kernelpanicsoft.astronautics.physics.field.KrasnikovSegment
import net.kernelpanicsoft.astronautics.physics.field.WarpBubble
import net.kernelpanicsoft.astronautics.physics.field.WarpTubeSegment
import net.kernelpanicsoft.astronautics.physics.field.WeakMass
import net.kernelpanicsoft.astronautics.physics.field.WormholeMouth
import net.kernelpanicsoft.astronautics.physics.spacetime.field.FieldSample
import net.kernelpanicsoft.astronautics.physics.spacetime.field.KerrSource
import net.kernelpanicsoft.astronautics.physics.spacetime.field.KrasnikovTube
import net.kernelpanicsoft.astronautics.physics.spacetime.field.MetricSource
import net.kernelpanicsoft.astronautics.physics.spacetime.field.MorrisThorneMouth
import net.kernelpanicsoft.astronautics.physics.spacetime.field.PointMass
import net.kernelpanicsoft.astronautics.physics.spacetime.field.WarpEllipsoid
import net.kernelpanicsoft.astronautics.physics.spacetime.field.WarpTube
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue
import space.kscience.kmath.memory.asMemory

/** The field compiler: a type's metric, compiled, against the hand-written source it replaces. */
class FieldCompilerTest {
	private val hole = FieldCompiler.compile(KerrHole)

	/** δH and its gradients from a hand-written source's inverse metric (energy 1: p_μ = (−1, p)). */
	private fun reference(source: MetricSource, x: DoubleArray, p: DoubleArray): DoubleArray {
		val sample = FieldSample()
		sample.clear()
		source.contribute(0.0, x[0], x[1], x[2], sample)
		val pm = doubleArrayOf(-1.0, p[0], p[1], p[2])
		val out = DoubleArray(7)
		for (mu in 0..3) for (nu in 0..3) {
			val g = sample.value[mu * 4 + nu]
			out[0] += 0.5 * g * pm[mu] * pm[nu]
			for (k in 1..3) out[k] += 0.5 * sample.d[k][mu * 4 + nu] * pm[mu] * pm[nu]
		}
		for (i in 1..3) for (nu in 0..3) out[3 + i] += sample.value[i * 4 + nu] * pm[nu]
		return out
	}

	@Test
	fun kerrHoleMatchesKerrSource() {
		val random = Random(1)
		var worst = 0.0
		for (trial in 0 until 2000) {
			val m = 0.5 + random.nextDouble() * 2.0
			val a = (random.nextDouble() * 2.0 - 1.0) * 0.99 * m
			val source = KerrSource(0.0, 0.0, 0.0, m, a)
			val x = DoubleArray(3) { (random.nextDouble() * 2.0 - 1.0) * 12.0 * m }
			if (sqrt(x[0] * x[0] + x[1] * x[1] + x[2] * x[2]) < 2.2 * m) continue
			val dir = DoubleArray(3) { random.nextDouble() * 2.0 - 1.0 }
			val n = sqrt(dir.sumOf { it * it })
			val p = DoubleArray(3) { dir[it] / n }
			val want = reference(source, x, p)
			val got = DoubleArray(7)
			hole.evaluate(x, p, doubleArrayOf(m, 0.0, 0.0, a), got)
			for (k in 0..6) worst = max(worst, abs(got[k] - want[k]) / max(1.0, abs(want[k])))
		}
		assertTrue(worst < 1e-9, "compiled Kerr hole differs from KerrSource by up to $worst (relative)")
	}

	@Test
	fun kerrHoleSpinAxisAnywhere() {
		// The same hole with its spin along x instead of z, everything turned to match (z → x, x → y, y → z): the same δH.
		val random = Random(2)
		for (trial in 0 until 500) {
			val m = 1.0
			val a = 0.9
			val x = DoubleArray(3) { (random.nextDouble() * 2.0 - 1.0) * 10.0 }
			if (sqrt(x.sumOf { it * it }) < 2.5) continue
			val p = DoubleArray(3) { random.nextDouble() * 2.0 - 1.0 }.let { v -> val n = sqrt(v.sumOf { it * it }); DoubleArray(3) { v[it] / n } }
			val alongZ = DoubleArray(7)
			hole.evaluate(x, p, doubleArrayOf(m, 0.0, 0.0, a), alongZ)
			val turn = { v: DoubleArray -> doubleArrayOf(v[2], v[0], v[1]) }
			val alongX = DoubleArray(7)
			hole.evaluate(turn(x), turn(p), doubleArrayOf(m, a, 0.0, 0.0), alongX)
			assertTrue(abs(alongZ[0] - alongX[0]) < 1e-10, "turning the spin axis changed δH: ${alongZ[0]} vs ${alongX[0]}")
		}
	}

	@Test
	fun kerrHoleGlslGenerates() {
		val glsl = hole.glsl("kerrHole")
		assertTrue(glsl.contains("void kerrHole(vec3 x, vec3 p, float f_m, vec3 f_a, out float h, out vec3 dhdx, out vec3 dhdp)"), glsl.lines().take(3).joinToString("\n"))
		println("Kerr hole: ${hole.program.operations} operations for δH and its 6 gradient components")
	}

	private fun unit(random: Random): DoubleArray {
		val v = DoubleArray(3) { random.nextDouble() * 2.0 - 1.0 }
		val n = sqrt(v.sumOf { it * it })
		return DoubleArray(3) { v[it] / n }
	}

	/**
	 * The worst difference between [field] (at x relative to [anchor], with [parameters]) and [source] over [samples]
	 * points from [point]: values relative to [valueScale], gradients to [gradientScale] (a hand-written source's
	 * finite-difference gradients are only so good).
	 */
	private fun compare(
		field: CompiledField, parameters: DoubleArray, anchor: DoubleArray, source: MetricSource, samples: Int, seed: Int,
		point: (Random) -> DoubleArray?,
	): Pair<Double, Double> {
		val random = Random(seed)
		var value = 0.0
		var gradient = 0.0
		val out = DoubleArray(field.outputCount)
		var done = 0
		while (done < samples) {
			val x = point(random) ?: continue
			val p = unit(random)
			val want = reference(source, x, p)
			// (Past its reach a hand-written wall source cuts itself off; the compiled one keeps its smooth tail, ~1e-5 there.)
			if (want.all { it == 0.0 }) continue
			field.evaluate(DoubleArray(3) { x[it] - anchor[it] }, p, parameters, out)
			value = max(value, abs(out[0] - want[0]))
			for (k in 1..6) gradient = max(gradient, abs(out[k] - want[k]))
			done++
		}
		return value to gradient
	}

	@Test
	fun weakMassMatchesPointMass() {
		val field = FieldCompiler.compile(WeakMass)
		for (m in listOf(0.3, -0.2)) {
			val (value, gradient) = compare(field, doubleArrayOf(m, 0.7), doubleArrayOf(1.0, 2.0, 3.0), PointMass(1.0, 2.0, 3.0, m, 0.7), 1000, 3) { r ->
				DoubleArray(3) { (r.nextDouble() * 2.0 - 1.0) * 10.0 + doubleArrayOf(1.0, 2.0, 3.0)[it] }
			}
			assertTrue(value < 1e-12 && gradient < 1e-12, "weak mass $m differs: value $value, gradient $gradient")
		}
	}

	@Test
	fun wormholeMouthMatchesMorrisThorne() {
		val field = FieldCompiler.compile(WormholeMouth)
		val (value, gradient) = compare(field, doubleArrayOf(2.0, 0.5), doubleArrayOf(0.0, 0.0, 0.0), MorrisThorneMouth(0.0, 0.0, 0.0, 2.0, 0.5), 1000, 4) { r ->
			DoubleArray(3) { (r.nextDouble() * 2.0 - 1.0) * 12.0 }.takeIf { v -> sqrt(v.sumOf { it * it }) > 2.2 }
		}
		assertTrue(value < 1e-12 && gradient < 1e-12, "wormhole mouth differs: value $value, gradient $gradient")
	}

	/** A lone segment's tube parameters (no neighbours: its own direction either side, zero joint normals). */
	private fun loneSegment(span: DoubleArray, radius: Double, sigma: Double): DoubleArray {
		val l = sqrt(span.sumOf { it * it })
		val t = DoubleArray(3) { span[it] / l }
		return span + t + t + DoubleArray(3) + DoubleArray(3) + doubleArrayOf(radius, sigma)
	}

	@Test
	fun warpTubeSegmentMatchesWarpTube() {
		val field = FieldCompiler.compile(WarpTubeSegment)
		val start = doubleArrayOf(-4.0, 1.0, 0.5)
		val end = doubleArrayOf(6.0, 2.0, -1.0)
		val radius = 2.0
		val sigma = 8.0 / radius
		val span = DoubleArray(3) { end[it] - start[it] }
		val (value, gradient) = compare(field, loneSegment(span, radius, sigma) + doubleArrayOf(3.0), start, WarpTube(start + end, 3.0, radius, sigma), 1500, 5) { r ->
			DoubleArray(3) { start[it] + span[it] * r.nextDouble() + (r.nextDouble() * 2.0 - 1.0) * 3.5 }
		}
		assertTrue(value < 1e-9, "warp tube value differs by $value")
		assertTrue(gradient < 2e-2, "warp tube gradient differs by $gradient (the hand-written one's are finite differences)")
	}

	@Test
	fun krasnikovSegmentMatchesKrasnikovTube() {
		val field = FieldCompiler.compile(KrasnikovSegment)
		val start = doubleArrayOf(0.0, 0.0, 0.0)
		val end = doubleArrayOf(0.0, 0.0, 12.0)
		val radius = 1.5
		val sigma = 8.0 / radius
		val (value, gradient) = compare(field, loneSegment(end, radius, sigma) + doubleArrayOf(0.3, 0.6), start,
			KrasnikovTube(start + end, 0.3, radius, sigma, tilts = doubleArrayOf(0.3, 0.6)), 1500, 6) { r ->
			doubleArrayOf((r.nextDouble() * 2.0 - 1.0) * 3.0, (r.nextDouble() * 2.0 - 1.0) * 3.0, r.nextDouble() * 12.0)
		}
		assertTrue(value < 1e-9, "Krasnikov tube value differs by $value")
		assertTrue(gradient < 2e-2, "Krasnikov tube gradient differs by $gradient")
	}

	@Test
	fun warpBubblesMatchWarpEllipsoid() {
		val axes = doubleArrayOf(4.0, 0.0, 0.0, 0.0, 2.5, 0.0, 0.0, 0.0, 3.0)
		val n = doubleArrayOf(0.6, 0.0, 0.8)
		val scaled = DoubleArray(9).also { s -> for (a in 0..2) { val l2 = (0..2).sumOf { axes[3 * a + it] * axes[3 * a + it] }; for (k in 0..2) s[3 * a + k] = axes[3 * a + k] / l2 } }
		val centre = doubleArrayOf(1.0, -1.0, 2.0)
		val points = { r: Random -> DoubleArray(3) { centre[it] + (r.nextDouble() * 2.0 - 1.0) * 6.0 } }
		val tanhWall = compare(FieldCompiler.compile(WarpBubble), scaled + n + doubleArrayOf(2.0, 8.0), centre,
			WarpEllipsoid(centre[0], centre[1], centre[2], axes, n, 2.0, 8.0, moving = false), 1500, 7, points)
		assertTrue(tanhWall.first < 1e-9 && tanhWall.second < 2e-2, "warp bubble differs: value ${tanhWall.first}, gradient ${tanhWall.second}")
		val compact = compare(FieldCompiler.compile(CompactWarpBubble), scaled + n + doubleArrayOf(2.0, 0.6), centre,
			WarpEllipsoid(centre[0], centre[1], centre[2], axes, n, 2.0, 8.0, moving = false, inner = 0.6), 1500, 8, points)
		assertTrue(compact.first < 1e-9 && compact.second < 5e-2, "compact warp bubble differs: value ${compact.first}, gradient ${compact.second}")
	}

	@Test
	fun tubeSegmentsJoinAsOne() {
		// A bent tube as two segments, joined by the union (the larger weight where they overlap), against the
		// hand-written polyline tube: away from the joint exactly, across it within its blend.
		val field = FieldCompiler.compile(WarpTubeSegment)
		val a = doubleArrayOf(0.0, 0.0, 0.0)
		val b = doubleArrayOf(10.0, 0.0, 0.0)
		val c = doubleArrayOf(16.0, 8.0, 0.0)
		val radius = 2.0
		val sigma = 4.0
		val ab = DoubleArray(3) { b[it] - a[it] }
		val bc = DoubleArray(3) { c[it] - b[it] }
		fun unitOf(v: DoubleArray) = sqrt(v.sumOf { it * it }).let { l -> DoubleArray(3) { v[it] / l } }
		val t1 = unitOf(ab)
		val t2 = unitOf(bc)
		val joint = unitOf(DoubleArray(3) { t1[it] + t2[it] })
		val first = ab + t1 + t2 + DoubleArray(3) + joint + doubleArrayOf(radius, sigma, 3.0)
		val second = bc + t1 + t2 + joint + DoubleArray(3) + doubleArrayOf(radius, sigma, 3.0)
		val source = WarpTube(a + b + c, 3.0, radius, sigma)
		val random = Random(9)
		val o1 = DoubleArray(field.outputCount)
		val o2 = DoubleArray(field.outputCount)
		var far = 0.0
		var near = 0.0
		repeat(3000) {
			val x = doubleArrayOf(random.nextDouble() * 18.0 - 1.0, random.nextDouble() * 11.0 - 2.0, (random.nextDouble() * 2.0 - 1.0) * 2.5)
			val p = unit(random)
			field.evaluate(DoubleArray(3) { x[it] - a[it] }, p, first, o1)
			field.evaluate(DoubleArray(3) { x[it] - b[it] }, p, second, o2)
			val got = if (o1[7] >= o2[7]) o1[0] else o2[0]
			val want = reference(source, x, p)[0]
			if (want == 0.0) return@repeat
			val fromJoint = sqrt((0..2).sumOf { (x[it] - b[it]) * (x[it] - b[it]) })
			if (fromJoint > radius + 3.0) far = max(far, abs(got - want)) else near = max(near, abs(got - want))
		}
		assertTrue(far < 1e-6, "two-segment tube differs from WarpTube away from the joint by $far")
		assertTrue(near < 0.2, "two-segment tube differs from WarpTube by the joint by $near")
		println("Two-segment tube vs WarpTube: away from the joint $far, by it $near")
	}

	@Test
	fun everyBuiltInTypeCompiles() {
		for (type in listOf(KerrHole, WeakMass, WormholeMouth, WarpTubeSegment, KrasnikovSegment, WarpBubble, CompactWarpBubble)) {
			val field = FieldCompiler.compile(type)
			val glsl = field.glsl("f")
			assertTrue(glsl.contains("void f("), "${type.id}: no GLSL")
			println("${type.id}: ${field.program.operations} operations, ${field.parameterCount} parameters")
		}
	}

	private val allKinds = listOf(KerrHole, WeakMass, WormholeMouth, WarpTubeSegment, KrasnikovSegment, WarpBubble, CompactWarpBubble)

	@Test
	fun fieldSetJoinsTubeSegments() {
		// The two-segment tube as sources in a FieldSet (a union group): its H against the hand-written polyline tube.
		val a = doubleArrayOf(0.0, 0.0, 0.0)
		val b = doubleArrayOf(10.0, 0.0, 0.0)
		val c = doubleArrayOf(16.0, 8.0, 0.0)
		fun unitOf(v: DoubleArray) = sqrt(v.sumOf { it * it }).let { l -> DoubleArray(3) { v[it] / l } }
		val ab = DoubleArray(3) { b[it] - a[it] }
		val bc = DoubleArray(3) { c[it] - b[it] }
		val t1 = unitOf(ab)
		val t2 = unitOf(bc)
		val joint = unitOf(DoubleArray(3) { t1[it] + t2[it] })
		val set = net.kernelpanicsoft.astronautics.physics.compile.FieldSet(listOf(
			net.kernelpanicsoft.astronautics.physics.field.SourceInstance(WarpTubeSegment, a, ab + t1 + t2 + DoubleArray(3) + joint + doubleArrayOf(2.0, 4.0, 3.0), group = 1),
			net.kernelpanicsoft.astronautics.physics.field.SourceInstance(WarpTubeSegment, b, bc + t1 + t2 + joint + DoubleArray(3) + doubleArrayOf(2.0, 4.0, 3.0), group = 1),
		), FieldCompiler::compile)
		val source = WarpTube(a + b + c, 3.0, 2.0, 4.0)
		val random = Random(10)
		val out = DoubleArray(7)
		var worst = 0.0
		repeat(2000) {
			val x = doubleArrayOf(random.nextDouble() * 18.0 - 1.0, random.nextDouble() * 11.0 - 2.0, (random.nextDouble() * 2.0 - 1.0) * 2.5)
			val p = unit(random)
			val want = reference(source, x, p)
			if (want.all { it == 0.0 }) return@repeat
			set.evaluate(x, p, out)
			// (FieldSet's H includes flat space's ½ (|p|² − 1): 0 for unit p.)
			worst = max(worst, abs(out[0] - want[0]))
		}
		assertTrue(worst < 1e-9, "FieldSet's two-segment tube differs from WarpTube by $worst")
	}

	@Test
	fun glslIncludeForEveryKind() {
		val glsl = net.kernelpanicsoft.astronautics.physics.compile.FieldGlsl(allKinds.map { FieldCompiler.compile(it) }, binding = 5)
		val include = glsl.include
		assertTrue(include.contains("float relativityFieldH(vec3 x, vec3 p, out vec3 dHdx, out vec3 dHdp)"), "no relativityFieldH")
		assertTrue(include.contains("bool relativityFieldCaptured(vec3 x)"), "no relativityFieldCaptured")
		assertTrue(include.contains("relativityField_0_capture"), "the Kerr hole's capture surface wasn't generated")
		assertTrue(!include.contains("?"), "the include uses ?: (Veil's GLSL processor mangles it)")
		// Packing: each kind's start and count where the include reads them, sources in kind then group order.
		val sources = listOf(
			net.kernelpanicsoft.astronautics.physics.field.SourceInstance(WeakMass, doubleArrayOf(1.0, 2.0, 3.0), doubleArrayOf(0.5, 0.1)),
			net.kernelpanicsoft.astronautics.physics.field.SourceInstance(KerrHole, doubleArrayOf(4.0, 5.0, 6.0), doubleArrayOf(1.0, 0.0, 0.3, 0.0)),
		)
		val packed = glsl.pack(sources)
		val header = 2 * allKinds.size
		assertTrue(packed[0] == header.toFloat() && packed[1] == 1f, "the Kerr hole's range: ${packed[0]}, ${packed[1]}")
		assertTrue(packed[header] == 4f && packed[header + 4] == 1f, "the Kerr hole's record: ${packed.drop(header).take(8)}")
		assertTrue(packed[2] == (header + 8).toFloat() && packed[3] == 1f, "the weak mass's range: ${packed[2]}, ${packed[3]}")
		println("Field include: ${include.length} characters for ${allKinds.size} kinds")
	}

	@Test
	fun bytecodeMatchesTheInterpreter() {
		val random = Random(12)
		for (type in allKinds) {
			val field = FieldCompiler.compile(type)
			val program = field.program
			assertTrue(program.compiled != null, "${type.id}: not compiled to bytecode")
			val values = DoubleArray(program.inputs.size)
			val a = DoubleArray(program.outputs.size)
			val b = DoubleArray(program.outputs.size)
			repeat(500) {
				for (k in values.indices) values[k] = (random.nextDouble() * 2.0 - 1.0) * 8.0
				// (A Kerr hole's spin within its mass, a Krasnikov tube's tilts in (0, 1], radii and sharpness positive.)
				for ((k, name) in program.inputs.withIndex()) if (name in setOf("m", "radius", "sigma", "b", "kStart", "kEnd", "softening", "inner", "v")) values[k] = 0.2 + random.nextDouble() * 0.7
				program.compiled!!.evaluate(values, a)
				program.interpreted(values, b)
				for (k in a.indices) assertTrue(a[k] == b[k] || (a[k].isNaN() && b[k].isNaN()), "${type.id}: output $k ${a[k]} compiled, ${b[k]} interpreted")
			}
		}
		// (How much faster: the Kerr hole, a million evaluations each way.)
		val hole = FieldCompiler.compile(KerrHole).program
		val values = doubleArrayOf(5.0, 1.0, -2.0, 0.0, 0.6, 0.8, 1.0, 0.0, 0.0, 0.5)
		val out = DoubleArray(7)
		repeat(200_000) { hole.compiled!!.evaluate(values, out); hole.interpreted(values, out) }
		var t = System.nanoTime()
		repeat(1_000_000) { hole.compiled!!.evaluate(values, out) }
		val compiled = (System.nanoTime() - t) / 1e6
		t = System.nanoTime()
		repeat(1_000_000) { hole.interpreted(values, out) }
		val interpreted = (System.nanoTime() - t) / 1e6
		println("Kerr hole, a million evaluations: compiled $compiled ms, interpreted $interpreted ms")
	}

	@Test
	fun packsInPlaceAsTheGpuReadsIt() {
		// The sources written in place into a little-endian block (KMath Memory over a ByteBuffer, as the GPU's buffer
		// is) read back as the float packing the GPU test checks.
		val glsl = net.kernelpanicsoft.astronautics.physics.compile.FieldGlsl(allKinds.map { FieldCompiler.compile(it) })
		val sources = listOf(
			net.kernelpanicsoft.astronautics.physics.field.SourceInstance(WeakMass, doubleArrayOf(1.0, 2.0, 3.0), doubleArrayOf(0.5, 0.1)),
			net.kernelpanicsoft.astronautics.physics.field.SourceInstance(KerrHole, doubleArrayOf(4.0, 5.0, 6.0), doubleArrayOf(1.0, 0.0, 0.3, 0.0)),
		)
		val floats = glsl.pack(sources)
		val buffer = java.nio.ByteBuffer.allocateDirect(glsl.packedBytes(sources)).order(java.nio.ByteOrder.LITTLE_ENDIAN)
		val memory = buffer.asMemory()
		glsl.packInto(sources, memory)
		for (i in floats.indices) {
			val got = buffer.order(java.nio.ByteOrder.LITTLE_ENDIAN).getFloat(4 * i)
			assertTrue(got == floats[i], "float $i: ${floats[i]} packed, $got written in place (byte order?)")
		}
	}

	@Test
	fun hessianMatchesTheGradientsDifferences() {
		// Every kind: the symbolic Hessian against central differences of its own (symbolic) gradient, at a point away
		// from its centre, for light along a slant.
		val random = java.util.Random(7)
		for (type in allKinds) {
			val field = FieldCompiler.compile(type)
			val parameters = DoubleArray(field.parameterCount) { 0.3 + random.nextDouble() }
			val x = doubleArrayOf(3.1, -1.7, 2.3)
			val p = doubleArrayOf(0.6, 0.48, -0.64)
			val hessian = DoubleArray(field.hessianProgram!!.outputs.size)
			field.hessian(x, p, parameters, hessian)
			val step = 1e-5
			for (j in 0..5) {
				val xp = x.copyOf(); val pp = p.copyOf(); val xm = x.copyOf(); val pm = p.copyOf()
				if (j < 3) { xp[j] += step; xm[j] -= step } else { pp[j - 3] += step; pm[j - 3] -= step }
				val plus = DoubleArray(field.outputCount)
				val minus = DoubleArray(field.outputCount)
				field.evaluate(xp, pp, parameters, plus)
				field.evaluate(xm, pm, parameters, minus)
				for (i in 0..5) {
					val numeric = (plus[1 + i] - minus[1 + i]) / (2 * step)
					val symbolic = hessian[6 * i + j]
					assertTrue(kotlin.math.abs(numeric - symbolic) <= 1e-5 * (1.0 + kotlin.math.abs(numeric)),
						"${type.id}: d2H/d${i}d$j symbolic $symbolic, numeric $numeric")
				}
			}
		}
	}

	@Test
	fun directionalMatchesTheHessian() {
		// Every kind: the Hessian along two directions (forward mode) against the full Hessian applied to them, and its
		// cost against the Hessian's.
		val random = java.util.Random(11)
		for (type in allKinds) {
			val field = FieldCompiler.compile(type)
			val parameters = DoubleArray(field.parameterCount) { 0.3 + random.nextDouble() }
			val x = doubleArrayOf(3.1, -1.7, 2.3)
			val p = doubleArrayOf(0.6, 0.48, -0.64)
			val hessian = DoubleArray(field.hessianProgram!!.outputs.size)
			field.hessian(x, p, parameters, hessian)
			val directions = DoubleArray(12) { random.nextDouble() * 2.0 - 1.0 }
			val out = DoubleArray(field.directionalProgram!!.outputs.size)
			field.directional(x, p, parameters, directions, out)
			for (d in 0..1) for (i in 0..5) {
				var expected = 0.0
				for (j in 0..5) expected += hessian[6 * i + j] * directions[6 * d + j]
				val got = out[6 * d + i]
				assertTrue(kotlin.math.abs(expected - got) <= 1e-9 * (1.0 + kotlin.math.abs(expected)),
					"${type.id}: direction $d, row $i: directional $got, Hessian's $expected")
			}
			println("${type.id}: Hessian ${field.hessianProgram.operations} operations, directional (two directions) ${field.directionalProgram.operations}, H and gradient ${field.program.operations}")
		}
	}

	@Test
	fun hessianGlslIsGenerated() {
		val glsl = net.kernelpanicsoft.astronautics.physics.compile.FieldGlsl(allKinds.map { FieldCompiler.compile(it) }).include
		assertTrue(glsl.contains("void relativityFieldHessian(vec3 x, vec3 p, out mat3 hxx, out mat3 px, out mat3 hpp)"))
	}

	@Test
	fun writesTheIncludeForOfflineChecks() {
		// (build/generated-fields.glsl: the built-in kinds' include, for glslangValidator on the table's shaders.)
		val glsl = net.kernelpanicsoft.astronautics.physics.compile.FieldGlsl(allKinds.map { FieldCompiler.compile(it) }).include
		java.io.File("build/generated-fields.glsl").writeText(glsl)
	}
}
