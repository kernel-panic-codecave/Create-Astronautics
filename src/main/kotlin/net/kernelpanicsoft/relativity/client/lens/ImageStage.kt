package net.kernelpanicsoft.relativity.client.lens

import net.kernelpanicsoft.relativity.CreateRelativity
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL20
import org.lwjgl.opengl.GL32
import org.lwjgl.opengl.GL40

/**
 * The image stage: world geometry drawn at its other images too, in the one pass. The light table keeps up to
 * [LightTable.SLOTS] signatures (which side of each hole's axis the light ends up), slot 0 the primary images'; each
 * other slot's image of a point is found as the vertex lens finds the primary (the slot's seed map, then Newton across
 * the table: vertex_lens_core.glsl's relativityTableImageIn). A lensed world program (its vertex shader carries the vertex
 * lens: vertex_lens.glsl) gets, as it's linked, its vertex shader swapped for a copy with its outputs renamed that also
 * finds each vertex's image in every other slot, and a geometry shader that passes the triangle through (the primary, as
 * the vertex lens bent it) and draws it again in each slot all three corners have an image in: at the image's view
 * direction, the corner's true distance, wound to face the camera (a mirrored image comes out the other way round: the
 * pixel check is told, to tell a face's front from its back).
 * Built from the linked shader's own source (whatever Veil made of it), so any lensed program takes it; programs whose
 * outputs it can't read are left as they are.
 */
object ImageStage {
	/** Whether lensed programs get the stage when next linked (a resource reload relinks them); on unless -Drelativity.imageStage=false. */
	@JvmField
	var enabled = System.getProperty("relativity.imageStage", "true").toBoolean()

	/**
	 * How near a hole (in its r_s; the block's [28].w) vertices' other images are looked for: farther out they're thin
	 * slivers hugging the photon ring, left to the post pass.
	 */
	/**
	 * Into how many pieces along each edge (at most) the image stage splits another image round its hole, so its edges
	 * follow the arcs round the ring (no stretching across it). Costs every triangle through the stage on Intel, as its
	 * declared output grows (3 + split² + 2 split vertices): -Drelativity.imageSplit.
	 */
	@JvmField
	val split = System.getProperty("relativity.imageSplit", "4").toInt().coerceIn(1, 6)

	/**
	 * Whether the split runs instanced: invocation 0 the triangle, one invocation a row of its other image, each
	 * declaring a row's output (2 split + 1 vertices) rather than one declaring it all. -Drelativity.imageInstanced.
	 */
	@JvmField
	val instanced = split > 1 && System.getProperty("relativity.imageInstanced", "true").toBoolean()

	/** Whether the stage leaves out the pixel check's inputs where the fragment shader doesn't read them: -Drelativity.trimVaryings. */
	@JvmField
	val trimVaryings = System.getProperty("relativity.trimVaryings", "false").toBoolean()

	@JvmField
	var reach = System.getProperty("relativity.imageReach", "1000").toFloat()

	/**
	 * Per-pixel placement (prototype, -Drelativity.pixelPlace=true): no tessellation; each triangle drawn once as a proxy
	 * covering its image (pixel.gsh), its fragment shader finding per pixel where on the triangle the pixel's light
	 * comes from (pixel_place.glsl) and interpolating the corners' outputs there. Primary images only, for now.
	 */
	@JvmField
	val pixelPlace = System.getProperty("relativity.pixelPlace", "false").toBoolean()

	private val inRegex = Regex("""^((?:layout\s*\([^)]*\)\s*)?(?:(?:flat|smooth|noperspective|centroid)\s+)*)in\s+(\w+)\s+(\w+)\s*;""", RegexOption.MULTILINE)

	/** Whether values of GLSL type [type] can't be interpolated (or are declared flat by [qualifiers]): taken from corner 0. */
	private fun whole(qualifiers: String, type: String) = qualifiers.contains("flat") || Regex("""^(int|uint|ivec|uvec|bool|bvec)""").containsMatchIn(type)

	/** Each program's shaders made here (to detach and delete when it's linked again). */
	private val made = HashMap<Int, IntArray>()

	private val outRegex = Regex("""^((?:layout\s*\([^)]*\)\s*)?(?:(?:flat|smooth|noperspective|centroid|invariant)\s+)*)out\s+(\w+)\s+(\w+)\s*;""", RegexOption.MULTILINE)

	private class Output(val qualifiers: String, val type: String, val name: String)

