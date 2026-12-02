package net.kernelpanicsoft.relativity.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.relativity.CreateRelativity
import net.kernelpanicsoft.relativity.throat.Throats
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
}
