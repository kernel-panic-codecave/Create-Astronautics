package net.kernelpanicsoft.relativity.client.lens.look

import foundry.veil.api.client.render.VeilLevelPerspectiveRenderer
import foundry.veil.api.client.render.VeilRenderSystem
import foundry.veil.api.client.render.post.PostPipeline
import foundry.veil.forge.event.ForgeVeilPostProcessingEvent
import net.kernelpanicsoft.relativity.CreateRelativity
import net.kernelpanicsoft.relativity.config.RelativityConfig
import net.kernelpanicsoft.relativity.spacetime.SpacetimeField
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL30
import net.minecraft.resources.ResourceLocation
import foundry.veil.api.client.render.shader.uniform.ShaderUniformAccess
import org.joml.Vector4fc
import qouteall.imm_ptl.core.render.GuiPortalRendering
import qouteall.imm_ptl.core.render.context_management.PortalRendering
import qouteall.imm_ptl.core.render.context_management.WorldRenderInfo
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.common.NeoForge
import org.joml.Vector4f
import net.kernelpanicsoft.relativity.client.lens.capture.LensCaptures
import net.kernelpanicsoft.relativity.throat.Throats
import net.minecraft.world.phys.Vec3

/**
 * The lens (RelativityConfig.LensMode: REAL, light as it really is; STYLIZED, that and touches that aren't strictly
 * real, the walls' glow): each source in view drawn by its kind's module (LensModule: its GLSL and its data), all in one pass over the finished frame (a Veil post pipeline,
 * stylized_lens.json, shader stylized_lens.fsh, the modules put in as create_relativity:lens_modules). Each module
 * answers for its source alone; the pass adds them up. Its data's packed each frame, just before the pass, from the
 * camera ([LensModules.pack], into a float texture); the pipeline runs while anything's drawn, or the camera's in a
 * throat. Light turned off the screen is read from what's round a source ([LensCaptures]): wormhole mouths seen
 * through, the nearest source that asks for it (a black hole). In a wormhole's throat it's the whole view: what's not
 * drawn there is light from round its two mouths (LensCaptures.throatView). Other level views (Veil's perspectives,
 * Immersive Portals' portals and captures) aren't lensed.
 */
object StylizedLens {
	val PIPELINE = CreateRelativity.id("stylized_lens")

	/** Whether the pass leaves the frame as it was (tests: the frame without the lens, to compare). */
	@JvmField
	var bypass = false

