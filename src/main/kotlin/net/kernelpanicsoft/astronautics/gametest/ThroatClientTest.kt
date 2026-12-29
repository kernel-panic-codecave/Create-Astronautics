package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.lens.capture.LensCaptures
import net.kernelpanicsoft.astronautics.client.lens.look.FrameClock
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.physics.toDegrees
import net.kernelpanicsoft.astronautics.throat.Throats
import com.mojang.blaze3d.platform.NativeImage
import net.minecraft.client.Minecraft
import net.minecraft.world.phys.Vec3
import org.joml.Vector3f
import qouteall.imm_ptl.core.ClientWorldLoader
import qouteall.imm_ptl.core.render.context_management.RenderStates
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.sqrt

/** A player through a wormhole's throat (Throats: the one crossing, the server's, players' too). */
@Suppress("unused")
class ThroatClientTest {
	/**
	 * A player near a mouth (throat 2, R 5, a 4-block tunnel) has its throat loaded already; flying at it heading +z,
	 * they come into the throat's dimension on A's plane (going in at A from −z: the place of +z, the plane's middle,
	 * by the octahedral map), and flown up it (+y), out of B's far side just outside its sphere (B + R z).
	 */
	@ClientGameTest
	fun ClientGameTestContext.throughTheThroat() {
		if (!ClientTestInput.selected("throughTheThroat")) return
		withTestWorld(sceneView = true) {
			// (The mouths at the player's centre's height: feet −40, centre −39.1.)
			val a = Vec3(0.5, -39.1, 12.5)
			val b = Vec3(60.5, -39.1, 12.5)
			for (setup in listOf("gamerule doDaylightCycle false", "kill @e[type=!player]", "time set noon", "gamemode spectator @p",
				"tp @p 0.5 -40 0.5 0 0", "astronautics wormhole clear",
				"astronautics wormhole add ${a.x} ${a.y} ${a.z} ${b.x} ${b.y} ${b.z} 2 0 4")) command(setup)
			waitTicks(20)
			settle()
			// (Near the mouth, the throat's already here, its middle loaded: going in is seamless.)
			var preloaded = false
			for (i in 0 until 100) {
				runOnClient { preloaded = ClientWorldLoader.getClientWorlds().any { Throats.isThroat(it) && it.hasChunk(0, 0) } }
				if (preloaded) break
				waitTicks(1)
			}
			check(preloaded) { "the throat wasn't loaded near its mouth, before going in" }
			var inThroat: Vec3? = null
			var throatYaw = 0f
			var out: Vec3? = null
			var outYaw = 0f
			val trace = StringBuilder()
			for (i in 0 until 160) {
				var stop = false
				runOnClient {
					val minecraft = Minecraft.getInstance()
					val player = minecraft.player!!
					val level = minecraft.level!!
					val centre = player.position().add(0.0, player.bbHeight / 2.0, 0.0)
					if (i % 5 == 0) trace.append("[${level.dimension().location().path.take(8)} %.1f %.1f %.1f] ".format(centre.x, centre.y, centre.z))
					when {
						Throats.isThroat(level) -> {
							if (inThroat == null) { inThroat = centre; throatYaw = player.yRot }
							// (Along its own look: its frame's turned, up the throat.)
							player.setDeltaMovement(0.0, 0.0, 0.6)
						}
						inThroat != null -> {
							if (out == null) { out = centre; outYaw = player.yRot }
							stop = true
						}
						else -> player.setDeltaMovement(0.0, 0.0, 0.6)
					}
				}
				if (stop) break
				waitTicks(1)
			}
			runOnClient { Minecraft.getInstance().player!!.setDeltaMovement(Vec3.ZERO) }
			command("astronautics wormhole clear")
			CreateAstronautics.LOGGER.info("Throat crossing: in at {} (yaw {}), out at {} (yaw {}); path {}", inThroat, throatYaw, out, outYaw, trace)
			val entered = checkNotNull(inThroat) { "never came into the throat; path $trace" }
			check(abs(entered.x) < 1.0 && entered.y < 2.0 && abs(entered.z) < 1.0) {
				"came into the throat at $entered, not on A's plane at +z's place (its middle); path $trace" }
			val exit = checkNotNull(out) { "never came out of the throat; path $trace" }
			val fromB = exit.subtract(b)
			check(fromB.z > 4.0 && fromB.length() < 7.0 && abs(fromB.x) < 1.0) {
				"came out at $fromB from B, not just outside its far side (+z, R 5); path $trace" }
		}
	}
	/**
	 * The view from in a throat (the lens's throatLook): a wormhole from here to the Nether (throat 2, R 5, a
	 * 16-block tunnel); a player flown in, then put in its middle. Looking up the throat (toward B) shows the Nether
	 * round B, red; looking down it (toward A), what's round A here, not red.
	 */
	@ClientGameTest
	fun ClientGameTestContext.inThroatView() {
		if (!ClientTestInput.selected("inThroatView")) return
		withTestWorld(sceneView = true) {
			for (setup in listOf("gamerule doDaylightCycle false", "kill @e[type=!player]", "time set noon", "gamemode spectator @p",
				"astronautics wormhole clear",
				// (Room round the Nether mouth: at y 64 it's in netherrack, where a capture's camera sees nothing.)
				"execute in minecraft:the_nether run forceload add -16 -16 16 16",
				"execute in minecraft:the_nether run fill -7 57 -7 8 72 8 minecraft:air",
				"tp @p 0.5 -40 0.5 180 0",
				"astronautics wormhole connect minecraft:overworld 0.5 -39.1 -12 minecraft:the_nether 0.5 64 0.5 2 0 16")) command(setup)
			waitTicks(20)
			settle()
			var inside = false
			for (i in 0 until 120) {
				runOnClient {
					val minecraft = Minecraft.getInstance()
					inside = Throats.isThroat(minecraft.level!!)
					minecraft.player!!.setDeltaMovement(if (inside) Vec3.ZERO else Vec3(0.0, 0.0, -0.6))
				}
				if (inside) break
				waitTicks(1)
			}
			check(inside) { "never came into the throat" }
			// (Its middle: H = 8 + sqrt(25 - 4) from each plane; the player's centre there.)
			val middle = 8.0 + sqrt(21.0)
			command("execute as @p at @p run tp @s 0 ${middle - 0.9} 0")
			// (Its look is its own, its frame turned: looking along the slab's way is looking its own way for that.)
			fun lookAlong(x: Double, y: Double, z: Double) = runOnClient {
				val player = Minecraft.getInstance().player!!
				val own = PlayerOrientation.toOwn(player, Vec3(x, y, z)).normalize()
				player.yRot = toDegrees(atan2(-own.x, own.z)).toFloat()
				player.xRot = toDegrees(-asin(own.y.coerceIn(-1.0, 1.0))).toFloat()
				player.yRotO = player.yRot
				player.xRotO = player.xRot
			}
			waitTicks(5)
			lookAlong(0.0, 1.0, 0.0)
			waitTicks(60)
			val up = takeScreenshot("throat_up")
			lookAlong(0.0, -1.0, 0.0)
			waitTicks(30)
			val down = takeScreenshot("throat_down")
			lookAlong(0.0, 0.0, 1.0)
			waitTicks(30)
			takeScreenshot("throat_across")
			command("astronautics wormhole clear")
			val upColour = middleColour(up)
			val downColour = middleColour(down)
			CreateAstronautics.LOGGER.info("In the throat: up {}, down {}", upColour.toList(), downColour.toList())
			check(upColour[0] > upColour[2] + 10.0) { "looking up the throat doesn't show the Nether: ${upColour.toList()}" }
			check(downColour[0] < downColour[2] + 10.0) { "looking down the throat shows something red: ${downColour.toList()}" }
		}
	}

