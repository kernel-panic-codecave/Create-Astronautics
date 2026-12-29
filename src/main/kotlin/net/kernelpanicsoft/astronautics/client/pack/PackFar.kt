package net.kernelpanicsoft.astronautics.client.pack

import com.google.common.collect.ImmutableList
import com.google.common.collect.ImmutableSet
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.systems.RenderSystem
import net.irisshaders.iris.Iris
import net.irisshaders.iris.gl.framebuffer.GlFramebuffer
import net.irisshaders.iris.gl.program.Program
import net.irisshaders.iris.gl.program.ProgramBuilder
import net.irisshaders.iris.gl.state.FogMode
import net.irisshaders.iris.gl.uniform.UniformHolder
import net.irisshaders.iris.gl.uniform.UniformType
import net.irisshaders.iris.gl.uniform.UniformUpdateFrequency
import net.irisshaders.iris.helpers.StringPair
import net.irisshaders.iris.pipeline.IrisRenderingPipeline
import net.irisshaders.iris.shaderpack.materialmap.WorldRenderingSettings
import net.irisshaders.iris.shaderpack.programs.ProgramSet
import net.irisshaders.iris.targets.RenderTargets
import net.irisshaders.iris.uniforms.CommonUniforms
import net.irisshaders.iris.uniforms.custom.CustomUniforms
import net.kernelpanicsoft.astronautics.client.lod.LodGpu
import net.kernelpanicsoft.astronautics.client.lod.LodLit
import net.minecraft.world.level.block.state.BlockState
import net.neoforged.fml.loading.LoadingModList
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL14
import org.lwjgl.opengl.GL20
import org.lwjgl.opengl.GL30
import org.lwjgl.opengl.GL40
import org.slf4j.LoggerFactory
import java.nio.file.Path
import java.util.function.Supplier
import java.nio.file.Files as OnDisk

/**
 * The far ground drawn by a shader pack that's got code for Voxy's, by the hook packs have for it (its voxy.json: what its
 * voxy_opaque and voxy_translucent want given them; the VOXY define; the vx uniforms and depths its later passes read). Ours
 * is another renderer behind the same hook: our vertex shader, so the planet's still round, and each pixel's texel, light, face
 * and block handed to the pack's code. One to a pipeline of Iris's, with the ground's own depths: what's opaque's drawn before
 * the game's chunks, which cover it; what's translucent after the pack's passes over what's opaque.
 */
class PackFar(private val pipeline: IrisRenderingPipeline, private val targets: RenderTargets) : LodLit {
	/** The far ground's own depth: of what's opaque, and with what's translucent too. */
	var opaqueDepth = 0
		private set
	var wholeDepth = 0
		private set
	private var width = 0
	private var height = 0

	private class Pass(val program: Program, val target: GlFramebuffer, val blending: Map<Int, String>)

	private var opaque: Pass? = null
	private var translucent: Pass? = null
	private var custom: CustomUniforms? = null
	private val waiting = ArrayList<() -> Unit>()
	private var drawing: Pass? = null
	private var was = 0

	/** (What's translucent's drawn by it looks through to what's opaque, not at the depth it's drawing.) */
	val behind: Int get() = if (drawing != null && drawing === translucent) opaqueDepth else wholeDepth

	/** Whether the pack has code for the far ground, and it's in use. */
	val ready: Boolean get() = opaque != null

	/** Its passes made of [files]; Iris's own as it's put together (its [custom] uniforms not yet cut to those used). */
	fun make(files: Files, programs: ProgramSet, custom: CustomUniforms) {
		this.custom = custom
		if (files.opaque == null) { LOGGER.info("The shader pack has no code for far ground (its asks: {}, translucent: {})", files.asks?.length, files.translucent?.length); return }
		try {
			val asks = Asks(plain(files.asks!!))
			sized()
			opaque = pass("voxy_opaque", files.opaque, asks, asks.opaque, false, programs)
			// (What's opaque drawn all the same, if only its code for what's translucent won't do.)
			translucent = try { files.translucent?.let { pass("voxy_translucent", it, asks, asks.translucent, true, programs) } } catch (e: RuntimeException) {
				LOGGER.error("The shader pack's code for far water and glass can't be used: they're left out", e)
				null
			}
			LOGGER.info("Far ground drawn by the shader pack's own code for it, into {}, {}", asks.opaque, asks.translucent)
		} catch (e: RuntimeException) {
			opaque = null
			LOGGER.error("The shader pack's code for far ground can't be used: drawn without", e)
		}
	}

