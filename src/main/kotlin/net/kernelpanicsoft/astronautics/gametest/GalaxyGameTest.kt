package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.StarId
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper

/** The world's galaxy (GalaxyWorld): made once and saved, queried off the server thread, answered back on it. */
@Suppress("unused")
class GalaxyGameTest {
	/**
	 * The galaxy is the same object asked twice; a query of the stars round home runs on a galaxy worker, not the server
	 * thread, and its answer comes back on the server thread, with home among them and its system Sol with the overworld.
	 * The inspector commands run without failing.
	 */
	@GameTest(template = SMALL, batch = "astronautics_galaxy", timeoutTicks = 200)
	fun GameTestHelper.queriedOffThread() {
		val server = level.server
		assertTrue(GalaxyWorld.of(server) === GalaxyWorld.of(server), "the galaxy was made twice")
		var workerThread: Thread? = null
		var answeredOn: Thread? = null
		var found = emptyList<Long>()
		var sol = false
		GalaxyWorld.query(server, { galaxy ->
			workerThread = Thread.currentThread()
			val home = galaxy.position(galaxy.home, 0.0)
			val near = galaxy.near(home[0], home[1], home[2], 8.0).map { it.id }
			near to galaxy.system(galaxy.home).planets.any { it.overworld && it.name == "Earth" }
		}, { (near, earth) ->
			answeredOn = Thread.currentThread()
			found = near
			sol = earth
		})
		val source = server.createCommandSourceStack().withSuppressedOutput()
		for (command in listOf("astronautics galaxy info", "astronautics galaxy home", "astronautics galaxy near 5", "astronautics galaxy at 0 0 0")) {
			server.commands.performPrefixedCommand(source, command)
		}
		succeedWhen {
			assertTrue(answeredOn != null, "no answer yet")
			assertTrue(workerThread != null && workerThread !== server.runningThread, "the query ran on the server thread")
			assertTrue(answeredOn === server.runningThread, "the answer didn't come back on the server thread")
			assertTrue(StarId.HOME in found, "home isn't among the stars round it")
			assertTrue(found.size > 1, "no other stars within 8 ly of home")
			assertTrue(sol, "the home system has no Earth for the overworld")
		}
	}
}
