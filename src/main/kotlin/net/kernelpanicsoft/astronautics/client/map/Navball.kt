package net.kernelpanicsoft.astronautics.client.map

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.BufferUploader
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexFormat
import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.sublevel.ClientSubLevel
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.OrbitTracker
import net.kernelpanicsoft.astronautics.client.flight.FlightClient
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlPanelBlock
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.renderer.GameRenderer
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.world.level.Level
import org.joml.Quaterniond
import org.joml.Vector3d
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The navball (the user's idea, KSP's): in space, where there's no ground to map, which way you're turned against the body whose sphere
 * you're in, sky's half of the ball over the ground's, its middle the way the nose points (the ship's, flying it; else your own look);
 * and on it the ways that matter to an orbit: prograde and retrograde, normal and its opposite, radial out and in.
 */
object Navball {
	/** Which way it's turned: the nose's way, its right and its up (the level's axes); and what against: up from the [body], north and east there. */
	class Attitude(val forward: Vector3d, val right: Vector3d, val up: Vector3d, val sky: Vector3d, val north: Vector3d, val east: Vector3d,
	               val body: PlayBody?, val altitude: Double, val velocity: Vector3d?) {
		/** Its marks: which each is, and its way. */
		val marks: List<Pair<Mark, Vector3d>> = run {
			val v = velocity?.takeIf { it.length() > SLOWEST } ?: return@run emptyList()
			val prograde = Vector3d(v).normalize()
			val normal = Vector3d(sky).cross(prograde)
			if (normal.length() < 1e-3) return@run listOf(Mark.PROGRADE to prograde, Mark.RETROGRADE to Vector3d(prograde).negate())
			normal.normalize()
			val radial = Vector3d(prograde).cross(normal).normalize()
			if (radial.dot(sky) < 0.0) radial.negate()
			listOf(Mark.NORMAL to normal, Mark.ANTINORMAL to Vector3d(normal).negate(), Mark.RADIAL_OUT to radial,
				Mark.RADIAL_IN to Vector3d(radial).negate(), Mark.RETROGRADE to Vector3d(prograde).negate(), Mark.PROGRADE to prograde)
		}
	}

	enum class Mark(val colour: Int) {
		PROGRADE(0xFFD8F03C.toInt()), RETROGRADE(0xFFD8F03C.toInt()), NORMAL(0xFFE070F0.toInt()), ANTINORMAL(0xFFE070F0.toInt()),
		RADIAL_OUT(0xFF50E0F0.toInt()), RADIAL_IN(0xFF50E0F0.toInt())
	}

	/** Slower than this (blocks a second) isn't going anywhere. */
	private const val SLOWEST = 0.5
	private const val ACROSS = 48
	private const val DOWN = 24
	private const val WIDE = 1024
	private const val HIGH = 512
	private val face = CreateAstronautics.id("navball")
	private var painted = false

	/** The player's attitude now (the ship's whose yoke they have, else their own look's); null where there's no space round them. */
	fun attitude(): Attitude? {
		val game = Minecraft.getInstance()
		val level = game.level ?: return null
		if (!SpaceDimensions.isSpace(level)) return null
		FlightClient.helm?.let { helm -> level.getBlockState(helm).takeIf { it.block is ControlPanelBlock }?.let { return attitude(level, helm, ControlPanelBlock.forward(it), null) } }
		val forward = Vector3d(0.0, 0.0, -1.0); val right = Vector3d(1.0, 0.0, 0.0); val up = Vector3d(0.0, 1.0, 0.0)
		val turned = Quaterniond(game.gameRenderer.mainCamera.rotation())
		for (way in listOf(forward, right, up)) turned.transform(way)
		return inSpace(forward, right, up)
	}

	/**
	 * The attitude of whoever sits at [pos] looking [facing], turned with the ship it's on: in space against the body whose sphere
	 * it's in; on a planet, against the ground, moving at [velocity] (blocks a second, the level's axes; none given: standing).
	 */
	fun attitude(level: Level, pos: BlockPos, facing: Direction, velocity: Vector3d?): Attitude {
		val forward = Vector3d(facing.stepX.toDouble(), 0.0, facing.stepZ.toDouble()); val right = Vector3d(-facing.stepZ.toDouble(), 0.0, facing.stepX.toDouble())
		val up = Vector3d(0.0, 1.0, 0.0)
		val pose = (Sable.HELPER.getContaining(level, pos) as? ClientSubLevel)?.renderPose()
		pose?.orientation()?.let { turned -> for (way in listOf(forward, right, up)) turned.transform(way) }
		if (SpaceDimensions.isSpace(level)) return inSpace(forward, right, up)
		val at = Vector3d(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5)
		pose?.transformPosition(at)
		val way = MapClient.north(at.x, at.z)
		return Attitude(forward, right, up, Vector3d(0.0, 1.0, 0.0), Vector3d(sin(way), 0.0, -cos(way)), Vector3d(cos(way), 0.0, sin(way)), null, at.y - level.seaLevel, velocity)
	}