	/** A voxy.json read: it may have shader code put in it (for its macros), whose comments can have anything in them. */
	private fun plain(text: String): JsonObject =
		JsonParser.parseString(text.replace(Regex("(?s)/\\*.*?\\*/"), "").replace(Regex("(?m)//.*$"), "").replace(Regex("\\\\(?![nrtbfu\"\\\\/])"), "")).asJsonObject

	/** What a pack's voxy.json asks for. */
	private class Asks(json: JsonObject) {
		val uniforms = names(json.get("uniforms"))
		/** (Each's kind; named alone, a plain texture.) */
		val samplers: Map<String, String> = when (val s = json.get("samplers")) {
			is JsonObject -> s.entrySet().associate { it.key to it.value.asString }
			else -> names(s).associateWith { "sampler2D" }
		}
		val opaque = numbers(json.get("opaqueDrawBuffers")) ?: listOf(0)
		val translucent = numbers(json.get("translucentDrawBuffers")) ?: opaque
		val blending: Map<Int, String> = (json.get("blending") as? JsonObject)?.entrySet()?.associate { it.key.toInt() to it.value.asString } ?: emptyMap()
		val offset: String? = json.get("taaOffset")?.asString

		// (A list may end in a comma: nothing after it.)
		private fun names(e: JsonElement?) = (e as? JsonArray)?.filter { !it.isJsonNull }?.map { it.asString } ?: emptyList()
		private fun numbers(e: JsonElement?) = (e as? JsonArray)?.filter { !it.isJsonNull }?.map { it.asInt }
	}

	private fun pass(name: String, code: String, asks: Asks, buffers: List<Int>, translucent: Boolean, programs: ProgramSet): Pass {
		val directives = programs.packDirectives
		val ids = programs.pack.idMap
		// (What kind each uniform is, as Iris would give it.)
		val known = PackNames()
		CommonUniforms.addCommonUniforms(known, ids, directives, pipeline.frameUpdateNotifier, FogMode.OFF)
		custom!!.assignTo(known)
		val given = asks.uniforms.distinct().mapNotNull { n -> known.kinds[n]?.let { n to "uniform ${KINDS[it]} $n;\n" } ?: run { LOGGER.warn("The shader pack asks for {}, which there isn't", n); null } }
		val defines = if (translucent) arrayOf("PACKED", "TRANSLUCENT") else arrayOf("PACKED")
		val offset = asks.offset ?: "{ return vec2(0.0); }"
		val vertex = LodGpu.source("voxels.vsh", *defines, more = given.filter { Regex("\\b${it.first}\\b") in offset }.joinToString("") { it.second } + "vec2 packOffset() $offset\n")
		// (Ours under names no pack has: they're in one with its own.)
		val ours = LodGpu.source("voxels.fsh").substringAfter('\n')
		val own = OWN.findAll(ours).map { it.groupValues[1] }.filter { it != "main" }.toSet()
		val apart = Regex("\\b(${own.joinToString("|")})\\b")
		// (Its faces' ways, that it has by how the camera looks along the level's axes, along a ship's own.)
		val turns = given.any { it.first == "vxModelView" }
		val fragment = "#version 460 core\n" + defines.joinToString("") { "#define $it\n" } + given.joinToString("") { it.second } +
			asks.samplers.entries.joinToString("") { "uniform ${it.value} ${it.key};\n" } + PARAMETERS + (if (turns) TURNED else "") + (if (turns) WAYS.replace(code, "astronauticsLooks") else code) + "\n" + apart.replace(ours) { "astronautics_${it.value}" }
		val outs = Regex("(?m)^(?:flat |invariant )?out \\w+ (\\w+);").findAll(vertex).map { it.groupValues[1] }.filter { it in own }.toSet()
		val matched = Regex("\\b(${outs.joinToString("|")})\\b").replace(vertex) { "astronautics_${it.value}" }

		if (System.getProperty("astronautics.pack.dump") != null) for ((end, text) in listOf("vert" to matched, "frag" to fragment)) OnDisk.writeString(Path.of(System.getProperty("astronautics.pack.dump"), "$name.$end"), text)
		val builder = ProgramBuilder.begin(name, matched, null, fragment, ImmutableSet.copyOf(listOf(0, 1, 2) + LodGpu.UNITS))
		// (Those that are the same all a frame come with the pack's own, below.)
		CommonUniforms.addDynamicUniforms(builder, FogMode.OFF)
		custom!!.assignTo(builder)
		pipeline.addGbufferOrShadowSamplers(builder, builder, { if (translucent) pipeline.flippedAfterTranslucent else pipeline.flippedAfterPrepare }, false, true, true, false)
		builder.addDynamicSampler({ targets.depthTextureNoTranslucents.textureId }, "GameDepth")
		val program = builder.build()
		custom!!.mapholderToPass(builder, program)
		val target = targets.createDHFramebuffer(if (translucent) pipeline.flippedAfterTranslucent else pipeline.flippedAfterPrepare, buffers.toIntArray())
		target.addDepthAttachment(if (translucent) wholeDepth else opaqueDepth)
		return Pass(program, target, asks.blending)
	}

