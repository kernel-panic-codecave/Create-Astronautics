package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.minecraft.client.server.IntegratedServer
import java.lang.ref.WeakReference

/** A world that's been left is let go of. */
@Suppress("unused")
class LeftWorldClientTest {
	/** After a world's left, nothing keeps its server (and with it all its levels): kept, each world left costs some 80 MB till the game's closed. */
	@ClientGameTest
	fun ClientGameTestContext.leftWorldLetGo() {
		if (!ClientTestInput.selected("leftWorldLetGo")) return
		var server: WeakReference<IntegratedServer>? = null
		// (Real ground: its blocks' colliders are made as its chunks come.)
		withTestWorld(seed = "astronautics", ponderflat = false) {
			waitTicks(100)
			server = computeOnClient { WeakReference(it.singleplayerServer!!) }
		}
		var tries = 0
		while (server!!.get() != null && tries++ < 30) { System.gc(); Thread.sleep(1000) }
		CreateAstronautics.LOGGER.info("Left world: {}", if (server!!.get() == null) "let go after $tries looks" else "still kept")
		check(server!!.get() == null) { "the server of a world that's been left is still kept" }
	}
}
