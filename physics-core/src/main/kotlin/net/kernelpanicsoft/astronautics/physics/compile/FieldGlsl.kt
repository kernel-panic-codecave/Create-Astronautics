package net.kernelpanicsoft.astronautics.physics.compile

import net.kernelpanicsoft.astronautics.physics.field.Combine
import net.kernelpanicsoft.astronautics.physics.field.FieldType
import net.kernelpanicsoft.astronautics.physics.field.SourceInstance
import space.kscience.attributes.SafeType
import space.kscience.attributes.safeTypeOf
import space.kscience.kmath.memory.MemoryReader
import space.kscience.kmath.memory.MemorySpec
import space.kscience.kmath.memory.MemoryWriter

/**
 * The GPU's side of [FieldSet]: one GLSL include for a list of kinds (every registered one), and the sources packed
 * for it ([pack]). The include declares the sources' buffer and, from each kind's compiled field, its function and its
 * capture surface's, then:
 *
 * - `float relativityFieldH(vec3 x, vec3 p, out vec3 dHdx, out vec3 dHdp)`: H = ½ (|p|² − 1) + Σ δH and its gradients,
 *   superposed kinds added, a union kind's sources group by group (each group's strongest);
 * - `bool relativityFieldCaptured(vec3 x)`: inside some source's capture surface.
 *
 * The buffer (std430 floats): for kind k, [2k] where its sources start and [2k + 1] how many; then each source: its
 * centre (3), its group, its parameters. No ?: and no early bare returns (Veil's GLSL processor mangles them).
 */
class FieldGlsl(val kinds: List<CompiledField>, val block: String = "AstronauticsFieldSources", val binding: Int = 0) {
	/** The kinds' GLSL names (relativityField_<index>). */
	private fun name(k: Int) = "relativityField_$k"

	/** Floats a source of kind [k] takes. */
	fun stride(k: Int) = 4 + kinds[k].parameterCount

