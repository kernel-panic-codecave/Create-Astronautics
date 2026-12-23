package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.minecraft.world.phys.Vec3

/**
 * A planet's boundary from a player's side (SurfaceCrossing): falling in through the shell from a frame over it, and
 * flying up through the ceiling into one.
 */
@Suppress("unused")
class PlanetUpClientTest {
	/**
	 * A player falling into Earth from just over its shell (SurfaceCrossing): through it they come out just under the
	 * overworld's top plane, upright, still coming down and drifting west with the ground they came down over (the
	 * server follows a player's motion by its moves: its client moves it).
	 */
	@ClientGameTest
	fun ClientGameTestContext.fallThroughTheShell() {
		if (!ClientTestInput.selected("fallThroughTheShell")) return
		withTestWorld {
			command("gamemode creative @a")
			// (Not flying: as it'd fall.)
			runOnClient { mc -> mc.player!!.abilities.flying = false; mc.player!!.onUpdateAbilities() }
			val problems = ArrayList<String>()
			// (A frame over Earth's equator on +x, 60 over its shell, going straight in at a block a tick: the player at
			// its origin, looking down at the planet (−x), carried in with it, weightless.)
			onServer { server ->
				val galaxy = net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld.of(server)
				val play = net.kernelpanicsoft.astronautics.space.SystemDimensions.play(galaxy.system(galaxy.home))
				val earth = play.bodies.single { it.body?.overworld == true }
				val map = SphereFrames.mapKey(galaxy.home.id, earth.path)
				val grid = net.kernelpanicsoft.astronautics.space.Grid.scale(galaxy, map)
				val shell = SphereFrames.shell(server, galaxy.home.id, earth)!!
				val (_, level) = net.kernelpanicsoft.astronautics.space.LocalFrames.make(server, map, doubleArrayOf((shell + 60.0) / grid, 0.0, 0.0), doubleArrayOf(-20.0 / grid, 0.0, 0.0))
				val player = server.playerList.players.first()
				player.teleportTo(level, 0.5, 0.0, 0.5, setOf(), 90f, 0f)
				PlayerOrientation.reset(player, level.dimension())
			}
			var arrived = false
			// (Sixty blocks at a block a tick: three seconds.)
			for (i in 0 until 400) {
				waitTick()
				if (computeOnClient { it.level?.dimension() == net.minecraft.world.level.Level.OVERWORLD }) { arrived = true; break }
			}
			if (!arrived) problems += "never came down into the overworld: at ${computeOnClient { it.player!!.position() }} in ${computeOnClient { it.level!!.dimension().location() }}"
			else {
				// (How long the client's without the ground's chunk it's come down into: its "waiting for chunk".)
				var waiting = 0
				while (waiting < 400 && !computeOnClient { mc -> mc.level!!.hasChunkAt(mc.player!!.blockPosition()) }) { waitTick(); waiting++ }
				net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Fell through the shell: the client waited {} ticks for the chunk it came down into", waiting)
				if (waiting > 20) problems += "the client waited $waiting ticks for the chunk it came down into"
				val (at, motion) = computeOnClient { mc -> mc.player!!.position() to PlayerOrientation.toLevel(mc.player!!, mc.player!!.deltaMovement) }
				val top = computeOnClient { net.kernelpanicsoft.astronautics.space.SurfaceCrossing.top(it.level!!).toDouble() }
				net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Fell through the shell: came down at {} moving {}", at, motion)
				if (at.y > top || at.y < top - 16.0) problems += "came down at y ${at.y}, not just under the top plane ($top)"
				if (motion.y >= 0.0) problems += "came down moving $motion, not down"
				if (motion.x > -0.15) problems += "came down moving $motion, not drifting west (−x) with the ground"
				waitTicks(30)
				val up = computeOnClient { mc -> PlayerOrientation.toLevel(mc.player!!, Vec3(0.0, 1.0, 0.0)) }
				if (up.y < 0.99) problems += "on the surface, up is $up, not +y"
				takeScreenshot("shell_landed")
			}
			command("gamemode spectator @a")
			check(problems.isEmpty()) { problems.joinToString("; ") }
		}
	}