	/**
	 * Program [program]'s shaders attached, before it's linked: if it's a lens twin being built ([LensTwins]), its own
	 * vertex and fragment shaders swapped for the lens's copies, with the stages added between. Each stage's source
	 * goes through Veil's processing for vanilla shaders (VanillaShaderProcessor: every shader injection and processor
	 * Veil runs, other mods' too) under its own id, create_relativity:shaders/stages/<file>: the lens's pieces come in
	 * by shader injections on those ids (the core, the per-vertex part, the pixel check).
	 */
	@JvmStatic
	fun attach(program: Int, name: String) {
		made.remove(program)?.forEach { shader ->
			if (attached(program).contains(shader)) GL20.glDetachShader(program, shader)
			GL20.glDeleteShader(shader)
		}
		TessellationStage.forget(program)
		val building = LensTwins.building() ?: return
		// (Per-pixel placement keeps the tessellation: it splits each edge by the curvature map until its image's bulge is
		// under half a pixel, lens.tcsh, and the per-pixel stage fixes what's left.)
		val tessellate = building.tessellated
		val format = building.format
		val present = attached(program)
		val vertex = present.firstOrNull { GL20.glGetShaderi(it, GL20.GL_SHADER_TYPE) == GL20.GL_VERTEX_SHADER } ?: return
		val vertexSource = GL20.glGetShaderSource(vertex, GL20.glGetShaderi(vertex, GL20.GL_SHADER_SOURCE_LENGTH))
		val outputs = outRegex.findAll(vertexSource).map { Output(it.groupValues[1].trim(), it.groupValues[2], it.groupValues[3]) }.toList()
		val text = renamedSource(vertexSource, outputs) ?: return
		val shaders = ArrayList<Int>()
		fun fail(): Unit = shaders.forEach { GL20.glDeleteShader(it) }
		val varyings = outputs.map { Triple(it.type, renamed(it.name), it.qualifiers.contains("flat")) }
		// (Clipping planes the vertex shader writes, passed on by the stages after: the first (a portal view's) always; the
		// second (Immersive Portals: Aeronautics' ship straddling a portal) where it writes one: its lines in the stages,
		// "// @clip1 ", taken in then.)
		val twoClips = vertexSource.contains("gl_ClipDistance[1]")
		fun clips(text: String): String = if (twoClips) text.replace("// @clip1 ", "") else text
		// (Its own main, then the lens's tail: vertex_tail.glsl, or vertex_tess_tail.glsl tessellated.)
		val tail = StageFiles.text(if (tessellate) "vertex_tess_tail.glsl" else "vertex_tail.glsl") ?: return
		val main = "$text\n$tail\nvoid main() {\n    relativityStageMain();\n    relativityStageTail();\n}\n"
		if (tessellate) {
			// The vertex shader passes its position on unbent, and its bent one beside it; the evaluation stage bends the
			// new vertices and adds the per-vertex part.
			val source = StageFiles.process(StageFiles.withIncludes(TessellationStage.vertexSource(main, varyings.map { it.second }), "vertex_lens_core"),
				"vertex_tess.vsh", GL20.GL_VERTEX_SHADER, name, format) ?: return
			shaders += compile(GL20.GL_VERTEX_SHADER, source, "vertex (tessellated)") ?: return
			val control = StageFiles.process(clips(TessellationStage.controlSource(varyings) ?: return fail()), "lens.tcsh", GL40.GL_TESS_CONTROL_SHADER, name, format) ?: return fail()
			shaders += compile(GL40.GL_TESS_CONTROL_SHADER, control, "control") ?: return fail()
			val evaluation = StageFiles.process(clips(TessellationStage.evaluationSource(varyings) ?: return fail()), "lens.tesh", GL40.GL_TESS_EVALUATION_SHADER, name, format) ?: return fail()
			shaders += compile(GL40.GL_TESS_EVALUATION_SHADER, evaluation, "evaluation") ?: return fail()
		} else {
			// The vertex shader bends its position (the lens's tail) and adds the per-vertex part.
			val source = StageFiles.process(StageFiles.withIncludes(main, "vertex_lens_core", "lens_stage_vertex"), "vertex.vsh", GL20.GL_VERTEX_SHADER, name, format) ?: return
			shaders += compile(GL20.GL_VERTEX_SHADER, source, "vertex") ?: return
		}
		// (The pixel check's inputs only where its fragment shader reads them: the pixel check, particles' and clouds'.)
		val fragmentSource = present.firstOrNull { GL20.glGetShaderi(it, GL20.GL_SHADER_TYPE) == GL20.GL_FRAGMENT_SHADER }
			?.let { GL20.glGetShaderSource(it, GL20.glGetShaderi(it, GL20.GL_SHADER_SOURCE_LENGTH)) }
		val checked = !trimVaryings || fragmentSource == null || fragmentSource.contains("relativityChecked")
		if (pixelPlace) {
			// The proxy's geometry stage, and the program's own fragment shader placing its surface per pixel.
			val fragment = present.firstOrNull { GL20.glGetShaderi(it, GL20.GL_SHADER_TYPE) == GL20.GL_FRAGMENT_SHADER } ?: return fail()
			val geometry = StageFiles.process(clips(pixelGeometrySource(outputs) ?: return fail()), "pixel.gsh", GL32.GL_GEOMETRY_SHADER, name, format) ?: return fail()
			shaders += compile(GL32.GL_GEOMETRY_SHADER, geometry, "pixel geometry") ?: return fail()
			val placed = pixelFragmentSource(fragmentSource ?: return fail(), outputs) ?: return fail()
			val processed = StageFiles.process(StageFiles.withIncludes(placed, "vertex_lens_core", "pixel_place"), "pixel.fsh", GL20.GL_FRAGMENT_SHADER, name, format) ?: return fail()
			shaders += compile(GL20.GL_FRAGMENT_SHADER, processed, "pixel fragment") ?: return fail()
			GL20.glDetachShader(program, fragment)
		} else {
			val geometry = StageFiles.process(clips(geometrySource(outputs, checked) ?: return fail()), "image.gsh", GL32.GL_GEOMETRY_SHADER, name, format) ?: return fail()
			shaders += compile(GL32.GL_GEOMETRY_SHADER, geometry, "geometry") ?: return fail()
		}
		// (Its own fragment shader, as it is: the triangles are judged whole above, no check per pixel.)
		GL20.glDetachShader(program, vertex)
		for (shader in shaders) GL20.glAttachShader(program, shader)
		made[program] = shaders.toIntArray()
		if (tessellate) TessellationStage.added(program)
		CreateRelativity.LOGGER.debug("Lens twin of {}: {} stages", name, shaders.size)
	}

