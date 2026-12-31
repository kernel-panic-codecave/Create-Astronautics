package net.kernelpanicsoft.astronautics.client.map

import com.mojang.blaze3d.systems.RenderSystem
import net.kernelpanicsoft.astronautics.client.space.Globes
import net.kernelpanicsoft.astronautics.client.space.VoxelLod
import net.kernelpanicsoft.astronautics.map.Satellites
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.physics.toRadians
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.multiplayer.ClientLevel
import org.joml.Matrix4f
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL15
import org.lwjgl.opengl.GL21
import org.lwjgl.opengl.GL32
import org.lwjgl.system.MemoryStack
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

/**
 * The map's eye over the ground close up: on block ([x], [y], [z]), in the middle of a screen [width] by [height] (GUI pixels), from as far
 * off as makes a block there as big as [blocks] a pixel does on the painted map; turned as MapView is ([turn]), [lean]ing back from straight down (radians).
 */
class MapEye(val x: Double, val y: Double, val z: Double, val blocks: Double, val turn: Double, val lean: Double, private val width: Double, private val height: Double) {
	/** GUI pixels a block is at a distance of one. */
	private val focal = height / 2 / TAN
	private val away = blocks * focal
	// (To the right of the screen, up it, and the way it looks.)
	private val right = doubleArrayOf(cos(turn), 0.0, -sin(turn))
	private val up = doubleArrayOf(-sin(turn) * cos(lean), sin(lean), -cos(turn) * cos(lean))
	private val look = doubleArrayOf(-sin(turn) * sin(lean), -cos(lean), -cos(turn) * sin(lean))
	val atX = x - look[0] * away
	val atY = y - look[1] * away
	val atZ = z - look[2] * away
	private val near = maxOf(0.5, away * 0.05)
	private val far = VoxelLod.MAP_REACH * 1.5 + away

	/** Where ([wx], [wy], [wz]) is on the screen (null: behind it). */
	fun screen(wx: Double, wy: Double, wz: Double): Pair<Double, Double>? {
		val dx = wx - atX; val dy = wy - atY; val dz = wz - atZ
		fun along(way: DoubleArray) = dx * way[0] + dy * way[1] + dz * way[2]
		val depth = along(look)
		if (depth < near) return null
		return width / 2 + along(right) * focal / depth to height / 2 - along(up) * focal / depth
	}

	/** What's [depth] in front of it at screen point ([px], [py]). */
	private fun place(px: Double, py: Double, depth: Double): DoubleArray {
		val r = (px - width / 2) / focal * depth; val u = (height / 2 - py) / focal * depth
		return doubleArrayOf(atX + look[0] * depth + right[0] * r + up[0] * u, atY + look[1] * depth + right[1] * r + up[1] * u, atZ + look[2] * depth + right[2] * r + up[2] * u)
	}

	/** Where screen point ([px], [py]) is on the level of what it's on: x, z (it leans too little for any of the screen to miss that: [MOST]). */
	fun level(px: Double, py: Double): Pair<Double, Double> {
		val one = place(px, py, 1.0)
		val at = place(px, py, (y - atY) / minOf(one[1] - atY, -1e-3))
		return at[0] to at[2]
	}

	/** What's drawn at ([px], [py]) at depth [depth] of the buffer's (null: nothing is): x, z of the block, a little into its face. */
	fun drawn(px: Double, py: Double, depth: Float): Pair<Double, Double>? {
		if (depth >= 1f) return null
		val off = 2 * far * near / (far + near - (depth * 2.0 - 1.0) * (far - near))
		val at = place(px, py, off + 0.05)
		return at[0] to at[2]
	}

	val modelView: Matrix4f get() = Matrix4f(
		right[0].toFloat(), up[0].toFloat(), -look[0].toFloat(), 0f,
		right[1].toFloat(), up[1].toFloat(), -look[1].toFloat(), 0f,
		right[2].toFloat(), up[2].toFloat(), -look[2].toFloat(), 0f,
		0f, 0f, 0f, 1f)
	val projection: Matrix4f get() = Matrix4f().perspective((2 * HALF).toFloat(), (width / height).toFloat(), near.toFloat(), far.toFloat())

	companion object {
		/** Half how much it sees, down the screen (radians); and the most it leans. */
		private val HALF = toRadians(17.5)
		private val TAN = tan(HALF)
		val MOST = toRadians(62.0)
	}
}