	/** A frame begun: nothing far drawn yet. */
	fun clear() {
		waiting.clear()
		sized()
		val before = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING)
		val at = GL30.glGenFramebuffers()
		GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, at)
		GL11.glDrawBuffer(GL11.GL_NONE)
		RenderSystem.depthMask(true)
		for (depth in intArrayOf(opaqueDepth, wholeDepth)) {
			GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, depth, 0)
			GL30.glClearBufferfv(GL11.GL_DEPTH, 0, floatArrayOf(1f))
		}
		GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, before)
		GL30.glDeleteFramebuffers(at)
	}

	private fun sized() {
		if (opaqueDepth != 0 && width == targets.currentWidth && height == targets.currentHeight) return
		width = targets.currentWidth; height = targets.currentHeight
		if (opaqueDepth == 0) { opaqueDepth = GlStateManager._genTexture(); wholeDepth = GlStateManager._genTexture() }
		val before = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D)
		for (depth in intArrayOf(opaqueDepth, wholeDepth)) {
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, depth)
			GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_DEPTH_COMPONENT32F, width, height, 0, GL11.GL_DEPTH_COMPONENT, GL11.GL_FLOAT, 0L)
			for (filter in intArrayOf(GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_TEXTURE_MAG_FILTER)) GL11.glTexParameteri(GL11.GL_TEXTURE_2D, filter, GL11.GL_NEAREST)
			for (wrap in intArrayOf(GL11.GL_TEXTURE_WRAP_S, GL11.GL_TEXTURE_WRAP_T)) GL11.glTexParameteri(GL11.GL_TEXTURE_2D, wrap, GL30.GL_CLAMP_TO_EDGE)
		}
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, before)
	}

	override fun begin(translucent: Boolean): Int {
		val pass = (if (translucent) this.translucent else opaque)!!
		was = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING)
		drawing = pass
		pass.target.bind()
		own(if (translucent) wholeDepth else opaqueDepth)
		pass.program.use()
		custom!!.push(pass.program)
		val id = pass.program.programId
		// (Once a frame's not enough for these: a portal's view's another.)
		val seen = view
		GL20.glUniformMatrix4fv(GL20.glGetUniformLocation(id, "vxModelView"), false, seen.modelView.get(FloatArray(16)))
		GL20.glUniformMatrix4fv(GL20.glGetUniformLocation(id, "vxProj"), false, seen.projection.get(FloatArray(16)))
		GL20.glUniform2f(GL20.glGetUniformLocation(id, "GameFar"), seen.game.m22(), -seen.game.m32())
		GL20.glUniform4f(GL20.glGetUniformLocation(id, "astroStar"), seen.star?.x ?: 0f, seen.star?.y ?: 0f, seen.star?.z ?: 0f, if (seen.star == null) 0f else 1f)
		RenderSystem.enableDepthTest()
		return id
	}

	/**
	 * [depth] the bound framebuffer's: Iris puts the game's on every framebuffer it's made whenever that's another (as views
	 * drawn within a frame have it), and what's far, by a projection of its own, would be drawn into that.
	 */
	private fun own(depth: Int) {
		if (GL30.glGetFramebufferAttachmentParameteri(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME) == depth) return
		// (Its stencil with it, off first: a depth and a stencil that are two textures won't do together.)
		GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_DEPTH_STENCIL_ATTACHMENT, GL11.GL_TEXTURE_2D, 0, 0)
		GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, depth, 0)
	}

	override fun depths(): Int {
		val id = begin(false)
		val target = nearer ?: targets.createDHFramebuffer(ImmutableSet.of(), intArrayOf(0)).also { nearer = it }
		target.addDepthAttachment(targets.depthTexture)
		target.bind()
		GL11.glDrawBuffer(GL11.GL_NONE)
		return id
	}

	/** Only the game's own depth. */
	private var nearer: GlFramebuffer? = null

	override fun end() {
		drawing = null
		GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, was)
	}

	override fun blend() {
		val by = drawing!!.blending
		RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA, GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA)
		for (n in 0 until BUFFERS) {
			val said = by[n] ?: by[-1] ?: continue
			if (said.equals("off", true)) GL30.glDisablei(GL11.GL_BLEND, n)
			else said.trim().split(Regex("\\s+")).map { FACTORS.getValue(it.uppercase()) }.let { (a, b, c, d) -> GL40.glBlendFuncSeparatei(n, a, b, c, d) }
		}
	}

	override fun blended() {
		// (All of them as one again, past what the game remembers of it.)
		RenderSystem.enableBlend()
		GL11.glEnable(GL11.GL_BLEND)
		RenderSystem.defaultBlendFunc()
		GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO)
	}

	override fun later(draw: () -> Unit) {
		// (What's opaque's is all there is yet, for the passes between.)
		copy()
		waiting += draw
	}

	/** The pack's passes over what's opaque done: what's translucent, over it. */
	fun translucents() {
		val draws = waiting.toList().ifEmpty { return }
		waiting.clear()
		if (translucent == null) return
		// (Seen from both sides, as what's opaque of it was drawn: its quads don't all turn the way the game's do.)
		val culled = GL11.glIsEnabled(GL11.GL_CULL_FACE)
		RenderSystem.disableCull()
		for (draw in draws) draw()
		if (culled) RenderSystem.enableCull()
	}

	private fun copy() {
		val read = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING)
		val write = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING)
		val (a, b) = GL30.glGenFramebuffers() to GL30.glGenFramebuffers()
		for ((target, at, depth) in listOf(Triple(GL30.GL_READ_FRAMEBUFFER, a, opaqueDepth), Triple(GL30.GL_DRAW_FRAMEBUFFER, b, wholeDepth))) {
			GlStateManager._glBindFramebuffer(target, at)
			GL30.glFramebufferTexture2D(target, GL30.GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, depth, 0)
		}
		GL11.glDrawBuffer(GL11.GL_NONE)
		GL11.glReadBuffer(GL11.GL_NONE)
		GL30.glBlitFramebuffer(0, 0, width, height, 0, 0, width, height, GL11.GL_DEPTH_BUFFER_BIT, GL11.GL_NEAREST)
		GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read)
		GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, write)
		GL30.glDeleteFramebuffers(a)
		GL30.glDeleteFramebuffers(b)
	}

	override fun number(state: BlockState): Int = WorldRenderingSettings.INSTANCE.blockStateIds?.let { if (it.containsKey(state)) it.getInt(state) else 0 } ?: 0
	override val numbers: Any? get() = WorldRenderingSettings.INSTANCE.blockStateIds

	fun close() {
		waiting.clear()
		opaque?.program?.destroy(); translucent?.program?.destroy()
		opaque = null; translucent = null
		if (opaqueDepth != 0) { GlStateManager._deleteTexture(opaqueDepth); GlStateManager._deleteTexture(wholeDepth) }
		opaqueDepth = 0; wholeDepth = 0
	}

	/** A pack's files for the hook, for one dimension's programs: [asks] its voxy.json. */
	class Files(val asks: String?, val opaque: String?, val translucent: String?)

	/** A pipeline of Iris's that has one of these, and a dimension's programs that have [Files]. */
	interface Has { fun `astronautics$far`(): PackFar }
	interface HasFiles { fun `astronautics$files`(): Files }

	/** How the far ground's seen: from the camera, put on the screen, and as far as [reach] blocks; the [game]'s own projection; and which way its [star] is, as the camera sees it (null: where the pack has the Sun by the time of day). */
	class Seen(val modelView: Matrix4f, val projection: Matrix4f, val game: Matrix4f, val reach: Double, val star: Vector3f? = null)

	companion object {
		private val LOGGER = LoggerFactory.getLogger("Astronautics shader packs")

		/** The names a pack's files for the hook go by. */
		@JvmField
		val NAMES: List<String> = listOf("voxy.json", "voxy_opaque.glsl", "voxy_translucent.glsl")

		private const val BUFFERS = 8
		private val KINDS = mapOf(UniformType.INT to "int", UniformType.FLOAT to "float", UniformType.MAT3 to "mat3", UniformType.MAT4 to "mat4", UniformType.VEC2 to "vec2",
			UniformType.VEC2I to "ivec2", UniformType.VEC3 to "vec3", UniformType.VEC3I to "ivec3", UniformType.VEC4 to "vec4", UniformType.VEC4I to "ivec4")
		private val FACTORS = mapOf("ZERO" to GL11.GL_ZERO, "ONE" to GL11.GL_ONE, "SRC_COLOR" to GL11.GL_SRC_COLOR, "ONE_MINUS_SRC_COLOR" to GL11.GL_ONE_MINUS_SRC_COLOR,
			"DST_COLOR" to GL11.GL_DST_COLOR, "ONE_MINUS_DST_COLOR" to GL11.GL_ONE_MINUS_DST_COLOR, "SRC_ALPHA" to GL11.GL_SRC_ALPHA, "ONE_MINUS_SRC_ALPHA" to GL11.GL_ONE_MINUS_SRC_ALPHA,
			"DST_ALPHA" to GL11.GL_DST_ALPHA, "ONE_MINUS_DST_ALPHA" to GL11.GL_ONE_MINUS_DST_ALPHA, "SRC_ALPHA_SATURATE" to GL11.GL_SRC_ALPHA_SATURATE)

		/** What's declared at the top of our fragment shader but its uniforms: what goes in, what it works out, its numbers. */
		private val OWN = Regex("(?m)^(?:(?:flat )?in |const )?(?:void|bool|int|float|vec[234]|ivec[234]) (\\w+)(?=;| =|\\()")

		/** Where a pack has a face's way by [vxModelView]: a column of it, or only its turn. */
		private val WAYS = Regex("\\bvxModelView(?=\\s*[\\[)])")

		/** How the camera looks along the axes of what's drawn (a ship's own, or the level's). */
		private val TURNED = """
			flat in vec4 astronauticsTurned;
			vec3 astronauticsAlong(vec3 v) { return v + 2.0 * cross(astronauticsTurned.xyz, cross(astronauticsTurned.xyz, v) + astronauticsTurned.w * v); }
			mat4 astronauticsLooks = vxModelView * mat4(mat3(astronauticsAlong(vec3(1.0, 0.0, 0.0)), astronauticsAlong(vec3(0.0, 1.0, 0.0)), astronauticsAlong(vec3(0.0, 0.0, 1.0))));
		""".trimIndent() + "\n"

		/** What the hook gives a pack's code of a pixel: its texel (not tinted), where in its block and its quad it is, its face (down, up, north, south, west, east), block, light and tint. */
		private const val PARAMETERS = "struct VoxyFragmentParameters {\n\tvec4 sampledColour;\n\tvec2 tile;\n\tvec2 uv;\n\tuint face;\n\tuint modelId;\n\tvec2 lightMap;\n\tvec4 tinting;\n\tuint customId;\n};\n"

		/** How it's seen now (put back as it was, by who draws something seen another way within a frame). */
		var view = Seen(Matrix4f(), Matrix4f(), Matrix4f(), 0.0)
		private var before = view
		private var frame = -1L

		/** The far ground about to be drawn so, in frame [n]. */
		fun seen(modelView: Matrix4f, projection: Matrix4f, game: Matrix4f, reach: Double, n: Long, star: Vector3f? = null) {
			if (n != frame) { frame = n; before = view }
			view = Seen(Matrix4f(modelView), Matrix4f(projection), Matrix4f(game), reach, star)
		}

		/** Whether it's ours to be: not if Voxy's here to do it. (Asked before there are mods.) */
		private val ours by lazy { LoadingModList.get().getModFileById("voxy") == null }

		/** What a pack's told is there, and that there's far ground as Voxy has it. */
		@JvmStatic
		fun defines(all: ImmutableList<StringPair>): ImmutableList<StringPair> =
			if (!ours) all else ImmutableList.builder<StringPair>().addAll(all).add(StringPair("VOXY", "")).build()

		/** The uniforms the hook has, for every program of a pack's. */
		@JvmStatic
		fun uniforms(to: UniformHolder) {
			if (!ours) return
			fun matrix(name: String, of: () -> Matrix4f) { to.uniformMatrix(UniformUpdateFrequency.PER_FRAME, name, Supplier { of() }) }
			matrix("vxModelView") { view.modelView }
			matrix("vxModelViewInv") { Matrix4f(view.modelView).invert() }
			matrix("vxModelViewPrev") { before.modelView }
			matrix("vxProj") { view.projection }
			matrix("vxProjInv") { Matrix4f(view.projection).invert() }
			matrix("vxProjPrev") { before.projection }
			to.uniform1i(UniformUpdateFrequency.PER_FRAME, "vxRenderDistance") { (view.reach / 16.0).toInt() }
		}

		/** Far ground drawn by the pack in use, wherever it can. */
		fun init() {
			LodLit.now = { ((Iris.getPipelineManager().pipelineNullable as? Has)?.`astronautics$far`())?.takeIf { it.ready } }
		}
	}
}
