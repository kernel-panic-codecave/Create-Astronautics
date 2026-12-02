package net.kernelpanicsoft.relativity.client.lens.look

import foundry.veil.api.client.render.VeilLevelPerspectiveRenderer
import foundry.veil.api.client.render.VeilRenderSystem
import foundry.veil.api.client.render.post.PostPipeline
import foundry.veil.forge.event.ForgeVeilPostProcessingEvent
import net.kernelpanicsoft.relativity.CreateRelativity
import net.kernelpanicsoft.relativity.config.RelativityConfig
import net.kernelpanicsoft.relativity.spacetime.BlackHoleKind
import net.kernelpanicsoft.relativity.spacetime.FieldSource
import net.kernelpanicsoft.relativity.spacetime.KrasnikovKind
import net.kernelpanicsoft.relativity.spacetime.MassKind
import net.kernelpanicsoft.relativity.spacetime.WarpBubbleKind
import net.kernelpanicsoft.relativity.spacetime.WarpTubeKind
import net.kernelpanicsoft.relativity.spacetime.WormholeMouthKind
import net.kernelpanicsoft.relativity.spacetime.SpacetimeField
import net.kernelpanicsoft.relativity.physics.SchwarzschildDeflection
import net.minecraft.client.Minecraft
import kotlin.math.ln
import net.minecraft.client.multiplayer.ClientLevel
import org.lwjgl.opengl.GL11
import foundry.veil.api.client.render.shader.uniform.ShaderUniformAccess
import org.joml.Vector4fc
import qouteall.imm_ptl.core.render.GuiPortalRendering
import qouteall.imm_ptl.core.render.context_management.PortalRendering
import qouteall.imm_ptl.core.render.context_management.WorldRenderInfo
import net.minecraft.world.level.Level
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.common.NeoForge
import org.joml.Vector4f
import net.kernelpanicsoft.relativity.client.lens.capture.LensCaptures
import net.kernelpanicsoft.relativity.throat.Throats
import net.minecraft.world.phys.Vec3

/**
 * The stylized lens (RelativityConfig.LensMode.STYLIZED; REAL draws it too): each source in view drawn by its kind's
 * look (SourceLooks), all in one pass over the finished frame (a Veil post pipeline, stylized_lens.json, shader
 * stylized_lens.fsh) in closed form: no light is marched. Its scene ([LensScene]) is built each frame, just before the
 * pass, from the camera; the pipeline runs only while there's something in it. Light bent off the screen is read from
 * what's round the source ([LensCaptures]): wormhole mouths seen through, the nearest black hole. In a wormhole's
 * throat it's the whole view: what's not drawn there is light from round its two mouths (LensCaptures.throatView).
 * Other level views (Veil's perspectives, Immersive Portals' portals and captures) aren't lensed.
 */
object StylizedLens {
	val PIPELINE = CreateRelativity.id("stylized_lens")

	/**
	 * Most of each drawn (stylized_lens.fsh's MAX_HOLES, MAX_MASSES, MAX_MOUTHS, MAX_BUBBLES, MAX_SEGMENTS): the nearest.
	 */
	const val MAX_HOLES = 8
	const val MAX_MASSES = 16
	const val MAX_MOUTHS = 8
	const val MAX_BUBBLES = 8
	const val MAX_SEGMENTS = 64

	/** Whether the pass leaves the frame as it was (tests: the frame without the lens, to compare). */
	@JvmField
	var bypass = false

	private val holes = Array(MAX_HOLES) { Vector4f() }
	private val holeAlpha = Array(MAX_HOLES) { Vector4f() }
	private val holeBeta = Array(MAX_HOLES) { Vector4f() }
	private val shadows = FloatArray(MAX_HOLES * LensScene.SHADOW_BINS)
	private val disks = Array(MAX_HOLES) { Vector4f() }
	private val diskProfiles = FloatArray(MAX_HOLES * LensScene.DISK_SAMPLES)
	private val masses = Array(MAX_MASSES) { Vector4f() }
	private val massSoftening = FloatArray(MAX_MASSES)
	private val mouths = Array(MAX_MOUTHS) { Vector4f() }
	private val bubbles = Array(MAX_BUBBLES) { Vector4f() }
	private val bubbleAxes = Array(3 * MAX_BUBBLES) { Vector4f() }
	private val bubbleDirections = Array(MAX_BUBBLES) { Vector4f() }
	private val segmentFrom = Array(MAX_SEGMENTS) { Vector4f() }
	private val segmentTo = Array(MAX_SEGMENTS) { Vector4f() }