	private fun inSpace(forward: Vector3d, right: Vector3d, up: Vector3d): Attitude {
		val state = OrbitTracker.state()
		val body = state?.system?.dominant(state.x, state.t)
		val sky = Vector3d(0.0, 1.0, 0.0)
		var velocity: Vector3d? = null
		var altitude = 0.0
		if (state != null && body != null) {
			val p = DoubleArray(3).also { state.system.position(body, state.t, it) }
			val v = DoubleArray(3).also { state.system.velocity(body, state.t, it) }
			sky.set(state.x[0] - p[0], state.x[1] - p[1], state.x[2] - p[2])
			altitude = sky.length() * SphereFrames.SYSTEM_GRID - SphereFrames.trueRadius(body)
			sky.normalize()
			velocity = Vector3d(state.v[0] - v[0], state.v[1] - v[1], state.v[2] - v[2]).mul(SphereFrames.SYSTEM_GRID)
		}
		// (North: toward the pole, along the ground; over a pole, or far from anything, the level's own.)
		val north = Vector3d(0.0, 1.0, 0.0).fma(-sky.y, sky)
		if (north.length() < 1e-6) north.set(0.0, 0.0, -1.0).fma(sky.z, sky)
		north.normalize()
		val east = Vector3d(north).cross(sky)
		return Attitude(forward, right, up, sky, north, east, body, altitude, velocity)
	}

	/** The ball [r] pixels from its middle, at (0, 0), in its ring. */
	fun draw(graphics: GuiGraphics, at: Attitude, r: Int, words: Boolean) {
		MapLook.disk(graphics, -r - 5, -r - 5, 2 * r + 10, MapLook.BLACK)
		MapLook.disk(graphics, -r - 4, -r - 4, 2 * r + 8, MapLook.STEEL)
		MapLook.disk(graphics, -r - 2, -r - 2, 2 * r + 4, MapLook.BLACK)
		graphics.flush()
		ball(graphics, at, r + 0.5)
		for ((mark, way) in at.marks) {
			if (way.dot(at.forward) < 0.05) continue
			mark(graphics, mark, way.dot(at.right) * r * 0.96, -way.dot(at.up) * r * 0.96, r / 56.0)
		}
		// (The nose: fixed, the ball turning behind it.)
		val k = r / 56.0
		for ((wide, colour) in listOf(3.2f to MapLook.BLACK, 1.6f to MapLook.AMBER)) {
			fun line(x0: Double, y0: Double, x1: Double, y1: Double) = MapLook.line(graphics, x0 * k, y0 * k, x1 * k, y1 * k, wide, colour)
			line(-20.0, 0.0, -8.0, 0.0); line(-8.0, 0.0, 0.0, 7.0); line(0.0, 7.0, 8.0, 0.0); line(8.0, 0.0, 20.0, 0.0)
			line(-0.8, 0.0, 0.8, 0.0)
		}
		if (!words) return
		val font = Minecraft.getInstance().font
		val speed = at.velocity?.length()
		val body = at.body
		if (body == null || speed == null) {
			graphics.drawCenteredString(font, Component.translatable("map.astronautics.navball.nowhere"), 0, r + 10, 0xFFFFFFFF.toInt())
			return
		}
		graphics.drawCenteredString(font, Component.translatable("map.astronautics.navball.speed", "%,.0f".format(speed)), 0, r + 10, 0xFFFFFFFF.toInt())
		graphics.drawCenteredString(font, Component.translatable("map.astronautics.navball.over", body.name, WaypointMarks.distance(max(0.0, at.altitude))), 0, r + 21, 0xFFD0D0D0.toInt())
	}