	/**
	 * Going through a wormhole can't be noticed (PlayerOrientation): a player flies straight at a mouth (overworld to
	 * the Nether, throat 2, R 5, a 16-block tunnel), stops just short of it, then just inside the throat: its yaw and
	 * pitch are as they were, and what it sees about the same (from outside, the mouth's lensed view; inside, the
	 * throat's). Then on along the throat: it's turned over a little at a time (no tick turns its view's up by more
	 * than a few degrees), and comes out of the Nether mouth upright, its frame plain again.
	 */
	@ClientGameTest
	fun ClientGameTestContext.seamlessCrossing() {
		if (!ClientTestInput.selected("seamlessCrossing")) return
		withTestWorld(sceneView = true) {
			val a = Vec3(0.5, -39.1, -12.0)
			for (setup in listOf("gamerule doDaylightCycle false", "kill @e[type=!player]", "time set noon", "gamemode spectator @p",
				"astronautics wormhole clear",
				"execute in minecraft:the_nether run forceload add -16 -16 16 16",
				"execute in minecraft:the_nether run fill -7 57 -7 8 72 8 minecraft:air",
				"tp @p 0.5 -40 0.5 180 0",
				"astronautics wormhole connect minecraft:overworld ${a.x} ${a.y} ${a.z} minecraft:the_nether 0.5 64 0.5 2 0 16")) command(setup)
			waitTicks(20)
			settle()
			fun forward() = runOnClient {
				val player = Minecraft.getInstance().player!!
				player.setDeltaMovement(Vec3.directionFromRotation(player.xRot, player.yRot).scale(0.4))
			}
			fun stop() = runOnClient { Minecraft.getInstance().player!!.setDeltaMovement(Vec3.ZERO) }
			fun centre(): Vec3 { var c = Vec3.ZERO; runOnClient { val p = Minecraft.getInstance().player!!; c = p.position().add(0.0, p.bbHeight / 2.0, 0.0) }; return c }
			fun inThroat(): Boolean { var t = false; runOnClient { t = Throats.isThroat(Minecraft.getInstance().level!!) }; return t }
			fun turn(): Pair<Float, Float> { var r = 0f to 0f; runOnClient { val p = Minecraft.getInstance().player!!; r = p.yRot to p.xRot }; return r }
			// Up to the mouth.
			for (i in 0 until 100) { if (centre().distanceTo(a) < 5.6) break; forward(); waitTicks(1) }
			stop()
			waitTicks(40)
			val before = takeScreenshot("seamless_before")
			val turnBefore = turn()
			// Just in.
			for (i in 0 until 20) { if (inThroat()) break; forward(); waitTicks(1) }
			stop()
			check(inThroat()) { "never went in" }
			waitTicks(40)
			val after = takeScreenshot("seamless_after")
			val turnAfter = turn()
			// On through: its view's up, a tick at a time, in the throat's level.
			var worst = 0.0
			var lastUp: Vector3f? = null
			var outAt = -1
			val ticks = ArrayList<String>()
			var drawnAt = 0L
			// (How fast it drew meanwhile: up's read as last drawn, so slow frames show as bigger turns a tick.)
			var framesAt = 0L
			var passesAt = 0L
			runOnClient { framesAt = FrameClock.frames; passesAt = FrameClock.passes }
			for (i in 0 until 200) {
				forward()
				waitTicks(1)
				var up: Vector3f? = null
				var here = true
				runOnClient {
					here = Throats.isThroat(Minecraft.getInstance().level!!)
					val camera = Minecraft.getInstance().gameRenderer.mainCamera
					up = Vector3f(camera.upVector)
				}
				if (!here) { outAt = i; break }
				val drawn = FrameClock.frames
				lastUp?.let {
					val by = toDegrees(it.angle(up!!).toDouble())
					ticks += "%.1f°/%d".format(by, drawn - drawnAt)
					worst = maxOf(worst, by)
				}
				drawnAt = drawn
				lastUp = up
			}
			stop()
			runOnClient {
				val clock = FrameClock
				val (mean, p95) = clock.since(framesAt)
				CreateAstronautics.LOGGER.info("Seamless crossing: through the throat {} frames, {} ms mean, {} ms p95, the lens {} ms on the GPU",
					clock.frames - framesAt, "%.2f".format(mean), "%.2f".format(p95), "%.2f".format(clock.passSince(passesAt)))
			}
			CreateAstronautics.LOGGER.info("Seamless crossing: turned/frames drawn, each tick: {}", ticks)
			check(outAt >= 0) { "never came out" }
			waitTicks(5)
			var upright = 0.0
			var plain = false
			var level = ""
			runOnClient {
				val minecraft = Minecraft.getInstance()
				upright = minecraft.gameRenderer.mainCamera.upVector.y.toDouble() / minecraft.gameRenderer.mainCamera.upVector.length()
				plain = PlayerOrientation.frame(minecraft.player!!) == null
				level = minecraft.level!!.dimension().location().toString()
			}
			command("astronautics wormhole clear")
			val near = middleColour(before)
			val far = middleColour(after)
			CreateAstronautics.LOGGER.info("Seamless crossing: yaw/pitch {} -> {}; middle {} -> {}; worst turn of up a tick {}°; out after {} ticks into {}, up·y {}, frame plain {}",
				turnBefore, turnAfter, near.toList(), far.toList(), worst, outAt, level, upright, plain)
			check(abs(turnAfter.first - turnBefore.first) < 0.5f && abs(turnAfter.second - turnBefore.second) < 0.5f) {
				"going in turned the player's look: $turnBefore -> $turnAfter" }
			check((0..2).all { abs(near[it] - far[it]) < 40.0 }) { "what's ahead changed going in: ${near.toList()} -> ${far.toList()}" }
			check(worst < 12.0) { "its view's up turned ${"%.1f".format(worst)}° in a tick in the throat" }
			check(level == "minecraft:the_nether") { "came out into $level, not the Nether" }
			check(upright > 0.98 && plain) { "out of the Nether mouth not upright: up·y $upright, frame plain $plain" }
		}
	}