	fun init() {
		SourceLooks.register(BlackHoleKind, HoleLook)
		SourceLooks.register(MassKind, MassLook)
		SourceLooks.register(WormholeMouthKind, MouthLook)
		SourceLooks.register(WarpBubbleKind, BubbleLook)
		SourceLooks.register(WarpTubeKind, WarpTubeLook)
		SourceLooks.register(KrasnikovKind, KrasnikovLook)
		NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post::class.java) { onClientTick() }
		NeoForge.EVENT_BUS.addListener(ForgeVeilPostProcessingEvent.Pre::class.java, ::onPre)
	}

	/** Whether sources are drawn stylized (the lens mode's stylized or real). */
	val enabled: Boolean get() = RelativityConfig.Client.Render.lensMode != RelativityConfig.LensMode.OFF

	/** The scene from the camera now: every source in [level] its look shows. */
	fun scene(level: Level): LensScene {
		val scene = LensScene(Minecraft.getInstance().gameRenderer.mainCamera.position)
		for (source in SpacetimeField.sources(level)) show(source, scene)
		return scene
	}

	private fun <D : Any> show(source: FieldSource<D>, scene: LensScene) = SourceLooks.show(source, scene)

	private fun onClientTick() {
		val level = Minecraft.getInstance().level
		val wanted = level != null && enabled && (Throats.isThroat(level) || !scene(level).isEmpty)
		val post = VeilRenderSystem.renderer().postProcessingManager
		if (wanted && !post.isActive(PIPELINE)) post.add(PIPELINE)
		else if (!wanted && post.isActive(PIPELINE)) post.remove(PIPELINE)
	}

	private fun onPre(event: ForgeVeilPostProcessingEvent.Pre) {
		if (event.name != PIPELINE) return
		val pipeline = event.pipeline
		val level = Minecraft.getInstance().level
		// (Not in other views Veil or Immersive Portals draw: perspectives, portals' far sides, a wormhole view's faces.)
		if (level == null || VeilLevelPerspectiveRenderer.isRenderingPerspective() || GuiPortalRendering.isRendering() ||
			PortalRendering.isRendering() || WorldRenderInfo.isRendering() || bypass) {
			for (count in listOf("HoleCount", "MassCount", "MouthCount", "BubbleCount", "SegmentCount", "ViewCount")) pipeline.getUniformSafe(count).setInt(0)
			pipeline.getUniformSafe("HoleViewCount").setInt(0)
			pipeline.getUniformSafe("InThroat").setInt(0)
			bindViews(event, emptyList(), null)
			bindThroat(event, null)
			// (Showing nothing in the frame itself: the mouths are Immersive Portals' to draw. In a view it draws,
			// they're left as they are: it's the frame's say.)
			if (level == null || bypass) LensCaptures.release()
			return
		}
		val scene = scene(level)
		val views = (level as? ClientLevel)?.let { LensCaptures.views(it, scene.camera) }.orEmpty()
		// (A mouth seen through is its view's to draw.)
		scene.mouths.removeIf { mouth -> views.any { it.near.originPos.distanceToSqr(scene.camera.add(mouth.at.x(), mouth.at.y(), mouth.at.z())) < 1e-4 } }
		upload(pipeline, scene, level)
		uploadViews(pipeline, scene, views)
		// (The nearest hole in reach: what's round it, for light it bends off the screen.)
		val reach = Minecraft.getInstance().options.renderDistance().get() * 16.0
		val hole = scene.holes.minByOrNull { it.at.lengthSquared() }?.takeIf { it.at.length() < reach }
		val holeView = hole?.let { h -> (level as? ClientLevel)?.let { LensCaptures.holeView(it, scene.camera.add(h.at.x(), h.at.y(), h.at.z())) } }
		pipeline.getUniformSafe("HoleViewCount").setInt(if (holeView != null) 1 else 0)
		// (Where it's seen from: the hole's centre, or above it, out of the ground.)
		holeView?.second?.subtract(scene.camera)?.let { pipeline.getUniformSafe("HoleViewAt").setVector(it.x.toFloat(), it.y.toFloat(), it.z.toFloat(), 0f) }
		bindViews(event, views, holeView?.first)
		val throatView = (level as? ClientLevel)?.let { LensCaptures.throatView(it) }
		uploadThroat(pipeline, throatView, scene.camera)
		bindThroat(event, throatView)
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
	private val viewThroats = Array(LensCaptures.MAX_VIEWS) { Vector4f() }

	/** The wormholes seen through: each near mouth's centre and throat, its tunnel and mouth, the throat's light table. */
	private fun uploadViews(pipeline: PostPipeline, scene: LensScene, views: List<LensCaptures.View>) {
		for ((k, view) in views.withIndex()) {
			val at = view.near.originPos.subtract(scene.camera)
			viewCentres[k].set(at.x.toFloat(), at.y.toFloat(), at.z.toFloat(), view.near.throat.toFloat())
			viewThroats[k].set(view.near.tunnel.toFloat(), view.near.mouthRadius.toFloat(), 0f, 0f)
		}
		pipeline.getUniformSafe("ViewCount").setInt(views.size)
		pipeline.getUniformSafe("Views").setVec4s(viewCentres)
		pipeline.getUniformSafe("ViewThroats").setVec4s(viewThroats)
		pipeline.getUniformSafe("ThroatTable").setFloats(*LensCaptures.table)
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

	/**
	 * Schwarzschild's bend (physics-core SchwarzschildDeflection) at u = b_c / b, u = k / 128, less −ln(1 − u)
	 * (stylized_lens.fsh's HoleBendTable: what's left is smooth to the edge).
	 */
	private val bendTable: FloatArray by lazy {
		FloatArray(128) { k ->
			val u = k / 128.0
			if (k == 0) 0f else (SchwarzschildDeflection.alpha(SchwarzschildDeflection.EDGE / u) + ln(1.0 - u)).toFloat()
		}
	}

	private fun upload(pipeline: PostPipeline, scene: LensScene, level: Level) {
		val minecraft = Minecraft.getInstance()
		val nearHoles = scene.holes.sortedBy { it.at.lengthSquared() }.take(MAX_HOLES)
		shadows.fill(0f)
		diskProfiles.fill(0f)
		for ((i, hole) in nearHoles.withIndex()) {
			holes[i].set(hole.at.x().toFloat(), hole.at.y().toFloat(), hole.at.z().toFloat(), hole.mass.toFloat())
			holeAlpha[i].set(hole.alpha.x().toFloat(), hole.alpha.y().toFloat(), hole.alpha.z().toFloat(), 0f)
			holeBeta[i].set(hole.beta.x().toFloat(), hole.beta.y().toFloat(), hole.beta.z().toFloat(), 0f)
			hole.shadow.copyInto(shadows, i * LensScene.SHADOW_BINS)
			val disk = hole.disk
			if (disk == null) disks[i].set(0f) else {
				disks[i].set(disk.brightness, disk.inner.toFloat(), disk.outer.toFloat(), disk.sense)
				disk.temperatures.copyInto(diskProfiles, i * LensScene.DISK_SAMPLES)
			}
		}
		val nearMasses = scene.masses.sortedBy { it.at.lengthSquared() }.take(MAX_MASSES)
		for ((i, mass) in nearMasses.withIndex()) {
			masses[i].set(mass.at.x().toFloat(), mass.at.y().toFloat(), mass.at.z().toFloat(), mass.mass.toFloat())
			massSoftening[i] = mass.softening.toFloat()
		}
		val nearMouths = scene.mouths.sortedBy { it.at.lengthSquared() }.take(MAX_MOUTHS)
		for ((i, mouth) in nearMouths.withIndex()) mouths[i].set(mouth.at.x().toFloat(), mouth.at.y().toFloat(), mouth.at.z().toFloat(), mouth.throat.toFloat())
		val nearBubbles = scene.bubbles.sortedBy { it.at.lengthSquared() }.take(MAX_BUBBLES)
		for ((i, bubble) in nearBubbles.withIndex()) {
			bubbles[i].set(bubble.at.x().toFloat(), bubble.at.y().toFloat(), bubble.at.z().toFloat(), bubble.speed.toFloat())
			// (Each axis over its length squared: a point's coordinates along them are its place in the unit sphere.)
			for (j in 0 until 3) {
				val axis = bubble.axes[j]
				val l2 = axis.lengthSquared().coerceAtLeast(1e-9)
				bubbleAxes[3 * i + j].set((axis.x() / l2).toFloat(), (axis.y() / l2).toFloat(), (axis.z() / l2).toFloat(), 0f)
			}
			bubbleDirections[i].set(bubble.direction.x().toFloat(), bubble.direction.y().toFloat(), bubble.direction.z().toFloat(), 0f)
		}
		val nearSegments = scene.segments.sortedBy { segmentDistance(it.from, it.to) }.take(MAX_SEGMENTS)
		for ((i, segment) in nearSegments.withIndex()) {
			segmentFrom[i].set(segment.from.x().toFloat(), segment.from.y().toFloat(), segment.from.z().toFloat(), segment.radius.toFloat())
			// (Its kind in its strength's sign: Krasnikov's negative.)
			val strength = segment.strength.toFloat().coerceIn(1e-3f, 64f)
			segmentTo[i].set(segment.to.x().toFloat(), segment.to.y().toFloat(), segment.to.z().toFloat(), if (segment.krasnikov) -strength else strength)
		}
		fun uniform(name: String) = pipeline.getUniformSafe(name)
		uniform("MouthCount").setInt(nearMouths.size)
		uniform("Mouths").setVec4s(mouths)
		uniform("BubbleCount").setInt(nearBubbles.size)
		uniform("Bubbles").setVec4s(bubbles)
		uniform("BubbleAxes").setVec4s(bubbleAxes)
		uniform("BubbleDirections").setVec4s(bubbleDirections)
		uniform("SegmentCount").setInt(nearSegments.size)
		uniform("SegmentFrom").setVec4s(segmentFrom)
		uniform("SegmentTo").setVec4s(segmentTo)
		uniform("LensTime").setFloat(((level.gameTime % 72000L + minecraft.timer.getGameTimeDeltaPartialTick(false)) / 20.0).toFloat())
		uniform("HoleCount").setInt(nearHoles.size)
		uniform("Holes").setVec4s(holes)
		uniform("HoleAlpha").setVec4s(holeAlpha)
		uniform("HoleBeta").setVec4s(holeBeta)
		uniform("HoleShadow").setFloats(*shadows)
		uniform("HoleBendTable").setFloats(*bendTable)
		uniform("Disks").setVec4s(disks)
		uniform("DiskProfile").setFloats(*diskProfiles)
		uniform("MassCount").setInt(nearMasses.size)
		uniform("Masses").setVec4s(masses)
		uniform("MassSoftening").setFloats(*massSoftening)
		uniform("DiskScheme").setInt(RelativityConfig.Client.Render.diskScheme.ordinal)
		val gradient = diskGradient()
		uniform("DiskGradient").setVec4s(Array(8) { k -> Vector4f(gradient[k][0], gradient[k][1], gradient[k][2], 1f) })
		val c = RelativityConfig.speedOfLight(level.dimension())
		val seconds = (level.gameTime % 72000L + minecraft.timer.getGameTimeDeltaPartialTick(false)) / 20.0
		uniform("DiskTime").setFloat((seconds * c).toFloat())
	}

	/** The disk scheme's colours, hottest first (RGB 0-1, 8 of them): the custom gradient sampled evenly, else the film look's. */
	private fun diskGradient(): List<FloatArray> = when (RelativityConfig.Client.Render.diskScheme) {
		RelativityConfig.DiskScheme.CUSTOM -> RelativityConfig.Client.Render.diskGradient.let { g ->
			List(8) { k -> g.sample(k / 7f).let { c -> floatArrayOf(c.red / 255f, c.green / 255f, c.blue / 255f) } }
		}
		else -> MOVIE_GRADIENT
	}

	/** The film look's colours, hottest first: white-hot, gold, orange, ember (each twice, eight in all). */
	private val MOVIE_GRADIENT = listOf(0xFFF3DC, 0xFFE0A8, 0xFFC56A, 0xFFA040, 0xFF7A1C, 0xC0500C, 0x6A1E04, 0x3A1002).map { c ->
		floatArrayOf(((c shr 16) and 255) / 255f, ((c shr 8) and 255) / 255f, (c and 255) / 255f)
	}
}