	/** The include. */
	val include: String by lazy {
		val out = StringBuilder()
		out.append("// The field's sources and every kind's metric, generated (FieldGlsl) from the registered field types.\n")
		out.append("layout(std430, binding = $binding) readonly buffer $block {\n    float relativitySourceData[];\n};\n")
		out.append("vec3 relativitySource3(int i) { return vec3(relativitySourceData[i], relativitySourceData[i + 1], relativitySourceData[i + 2]); }\n")
		for ((k, field) in kinds.withIndex()) {
			out.append(field.glsl(name(k)))
			field.captureGlsl("${name(k)}_capture")?.let(out::append)
			field.doomedGlsl("${name(k)}_doomed")?.let(out::append)
			field.hessianGlsl("${name(k)}_hessian")?.let(out::append)
			field.directionalGlsl("${name(k)}_directional")?.let(out::append)
		}
		out.append("float relativityFieldH(vec3 x, vec3 p, out vec3 dHdx, out vec3 dHdp) {\n")
		out.append("    float total = 0.5 * (dot(p, p) - 1.0);\n    dHdx = vec3(0.0);\n    dHdp = p;\n")
		out.append("    float h;\n    vec3 gx;\n    vec3 gp;\n    float w;\n")
		for ((k, field) in kinds.withIndex()) {
			val union = field.type.combine == Combine.UNION
			out.append("    {\n")
			out.append("        // ${field.type.id}\n")
			out.append("        int start_$k = int(relativitySourceData[${2 * k}] + 0.5);\n")
			out.append("        int count_$k = int(relativitySourceData[${2 * k + 1}] + 0.5);\n")
			if (union) out.append("        float group_$k = -1e30;\n        float bestW_$k = -1e30;\n        float bestH_$k = 0.0;\n        vec3 bestX_$k = vec3(0.0);\n        vec3 bestP_$k = vec3(0.0);\n")
			out.append("        for (int i = 0; i < count_$k; i += 1) {\n")
			out.append("            int b = start_$k + i * ${stride(k)};\n")
			if (union) {
				out.append("            if (relativitySourceData[b + 3] != group_$k) {\n")
				out.append("                total += bestH_$k;\n                dHdx += bestX_$k;\n                dHdp += bestP_$k;\n")
				out.append("                bestW_$k = -1e30;\n                bestH_$k = 0.0;\n                bestX_$k = vec3(0.0);\n                bestP_$k = vec3(0.0);\n")
				out.append("                group_$k = relativitySourceData[b + 3];\n            }\n")
			}
			out.append("            ${name(k)}(x - relativitySource3(b), p${arguments(field, "b + 4")}, h, gx, gp${if (union) ", w" else ""});\n")
			if (union) {
				out.append("            if (w > bestW_$k) {\n                bestW_$k = w;\n                bestH_$k = h;\n                bestX_$k = gx;\n                bestP_$k = gp;\n            }\n")
			} else {
				out.append("            total += h;\n            dHdx += gx;\n            dHdp += gp;\n")
			}
			out.append("        }\n")
			if (union) out.append("        total += bestH_$k;\n        dHdx += bestX_$k;\n        dHdp += bestP_$k;\n")
			out.append("    }\n")
		}
		out.append("    return total;\n}\n")
		// H's second derivatives (relativityFieldHessian): flat space's (hpp the identity) and every source's, as
		// relativityFieldH sums them: superposed kinds added, a union kind's most-weighted source of each group.
		if (kinds.all { it.hessianProgram != null }) {
			out.append("void relativityFieldHessian(vec3 x, vec3 p, out mat3 hxx, out mat3 px, out mat3 hpp) {\n")
			out.append("    hxx = mat3(0.0);\n    px = mat3(0.0);\n    hpp = mat3(1.0);\n")
			out.append("    mat3 sxx;\n    mat3 spx;\n    mat3 spp;\n    float w;\n")
			for ((k, field) in kinds.withIndex()) {
				val union = field.type.combine == Combine.UNION
				out.append("    {\n")
				out.append("        int start_$k = int(relativitySourceData[${2 * k}] + 0.5);\n")
				out.append("        int count_$k = int(relativitySourceData[${2 * k + 1}] + 0.5);\n")
				if (union) out.append("        float group_$k = -1e30;\n        float bestW_$k = -1e30;\n        mat3 bestXX_$k = mat3(0.0);\n        mat3 bestPX_$k = mat3(0.0);\n        mat3 bestPP_$k = mat3(0.0);\n")
				out.append("        for (int i = 0; i < count_$k; i += 1) {\n")
				out.append("            int b = start_$k + i * ${stride(k)};\n")
				if (union) {
					out.append("            if (relativitySourceData[b + 3] != group_$k) {\n")
					out.append("                hxx += bestXX_$k;\n                px += bestPX_$k;\n                hpp += bestPP_$k;\n")
					out.append("                bestW_$k = -1e30;\n                bestXX_$k = mat3(0.0);\n                bestPX_$k = mat3(0.0);\n                bestPP_$k = mat3(0.0);\n")
					out.append("                group_$k = relativitySourceData[b + 3];\n            }\n")
				}
				out.append("            ${name(k)}_hessian(x - relativitySource3(b), p${arguments(field, "b + 4")}, sxx, spx, spp${if (union) ", w" else ""});\n")
				if (union) {
					out.append("            if (w > bestW_$k) {\n                bestW_$k = w;\n                bestXX_$k = sxx;\n                bestPX_$k = spx;\n                bestPP_$k = spp;\n            }\n")
				} else {
					out.append("            hxx += sxx;\n            px += spx;\n            hpp += spp;\n")
				}
				out.append("        }\n")
				if (union) out.append("        hxx += bestXX_$k;\n        px += bestPX_$k;\n        hpp += bestPP_$k;\n")
				out.append("    }\n")
			}
			out.append("}\n")
		}
		// H's Hessian along two directions (relativityFieldDirectional): for each (u, w), a change of x and of p, the
		// change of dH/dx (ax) and of dH/dp (ap); flat space's (ap += w) and every source's, summed as relativityFieldH sums.
		if (kinds.all { it.directionalProgram != null }) {
			out.append("void relativityFieldDirectional(vec3 x, vec3 p, vec3 u0, vec3 w0, vec3 u1, vec3 w1, out vec3 ax0, out vec3 ap0, out vec3 ax1, out vec3 ap1) {\n")
			out.append("    ax0 = vec3(0.0);\n    ap0 = w0;\n    ax1 = vec3(0.0);\n    ap1 = w1;\n")
			out.append("    vec3 sx0;\n    vec3 sp0;\n    vec3 sx1;\n    vec3 sp1;\n    float w;\n")
			for ((k, field) in kinds.withIndex()) {
				val union = field.type.combine == Combine.UNION
				out.append("    {\n")
				out.append("        int start_$k = int(relativitySourceData[${2 * k}] + 0.5);\n")
				out.append("        int count_$k = int(relativitySourceData[${2 * k + 1}] + 0.5);\n")
				if (union) out.append("        float group_$k = -1e30;\n        float bestW_$k = -1e30;\n        vec3 bx0_$k = vec3(0.0);\n        vec3 bp0_$k = vec3(0.0);\n        vec3 bx1_$k = vec3(0.0);\n        vec3 bp1_$k = vec3(0.0);\n")
				out.append("        for (int i = 0; i < count_$k; i += 1) {\n")
				out.append("            int b = start_$k + i * ${stride(k)};\n")
				if (union) {
					out.append("            if (relativitySourceData[b + 3] != group_$k) {\n")
					out.append("                ax0 += bx0_$k;\n                ap0 += bp0_$k;\n                ax1 += bx1_$k;\n                ap1 += bp1_$k;\n")
					out.append("                bestW_$k = -1e30;\n                bx0_$k = vec3(0.0);\n                bp0_$k = vec3(0.0);\n                bx1_$k = vec3(0.0);\n                bp1_$k = vec3(0.0);\n")
					out.append("                group_$k = relativitySourceData[b + 3];\n            }\n")
				}
				out.append("            ${name(k)}_directional(x - relativitySource3(b), p${arguments(field, "b + 4")}, u0, w0, u1, w1, sx0, sp0, sx1, sp1${if (union) ", w" else ""});\n")
				if (union) {
					out.append("            if (w > bestW_$k) {\n                bestW_$k = w;\n                bx0_$k = sx0;\n                bp0_$k = sp0;\n                bx1_$k = sx1;\n                bp1_$k = sp1;\n            }\n")
				} else {
					out.append("            ax0 += sx0;\n            ap0 += sp0;\n            ax1 += sx1;\n            ap1 += sp1;\n")
				}
				out.append("        }\n")
				if (union) out.append("        ax0 += bx0_$k;\n        ap0 += bp0_$k;\n        ax1 += bx1_$k;\n        ap1 += bp1_$k;\n")
				out.append("    }\n")
			}
			out.append("}\n")
		}
		out.append("// The distance from x to the nearest source's centre (its anchor): how far a step may go without meeting one.\n")
		out.append("float relativityFieldNearest(vec3 x) {\n    float nearest = 1e30;\n")
		for (k in kinds.indices) {
			out.append("    {\n")
			out.append("        int start_$k = int(relativitySourceData[${2 * k}] + 0.5);\n")
			out.append("        int count_$k = int(relativitySourceData[${2 * k + 1}] + 0.5);\n")
			out.append("        for (int i = 0; i < count_$k; i += 1) nearest = min(nearest, length(x - relativitySource3(start_$k + i * ${stride(k)})));\n")
			out.append("    }\n")
		}
		out.append("    return nearest;\n}\n")
		// The sources light winds round (their kinds' FieldType.winding), in order: at most RELATIVITY_WINDING_MOST.
		out.append("const int RELATIVITY_WINDING_MOST = 4;\n")
		out.append("int relativityWindingCount() {\n    int n = 0;\n")
		for ((k, field) in kinds.withIndex()) if (field.type.winding) out.append("    n += int(relativitySourceData[${2 * k + 1}] + 0.5);\n")
		out.append("    return min(n, RELATIVITY_WINDING_MOST);\n}\n")
		out.append("vec3 relativityWindingCentre(int i) {\n    vec3 centre = vec3(0.0);\n    int seen = 0;\n")
		for ((k, field) in kinds.withIndex()) {
			if (!field.type.winding) continue
			out.append("    {\n")
			out.append("        int start_$k = int(relativitySourceData[${2 * k}] + 0.5);\n")
			out.append("        int count_$k = int(relativitySourceData[${2 * k + 1}] + 0.5);\n")
			out.append("        if (i >= seen && i < seen + count_$k) centre = relativitySource3(start_$k + (i - seen) * ${stride(k)});\n")
			out.append("        seen += count_$k;\n")
			out.append("    }\n")
		}
		out.append("    return centre;\n}\n")
		out.append("bool relativityFieldCaptured(vec3 x) {\n    bool captured = false;\n")
		for ((k, field) in kinds.withIndex()) {
			if (field.captureGlsl("x") == null) continue
			out.append("    {\n")
			out.append("        int start_$k = int(relativitySourceData[${2 * k}] + 0.5);\n")
			out.append("        int count_$k = int(relativitySourceData[${2 * k + 1}] + 0.5);\n")
			out.append("        for (int i = 0; i < count_$k; i += 1) {\n")
			out.append("            int b = start_$k + i * ${stride(k)};\n")
			out.append("            if (${name(k)}_capture(x - relativitySource3(b)${arguments(field, "b + 4")}) < 0.0) captured = true;\n")
			out.append("        }\n    }\n")
		}
		out.append("    return captured;\n}\n")
		out.append("// Whether light at x moving along v is past saving: inside a doomed region (a hole's innermost photon orbit), heading in.\n")
		out.append("bool relativityFieldDoomed(vec3 x, vec3 v) {\n    bool doomed = false;\n")
		for ((k, field) in kinds.withIndex()) {
			if (field.doomedGlsl("x") == null) continue
			out.append("    {\n")
			out.append("        int start_$k = int(relativitySourceData[${2 * k}] + 0.5);\n")
			out.append("        int count_$k = int(relativitySourceData[${2 * k + 1}] + 0.5);\n")
			out.append("        for (int i = 0; i < count_$k; i += 1) {\n")
			out.append("            int b = start_$k + i * ${stride(k)};\n")
			out.append("            vec3 local = x - relativitySource3(b);\n")
			out.append("            if (dot(local, v) < 0.0 && ${name(k)}_doomed(local${arguments(field, "b + 4")}) < 0.0) doomed = true;\n")
			out.append("        }\n    }\n")
		}
		out.append("    return doomed;\n}\n")
		out.toString()
	}