	fun init() {
		LensModules.register(HoleModule)
		LensModules.register(MassModule)
		LensModules.register(MouthModule)
		LensModules.register(BubbleModule)
		LensModules.register(WarpTubeModule)
		LensModules.register(KrasnikovModule)
		FrameClock.init()
		// (The hole's tables, about a second's work, made off the render thread before they're first needed.)
		java.util.concurrent.CompletableFuture.runAsync {
			net.kernelpanicsoft.relativity.physics.SchwarzschildView.let { it.pathTable; it.fallTable; it.bendTable; it.turnTable }
		}
		NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post::class.java) { onClientTick() }
		NeoForge.EVENT_BUS.addListener(ForgeVeilPostProcessingEvent.Pre::class.java, ::onPre)
	}

	/** Whether sources are drawn (the lens mode's real or stylized). */
	val enabled: Boolean get() = RelativityConfig.Client.Render.lensMode != RelativityConfig.LensMode.OFF

	/** The modules' GLSL (Veil's create_relativity:lens_modules: VeilGeneratedIncludeMixin). */
	@JvmStatic
	fun modules(): String = LensModules.include { solver ->
		val at = ResourceLocation.fromNamespaceAndPath(solver.namespace, "lens_modules/${solver.path}.glsl")
		Minecraft.getInstance().resourceManager.getResource(at).orElseThrow { IllegalStateException("no lens module $at") }
			.open().use { String(it.readAllBytes(), Charsets.UTF_8) }
	}

	private val packer = LensPacker()

	/** Whether anything's drawn from the camera now in [level] ([LensModules.pack], no views). */
	private fun anyShown(level: ClientLevel): Boolean {
		val camera = Minecraft.getInstance().gameRenderer.mainCamera.position
		LensModules.pack(SpacetimeField.sources(level), LensContext(camera, level, emptyList()), packer)
		return !LensModules.isEmpty
	}

	private fun onClientTick() {
		val level = Minecraft.getInstance().level
		val wanted = level != null && enabled && (Throats.isThroat(level) || anyShown(level))
		val post = VeilRenderSystem.renderer().postProcessingManager
		if (wanted && !post.isActive(PIPELINE)) post.add(PIPELINE)
		else if (!wanted && post.isActive(PIPELINE)) post.remove(PIPELINE)
	}

	private fun onPre(event: ForgeVeilPostProcessingEvent.Pre) {
		if (event.name != PIPELINE) return
		val pipeline = event.pipeline
		val level = Minecraft.getInstance().level
		val camera = Minecraft.getInstance().gameRenderer.mainCamera.position
		// (Not in other views Veil or Immersive Portals draw: perspectives, portals' far sides, a wormhole view's faces.)
		if (level == null || VeilLevelPerspectiveRenderer.isRenderingPerspective() || GuiPortalRendering.isRendering() ||
			PortalRendering.isRendering() || WorldRenderInfo.isRendering() || bypass) {
			if (level != null) LensModules.pack(emptyList(), LensContext(camera, level, emptyList()), packer)
			else packer.clear()
			bindData(event)
			uploadHoleTables(pipeline)
			pipeline.getUniformSafe("ViewCount").setInt(0)
			pipeline.getUniformSafe("HoleViewCount").setInt(0)
			pipeline.getUniformSafe("InThroat").setInt(0)
			bindViews(event, emptyList(), null)
			pipeline.getUniformSafe("CameraViewAt").setVector(0f, 0f, 0f, 0f)
			event.context.setTexture("CameraView", GL11.GL_TEXTURE_2D, blank, 0)
			event.context.setTexture("CameraViewDepth", GL11.GL_TEXTURE_2D, blank, 0)
			bindThroat(event, null)
			// (Showing nothing in the frame itself: the mouths are Immersive Portals' to draw. In a view it draws,
			// they're left as they are: it's the frame's say.)
			if (level == null || bypass) LensCaptures.release()
			return
		}
		val views = LensCaptures.views(level, camera)
		LensModules.pack(SpacetimeField.sources(level), LensContext(camera, level, views), packer)
		bindData(event)
		uploadHoleTables(pipeline)
		uploadViews(pipeline, camera, views)
		pipeline.getUniformSafe("LensStylized").setInt(if (RelativityConfig.Client.Render.lensMode == RelativityConfig.LensMode.STYLIZED) 1 else 0)
		pipeline.getUniformSafe("LensTime").setFloat(((level.gameTime % 72000L + Minecraft.getInstance().timer.getGameTimeDeltaPartialTick(false)) / 20.0).toFloat())
		// (What's round the nearest source that asks: light it turns off the screen is read from there.)
		val holeView = LensModules.capture?.let { LensCaptures.holeView(level, camera.add(it)) }
		pipeline.getUniformSafe("HoleViewCount").setInt(if (holeView != null) 1 else 0)
		// (Where it's seen from: its centre, or above it, out of the ground.)
		holeView?.second?.subtract(camera)?.let { pipeline.getUniformSafe("HoleViewAt").setVector(it.x.toFloat(), it.y.toFloat(), it.z.toFloat(), 0f) }
		bindViews(event, views, holeView?.first)
		// (What's round the camera: light turned off the screen near it.)
		val cameraView = LensCaptures.cameraView(level, camera)
		pipeline.getUniformSafe("CameraViewAt").setVector(
			(cameraView.second.x - camera.x).toFloat(), (cameraView.second.y - camera.y).toFloat(), (cameraView.second.z - camera.z).toFloat(), 1f)
		event.context.setTexture("CameraView", GL11.GL_TEXTURE_2D, cameraView.first.atlas, 0)
		event.context.setTexture("CameraViewDepth", GL11.GL_TEXTURE_2D, cameraView.first.depth, 0)
		val throatView = LensCaptures.throatView(level)
		uploadThroat(pipeline, throatView, camera)
		bindThroat(event, throatView)
	}

	/** The spinning holes to table this frame (hole_table.fsh: HoleModule's slots). */
	private fun uploadHoleTables(pipeline: PostPipeline) {
		val n = if (packer.size == 0) 0 else HoleModule.tableCount
		pipeline.getUniformSafe("HoleTableCount").setInt(n)
		val records = HoleModule.tableRecords
		val spins = HoleModule.tableSpins
		pipeline.getUniformSafe("HoleTableRecords").setVector(records[0].toFloat(), records[1].toFloat(), records[2].toFloat(), records[3].toFloat())
		pipeline.getUniformSafe("HoleTableSpins").setVector(spins[0], spins[1], spins[2], spins[3])
	}

	/** The modules' data texture (R32F, a float a texel, [DATA_WIDTH] a row). */
	private var data = 0

	private const val DATA_WIDTH = 1024

	/** The packed data into its texture, on its sampler. */
	private fun bindData(event: ForgeVeilPostProcessingEvent.Pre) {
		if (data == 0) data = GL11.glGenTextures()
		val rows = maxOf(1, (packer.size + DATA_WIDTH - 1) / DATA_WIDTH)
		val buffer = org.lwjgl.BufferUtils.createFloatBuffer(rows * DATA_WIDTH)
		buffer.put(packer.data, 0, packer.size)
		buffer.rewind()
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, data)
		GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_R32F, DATA_WIDTH, rows, 0, GL11.GL_RED, GL11.GL_FLOAT, buffer)
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST)
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST)
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
		event.context.setTexture("LensData", GL11.GL_TEXTURE_2D, data, 0)
		for (module in LensModules.all) for ((name, texture) in module.textures) event.context.setTexture(name, GL11.GL_TEXTURE_2D, texture(), 0)
	}

	/**
	 * Seen from in a throat ([view]'s; none: not in one): where the camera is along it and round it (ThroatSpace.frame),
	 * its mouths' radius and its half length.
	 */
	private fun uploadThroat(pipeline: PostPipeline, view: LensCaptures.ThroatView?, camera: Vec3) {
		pipeline.getUniformSafe("InThroat").setInt(if (view != null) 1 else 0)
		if (view == null) return
		val space = view.record.space()
		val (n, ex, ez) = space.frame(camera)
		fun set(name: String, v: Vec3, w: Double) = pipeline.getUniformSafe(name).setVector(v.x.toFloat(), v.y.toFloat(), v.z.toFloat(), w.toFloat())
		set("ThroatN", n, space.along(camera) / space.throat.halfLength)
		set("ThroatEx", ex, space.mouth)
		set("ThroatEz", ez, space.radiusAt(camera))
	}

	/** A throat's two captures (A's, B's) and its light paths on their samplers; blanks where there's none. */
	private fun bindThroat(event: ForgeVeilPostProcessingEvent.Pre, view: LensCaptures.ThroatView?) {
		val context = event.context
		context.setTexture("ThroatA", GL11.GL_TEXTURE_2D, view?.a?.atlas ?: blank, 0)
		context.setTexture("ThroatADepth", GL11.GL_TEXTURE_2D, view?.a?.depth ?: blank, 0)
		context.setTexture("ThroatB", GL11.GL_TEXTURE_2D, view?.b?.atlas ?: blank, 0)
		context.setTexture("ThroatBDepth", GL11.GL_TEXTURE_2D, view?.b?.depth ?: blank, 0)
		context.setTexture("ThroatPaths", GL11.GL_TEXTURE_2D, view?.let { LensCaptures.throatTable(it.record.space().throat) } ?: blank, 0)
	}

	private val viewCentres = Array(LensCaptures.MAX_VIEWS) { Vector4f() }

	/** The wormholes seen through: each near mouth's centre (light turned off the screen near it reads its capture). */
	private fun uploadViews(pipeline: PostPipeline, camera: Vec3, views: List<LensCaptures.View>) {
		for ((k, view) in views.withIndex()) {
			val at = view.near.originPos.subtract(camera)
			viewCentres[k].set(at.x.toFloat(), at.y.toFloat(), at.z.toFloat(), view.near.throat.toFloat())
		}
		pipeline.getUniformSafe("ViewCount").setInt(views.size)
		pipeline.getUniformSafe("Views").setVec4s(viewCentres)
		pipeline.getUniformSafe("CaptureRange").setVector(LensCaptures.CAPTURE_NEAR, LensCaptures.captureFar)
		pipeline.getUniformSafe("CaptureFace").setFloat(LensCaptures.faceSize().toFloat())
	}

	/** Each view's two atlases (near's and far's) and their depths on its samplers, and the hole's; a blank where there's none. */
	private fun bindViews(event: ForgeVeilPostProcessingEvent.Pre, views: List<LensCaptures.View>, hole: LensCaptures.Capture?) {
		val context = event.context
		context.setTexture("HoleView", GL11.GL_TEXTURE_2D, hole?.atlas ?: blank, 0)
		context.setTexture("HoleViewDepth", GL11.GL_TEXTURE_2D, hole?.depth ?: blank, 0)
		for (k in 0 until LensCaptures.MAX_VIEWS) {
			val view = views.getOrNull(k)
			context.setTexture("ViewNear$k", GL11.GL_TEXTURE_2D, view?.nearCapture?.atlas ?: blank, 0)
			context.setTexture("ViewFar$k", GL11.GL_TEXTURE_2D, view?.farCapture?.atlas ?: blank, 0)
			context.setTexture("ViewNearDepth$k", GL11.GL_TEXTURE_2D, view?.nearCapture?.depth ?: blank, 0)
			context.setTexture("ViewFarDepth$k", GL11.GL_TEXTURE_2D, view?.farCapture?.depth ?: blank, 0)
		}
	}

	/**
	 * Sets a vec4 array uniform to [values], uploaded. (Veil 4.3.2's setVectors has its change test backwards: it
	 * uploads only if some vector's unchanged, so with every one changing, say every position from a moving camera,
	 * nothing's sent and the lens stays where it was. A second call, every vector now unchanged, sends them; were it
	 * fixed, the first sends them and the second does nothing.)
	 */
	private fun ShaderUniformAccess.setVec4s(values: Array<out Vector4fc>) {
		setVectors(*values)
		setVectors(*values)
	}

	/** A 1 × 1 black texture, for samplers with nothing to show (one left unbound spoils the draw). */
	private val blank: Int by lazy {
		val id = GL11.glGenTextures()
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, id)
		GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, 1, 1, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, intArrayOf(0xFF000000.toInt()))
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
		id
	}
}
