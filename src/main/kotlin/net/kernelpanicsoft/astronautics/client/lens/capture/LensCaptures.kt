package net.kernelpanicsoft.astronautics.client.lens.capture

import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.platform.NativeImage
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.lens.look.Lens
import net.kernelpanicsoft.astronautics.physics.wormhole.Throat
import net.kernelpanicsoft.astronautics.portal.WormholePortal
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.NaturalWormholes
import net.kernelpanicsoft.astronautics.client.lens.look.RiftModule
import net.kernelpanicsoft.astronautics.space.Passage
import net.kernelpanicsoft.astronautics.space.RiftPassage
import net.kernelpanicsoft.astronautics.space.RoundPassage
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.spacetime.Wormholes
import net.kernelpanicsoft.astronautics.throat.Throats
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import org.joml.Matrix4f
import org.joml.Vector3d
import org.joml.Vector3f
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import org.lwjgl.opengl.GL14
import org.lwjgl.opengl.GL30
import org.lwjgl.opengl.GL42
import qouteall.imm_ptl.core.ClientWorldLoader
import qouteall.imm_ptl.core.render.GuiPortalRendering
import qouteall.imm_ptl.core.render.context_management.WorldRenderInfo
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.util.Collections
import java.util.IdentityHashMap
import java.util.UUID
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.max

/**
 * What's round the sources the lens (lens.fsh) bends light past, for light that leaves the screen:
 * round each of the nearest [MAX_VIEWS] wormholes' mouths in view and round its twin ([views]), and round the nearest
 * black hole ([holeView]). Each is a capture: what's there all round, colour and depth (an atlas of six faces, [faceSize]
 * square, 3 by 2: [FACES]), rendered by Immersive Portals from the source's centre (GuiPortalRendering: any loaded level,
 * a twin's in another too), [PER_FRAME] faces a frame for each, copied into its atlas once drawn (they're drawn at the
 * frame's end). Light through a throat shows its twin's; light that turns back in it, this mouth's own (physics-core
 * Throat: [table]). A mouth the lens draws, Immersive Portals leaves out of the frame (WormholePortal.isVisible).
 */
object LensCaptures {
	/** Most wormholes seen through at once (lens.fsh's MAX_VIEWS). */
	const val MAX_VIEWS = 2