	/** A kind's parameters read from the buffer from float index [from] (a GLSL expression). */
	private fun arguments(field: CompiledField, from: String): String {
		val out = StringBuilder()
		var offset = 0
		for (parameter in field.type.parameters) {
			if (parameter.components == 1) out.append(", relativitySourceData[$from + $offset]")
			else out.append(", relativitySource3($from + $offset)")
			offset += parameter.components
		}
		return out.toString()
	}

	/**
	 * A source of kind [k] as the GPU reads it (KMath's MemorySpec: one record, laid out in place): its centre, group and
	 * parameters, floats.
	 */
	inner class Record(val k: Int) : MemorySpec<SourceInstance> {
		override val objectSize: Int get() = 4 * stride(k)
		override val type: SafeType<SourceInstance> get() = safeTypeOf<SourceInstance>()
		override fun MemoryReader.read(offset: Int): SourceInstance =
			error("Field sources are written for the GPU, not read back")
		override fun MemoryWriter.write(offset: Int, value: SourceInstance) {
			for (c in 0..2) writeFloat(offset + 4 * c, value.centre[c].toFloat())
			writeFloat(offset + 12, value.group.toFloat())
			for ((i, v) in value.parameters.withIndex()) writeFloat(offset + 16 + 4 * i, v.toFloat())
		}
	}