/**
 * The map close up (docs/space.md: The ground's map): as it's zoomed right in the painted ground gives way to the ground itself, the far
 * terrain's voxels of what's been seen (VoxelLod.map), lit by its star as its globe is from space, day and night: it's the same planet nearer (the user's); and the eye leans back from straight over it, further the nearer it is, till it's
 * leant and turned by hand. Zoomed out again it's straight over it, north up, by the time it's painted.
 */
class CloseUp(private val map: GroundMap) {
	/** How far round it's been turned, and how far leant (null: as the zoom has it), by hand (radians). */
	var turned = 0.0
		private set
	private var leant: Double? = null

	/** The eye this frame (null: it's all painted), and how much of the painted ground is still over it. */
	var eye: MapEye? = null
		private set
	var painted = 1.0
		private set

	/** Its star's way over the middle, as its globe's lit by it (LodGpu.View.sun). */
	private var sun = floatArrayOf(0f, 1f, 0f, 1f)

	/** How bright the painted ground is, given way to by the ground lit by its star: its light there (voxels.fsh's sum), as far as it's given way. */
	val light: Double get() = painted + (1.0 - painted) * (0.04 + 0.96 * maxOf(sun[1].toDouble(), 0.0))

	/** How much of its turn and lean it has, for the zoom. */
	private var free = 0.0

	private val middle = Height()
	private val under = Height()

	/** The planet it's a map of. */
	private var planet: Satellites.Planet? = null
	private var level = Double.NaN
	private var last = 0L

	/** How high the ground is at a place, asked of the map as it moves. */
	private inner class Height {
		@Volatile var now: Int? = null
		private var x = 0
		private var z = 0
		private var asked = 0L
		fun at(wx: Double, wz: Double): Int? {
			val move = MapClient.shape()?.onto(floor(wx).toLong(), floor(wz).toLong())
			val bx = (move?.blockX(floor(wx).toLong()) ?: floor(wx).toLong()).toInt(); val bz = (move?.blockZ(floor(wz).toLong()) ?: floor(wz).toLong()).toInt()
			val time = Util.getMillis()
			if (bx != x || bz != z || time - asked > AGAIN) { x = bx; z = bz; asked = time; 
				// (Not been to: as it's seen from orbit.)
				val seen = planet?.let { Surveyed.spot(it, bx, bz)?.height }
				map.ask(bx, bz) { now = it?.height ?: seen }
			}
			return now
		}
	}

	/** Made ready for a frame: on ([x], [z]), [blocks] blocks a GUI pixel and [zoom] one of the map's, turned [turn] by its north. */
	fun frame(x: Double, z: Double, blocks: Double, zoom: Double, turn: Double, width: Int, height: Int) {
		val game = Minecraft.getInstance()
		val level = game.level
		val time = Util.getMillis()
		val by = 1.0 - 0.5.pow((time - last) / 80.0)
		last = time
		if (level == null || !AstronauticsConfig.Client.Map.closeUp || !VoxelLod.keeps(level) || level.dimensionType().hasCeiling()) painted = 1.0
		else painted = between(zoom, SOLID, PAINTED)
		if (painted >= 1.0) { eye = null; this.level = Double.NaN; turned = 0.0; leant = null; free = 0.0; return }
		PlanetGravity.of(level!!)?.let { planet = Satellites.Planet(it.star, it.body.path); sun = Globes.sunOver(level, it, x, z, game.timer.getGameTimeDeltaPartialTick(false), 1f) }
		free = 1.0 - between(zoom, LEANT, SOLID)
		// (On the ground in its middle, eased from height to height as it's moved over hills; over any it would be in.)
		val to = (middle.at(x, z) ?: game.player?.blockY ?: level!!.seaLevel) + 1.0
		this.level = if (this.level.isNaN()) to else this.level + (to - this.level) * by
		fun eye(at: Double) = MapEye(x, at, z, blocks, turn + turned * free, lean(), width.toDouble(), height.toDouble())
		val now = eye(this.level)
		val ground = under.at(now.atX, now.atZ)
		val short = if (ground == null) 0.0 else ground + CLEAR - now.atY
		eye = if (short > 0.0) eye(this.level + short) else now
	}