	/** A new world, made as a player makes one, has its player start on land (PlanetSpawn): dry ground under them. */
	@ClientGameTest
	fun ClientGameTestContext.startsOnLand() {
		if (!ClientTestInput.selected("startsOnLand")) return
		withTestWorld(seed = "4034789863617334394", ponderflat = false, sceneView = true) {
			waitTicks(100)
			val at = computeOnClient { it.player!!.blockPosition() }
			var ground = ""
			var dry = false
			onServer { server ->
				val level = server.overworld()
				val under = level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, at).below()
				ground = "${level.getBlockState(under)} at $under in ${level.getBiome(at).registeredName}"
				dry = level.getFluidState(under).isEmpty
			}
			net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Starts on land: player at {}, over {}", at, ground)
			takeScreenshot("starts_on_land")
			check(dry) { "a new world's player starts at $at, over $ground" }
		}
	}

	/**
	 * A player on the ground under the overworld's ceiling for a while, then flying up through it: in a frame over the
	 * shell, the client has the chunk it's come up into within a second (not "waiting for chunk"), keeps the one it's in
	 * as it goes on (the frame recentred on it: never racing the ground's chunks), and every chunk begun there is made.
	 */
	@ClientGameTest
	fun ClientGameTestContext.flyUpThroughTheCeiling() {
		if (!ClientTestInput.selected("flyUpThroughTheCeiling")) return
		withTestWorld {
			command("gamemode creative @a")
			command("execute in minecraft:overworld run tp @p 0.5 100 0.5 0 -90")
			// (Under the ceiling, its view loading what's across, as a player looking up for a while.)
			waitTicks(300)
			val problems = ArrayList<String>()
			// (From a hundred under the top plane: the orbit boundary, far over the build height.)
			var y = computeOnClient { net.kernelpanicsoft.astronautics.space.SurfaceCrossing.top(it.level!!).toDouble() } - 100.0
			var arrived = false
			// (Ten blocks each quarter second; the longest the client took over one, logged: a hitch as what's across arrives.)
			var longest = 0L
			for (i in 0 until 120) {
				if (computeOnClient { it.level?.dimension()?.let(net.kernelpanicsoft.astronautics.space.LocalFrames::idOf) != null }) { arrived = true; break }
				y += 10.0
				command("execute in minecraft:overworld as @p run tp @s ~ $y ~")
				val start = System.nanoTime()
				waitTicks(5)
				longest = maxOf(longest, (System.nanoTime() - start) / 1_000_000)
			}
			net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Flew up through the ceiling: five ticks took at most {} ms on the way up", longest)
			if (!arrived) problems += "never came up into a frame over Earth: at ${computeOnClient { it.player!!.position() }} in ${computeOnClient { it.level!!.dimension().location() }}"
			else {
				var waiting = 0
				while (waiting < 400 && !computeOnClient { mc -> mc.level!!.hasChunkAt(mc.player!!.blockPosition()) }) { waitTick(); waiting++ }
				net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Flew up through the ceiling: at {}, the client waited {} ticks for its chunk",
					computeOnClient { it.player!!.position() }, waiting)
				if (waiting > 20) problems += "the client waited $waiting ticks for the chunk it came up into"
				// (Then five seconds over the shell, as a player looking round: how far it drifts in its frame, and how many
				// ticks its client's without the chunk it's in.)
				val from = computeOnClient { it.player!!.position() }
				var missing = 0
				for (i in 0 until 100) {
					waitTick()
					if (!computeOnClient { mc -> mc.level!!.hasChunkAt(mc.player!!.blockPosition()) }) missing++
				}
				val to = computeOnClient { it.player!!.position() }
				net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Flew up through the ceiling: over five seconds drifted from {} to {} ({} blocks), {} ticks without its chunk",
					from, to, to.distanceTo(from), missing)
				if (missing > 10) problems += "over five seconds in its frame, $missing ticks without the chunk it's in (drifted ${to.distanceTo(from)} blocks)"
				// (Every chunk in a frame begun is made, or let go: none left part-made with its making still owed.)
				var stuck = emptyList<String>()
				onServer { server -> server.allLevels.filter { net.kernelpanicsoft.astronautics.space.LocalFrames.idOf(it.dimension()) != null }.forEach { stuck = stuck + partMade(it) } }
				net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Flew up through the ceiling: {} chunks part-made: {}", stuck.size, stuck.take(20))
				if (stuck.isNotEmpty()) problems += "${stuck.size} chunks in frames part-made with their making owed: ${stuck.take(5)}"
			}
			command("gamemode spectator @a")
			check(problems.isEmpty()) { problems.joinToString("; ") }
		}
	}

	/**
	 * [level]'s chunks whose making's still owed (generation tasks open on them) though nothing holds them (their ticket
	 * level past loaded): they can't be unloaded or saved, and never will be made.
	 */
	private fun partMade(level: net.minecraft.server.level.ServerLevel): List<String> =
		level.chunkSource.chunkMap.getChunks().filter { it.generationRefCount > 0 && it.ticketLevel > net.minecraft.server.level.ChunkLevel.MAX_LEVEL }
			.map { "${it.pos} (${it.latestStatus?.name}, ${it.generationRefCount} owed, level ${it.ticketLevel})" }

}