	private val records = kinds.indices.map { Record(it) }

	/** The bytes [sources] take packed (see [packInto]). */
	fun packedBytes(sources: List<SourceInstance>): Int {
		val types = kinds.map { it.type }
		return 4 * maxOf(2 * kinds.size + sources.filter { it.type in types }.sumOf { 4 + it.parameters.size }, 1)
	}

	/**
	 * [sources] written in place into [memory] (at least [packedBytes] long), as [pack] lays them out: each kind's start
	 * and count, then each source's record ([Record]).
	 */
	fun packInto(sources: List<SourceInstance>, memory: space.kscience.kmath.memory.Memory) {
		val types: List<FieldType> = kinds.map { it.type }
		val ordered = FieldSet.ordered(sources.filter { it.type in types }, types)
		val writer = memory.writer()
		try {
			var at = 2 * kinds.size
			for ((k, type) in types.withIndex()) {
				val mine = ordered.filter { it.type === type }
				writer.writeFloat(4 * (2 * k), at.toFloat())
				writer.writeFloat(4 * (2 * k + 1), mine.size.toFloat())
				for (source in mine) {
					with(records[k]) { writer.write(4 * at, source) }
					at += stride(k)
				}
			}
		} finally {
			writer.close()
		}
	}

	/** [sources] packed for the include (any of them whose kind isn't among [kinds] left out). */
	fun pack(sources: List<SourceInstance>): FloatArray {
		val types: List<FieldType> = kinds.map { it.type }
		val ordered = FieldSet.ordered(sources.filter { it.type in types }, types)
		val header = 2 * kinds.size
		val size = header + ordered.sumOf { 4 + it.parameters.size }
		val out = FloatArray(maxOf(size, 1))
		var at = header
		for ((k, type) in types.withIndex()) {
			val mine = ordered.filter { it.type === type }
			out[2 * k] = at.toFloat()
			out[2 * k + 1] = mine.size.toFloat()
			for (source in mine) {
				for (c in 0..2) out[at + c] = source.centre[c].toFloat()
				out[at + 3] = source.group.toFloat()
				for ((i, v) in source.parameters.withIndex()) out[at + 4 + i] = v.toFloat()
				at += 4 + source.parameters.size
			}
		}
		return out
	}
}
