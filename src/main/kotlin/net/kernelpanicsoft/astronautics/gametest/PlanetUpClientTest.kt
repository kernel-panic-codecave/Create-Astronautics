package net.kernelpanicsoft.astronautics.gametest

import net.minecraft.core.BlockPos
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

	/**
	 * A new world, made as a player makes one, has its player start on land (PlanetSpawn): dry ground under them, in the
	 * morning there (SpaceClock); the client's hour the server's (LocalTime), and so after /time turns the planet to dusk
	 * and midnight. Its land from the air, and the sky at each, in screenshots.
	 */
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
			fun hours(): Pair<Double, Double> {
				var server = 0.0
				onServer { server = net.kernelpanicsoft.astronautics.space.LocalTime.at(it.overworld(), at.x.toDouble(), at.z.toDouble())?.clock ?: -1.0 }
				return server to computeOnClient { net.kernelpanicsoft.astronautics.space.LocalTime.at(it.level!!, at.x.toDouble(), at.z.toDouble())?.clock ?: -1.0 }
			}
			val begins = hours()
			command("gamemode spectator @a")
			// (Its far terrain all come, or two minutes without: the land's what the pictures are of.)
			fun look(y: Int, yaw: Int, pitch: Int, name: String) {
				command("tp @p ${at.x} $y ${at.z} $yaw $pitch")
				waitTicks(100)
				var still = 0
				var ticks = 0
				while (still < 3 && ticks < 2400) {
					waitTicks(20)
					ticks += 20
					val (drawn, asking) = computeOnClient { net.kernelpanicsoft.astronautics.client.space.VoxelLod.progress(it.level!!).let { p -> p.first to p.second } }
					still = if (drawn > 50 && asking == 0) still + 1 else 0
				}
				net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Starts on land: {} after {} ticks, far terrain {}", name, ticks, if (still >= 3) "all come" else "still coming")
				takeScreenshot(name)
			}
			runOnClient { it.options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF) }
			look(160, 45, 15, "starts_from_the_air")
			look(1200, 45, 35, "starts_from_high")
			command("tp @p ${at.x} 160 ${at.z} 90 -5")
			val turned = listOf("noon" to 0.25, "12500" to 0.52, "midnight" to 0.75).map { (hour, clock) ->
				command("execute positioned ${at.x} 80 ${at.z} run time set $hour")
				waitTicks(100)
				takeScreenshot("starts_at_$hour")
				Triple(hour, clock, hours())
			}
			net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Starts on land: its hour (the server's, the client's) {}; turned to {}", begins, turned)
			check(dry) { "a new world's player starts at $at, over $ground" }
			check(begins.first in 0.03..0.08) { "a new world begins at ${begins.first} of a day, not its morning" }
			for ((hour, clock, now) in turned + Triple("its beginning", begins.first, begins)) check(kotlin.math.abs(now.first - clock) < 0.01 && kotlin.math.abs(now.second - now.first) < 1e-3) {
				"at $hour ($clock of a day) it's ${now.first} on the server, ${now.second} on the client"
			}
		}
	}

	/** Chunk sections freed while the game still has them as visible (as a fast flight does) are neither built again nor drawn (FreedSectionMixin): the game goes on. */
	@ClientGameTest
	fun ClientGameTestContext.freedSectionsStayFreed() {
		if (!ClientTestInput.selected("freedSectionsStayFreed")) return
		withTestWorld(seed = "4034789863617334394", ponderflat = false, sceneView = true) {
			waitTicks(200)
			val freed = computeOnClient { mc ->
				(mc.levelRenderer as net.kernelpanicsoft.astronautics.mixin.client.VisibleSectionsAccessor).`astronautics$visibleSections`()
					.filter { !it.compiled.get().hasNoRenderableLayers() }.onEach { it.releaseBuffers() }
			}
			check(freed.isNotEmpty()) { "no sections with anything in them to free" }
			waitTicks(100)
			val built = computeOnClient { freed.count { !it.compiled.get().hasNoRenderableLayers() } }
			net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Freed sections: {} freed as they were seen, {} built again", freed.size, built)
			check(built == 0) { "$built of ${freed.size} freed sections built again" }
		}
	}

	/** Flown over new ground till more has been seen than's kept (VoxelLod.trim): the longest unasked let go, over and over, while others are asked for. */
	@ClientGameTest
	fun ClientGameTestContext.flyPastWhatsKept() {
		if (!ClientTestInput.selected("flyPastWhatsKept")) return
		withTestWorld(seed = "4034789863617334394", ponderflat = false, sceneView = true) {
			waitTicks(60)
			command("gamemode spectator @a")
			fun trims() = computeOnClient { net.kernelpanicsoft.astronautics.client.space.VoxelLod.trims }
			val before = trims()
			var steps = 0
			while (steps < 600 && trims() - before < 20) {
				command("execute as @p at @s run tp @s ~12 160 ~")
				waitTicks(4)
				steps++
			}
			val trimmed = trims() - before
			net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Flown past what's kept: {} blocks, let go {} times", steps * 12, trimmed)
			check(trimmed > 0) { "never more than's kept in ${steps * 12} blocks" }
		}
	}

	/** Waits for the far terrain all to come, or [most] ticks. */
	private fun ClientGameTestContext.settle(most: Int = 400) {
		waitTicks(60)
		var ticks = 0
		while (ticks < most && computeOnClient { net.kernelpanicsoft.astronautics.client.space.VoxelLod.progress(it.level!!).let { p -> p.first <= 50 || p.second != 0 } }) { waitTicks(20); ticks += 20 }
	}

	/** Earth from the Moon, black sky and stars about it, in a screenshot. */
	@ClientGameTest
	fun ClientGameTestContext.skyFromTheMoon() {
		if (!ClientTestInput.selected("skyFromTheMoon")) return
		withTestWorld(seed = "4034789863617334394", ponderflat = false, sceneView = true) {
			waitTicks(60)
			command("gamemode spectator @a")
			// (On the Moon, a sixth of the way round from the middle of the face it keeps to Earth: Earth low in the west.)
			onServer { server ->
				val home = net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld.of(server).let { it.system(it.home) }
				val moon = home.bodies.flatMap { b -> listOf(b) + b.moons }.first { b -> b.name == "Moon" }
				val level = net.kernelpanicsoft.astronautics.world.PlanetSurfaces.surface(server, net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld.of(server).home.id, moon)!!
				val shape = net.kernelpanicsoft.astronautics.space.PlanetGravity.of(level)!!.shape
				level.getChunk((shape.centreX + shape.side / 6.0).toInt() shr 4, shape.centreZ shr 4)
				server.playerList.players.forEach { it.teleportTo(level, shape.centreX + shape.side / 6.0, level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, (shape.centreX + shape.side / 6.0).toInt(), shape.centreZ) + 12.0, shape.centreZ.toDouble(), setOf(), 90f, -12f) }
			}
			command("execute as @p at @s run time set 1500")
			settle(900)
			net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("From the Moon: at {}, far terrain {}, Earth {}", computeOnClient { it.player!!.position() }, computeOnClient { net.kernelpanicsoft.astronautics.client.space.VoxelLod.progress(it.level!!) },
				computeOnClient { net.kernelpanicsoft.astronautics.client.space.SurfaceSky.wayTo(it.level!!, it.player!!.position(), "Earth") })
			takeScreenshot("sky_9_from_the_moon")
			check(computeOnClient { net.kernelpanicsoft.astronautics.client.space.SurfaceSky.airless(it.level!!) }) { "the Moon has air" }
		}
	}

	/** Where on the planet you are and the two ways you face, on F3 (PlaceHud), in a screenshot; and what it says on ground that folds. */
	@ClientGameTest
	fun ClientGameTestContext.placeOnF3() {
		if (!ClientTestInput.selected("placeOnF3")) return
		withTestWorld(seed = "4034789863617334394", ponderflat = false, sceneView = true) {
			waitTicks(60)
			command("gamemode spectator @a")
			val shape = computeOnClient { net.kernelpanicsoft.astronautics.space.PlanetGravity.of(it.level!!)!!.shape }
			// (An eighth of the way round east, half way from the equator to the north pole, looking east.)
			command("tp @p ${shape.half / 4} 150 ${-shape.halfZ / 2} -90 0")
			waitTicks(60)
			runOnClient { it.options.hideGui = false; if (!it.debugOverlay.showDebugScreen()) it.debugOverlay.toggleOverlay() }
			waitTicks(20)
			takeScreenshot("place_f3")
			fun lines(shape: net.kernelpanicsoft.astronautics.world.PlanetNoise.Shape) = net.kernelpanicsoft.astronautics.client.PlaceHud.lines("Earth", shape, shape.half / 4, -shape.halfZ / 2, -90.0)
			val now = lines(shape.copy(folded = false))
			val folded = lines(shape.copy(folded = true))
			net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("On F3: {}; folded {}", now, folded)
			check(now == listOf("Facing (true): east, 90°", "Earth: 45.000° N, 45.000° E")) { "$now" }
			val shown = computeOnClient { net.kernelpanicsoft.astronautics.client.PlaceHud.shown }
			check(shown == now) { "F3 shows $shown" }
			check(folded[1] != now[1] && folded[1].contains("° N, ") && folded[1].endsWith("° E")) { "$folded" }
		}
	}

	/** The sky over a new world's start through a day (SurfaceSky), in screenshots; none of it black by day. */
	@ClientGameTest
	fun ClientGameTestContext.skies() {
		if (!ClientTestInput.selected("skies")) return
		withTestWorld(seed = "4034789863617334394", ponderflat = false, sceneView = true) {
			waitTicks(60)
			command("gamemode spectator @a")
			command("gamerule doWeatherCycle false")
			command("weather clear")
			runOnClient { it.options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF) }
			val at = computeOnClient { it.player!!.blockPosition() }
			fun shot(name: String, y: Int, yaw: Int, pitch: Int, time: Int) {
				command("execute positioned ${at.x} 80 ${at.z} run time set $time")
				command("tp @p ${at.x} $y ${at.z} $yaw $pitch")
				settle()
				takeScreenshot("sky_$name")
			}
			waitTicks(200)
			shot("1_noon", 130, 90, -10, 6000)
			shot("2_afternoon", 130, 90, -10, 10500)
			shot("3_sunset", 130, 90, -5, 12000)
			shot("4_away", 130, -90, -5, 12000)
			shot("5_dusk", 130, 90, -5, 12700)
			shot("6_night", 130, 90, -30, 18000)
			shot("7_high", 10_000, 90, 0, 10500)
			shot("8_edge", 30_000, 90, 0, 10500)
			check(computeOnClient { net.kernelpanicsoft.astronautics.client.space.SurfaceSky.ready(it.level!!) }) { "the surface's sky isn't drawn" }
		}
	}

	/** Short grass, tall grass, fern and leaves, seen by the player and then left behind, as the far terrain has them (VoxelLod): in screenshots, near and further off. */
	@ClientGameTest
	fun ClientGameTestContext.plantsFarOff() {
		if (!ClientTestInput.selected("plantsFarOff")) return
		withTestWorld(seed = "4034789863617334394", ponderflat = false, sceneView = true) {
			waitTicks(60)
			command("gamemode spectator @a")
			command("gamerule doWeatherCycle false")
			command("weather clear")
			runOnClient { it.options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF); it.options.framerateLimit().set(30); it.options.renderDistance().set(4) }
			val at = computeOnClient { it.player!!.blockPosition() }
			command("execute positioned ${at.x} 80 ${at.z} run time set 6000")
			command("tp @p ${at.x} 206 ${at.z} 90 20")
			waitTicks(200)
			// (Four strips running west: short grass, tall grass, fern, and trees' leaves.)
			val x0 = at.x - 24; val x1 = at.x + 24; val z = at.z
			command("fill $x0 199 ${z - 20} $x1 200 ${z + 20} minecraft:grass_block")
			command("fill $x0 201 ${z - 20} $x1 201 ${z - 11} minecraft:short_grass")
			command("fill $x0 201 ${z - 9} $x1 201 $z minecraft:tall_grass[half=lower]")
			command("fill $x0 202 ${z - 9} $x1 202 $z minecraft:tall_grass[half=upper]")
			command("fill $x0 201 ${z + 2} $x1 201 ${z + 9} minecraft:fern")
			command("fill $x0 201 ${z + 12} $x1 205 ${z + 18} minecraft:oak_leaves[persistent=true]")
			// (The far terrain round here made meanwhile: some of a minute.)
			waitTicks(1200)
			takeScreenshot("sky_0_here")
			// (Out of sight of the chunks, so they're the far terrain's; looked at close.)
			for ((name, far, fov) in listOf(Triple("1_level0", 150, 30), Triple("2_level1", 420, 30), Triple("3_level2", 900, 30))) {
				runOnClient { it.options.fov().set(fov) }
				command("tp @p ${at.x + far} ${206 + far / 6} $z 90 ${Math.toDegrees(Math.atan2(far / 6.0 + 6, far.toDouble())).toInt()}")
				waitTicks(500)
				takeScreenshot("sky_$name")
				// (Near: again later, whether any of it goes or is still to come.)
				if (far == 150) for (i in 1..2) {
					waitTicks(300)
					takeScreenshot("sky_${name}_later$i")
					for (x in listOf(x0 + 4, x1 - 20, x1 - 4)) net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Plants: over {}: {}", x,
						computeOnClient { net.kernelpanicsoft.astronautics.client.space.VoxelLod.describe(it.level!!, x, 200, z) })
				}
			}
		}
	}

	/** A planet's clouds (Clouds) from under, among and over them, fair, in rain and in a storm, in screenshots; all of them made for where the camera is. */
	@ClientGameTest
	fun ClientGameTestContext.clouds() {
		if (!ClientTestInput.selected("clouds")) return
		withTestWorld(seed = "4034789863617334394", ponderflat = false, sceneView = true) {
			waitTicks(60)
			command("gamemode spectator @a")
			command("gamerule doWeatherCycle false")
			runOnClient { it.options.cloudStatus().set(net.minecraft.client.CloudStatus.FANCY); it.options.framerateLimit().set(30); net.kernelpanicsoft.astronautics.client.space.Clouds.measured = true }
			val at = computeOnClient { it.player!!.blockPosition() }
			fun shot(name: String, weather: String, y: Int, yaw: Int, pitch: Int, time: Int) {
				command("weather $weather")
				command("execute positioned ${at.x} 80 ${at.z} run time set $time")
				command("tp @p ${at.x} $y ${at.z} $yaw $pitch")
				waitTicks(110)
				settle()
				takeScreenshot("sky_$name")
				net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Clouds: {}: {} ms far and near, {} frames a second", name, computeOnClient { net.kernelpanicsoft.astronautics.client.space.Clouds.cost.joinToString { c -> "%.1f".format(c) } }, computeOnClient { it.fps })
				check(computeOnClient { net.kernelpanicsoft.astronautics.client.space.Clouds.drawn(it.level!!) }) { "$name: no clouds drawn" }
			}
			waitTicks(200)
			shot("a_noon", "clear", 130, 90, -12, 6000)
			shot("b_up", "clear", 130, 90, -60, 6000)
			shot("c_sunset", "clear", 130, 90, -8, 12000)
			shot("d_among", "clear", 200, 90, 0, 8000)
			shot("e_over", "clear", 420, 90, 25, 8000)
			shot("f_rain", "rain", 130, 90, -8, 6000)
			shot("g_storm_over", "thunder", 2500, 90, 25, 8000)
			shot("h_high", "clear", 12_000, 90, 30, 8000)
		}
	}

	/** A place where it rains and one where it doesn't at the same time, over one planet (Weather): the client's rain the server's at each, and what it looks like. */
	@ClientGameTest
	fun ClientGameTestContext.rainsByPlace() {
		if (!ClientTestInput.selected("rainsByPlace")) return
		withTestWorld(seed = "4034789863617334394", ponderflat = false, sceneView = true) {
			waitTicks(60)
			command("gamemode spectator @a")
			val problems = ArrayList<String>()
			for (wet in listOf(true, false)) {
				// (Looked for from the start outward: a place that rains, by day, or where it's clear and will be a while.)
				var place = BlockPos.ZERO
				onServer { server ->
					val level = server.overworld()
					val from = level.sharedSpawnPos
					val t = net.kernelpanicsoft.astronautics.space.SpaceClock.now(server)
					val random = java.util.Random(5)
					place = (1..20_000).asSequence().map { n -> BlockPos(from.x + ((random.nextDouble() - 0.5) * n * 60).toInt(), 0, from.z + ((random.nextDouble() - 0.5) * n * 60).toInt()) }.first { p ->
						val now = listOf(0.0, 120.0).map { net.kernelpanicsoft.astronautics.space.Weather.at(level, p.x.toDouble(), p.z.toDouble(), t + it)!!.rain }
						val biome = level.chunkSource.generator.biomeSource.getNoiseBiome(p.x shr 2, 20, p.z shr 2, level.chunkSource.randomState().sampler()).value()
						if (wet) now.min() > 0.95 && biome.hasPrecipitation() && biome.baseTemperature > 0.3f else now.max() == 0.0
					}
					server.playerList.players.forEach { it.teleportTo(level, place.x + 0.5, 110.0, place.z + 0.5, setOf(), 0f, 10f) }
				}
				waitTicks(400)
				var there = 0f
				onServer { there = net.kernelpanicsoft.astronautics.space.Weather.now(it.overworld(), place.x + 0.5, place.z + 0.5)!!.rain.toFloat() }
				val seen = computeOnClient { it.level!!.getRainLevel(1f) }
				net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Rain by place: at {} (rain {}) the server has {}, the client {}", place, wet, there, seen)
				takeScreenshot(if (wet) "sky_weather_rain" else "sky_weather_clear")
				if (kotlin.math.abs(there - seen) > 0.02f || (seen > 0.2f) != wet) problems += "at $place ($wet) the client's rain is $seen, the server's $there"
			}
			check(problems.isEmpty()) { problems.joinToString("; ") }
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