	private fun attached(program: Int): IntArray {
		val count = GL20.glGetProgrami(program, GL20.GL_ATTACHED_SHADERS)
		if (count == 0) return IntArray(0)
		val shaders = IntArray(count)
		GL20.glGetAttachedShaders(program, intArrayOf(0), shaders)
		return shaders
	}

	private fun renamed(name: String) = "relativityStage_$name"

	/** The vertex shader with its outputs renamed (as the stages after read them) and its main renamed relativityStageMain. */
	private fun renamedSource(source: String, outputs: List<Output>): String? {
		var text = source
		for (output in outputs) text = text.replace(Regex("""\b${output.name}\b"""), renamed(output.name))
		val main = Regex("""\bvoid\s+main\s*\(\s*\)""")
		if (main.findAll(text).count() != 1) return null
		return text.replace(main, "void relativityStageMain()")
	}

	/**
	 * The geometry shader: the triangle passed through; then, for each image of its first corner (any slot) with the
	 * others' nearest images (any slot) close by, drawn there too (counter-clockwise on screen, so culling keeps it; relativityChecked 2, or 3 where that turned it
	 * round: the pixel check checks it by the table alone and turns its normal back).
	 */
	private fun geometrySource(outputs: List<Output>, checked: Boolean): String? {
		val file = StageFiles.text("image.gsh") ?: return null
		return StageFiles.fill(file, mapOf(
			"varyings" to outputs.joinToString("\n") { o -> "${o.qualifiers} in ${o.type} ${renamed(o.name)}[];\n${o.qualifiers} out ${o.type} ${o.name};" },
			"copy" to outputs.joinToString("\n") { o -> "    ${o.name} = ${renamed(o.name)}[corner];" },
			// (Blended by relativityStageW, the corners' weights, for a point inside the triangle: flat and integer ones
			// as the first corner's.)
			"blend" to outputs.joinToString("\n") { o ->
				val whole = o.qualifiers.contains("flat") || Regex("""^(int|uint|ivec|uvec|bool|bvec)""").containsMatchIn(o.type)
				if (whole) "    ${o.name} = ${renamed(o.name)}[0];"
				else "    ${o.name} = relativityStageW.x * ${renamed(o.name)}[0] + relativityStageW.y * ${renamed(o.name)}[1] + relativityStageW.z * ${renamed(o.name)}[2];"
			},
			// (Its other images drawn, or the triangle alone: -Drelativity.imageStage=false.)
			"images" to "const bool RELATIVITY_STAGE_IMAGES = $enabled;\nconst int RELATIVITY_STAGE_MOST = $split;\n" +
				"int relativityStageInvocation() { return ${if (instanced) "gl_InvocationID" else "-1"}; }",
			// (The triangle, then its other image in up to split² pieces: rows of strips, split² + 2 split vertices.)
			"lensOut" to if (checked) """out vec3 relativityUnbent;
out vec3 relativityBent;
flat out float relativityChecked;
void relativityStageLensOut(vec3 unbent, vec3 bent, float checked) {
    relativityUnbent = unbent;
    relativityBent = bent;
    relativityChecked = checked;
}""" else "void relativityStageLensOut(vec3 unbent, vec3 bent, float checked) {\n}",
			"layout" to "layout(triangle_strip, max_vertices = ${if (instanced) maxOf(3, 2 * split + 1) else 3 + split * split + 2 * split}) out;",
			"input" to if (instanced) "layout(triangles, invocations = ${split + 1}) in;" else "layout(triangles) in;",
			// (gl_InvocationID needs GLSL 4.00.)
			"version" to if (instanced) "#version 400" else "#version 150",
		))
	}

