package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.lens.capture.LensCaptures
import net.kernelpanicsoft.astronautics.client.lens.look.FrameClock
import net.kernelpanicsoft.astronautics.client.lens.look.Lens
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.minecraft.client.Minecraft

/**
 * What the lens costs (a measure, not a check): frame times, uncapped, for nothing, a spinning fed hole, and two mouths
 * in line, ahead; each with the lens disabled (its mode off: no pass), bypassed (the pass run, showing nothing), on,
 * and on with its captures frozen (no faces drawn: the pass's own cost). Logged as a table.
 */
@Suppress("unused")
class LensCostClientTest {
	@ClientGameTest
	fun ClientGameTestContext.lensCost() {
		if (!ClientTestInput.selected("lensCost")) return
		withTestWorld(sceneView = true) {
			for (setup in listOf("gamerule doDaylightCycle false", "gamerule doMobSpawning false", "kill @e[type=!player]", "time set midnight",
				"gamemode spectator @p", "tp @p 0.5 -40 0.5 180 0", "astronautics bh clear", "astronautics wormhole clear")) command(setup)
			var mode0 = AstronauticsConfig.LensMode.STYLIZED
			runOnClient { mode0 = AstronauticsConfig.Client.Render.lensMode }
			var limit = 0
			var vsync = false
			runOnClient {
				val options = Minecraft.getInstance().options
				limit = options.framerateLimit().get()
				vsync = options.enableVsync().get()
				options.framerateLimit().set(260)
				options.enableVsync().set(false)
				Minecraft.getInstance().window.updateVsync(false)
			}
			val rows = ArrayList<String>()
			fun measure(scene: String) {
				for (mode in listOf("disabled", "off", "on", "frozen", "noLook", "noSolve")) {
					runOnClient {
						// (Disabled: the lens mode off, its pass not run at all; off: run, but bypassed.)
						AstronauticsConfig.Client.Render.lensMode = if (mode == "disabled") AstronauticsConfig.LensMode.OFF else mode0
						Lens.bypass = mode == "off"
						LensCaptures.frozen = false
					}
					// (Captures filled in first, then frozen if asked.)
					waitTicks(40)
					// (Measuring the pass's parts with the captures frozen too: its own cost alone.)
					runOnClient {
						LensCaptures.frozen = mode == "frozen" || mode == "noLook" || mode == "noSolve"
						Lens.profile = when (mode) { "noLook" -> 1; "noSolve" -> 2; else -> 0 }
					}
					waitTicks(10)
					var start = 0L
					var passStart = 0L
					runOnClient { start = FrameClock.frames; passStart = FrameClock.passes }
					waitTicks(60)
					var result = 0.0 to 0.0
					var frames = 0L
					var pass = 0.0
					runOnClient { result = FrameClock.since(start); frames = FrameClock.frames - start; pass = FrameClock.passSince(passStart) }
					rows += "%-10s %-9s %7.2f ms mean %7.2f ms p95, pass %7.2f ms on the GPU (%d frames)".format(scene, mode, result.first, result.second, pass, frames)
				}
			}
			measure("nothing")
			command("astronautics bh create 0.5 -38.4 -24 2 0.95")
			command("astronautics bh feed 200")
			waitTicks(20)
			measure("hole")
			command("astronautics bh clear")
			command("astronautics wormhole add 0.5 -38.4 -12 0.5 -38.4 -28 2")
			waitTicks(20)
			measure("mouths")
			command("astronautics wormhole clear")
			runOnClient {
				Lens.bypass = false
				LensCaptures.frozen = false
				Lens.profile = 0
				AstronauticsConfig.Client.Render.lensMode = mode0
				val options = Minecraft.getInstance().options
				options.framerateLimit().set(limit)
				options.enableVsync().set(vsync)
				Minecraft.getInstance().window.updateVsync(vsync)
			}
			CreateAstronautics.LOGGER.info("Lens cost:\n{}", rows.joinToString("\n"))
		}
	}
}