	/** Its near side, seen from so far off that none of it's foreshortened by nearness: each place where its way is along the nose's right and up. */
	private fun ball(graphics: GuiGraphics, at: Attitude, r: Double) {
		if (!painted) { painted = true; Minecraft.getInstance().textureManager.register(face, DynamicTexture(paint()).also { it.setFilter(true, false) }) }
		// (Each corner of its patches: across, up and toward you.)
		val n = (ACROSS + 1) * (DOWN + 1)
		val x = FloatArray(n); val y = FloatArray(n); val near = FloatArray(n)
		val way = Vector3d()
		for (j in 0..DOWN) for (i in 0..ACROSS) {
			val pitch = PI / 2 - PI * j / DOWN; val heading = 2 * PI * i / ACROSS
			way.set(at.north).mul(cos(heading)).fma(sin(heading), at.east).mul(cos(pitch)).fma(sin(pitch), at.sky)
			val k = j * (ACROSS + 1) + i
			x[k] = (way.dot(at.right) * r).toFloat(); y[k] = (-way.dot(at.up) * r).toFloat(); near[k] = way.dot(at.forward).toFloat()
		}
		RenderSystem.setShader(GameRenderer::getPositionTexColorShader)
		RenderSystem.setShaderTexture(0, face)
		RenderSystem.disableDepthTest()
		RenderSystem.disableCull()
		RenderSystem.enableBlend()
		RenderSystem.defaultBlendFunc()
		val pose = graphics.pose().last().pose()
		val buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR)
		var any = false
		for (j in 0 until DOWN) for (i in 0 until ACROSS) {
			val a = j * (ACROSS + 1) + i
			for (corners in arrayOf(intArrayOf(a, a + 1, a + ACROSS + 2), intArrayOf(a, a + ACROSS + 2, a + ACROSS + 1))) {
				val (p, q, s) = corners
				// (Those facing you: headings go round to the right, pitches down the ball.)
				if ((x[q] - x[p]) * (y[s] - y[p]) - (x[s] - x[p]) * (y[q] - y[p]) <= 0f) continue
				if (near[p] + near[q] + near[s] < 0f) continue
				any = true
				for (k in corners) {
					val lit = 0.42f + 0.58f * sqrt(near[k].coerceIn(0f, 1f))
					buffer.addVertex(pose, x[k], y[k], 0f).setUv((k % (ACROSS + 1)) / ACROSS.toFloat(), (k / (ACROSS + 1)) / DOWN.toFloat()).setColor(lit, lit, lit, 1f)
				}
			}
		}
		if (any) BufferUploader.drawWithShader(buffer.buildOrThrow())
		RenderSystem.enableCull()
		RenderSystem.enableDepthTest()
	}

	private fun mark(graphics: GuiGraphics, mark: Mark, x: Double, y: Double, k: Double) {
		for ((wide, colour) in listOf(2.6f to 0xA0000000.toInt(), 1.2f to mark.colour)) {
			fun line(x0: Double, y0: Double, x1: Double, y1: Double) = MapLook.line(graphics, x + x0 * k, y + y0 * k, x + x1 * k, y + y1 * k, wide, colour)
			fun ring(r: Double) { for (n in 0 until 12) line(r * cos(n * PI / 6), r * sin(n * PI / 6), r * cos((n + 1) * PI / 6), r * sin((n + 1) * PI / 6)) }
			when (mark) {
				Mark.PROGRADE -> { ring(5.0); line(-0.7, 0.0, 0.7, 0.0); line(0.0, -5.0, 0.0, -9.0); line(-5.0, 0.0, -9.0, 0.0); line(5.0, 0.0, 9.0, 0.0) }
				Mark.RETROGRADE -> { ring(5.0); line(-3.5, -3.5, 3.5, 3.5); line(-3.5, 3.5, 3.5, -3.5); line(0.0, 5.0, 0.0, 9.0) }
				Mark.NORMAL -> { line(-6.0, 4.0, 0.0, -6.0); line(0.0, -6.0, 6.0, 4.0); line(6.0, 4.0, -6.0, 4.0); line(-0.7, 0.8, 0.7, 0.8) }
				Mark.ANTINORMAL -> { line(-6.0, -4.0, 0.0, 6.0); line(0.0, 6.0, 6.0, -4.0); line(6.0, -4.0, -6.0, -4.0); line(-0.7, -0.8, 0.7, -0.8) }
				Mark.RADIAL_OUT -> { ring(3.0); for (n in 0 until 4) (PI / 4 + n * PI / 2).let { line(3.0 * cos(it), 3.0 * sin(it), 7.5 * cos(it), 7.5 * sin(it)) } }
				Mark.RADIAL_IN -> { ring(6.5); for (n in 0 until 4) (PI / 4 + n * PI / 2).let { line(2.5 * cos(it), 2.5 * sin(it), 6.5 * cos(it), 6.5 * sin(it)) } }
			}
		}
	}

	// --- Its face ---

	private val LETTERS = mapOf(
		'0' to "111101101101111", '1' to "010110010010111", '2' to "111001111100111", '3' to "111001111001111", '4' to "101101111001001",
		'5' to "111100111001111", '6' to "111100111101111", '7' to "111001001001001", '8' to "111101111101111", '9' to "111101111001111",
		'N' to "101111111111101", 'E' to "111100110100111", 'S' to "111100111001111", 'W' to "101101111111101")

	/** All of it, headings across from north and pitches down from straight up: two colours, its lines, and what they are. */
	private fun paint(): NativeImage {
		val image = NativeImage(WIDE, HIGH, false)
		fun put(x: Int, y: Int, rgb: Int) {
			if (y in 0 until HIGH) image.setPixelRGBA(x.mod(WIDE), y, (0xFF shl 24) or ((rgb and 0xFF) shl 16) or (rgb and 0xFF00) or ((rgb shr 16) and 0xFF))
		}
		fun mix(a: Int, b: Int, t: Double): Int {
			fun part(at: Int) = (((a shr at) and 0xFF) * (1 - t) + ((b shr at) and 0xFF) * t).roundToInt() shl at
			return part(16) or part(8) or part(0)
		}
		for (y in 0 until HIGH) {
			val up = 1 - 2.0 * (y + 0.5) / HIGH
			val rgb = if (up > 0) mix(0x4F9BD9, 0x123A78, up) else mix(0xB0713A, 0x4A2A14, -up)
			for (x in 0 until WIDE) put(x, y, rgb)
		}
		fun yOf(pitch: Double) = ((90 - pitch) / 180 * HIGH).roundToInt()
		fun xOf(heading: Double) = (heading / 360 * WIDE).roundToInt()
		/** A line of one pitch, from one heading to another, as wide wherever it is on the ball. */
		fun level(pitch: Double, from: Double, to: Double, thick: Int, rgb: Int) {
			for (x in xOf(from)..xOf(to)) for (d in 0 until thick) put(x, yOf(pitch) - thick / 2 + d, rgb)
		}
		fun stretch(pitch: Double) = 1.0 / max(0.12, cos(pitch * PI / 180))
		fun word(text: String, heading: Double, pitch: Double, size: Int, rgb: Int) {
			val wide = size * stretch(pitch)
			val left = xOf(heading) - (text.length * 4 - 1) * wide / 2
			for ((n, c) in text.withIndex()) {
				val bits = LETTERS[c] ?: continue
				for (py in 0 until 5 * size) for (px in 0 until (3 * wide).toInt()) {
					if (bits[py / size * 3 + (px / wide).toInt().coerceAtMost(2)] == '1') put((left + n * 4 * wide + px).roundToInt(), yOf(pitch) - 5 * size / 2 + py, rgb)
				}
			}
		}
		// (Up and down: every 45 degrees round, to near the poles.)
		for (h in 0 until 360 step 45) for (y in yOf(80.0)..yOf(-80.0)) {
			val half = (stretch(90 - 180.0 * y / HIGH) * if (h % 90 == 0) 1.2 else 0.7).roundToInt()
			for (d in -half..half) put(xOf(h.toDouble()) + d, y, 0xDCE6EE)
		}
		for (p in -80..80 step 10) {
			if (p == 0) continue
			if (p % 30 == 0) level(p.toDouble(), 0.0, 360.0, 2, 0xDCE6EE)
			else for (h in 0 until 360 step 45) (6 * stretch(p.toDouble())).let { level(p.toDouble(), h - it, h + it, 2, 0xDCE6EE) }
			if (abs(p) % 30 == 0) for (h in 0 until 360 step 90) word("${abs(p)}", h + 22.5, p + 6.0, 4, 0xFFFFFF)
		}
		level(0.0, 0.0, 360.0, 5, 0xFFFFFF)
		for (h in 0 until 360 step 10) if (h % 45 != 0) for (y in yOf(2.5)..yOf(-2.5)) put(xOf(h.toDouble()), y, 0xFFFFFF)
		for ((h, text) in listOf(0 to "N", 45 to "45", 90 to "E", 135 to "135", 180 to "S", 225 to "225", 270 to "W", 315 to "315"))
			word(text, h + if (text.length == 1) 5.0 else 10.0, 6.5, if (text.length == 1) 5 else 4, if (h == 0) 0xFF9070 else 0xFFFFFF)
		return image
	}
}