	/** Per-pixel placement's geometry shader (pixel.gsh): each corner's outputs passed on flat, relativityPix<corner>_<name>. */
	private fun pixelGeometrySource(outputs: List<Output>): String? {
		val file = StageFiles.text("pixel.gsh") ?: return null
		return StageFiles.fill(file, mapOf(
			"version" to "#version 400",
			"varyings" to outputs.joinToString("\n") { o ->
				"${o.qualifiers} in ${o.type} ${renamed(o.name)}[];\n" + (0..2).joinToString("\n") { "flat out ${o.type} relativityPix${it}_${o.name};" }
			},
			"copy" to outputs.joinToString("\n") { o -> (0..2).joinToString("\n") { "    relativityPix${it}_${o.name} = ${renamed(o.name)}[$it];" } },
		))
	}

	/**
	 * The program's fragment shader placing its surface per pixel: its inputs that the vertex shader writes made plain
	 * globals, filled before its own main runs (renamed relativityPixelMain) from the corners' flat copies by the weights
	 * pixel_place.glsl's relativityPixelPlace finds; the pixel discarded where its light misses the triangle; the true
	 * depth written. Null if its main can't be found.
	 */
	private fun pixelFragmentSource(source: String, outputs: List<Output>): String? {
		val written = outputs.associateBy { it.name }
		val inputs = inRegex.findAll(source).filter { it.groupValues[3] in written }.toList()
		var text = source
		for (input in inputs.asReversed()) {
			val type = input.groupValues[2]
			val name = input.groupValues[3]
			val flats = (0..2).joinToString("") { "flat in $type relativityPix${it}_$name;\n" }
			// (Zero to start: filled before its own main runs, but the compiler, checking that main alone, would warn.)
			text = text.substring(0, input.range.first) + "$type $name = $type(0);\n" + flats + text.substring(input.range.last + 1)
		}
		val main = Regex("""\bvoid\s+main\s*\(\s*(void\s*)?\)""")
		if (main.findAll(text).count() != 1) return null
		text = text.replace(main, "void relativityPixelMain()")
		val fill = inputs.joinToString("\n") { input ->
			val q = input.groupValues[1]
			val type = input.groupValues[2]
			val name = input.groupValues[3]
			if (whole(q + written.getValue(name).qualifiers, type)) "    $name = relativityPix0_$name;"
			else "    $name = relativityW.x * relativityPix0_$name + relativityW.y * relativityPix1_$name + relativityW.z * relativityPix2_$name;"
		}
		// (The depth it writes never nearer than the proxy's (pixel.gsh puts it in front): early depth testing kept.)
		text = text.replaceFirst(Regex("""(?m)^(\s*#version[^\n]*\n)"""), "$1#extension GL_ARB_conservative_depth : enable\n") +
			"\nlayout(depth_greater) out float gl_FragDepth;\n"
		// (Its own main runs for every pixel, the ones off the triangle too (their weights extrapolated), and only then
		// are those discarded: discarded first, the pixels left in a 2 x 2 quad lose their neighbours, and the textures'
		// derivatives (their mip level) come out wrong along every edge.)
		return "$text\nvoid main() {\n    vec3 relativityW;\n    float relativityDepth;\n" +
			"    bool relativityOn = relativityPixelPlace(relativityW, relativityDepth);\n$fill\n    gl_FragDepth = relativityDepth;\n" +
			"    relativityPixelMain();\n    if (!relativityOn) discard;\n}\n"
	}

	private fun compile(type: Int, source: String, what: String): Int? {
		val shader = GL20.glCreateShader(type)
		GL20.glShaderSource(shader, source)
		GL20.glCompileShader(shader)
		if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) != GL11.GL_TRUE) {
			CreateRelativity.LOGGER.error("Image stage {} shader: {}", what, GL20.glGetShaderInfoLog(shader))
			if (dumped++ < 2) CreateRelativity.LOGGER.error("Image stage {} source:\n{}", what, source)
			GL20.glDeleteShader(shader)
			return null
		}
		return shader
	}

	private var dumped = 0
}
