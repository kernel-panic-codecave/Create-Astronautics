package net.kernelpanicsoft.relativity.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.relativity.CreateRelativity
import net.kernelpanicsoft.relativity.throat.Throats
import com.mojang.blaze3d.platform.NativeImage
import net.minecraft.client.Minecraft
import net.minecraft.world.phys.Vec3

/** A player through a wormhole's throat (Throats: the one crossing, the server's, players' too). */
@Suppress("unused")
class ThroatClientTest {
	/**
	 * A player flies at a mouth (throat 2, R 5, a 4-block tunnel) heading +z: they come into the throat's dimension on
	 * A's plane (going in at A from −z: the place of +z, the plane's middle, by the octahedral map), and
	 * flown up it (+y), out of B's far side just outside its sphere (B + R z).
	 */
	@ClientGameTest
	fun ClientGameTestContext.throughTheThroat() {
		if (!ClientTestInput.selected("throughTheThroat")) return
		withTestWorld(sceneView = true) {
			// (The mouths at the player's centre's height: feet −40, centre −39.1.)
			val a = Vec3(0.5, -39.1, 12.5)
			val b = Vec3(60.5, -39.1, 12.5)
			for (setup in listOf("gamerule doDaylightCycle false", "kill @e[type=!player]", "time set noon", "gamemode spectator @p",
				"tp @p 0.5 -40 0.5 0 0", "relativity wormhole clear",
				"relativity wormhole add ${a.x} ${a.y} ${a.z} ${b.x} ${b.y} ${b.z} 2 0 4")) command(setup)
			waitTicks(20)
			settle()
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
							player.setDeltaMovement(0.0, 0.6, 0.0)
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
			command("relativity wormhole clear")
			CreateRelativity.LOGGER.info("Throat crossing: in at {} (yaw {}), out at {} (yaw {}); path {}", inThroat, throatYaw, out, outYaw, trace)
			val entered = checkNotNull(inThroat) { "never came into the throat; path $trace" }
			check(kotlin.math.abs(entered.x) < 1.0 && entered.y < 2.0 && kotlin.math.abs(entered.z) < 1.0) {
				"came into the throat at $entered, not on A's plane at +z's place (its middle); path $trace" }
			val exit = checkNotNull(out) { "never came out of the throat; path $trace" }
			val fromB = exit.subtract(b)
			check(fromB.z > 4.0 && fromB.length() < 7.0 && kotlin.math.abs(fromB.x) < 1.0) {
				"came out at $fromB from B, not just outside its far side (+z, R 5); path $trace" }
		}
	}
	/**
	 * The view from in a throat (the stylized lens's throatLook): a wormhole from here to the Nether (throat 2, R 5, a
	 * 16-block tunnel); a player flown in, then put in its middle. Looking up the throat (toward B) shows the Nether
	 * round B, red; looking down it (toward A), what's round A here, not red.
	 */
	@ClientGameTest
	fun ClientGameTestContext.inThroatView() {
		if (!ClientTestInput.selected("inThroatView")) return
		withTestWorld(sceneView = true) {
			for (setup in listOf("gamerule doDaylightCycle false", "kill @e[type=!player]", "time set noon", "gamemode spectator @p",
				"relativity wormhole clear",
				// (Room round the Nether mouth: at y 64 it's in netherrack, where a capture's camera sees nothing.)
				"execute in minecraft:the_nether run forceload add -16 -16 16 16",
				"execute in minecraft:the_nether run fill -7 57 -7 8 72 8 minecraft:air",
				"tp @p 0.5 -40 0.5 180 0",
				"relativity wormhole connect minecraft:overworld 0.5 -39.1 -12 minecraft:the_nether 0.5 64 0.5 2 0 16")) command(setup)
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
			val middle = 8.0 + Math.sqrt(21.0)
			command("execute as @p at @p run tp @s 0 ${middle - 0.9} 0 0 -90")
			waitTicks(60)
			val up = takeScreenshot("throat_up")
			command("execute as @p at @p run tp @s 0 ${middle - 0.9} 0 0 90")
			waitTicks(30)
			val down = takeScreenshot("throat_down")
			command("execute as @p at @p run tp @s 0 ${middle - 0.9} 0 0 0")
			waitTicks(30)
			takeScreenshot("throat_across")
			command("relativity wormhole clear")
			val upColour = middleColour(up)
			val downColour = middleColour(down)
			CreateRelativity.LOGGER.info("In the throat: up {}, down {}", upColour.toList(), downColour.toList())
			check(upColour[0] > upColour[2] + 10.0) { "looking up the throat doesn't show the Nether: ${upColour.toList()}" }
			check(downColour[0] < downColour[2] + 10.0) { "looking down the throat shows something red: ${downColour.toList()}" }
		}
	}

	/** The mean colour (RGB 0-255) of [shot]'s middle tenth. */
	private fun middleColour(shot: java.nio.file.Path): DoubleArray = java.nio.file.Files.newInputStream(shot).use { NativeImage.read(it) }.use { image ->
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