	/**
	 * A capture's six faces each the way the lens reads them (LensCaptures.atlasCoord, lens.fsh's): round a
	 * point in the air, a block of a colour of its own off to the right of each face's middle (six blocks out, three
	 * right); each seen, in the capture, where the lens looks for it. (Straight up and down most of all: a camera
	 * there has no yaw to keep its up by.)
	 */
	@ClientGameTest
	fun ClientGameTestContext.captureFaces() {
		if (!ClientTestInput.selected("captureFaces")) return
		withTestWorld(sceneView = true) {
			val centre = Vec3(0.5, -25.5, 0.5)
			val colours = listOf("red", "lime", "blue", "yellow", "magenta", "cyan")
			val reference = listOf(intArrayOf(142, 33, 33), intArrayOf(94, 169, 24), intArrayOf(45, 47, 143),
				intArrayOf(241, 175, 21), intArrayOf(169, 48, 159), intArrayOf(21, 119, 136))
			command("gamemode spectator @p")
			command("tp @p 0.5 -40 20.5 180 0")
			command("fill -12 -38 -12 12 -13 12 minecraft:air")
			val places = LensCaptures.FACES.map { (look, up) ->
				val right = Vector3f(look).cross(up).normalize()
				Vec3(look.x * 6.0 + right.x * 3.0, look.y * 6.0 + right.y * 3.0, look.z * 6.0 + right.z * 3.0)
			}
			for ((k, at) in places.withIndex()) {
				val p = centre.add(at)
				command("fill ${floor(p.x).toInt() - 1} ${floor(p.y).toInt() - 1} ${floor(p.z).toInt() - 1} " +
					"${floor(p.x).toInt() + 1} ${floor(p.y).toInt() + 1} ${floor(p.z).toInt() + 1} minecraft:${colours[k]}_concrete")
			}
			waitTicks(20)
			settle()
			var capture: LensCaptures.Capture? = null
			repeat(10) {
				val frame = computeOnClient { capture = LensCaptures.probe(Minecraft.getInstance().level!!, centre); RenderStates.frameIndex }
				// (Till a frame's drawn them: Immersive Portals takes each face once a frame, and a slow one can be several ticks.)
				while (computeOnClient { RenderStates.frameIndex } <= frame) waitTicks(1)
			}
			val seen = ArrayList<String>()
			var wrong = 0
			runOnClient {
				LensCaptures.read(capture!!).use { image ->
					for ((k, at) in places.withIndex()) {
						val (u, v) = LensCaptures.atlasCoord(Vector3f(at.x.toFloat(), at.y.toFloat(), at.z.toFloat()))
						val c = image.getPixelRGBA((u * image.width).toInt().coerceIn(0, image.width - 1), (v * image.height).toInt().coerceIn(0, image.height - 1))
						val rgb = intArrayOf(c and 0xFF, c shr 8 and 0xFF, c shr 16 and 0xFF)
						fun chroma(x: IntArray) = x.sum().coerceAtLeast(1).let { n -> DoubleArray(3) { x[it].toDouble() / n } }
						val nearest = reference.indices.minBy { j -> chroma(rgb).zip(chroma(reference[j])).sumOf { (a, b) -> (a - b) * (a - b) } }
						seen += "face $k: ${rgb.toList()} (${colours[nearest]})"
						if (nearest != k) wrong++
					}
				}
			}
			command("fill -12 -38 -12 12 -13 12 minecraft:air")
			CreateAstronautics.LOGGER.info("Capture faces: {}", seen)
			check(wrong == 0) { "$wrong of the faces aren't where the lens reads them: $seen" }
		}
	}

	/** The mean colour (RGB 0-255) of [shot]'s middle tenth. */
	private fun middleColour(shot: Path): DoubleArray = Files.newInputStream(shot).use { NativeImage.read(it) }.use { image ->
		val sum = DoubleArray(3)
		var n = 0
		for (y in image.height * 9 / 20 until image.height * 11 / 20) for (x in image.width * 9 / 20 until image.width * 11 / 20) {
			val c = image.getPixelRGBA(x, y)
			sum[0] += (c and 0xFF).toDouble(); sum[1] += (c shr 8 and 0xFF).toDouble(); sum[2] += (c shr 16 and 0xFF).toDouble()
			n++
		}
		DoubleArray(3) { sum[it] / n }
	}
}