	/**
	 * A face's side (texels, lens.fsh's CaptureFace): as many as Immersive Portals draws it with across (it draws
	 * each the window's size, so the window's lesser side; more would add nothing), so what's captured is as sharp as
	 * the frame. At least 256, and within what the GPU allows (the atlas is three faces wide).
	 */
	@JvmStatic
	fun faceSize(): Int {
		val target = Minecraft.getInstance().mainRenderTarget
		val most = GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE) / 3
		return minOf(target.width, target.height).coerceIn(256, most)
	}

	/** Faces rendered a frame, for the capture whose turn it is ([mayDraw]). */
	private const val PER_FRAME = 2

	/** Captures asked for so far this frame, and last frame: they take turns, one drawing a frame ([mayDraw]). */
	private var askedNow = 0
	private var askedBefore = 1

	/**
	 * Whether the capture asking now may draw this frame: one of those asked for draws, in turn. (Each face is a whole
	 * world drawn: a hole's and the camera's at two a frame each, or two mouths' and their twins', cost several frames'
	 * worth a frame.)
	 */
	private fun mayDraw(): Boolean = (frame + askedNow++) % askedBefore == 0L

	/** A face's near and far planes (blocks; CaptureProjectionMixin): its depth read back as distance by these. */
	const val CAPTURE_NEAR = 0.05f

	/** (The far plane's the game's own: captures see as far as the player does, so what they show matches the frame.) */
	@JvmStatic
	val captureFar: Float get() = Minecraft.getInstance().gameRenderer.depthFar

	/**
	 * The atlas's faces, each where the camera looks and its up (lens.fsh's atlasCoord): tile k at column
	 * k % 3, row k / 3.
	 */
	val FACES: List<Pair<Vector3f, Vector3f>> = listOf(
		Vector3f(1f, 0f, 0f) to Vector3f(0f, 1f, 0f), Vector3f(-1f, 0f, 0f) to Vector3f(0f, 1f, 0f),
		Vector3f(0f, 1f, 0f) to Vector3f(0f, 0f, -1f), Vector3f(0f, -1f, 0f) to Vector3f(0f, 0f, 1f),
		Vector3f(0f, 0f, 1f) to Vector3f(0f, 1f, 0f), Vector3f(0f, 0f, -1f) to Vector3f(0f, 1f, 0f),
	)

	/** What's round one mouth or hole: its atlases, its faces' targets, which faces are drawn and waiting to be copied. */
	class Capture(val face: Int) {
		val atlas: Int = GL11.glGenTextures().also { id ->
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, id)
			GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, 3 * face, 2 * face, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, null as ByteBuffer?)
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR)
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR)
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE)
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE)
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
		}
		val faces: List<RenderTarget> = List(6) { k -> TextureTarget(face, face, true, Minecraft.ON_OSX).also { targets += it; faceOf[it] = this to k } }

		/**
		 * The faces' depth, laid out as [atlas]: how far each pixel's surface is, so a ray from anywhere in the mouth
		 * finds what it meets (not only one from the centre). In the faces' own depth format (whatever Immersive
		 * Portals makes it: depth, or depth and stencil), so they blit straight in.
		 */
		val depth: Int = GL11.glGenTextures().also { id ->
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, faces[0].depthTextureId)
			val format = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL30.GL_TEXTURE_INTERNAL_FORMAT)
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, id)
			// (Unsized as vanilla makes it, made the same way: the driver picks the same.)
			when (format) {
				GL11.GL_DEPTH_COMPONENT -> GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, format, 3 * face, 2 * face, 0, GL11.GL_DEPTH_COMPONENT,
					GL11.GL_FLOAT, null as ByteBuffer?)
				GL30.GL_DEPTH_STENCIL -> GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, format, 3 * face, 2 * face, 0, GL30.GL_DEPTH_STENCIL,
					GL30.GL_UNSIGNED_INT_24_8, null as ByteBuffer?)
				else -> GL42.glTexStorage2D(GL11.GL_TEXTURE_2D, 1, format, 3 * face, 2 * face)
			}
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST)
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST)
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE)
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE)
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL14.GL_TEXTURE_COMPARE_MODE, GL11.GL_NONE)
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
		}
		/** The atlases as a framebuffer, the faces blitted into it. */
		val framebuffer: Int = GL30.glGenFramebuffers().also { id ->
			val previous = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING)
			GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, id)
			GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, atlas, 0)
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, depth)
			val stencil = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL30.GL_TEXTURE_STENCIL_SIZE) > 0
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
			GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, if (stencil) GL30.GL_DEPTH_STENCIL_ATTACHMENT else GL30.GL_DEPTH_ATTACHMENT,
				GL11.GL_TEXTURE_2D, depth, 0)
			val status = GL30.glCheckFramebufferStatus(GL30.GL_DRAW_FRAMEBUFFER)
			if (status != GL30.GL_FRAMEBUFFER_COMPLETE) CreateAstronautics.LOGGER.error("A wormhole view's atlas can't be drawn into (framebuffer status 0x{})", Integer.toHexString(status))
			GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previous)
		}
		val drawn = BooleanArray(6)

		var lastUsed = 0L

		fun destroy() {
			for (face in faces) { targets -= face; faceOf -= face; face.destroyBuffers() }
			GL30.glDeleteFramebuffers(framebuffer)
			GL11.glDeleteTextures(atlas)
			GL11.glDeleteTextures(depth)
		}
	}

	/** A wormhole seen through: its [near] mouth (in this level) and its [far] one, and their captures. */
	class View(val near: WormholePortal, val nearCapture: Capture, val farCapture: Capture)

	/** Which of a view's twelve faces (near's then far's) it draws next, by its near capture. */
	private val nextFaces = HashMap<Capture, Int>()

	/** Our face targets (a capture into one of them is ours: CaptureProjectionMixin). */
	private val targets: MutableSet<RenderTarget> = Collections.newSetFromMap(IdentityHashMap())

	/** Each mouth's capture, by its wormhole and side (its portal's id). */
	private val captures = HashMap<UUID, Capture>()

	private var frame = 0L

	/** Whether [target] is one of our faces. */
	@JvmStatic
	fun isOurs(target: RenderTarget): Boolean = target in targets

	/** Each face target's capture and which face it is. */
	private val faceOf = IdentityHashMap<RenderTarget, Pair<Capture, Int>>()

	/**
	 * Immersive Portals has drawn [target] (CaptureCameraMixin): it's copied in next. (Only then: it draws after it's
	 * asked, and a face it's resized since, to the window, is blank till it does.)
	 */
	@JvmStatic
	fun rendered(target: RenderTarget) {
		val (capture, k) = faceOf[target] ?: return
		capture.drawn[k] = true
	}

	/** How far off (blocks) things to draw in [level] are: the render distance; in a frame out in space, with nothing in the way, as far as a wormhole's mouth is in one; in the End, over the void from the main island at least. */
	fun reach(level: ClientLevel): Double {
		if (LocalFrames.idOf(level.dimension()) != null) return NaturalWormholes.LEAVE
		val drawn = Minecraft.getInstance().options.renderDistance().get() * 16.0
		return if (level.dimension() == Level.END) maxOf(drawn, NaturalWormholes.END_SEEN) else drawn
	}

	/** Whether Immersive Portals is drawing one of our faces now (projection: square, 90°). */
	@JvmStatic
	val capturing: Boolean get() = GuiPortalRendering.isRendering() && GuiPortalRendering.getRenderingFrameBuffer() in targets

	/**
	 * This frame's views: the nearest [MAX_VIEWS] wormholes' mouths in [level] within the render distance, each with its
	 * captures (made when first seen); faces drawn last frame copied in, this frame's submitted. Captures unused for a
	 * while are dropped.
	 */
	fun views(level: ClientLevel, camera: Vec3): List<View> {
		frame++
		askedBefore = maxOf(askedNow, 1)
		askedNow = 0
		val reach = reach(level)
		val near = Wormholes.mouths(level).filter { (Lens.enabled || it.rift) && it.originPos.distanceTo(camera) < reach + it.mouthRadius }
			.sortedBy { it.originPos.distanceToSqr(camera) }.take(MAX_VIEWS)
		val views = near.mapNotNull { mouth ->
			val there = ClientWorldLoader.getOptionalWorld(mouth.dimensionTo) ?: return@mapNotNull null
			// (The twin's capture keyed by this mouth's id and its far side: it's drawn from here. A natural wormhole's by its two
			// ends, the same in its throat: what's round each is there already as they're gone between.)
			val natural = mouth.side != 0
			val nearCapture = capture(if (natural) endKey(mouth.wormhole, mouth.side) else mouth.uuid)
			val farCapture = capture(if (natural) endKey(mouth.wormhole, 3 - mouth.side) else UUID(mouth.uuid.mostSignificantBits, mouth.uuid.leastSignificantBits xor 1L))
			View(mouth, nearCapture, farCapture).also { it.refresh(level, mouth.originPos, there, mouth.destPos) }
		}
		// (Seen from outside, it's the lens's to draw; from inside, Immersive Portals' own.)
		drawing.clear()
		drawingAt = System.currentTimeMillis()
		for (view in views) if (view.near.originPos.distanceTo(camera) > view.near.mouthRadius) drawing += view.near
		// (A capture not seen for ten seconds' worth of frames goes.)
		captures.entries.removeIf { (_, capture) -> (frame - capture.lastUsed > 600).also { if (it) { nextFaces -= capture; capture.destroy() } } }
		return views
	}

	/**
	 * What's round a black hole at [at] (in [level]), for light it bends where the frame doesn't show (behind the
	 * player, beside the screen): a capture from its centre, like a mouth's (call after [views], each frame it's seen).
	 * Keyed by where it is, to the block.
	 */
	fun holeView(level: ClientLevel, at: Vec3): Pair<Capture, Vec3> {
		val key = UUID.nameUUIDFromBytes("hole ${level.dimension().location()} ${at.x.toLong()} ${at.y.toLong()} ${at.z.toLong()}".toByteArray())
		val capture = capture(key)
		val from = clearOf(level, at)
		copyDrawn(capture)
		if (mayDraw()) repeat(PER_FRAME) {
			val k = nextFaces.merge(capture, 1, Int::plus)!! % 6
			submit(capture, k, level, from)
		}
		return capture to from
	}

	/**
	 * Where to see round [at] from: [at], or if that's in a block (a capture's camera in one sees only its inside),
	 * the middle of the first open block above it, up to [CLEAR_UP] blocks; else [at] still.
	 */
	/** Where the camera's capture is being taken from (kept till the camera's [CAMERA_MOVE] from it). */
	private var cameraCentre: Vec3? = null

	/** How far (blocks) the camera moves before its capture's taken again from where it is. */
	private const val CAMERA_MOVE = 1.0

	/**
	 * What's round the camera in [level] (from [camera], or where it was within [CAMERA_MOVE]), [PER_FRAME] faces a
	 * frame: light turned off the screen near the camera is read from here (the frame has nothing there). Its capture
	 * and where it's taken from.
	 */
	fun cameraView(level: ClientLevel, camera: Vec3): Pair<Capture, Vec3> {
		val capture = capture(UUID.nameUUIDFromBytes("camera ${level.dimension().location()}".toByteArray()))
		val centre = cameraCentre?.takeIf { it.distanceTo(camera) < CAMERA_MOVE } ?: camera.also { cameraCentre = it }
		copyDrawn(capture)
		if (mayDraw()) repeat(PER_FRAME) {
			val k = nextFaces.merge(capture, 1, Int::plus)!! % 6
			submit(capture, k, level, centre)
		}
		return capture to centre
	}

	private fun clearOf(level: ClientLevel, at: Vec3): Vec3 {
		val pos = BlockPos.containing(at).mutable()
		if (!level.getBlockState(pos).isSolidRender(level, pos)) return at
		repeat(CLEAR_UP) {
			pos.move(Direction.UP)
			if (!level.getBlockState(pos).isSolidRender(level, pos)) return Vec3(at.x, pos.y + 0.5, at.z)
		}
		return at
	}

	private const val CLEAR_UP = 8

	/** What's round natural wormhole [id]'s mouth A (1) or B (2). */
	private fun endKey(id: UUID, side: Int) = UUID(id.mostSignificantBits xor (side.toLong() shl 60), id.leastSignificantBits)

	/**
	 * What's round a throat's mouths, seen from in it: its shape ([throat]), A's capture and B's; and where the camera is: how
	 * far along ([l]), which way round ([n]), and where the level's own axes lead there ([x], [y], [z]), by B's level's.
	 */
	class ThroatView(val throat: Throat, val a: Capture, val b: Capture, val l: Double, val n: Vec3, val x: Vec3, val y: Vec3, val z: Vec3)

	/**
	 * For a player in a throat ([level] its dimension): what's round its two mouths (in their own levels, kept loaded
	 * for them by the server: Throats), [PER_FRAME] of their twelve faces a frame; null if [level] isn't a throat or a
	 * mouth's level isn't here yet. A frame in a natural wormhole's ([Passage]) likewise, its ends seen from their views.
	 */
	fun throatView(level: ClientLevel, camera: Vec3): ThroatView? {
		(Passage.client(level) as? RoundPassage)?.let { return passageView(level, it, camera) }
		val record = Throats.record(level) ?: return null
		val levelA = ClientWorldLoader.getOptionalWorld(record.levelA) ?: return null
		val levelB = ClientWorldLoader.getOptionalWorld(record.levelB) ?: return null
		val id = record.wormhole
		val a = capture(UUID(id.mostSignificantBits, id.leastSignificantBits xor 2L))
		val b = capture(UUID(id.mostSignificantBits, id.leastSignificantBits xor 3L))
		drawEnds(a, levelA, record.a, b, levelB, record.b)
		val space = record.space()
		val (n, ex, ez) = space.frame(camera)
		return ThroatView(space.throat, a, b, space.along(camera), n, ex, n, ez)
	}

	private fun passageView(level: ClientLevel, passage: RoundPassage, camera: Vec3): ThroatView? {
		val levelA = ClientWorldLoader.getOptionalWorld(passage.viewA) ?: return null
		val levelB = ClientWorldLoader.getOptionalWorld(passage.viewB) ?: return null
		val id = NaturalWormholes.idOf(passage.link)
		val a = capture(endKey(id, 1))
		val b = capture(endKey(id, 2))
		val galaxy = GalaxyWorld.client ?: return null
		drawEnds(a, levelA, NaturalWormholes.middle(galaxy, passage.viewA), b, levelB, NaturalWormholes.middle(galaxy, passage.viewB))
		val place = passage.at(SpaceClock.seconds(level, Minecraft.getInstance().timer.getGameTimeDeltaPartialTick(false))).moved(Passage.of(camera))
		fun axis(x: Double, y: Double, z: Double) = place.axes.transform(Vector3d(x, y, z)).let { Vec3(it.x, it.y, it.z) }
		val half = passage.throat.halfLength
		return ThroatView(passage.throat, a, b, place.l.coerceIn(-half, half), Vec3(place.n.x, place.n.y, place.n.z), axis(1.0, 0.0, 0.0), axis(0.0, 1.0, 0.0), axis(0.0, 0.0, 1.0))
	}

	/** What's seen from in a tear's throat: where the camera is in it, and what's round its ends A and B. */
	class RiftView(val inside: RiftModule.Inside, val a: Capture, val b: Capture)

	/**
	 * For a camera in a tear's throat: its frame's falling through it ([RiftPassage]), or it's just gone in at a face of one of [views] and
	 * is still to be put in one ([RiftModule.gone]). Null: it's not in one, or an end's level isn't here yet.
	 */
	fun riftView(level: ClientLevel, camera: Vec3, views: List<View>): RiftView? {
		val galaxy = GalaxyWorld.client ?: return null
		val passage = Passage.client(level) as? RiftPassage
		if (passage == null) {
			val view = views.firstOrNull { it.near.rift } ?: return null
			val atB = level.dimension() == Level.END
			val spot = RiftModule.gone(level, view.near.originPos, atB, camera) ?: return null
			val (a, b) = if (atB) view.farCapture to view.nearCapture else view.nearCapture to view.farCapture
			return RiftView(RiftModule.Inside(spot, RiftModule.by(level, view.near.originPos), CAPTURE_THROAT, CAPTURE_THROAT + 1), a, b)
		}
		RiftModule.settle()
		val levelA = ClientWorldLoader.getOptionalWorld(passage.viewA) ?: return null
		val levelB = ClientWorldLoader.getOptionalWorld(passage.viewB) ?: return null
		val id = NaturalWormholes.idOf(passage.link)
		val a = capture(endKey(id, 1))
		val b = capture(endKey(id, 2))
		drawEnds(a, levelA, NaturalWormholes.middle(galaxy, passage.viewA), b, levelB, NaturalWormholes.middle(galaxy, passage.viewB))
		val spot = passage.at(SpaceClock.seconds(level, Minecraft.getInstance().timer.getGameTimeDeltaPartialTick(false))).moved(Passage.of(camera))
		return RiftView(RiftModule.Inside(spot, 1e29, CAPTURE_THROAT, CAPTURE_THROAT + 1), a, b)
	}

	/** The captures round a throat's ends, A's then B's, by lens_core.glsl's numbers. */
	private const val CAPTURE_THROAT = 6

	/** What's round a throat's two ends, [PER_FRAME] of their twelve faces drawn. */
	private fun drawEnds(a: Capture, levelA: ClientLevel, atA: Vec3, b: Capture, levelB: ClientLevel, atB: Vec3) {
		copyDrawn(a)
		copyDrawn(b)
		if (mayDraw()) repeat(PER_FRAME) {
			val k = nextFaces.merge(a, 1, Int::plus)!! % 12
			if (k < 6) submit(a, k, levelA, atA) else submit(b, k - 6, levelB, atB)
		}
	}

	/** A throat's light-path table's size: [THROAT_DEPTHS] depths along it by [THROAT_ANGLES] angles. */
	const val THROAT_DEPTHS = 64
	const val THROAT_ANGLES = 128

	/** Each throat shape's table (lens.fsh's ThroatTable), by its tunnel's length in throats. */
	private val throatTables = HashMap<Double, Int>()

	/**
	 * Where light in a throat of [throat]'s shape ends up (a GL texture, RG32F): at depth l (rows: −H to +H, b₀ 1)
	 * heading toward B at sin α from the throat's axis (columns: 0 to 1), its whole sweep round the throat out to far
	 * off (R; the flare followed on past the mouth's sphere, as from outside: [table]) and whether it gets through to B
	 * (G, +1) or turns back to A (−1) (physics-core Throat.trace). Light heading toward A is this turned end for end
	 * (−l, the mouths swapped).
	 */
	fun throatTable(throat: Throat): Int = throatTables.getOrPut(throat.length / throat.radius) {
		val shape = Throat(1.0, throat.length / throat.radius, throat.mouth / throat.radius)
		// (The same throat, its flare run on far out: r(l) is the flare's whatever its mouth.)
		val far = Throat(1.0, throat.length / throat.radius, FAR)
		val data = BufferUtils.createFloatBuffer(2 * THROAT_DEPTHS * THROAT_ANGLES)
		for (i in 0 until THROAT_DEPTHS) {
			val l = -shape.halfLength + 2.0 * shape.halfLength * i / (THROAT_DEPTHS - 1)
			for (j in 0 until THROAT_ANGLES) {
				val sin = (j.toDouble() / (THROAT_ANGLES - 1)).coerceAtMost(0.999)
				val h = shape.r(l) * sin
				val exit = far.trace(l, h, 1)
				data.put((exit.sweep + asin(h / FAR)).toFloat()).put(if (exit.side == 1) 1f else -1f)
			}
		}
		data.flip()
		GL11.glGenTextures().also { id ->
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, id)
			GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RG32F, THROAT_ANGLES, THROAT_DEPTHS, 0, GL30.GL_RG, GL11.GL_FLOAT, data)
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR)
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR)
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE)
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE)
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
		}
	}

	/** Tests: what's round [centre] in [level], a capture of its own, all six faces asked for each call (each frame). */
	fun probe(level: ClientLevel, centre: Vec3): Capture {
		val capture = capture(PROBE)
		copyDrawn(capture)
		for (k in 0 until 6) submit(capture, k, level, centre)
		return capture
	}

	private val PROBE = UUID(0L, 0x70726f6265L)

	/** Tests: [capture]'s atlas as it is in GL (row 0 at v = 0). */
	fun read(capture: Capture): NativeImage {
		val image = NativeImage(3 * capture.face, 2 * capture.face, false)
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, capture.atlas)
		image.downloadTexture(0, false)
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
		return image
	}

	/**
	 * Where along [dir] (from a capture's centre) its atlas shows it: (u, v), 0-1 (lens.fsh's atlasCoord, the
	 * same sums).
	 */
	fun atlasCoord(dir: Vector3f): Pair<Double, Double> {
		val ax = abs(dir.x); val ay = abs(dir.y); val az = abs(dir.z)
		val k = if (ax >= ay && ax >= az) (if (dir.x > 0) 0 else 1) else if (ay >= az) (if (dir.y > 0) 2 else 3) else (if (dir.z > 0) 4 else 5)
		val (look, up) = FACES[k]
		val right = Vector3f(look).cross(up).normalize()
		val trueUp = Vector3f(right).cross(look)
		val along = dir.dot(look)
		val fx = dir.dot(right) / along * 0.5 + 0.5
		val fy = dir.dot(trueUp) / along * 0.5 + 0.5
		return ((k % 3) + fx) / 3.0 to ((k / 3) + fy) / 2.0
	}

	/** Writes each capture's atlas to [dir] as a PNG (tests: what was drawn), named by its key; the files. */
	fun dump(dir: Path): List<Path> {
		Files.createDirectories(dir)
		return captures.map { (key, capture) ->
			val image = NativeImage(3 * capture.face, 2 * capture.face, false)
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, capture.atlas)
			image.downloadTexture(0, false)
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
			image.flipY()
			dir.resolve("atlas_$key.png").also { image.writeToFile(it); image.close() }
		}
	}

	/** The mouths drawn this frame: Immersive Portals leaves them to the lens (WormholePortal.isVisible). */
	private val drawing: MutableSet<WormholePortal> = Collections.newSetFromMap(IdentityHashMap())

	/** When [drawing] was last set (ms): left longer than [DRAWING_LAPSE] (the lens off, say), it's not so any more. */
	private var drawingAt = 0L
	private const val DRAWING_LAPSE = 250L

	init {
		WormholePortal.drawnByLens = { System.currentTimeMillis() - drawingAt < DRAWING_LAPSE && it in drawing }
	}

	/** No mouth is the lens's to draw (it's showing nothing): Immersive Portals draws them all. */
	fun release() = drawing.clear()

	/** [key]'s capture: made when first wanted, and made again when the window's changed size (its faces' must too). */
	private fun capture(key: UUID): Capture {
		val face = faceSize()
		val capture = captures[key]?.takeIf { it.face == face } ?: Capture(face).also { fresh ->
			captures.put(key, fresh)?.let { old -> nextFaces -= old; old.destroy() }
		}
		capture.lastUsed = frame
		return capture
	}

	/**
	 * Copies in what's drawn, and asks for this frame's faces: [PER_FRAME] of the twelve (near's then far's) in turn.
	 */
	private fun View.refresh(here: ClientLevel, nearCentre: Vec3, there: ClientLevel, farCentre: Vec3) {
		copyDrawn(nearCapture)
		copyDrawn(farCapture)
		if (mayDraw()) repeat(PER_FRAME) {
			val k = nextFaces.merge(nearCapture, 1, Int::plus)!! % 12
			if (k < 6) submit(nearCapture, k, here, nearCentre) else submit(farCapture, k - 6, there, farCentre)
		}
	}

	/**
	 * Each face drawn since, into its tile: Immersive Portals draws it the window's size (it sizes what it draws into
	 * so), through a square projection; squeezed square, it's the face as seen. Colour smoothed, depth as it is.
	 */
	private fun copyDrawn(capture: Capture) {
		if (capture.drawn.none { it }) return
		val read = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING)
		val draw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING)
		GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, capture.framebuffer)
		for (k in 0 until 6) if (capture.drawn[k]) {
			val face = capture.faces[k]
			val side = capture.face
			val x = (k % 3) * side
			val y = (k / 3) * side
			GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, face.frameBufferId)
			GL30.glBlitFramebuffer(0, 0, face.width, face.height, x, y, x + side, y + side, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR)
			GL30.glBlitFramebuffer(0, 0, face.width, face.height, x, y, x + side, y + side, GL11.GL_DEPTH_BUFFER_BIT, GL11.GL_NEAREST)
			// (Its depth wiped for the next: the game's own clearing may find it masked, and what was near last time would hide what's there now.)
			GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, face.frameBufferId)
			val masked = !GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK)
			if (masked) GL11.glDepthMask(true)
			GL30.glClearBufferfv(GL11.GL_DEPTH, 0, floatArrayOf(1f))
			if (masked) GL11.glDepthMask(false)
			GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, capture.framebuffer)
			capture.drawn[k] = false
		}
		GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read)
		GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, draw)
	}

	/** Tests: no faces drawn (what's captured kept as it is): the lens's own cost, apart from its captures'. */
	@JvmField
	var frozen = false

	private fun submit(capture: Capture, k: Int, level: ClientLevel, centre: Vec3) {
		if (frozen) return
		val (look, up) = FACES[k]
		val info = WorldRenderInfo.Builder()
			.setWorld(level)
			.setCameraPos(centre)
			.setCameraTransformation(Matrix4f().setLookAlong(look, up))
			.setOverwriteCameraTransformation(true)
			.setRenderDistance(Minecraft.getInstance().options.effectiveRenderDistance)
			.setDoRenderHand(false)
			.setEnableViewBobbing(false)
			.setDoRenderSky(true)
			// (Fog as the frame has it, so a capture's sky matches it; but fog's colour is worked out from where the
			// player is, so not in another dimension: it'd be this one's.)
			.setHasFog(level === Minecraft.getInstance().level)
			.build()
		GuiPortalRendering.submitNextFrameRendering(info, capture.faces[k])
	}

	/**
	 * Light's whole sweep round a throat, from far off to far off, at x = h / b₀ (lens.fsh's throatSweep): an
	 * Ellis throat, its flare running on out and flattening as it goes (no edge where it meets the world: a mouth's
	 * sphere, R, only where the lens changes from bending light passing to following it in). [TABLE] samples through
	 * (x < 1, x = 1 − (1 − t)³: close by x = 1, where light winds round the throat without limit) then [TABLE] turning
	 * back (x = 1 + ([REACH] − 1) t³), without the tunnel's own (added in closed form). A throat of radius 1, no tunnel;
	 * worked out to a mouth [FAR] off, and the straight tail past it, 2 asin(x / FAR), added.
	 */
	const val TABLE = 128

	/** How far out (in throats) the table runs: past it, light's bent by Ellis's weak field, π / (4x²). */
	const val REACH = 32.0

	private const val FAR = 1e4

	val table: FloatArray by lazy {
		val throat = Throat(1.0, 0.0, FAR)
		FloatArray(2 * TABLE) { i ->
			val t = (i % TABLE) / (TABLE - 1.0)
			val x = if (i < TABLE) (1.0 - (1.0 - t) * (1.0 - t) * (1.0 - t)).coerceAtMost(1.0 - 1e-5)
				else max(1.0 + (REACH - 1.0) * t * t * t, 1.0 + 1e-5)
			(throat.pass(x).sweep + 2.0 * asin(x / FAR)).toFloat()
		}
	}
}