	private fun lean() = (leant ?: LEAN) * free

	/** Turned and leant by hand, by so many GUI pixels across and up. */
	fun turn(across: Double, up: Double) {
		if (eye == null) return
		turned -= toRadians(across * 0.5)
		leant = ((leant ?: LEAN) + toRadians(up * 0.4)).coerceIn(0.0, MapEye.MOST)
	}

	/** Looked at from [turned] round and [leant] back (radians; tests too). */
	fun set(turned: Double, leant: Double?) { this.turned = turned; this.leant = leant }

	/** The ground drawn over all the screen, and what's under the mouse asked for. */
	fun draw(graphics: GuiGraphics, level: ClientLevel, mouseX: Double, mouseY: Double) {
		val eye = eye ?: return
		graphics.flush()
		RenderSystem.enableDepthTest()
		RenderSystem.depthFunc(GL11.GL_LEQUAL)
		RenderSystem.depthMask(true)
		RenderSystem.disableBlend()
		RenderSystem.disableCull()
		RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX)
		VoxelLod.map(level, eye.modelView, eye.projection, eye.atX, eye.atY, eye.atZ, sun)
		pick(eye, mouseX, mouseY)
		// (The map's words and marks over it, whatever its depth.)
		RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX)
		RenderSystem.enableCull()
		RenderSystem.enableBlend()
		RenderSystem.defaultBlendFunc()
	}

	// --- What's under the mouse: the depth there, read back once the card's done with it ---

	private var buffer = 0
	private var fence = 0L
	private var from: Triple<MapEye, Double, Double>? = null

	/** Where on the ground the mouse was a moment ago (null: over nothing). */
	var pointed: Pair<Double, Double>? = null
		private set

	private fun pick(eye: MapEye, mouseX: Double, mouseY: Double) {
		if (buffer == 0) {
			buffer = GL15.glGenBuffers()
			GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, buffer)
			GL15.glBufferData(GL21.GL_PIXEL_PACK_BUFFER, 4L, GL15.GL_STREAM_READ)
			GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0)
		}
		if (fence != 0L) {
			val state = GL32.glClientWaitSync(fence, 0, 0L)
			if (state != GL32.GL_ALREADY_SIGNALED && state != GL32.GL_CONDITION_SATISFIED) return
			GL32.glDeleteSync(fence)
			fence = 0L
			GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, buffer)
			val depth = MemoryStack.stackPush().use { stack -> stack.mallocFloat(1).also { GL15.glGetBufferSubData(GL21.GL_PIXEL_PACK_BUFFER, 0L, it) }.get(0) }
			GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0)
			pointed = from?.let { (then, px, py) -> then.drawn(px, py, depth) }
		}
		val window = Minecraft.getInstance().window
		val px = floor(mouseX * window.guiScale).toInt(); val py = window.height - 1 - floor(mouseY * window.guiScale).toInt()
		if (px !in 0 until window.width || py !in 0 until window.height) { pointed = null; return }
		from = Triple(eye, mouseX, mouseY)
		GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, buffer)
		GL11.glReadPixels(px, py, 1, 1, GL11.GL_DEPTH_COMPONENT, GL11.GL_FLOAT, 0L)
		GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0)
		fence = GL32.glFenceSync(GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
	}

	fun close() {
		if (fence != 0L) GL32.glDeleteSync(fence)
		if (buffer != 0) GL15.glDeleteBuffers(buffer)
		fence = 0L; buffer = 0; pointed = null
	}

	private companion object {
		/** The zooms (blocks one of the map's pixels) it's painted from, all itself by, and as leant and turned as it's to be by. */
		const val PAINTED = 0.72
		const val SOLID = 0.45
		const val LEANT = 0.24
		/** How far it leans by itself (radians). */
		val LEAN = toRadians(48.0)
		/** How far over the ground the eye's kept (blocks), and how often a height's asked for again (ms). */
		const val CLEAR = 6.0
		const val AGAIN = 500L

		/** How far [zoom] is from [near] to [far], as zooms go: 0 to 1, eased. */
		fun between(zoom: Double, near: Double, far: Double): Double {
			val t = (log2(zoom / near) / log2(far / near)).coerceIn(0.0, 1.0)
			return t * t * (3 - 2 * t)
		}
	}
}
