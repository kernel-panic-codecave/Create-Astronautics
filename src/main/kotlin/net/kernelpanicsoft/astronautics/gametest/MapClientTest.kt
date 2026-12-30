package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.map.MapClient
import net.kernelpanicsoft.astronautics.client.map.MapOptionsScreen
import net.kernelpanicsoft.astronautics.client.map.MapScreen
import net.kernelpanicsoft.astronautics.client.map.MapSpot
import net.kernelpanicsoft.astronautics.client.map.MapSurvey
import net.kernelpanicsoft.astronautics.client.map.Minimap
import net.kernelpanicsoft.astronautics.client.map.Navball
import net.kernelpanicsoft.astronautics.client.map.Waypoint
import net.kernelpanicsoft.astronautics.client.map.WaypointScreen
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig.MinimapShape
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.land.Land
import net.kernelpanicsoft.astronautics.physics.toDegrees
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.world.PlanetLand
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.server.MinecraftServer
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.client.tutorial.TutorialSteps
import net.neoforged.fml.ModList
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.random.Random

/**
 * The ground's map (client/map): what's loaded round the player is mapped as it is, what's built shows, ground that isn't loaded any more
 * is still there, and all of it again after the world's left and come back to; with pictures of the screen and the minimap.
 */
@Suppress("unused")
class MapClientTest {
	/** Somewhere worth a map: hills with rivers or a lake between them, neither hot nor cold, all along the walk from there. */
	private fun start(server: MinecraftServer): Pair<Int, Int> {
		val level = server.overworld()
		val land = PlanetSurfaces.land(level.chunkSource.randomState()) ?: error("no realistic land")
		val random = Random(3)
		// (The best of what's tried: something like a seventh of it water, some 90 blocks from low to high, half of it woods.)
		return generateSequence { random.nextInt(2_400_000) - 1_200_000 to random.nextInt(1_600_000) - 800_000 }.take(20_000).filter { (x, z) -> land.column(x, z).height in 66.0..120.0 }.take(500).minBy { (x, z) ->
			val all = (-3..10).flatMap { i -> (-4..7).map { j -> land.column(x + 110 * i, z + 110 * j) } }
			val wet = all.count { it.water != Land.NONE || it.height < 62 } / all.size.toDouble()
			val high = all.maxOf { it.height } - all.minOf { it.height }
			val woods = (0..8).count { i -> level.getUncachedNoiseBiome(x + 110 * i shr 2, 20, z + 55 * i shr 2).unwrapKey().get().location().path.let { "forest" in it || "taiga" in it } } / 9.0
			6 * abs(wet - 0.15) + abs(high - 90) / 90 + 2 * abs(woods - 0.5)
		}
	}

	/** What the map has at ([x], [z]). */
	private fun at(x: Int, z: Int): MapSpot? {
		val answer = CompletableFuture<MapSpot?>()
		(MapClient.here ?: error("no map here")).map.ask(x, z) { answer.complete(it) }
		return answer.get(60, TimeUnit.SECONDS)
	}

	/** Waits till every chunk that's come has been read, and the pictures of it are made. */
	private fun ClientGameTestContext.mapped() {
		for (i in 0 until 1200) {
			if (computeOnClient { it.levelRenderer.hasRenderedAllSections() && MapSurvey.waiting == 0 }) break
			waitTick()
		}
		waitTicks(100)
	}

	/** The navball in space: in orbit round Earth, going east, its prograde mark is where the way you go is; and it's on the map too. */
	@ClientGameTest
	fun ClientGameTestContext.navball() {
		if (!ClientTestInput.selected("navball")) return
		val under = if (ModList.get().isLoaded("iris")) "_pack" else ""
		withTestWorld {
			val config = AstronauticsConfig.Client.Map
			val kept = config.minimap
			try {
				command("gamemode spectator @a")
				val earth = computeOnClient { val galaxy = GalaxyWorld.client!!; SystemDimensions.play(galaxy.system(galaxy.home)).bodies.single { it.body?.overworld == true } }
				command("execute as @p at @p run astronautics planet orbit ${earth.path}")
				for (i in 0 until 40) { if (computeOnClient { it.level?.dimension()?.let(LocalFrames::clientFrame) != null }) break; waitTicks(5) }
				runOnClient { it.tutorial.setStep(TutorialSteps.NONE); it.player!!.yRot = 180f; it.player!!.xRot = 10f; config.minimap = true; Minimap.hidden = false }
				waitTicks(80)
				val at = computeOnClient { Navball.attitude() } ?: error("no attitude in space")
				val marks = at.marks.toMap()
				val prograde = marks[Navball.Mark.PROGRADE] ?: error("no prograde: going ${at.velocity}")
				CreateAstronautics.LOGGER.info("Map: columns apart, navball: over {}, {} up, {} a second, prograde {} of the nose, {} of up, {} of east", at.body?.name, at.altitude,
					at.velocity!!.length(), prograde.dot(at.forward), prograde.dot(at.sky), prograde.dot(at.east))
				check(at.body?.name == earth.name) { "it's over ${at.body?.name}" }
				check(abs(prograde.dot(at.sky)) < 0.02) { "on a round orbit, prograde's ${prograde.dot(at.sky)} up" }
				check(prograde.dot(at.east) > 0.7) { "an orbit going east, prograde's ${prograde.dot(at.east)} east" }
				check(abs(marks[Navball.Mark.NORMAL]!!.dot(at.sky)) < 0.02 && marks[Navball.Mark.RADIAL_OUT]!!.dot(at.sky) > 0.99) { "its marks aren't at right angles" }
				takeScreenshot("map_navball$under")
				// (Looking along the way it goes.)
				runOnClient { mc -> mc.player!!.let { it.yRot = toDegrees(atan2(-prograde.x, prograde.z)).toFloat(); it.xRot = -toDegrees(asin(prograde.y)).toFloat() } }
				waitTicks(20)
				val along = computeOnClient { Navball.attitude()!!.let { now -> now.marks.toMap()[Navball.Mark.PROGRADE]!!.dot(now.forward) } }
				check(along > 0.98) { "looking prograde, its mark's $along of the nose" }
				takeScreenshot("map_navball_prograde$under")
				runOnClient { it.setScreen(MapScreen(null)) }
				// (Its stars are found off the game's thread.)
				for (i in 0 until 60) { if (computeOnClient { (it.screen as MapScreen).galaxy!!.shownIds.isNotEmpty() }) break; waitTicks(20) }
				check(computeOnClient { (it.screen as MapScreen).galaxy!!.shownIds.isNotEmpty() }) { "no stars on the map from space" }
				waitTicks(20)
				takeScreenshot("map_navball_screen$under")
			} finally {
				runOnClient { it.setScreen(null); config.minimap = kept; Minimap.hidden = true }
			}
		}
	}

	@ClientGameTest
	fun ClientGameTestContext.groundMap() {
		if (!ClientTestInput.selected("groundMap")) return
		// (Under a shader pack, only the pictures it could change.)
		val pack = ModList.get().isLoaded("iris")
		val under = if (pack) "_pack" else ""
		withTestWorld(seed = "20", preset = PlanetLand.PRESET) {
			val config = AstronauticsConfig.Client.Map
			// (The player's own settings, put back after.)
			val kept = listOf(config.minimap, config.minimapTurns, config.grid)
			val shape = config.minimapShape; val scale = config.scale
			val distance = computeOnClient { it.options.renderDistance().get() }
			try {
				command("gamemode spectator @a")
				command("time set noon")
				runOnClient { it.tutorial.setStep(TutorialSteps.NONE); it.options.renderDistance().set(10) }
				var from = 0 to 0
				onServer { from = start(it) }
				CreateAstronautics.LOGGER.info("Map: columns from {}", from)
				command("tp @a ${from.first} 200 ${from.second} 30 35")
				waitTicks(100)
				if (pack) { PackSeen.reload(); waitTicks(60); check(computeOnClient { PackSeen.inUse() }) { "no shader pack in use" } }
				mapped()
				val (px, pz) = computeOnClient { it.player!!.blockX to it.player!!.blockZ }

				// (The map against the world, column by column.)
				var right = 0; var wrong = 0
				for (dx in -60..60 step 7) for (dz in -60..60 step 7) {
					val x = px + dx; val z = pz + dz
					val spot = at(x, z)
					val top = computeOnClient { it.level!!.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1 }
					if (spot != null && top - spot.height in 0..3) right++ else wrong++
				}
				CreateAstronautics.LOGGER.info("Map: {} columns as the world has them, {} not", right, wrong)
				check(wrong <= right / 50) { "the map's not the world's: $right columns right, $wrong wrong" }

				// (What's built shows.)
				command("fill ${px + 3} 200 ${pz + 3} ${px + 6} 200 ${pz + 6} gold_block")
				waitTicks(60)
				check(at(px + 4, pz + 4)?.block?.`is`(Blocks.GOLD_BLOCK) == true) { "what's built isn't on the map: ${at(px + 4, pz + 4)?.block}" }

				runOnClient {
					val here = MapClient.here!!
					here.waypoints.add(Waypoint("Camp", px + 40, 90, pz - 50, 0x28BE5A))
					here.waypoints.add(Waypoint("Far Hill", px - 350, 140, pz + 600, 0xE23A2E))
					Minimap.hidden = false
					config.minimap = true; config.minimapTurns = false; config.minimapShape = MinimapShape.SQUARE; config.scale = AstronauticsConfig.MapScale.AUTO
				}
				waitTicks(40)
				takeScreenshot("map_minimap_square$under")
				// (What it costs: frames a second with it and without, each over a few seconds.)
				val rates = listOf(true, false, true, false).map { on ->
					runOnClient { config.minimap = on }
					waitTicks(60)
					on to (0 until 4).map { waitTicks(20); computeOnClient { mc -> mc.fps } }.average()
				}
				CreateAstronautics.LOGGER.info("Map: columns apart, frames a second with the minimap and without: {}", rates)
				runOnClient { config.minimap = true }
				runOnClient { config.minimapTurns = true; config.minimapShape = MinimapShape.ROUND }
				waitTicks(20)
				takeScreenshot("map_minimap_round$under")
				// (Whatever the interface's scale, the minimap and the map are as big as they were; its buttons aren't.)
				val gui = computeOnClient { it.options.guiScale().get() }
				for (size in if (pack) emptyList() else listOf(2, 3)) {
					runOnClient { it.options.guiScale().set(size); it.resizeDisplay() }
					waitTicks(20)
					takeScreenshot("map_minimap_gui$size")
					runOnClient { it.setScreen(MapScreen(MapClient.here!!)) }
					waitTicks(40)
					takeScreenshot("map_screen_gui$size")
					runOnClient { it.setScreen(null) }
				}
				runOnClient { it.options.guiScale().set(gui); it.resizeDisplay() }
				waitTicks(20)
				if (pack) {
					runOnClient { it.setScreen(MapScreen(MapClient.here!!)) }
					waitTicks(40)
					takeScreenshot("map_screen$under")
					return@withTestWorld
				}

				// (A walk, so there's ground on the map that isn't loaded.)
				for (n in 1..7) {
					command("execute as @a at @s run tp @s ~128 ~ ~64")
					mapped()
				}
				val before = at(px, pz) ?: error("where it began isn't on the map")
				runOnClient { it.setScreen(MapScreen(MapClient.here!!)) }
				waitTicks(40)
				takeScreenshot("map_screen")
				// (Its list of waypoints, from the button at the bottom; and dragged.)
				runOnClient { mc -> mc.screen!!.let { it.mouseClicked(it.width / 2.0, it.height - 18.0, 0); it.mouseReleased(it.width / 2.0, it.height - 18.0, 0) } }
				runOnClient { mc -> mc.screen!!.let { it.mouseClicked(300.0, 130.0, 0); it.mouseDragged(360.0, 160.0, 0, 60.0, 30.0); it.mouseReleased(360.0, 160.0, 0) } }
				waitTicks(20)
				takeScreenshot("map_screen_list")
				for ((name, blocks) in listOf("close" to 0.25, "near" to 1.0, "wide" to 4.0, "far" to 32.0)) {
					runOnClient { (it.screen as MapScreen).look(px + 450.0, pz + 225.0, blocks) }
					waitTicks(60)
					takeScreenshot("map_screen_$name")
				}
				runOnClient { config.grid = true; (it.screen as MapScreen).look(px.toDouble(), pz.toDouble(), 0.5) }
				waitTicks(40)
				takeScreenshot("map_screen_grid")
				// (Lines of latitude and longitude from as far out as the ground goes.)
				runOnClient { config.grid = false; (it.screen as MapScreen).look(px.toDouble(), pz.toDouble(), 1000.0) }
				waitTicks(40)
				takeScreenshot("map_screen_farthest")
				runOnClient { (it.screen as MapScreen).look(px.toDouble(), pz.toDouble(), 0.5) }
				// (Scrolled out past the ground, the galaxy; and in on where you are, the ground again.)
				val out = { by: Double -> runOnClient { mc -> repeat(40) { mc.screen!!.mouseScrolled(100.0, 100.0, 0.0, by) } } }
				out(-1.0)
				waitTicks(60)
				check(computeOnClient { (it.screen as MapScreen).galaxy != null }) { "scrolled out, it's not the galaxy" }
				waitTicks(100)
				takeScreenshot("map_screen_galaxy")
				out(1.0)
				waitTicks(40)
				check(computeOnClient { (it.screen as MapScreen).galaxy == null }) { "scrolled back in, it's not the ground" }
				// (By its dial: up to the galaxy, and back down to the ground, close up.)
				runOnClient { (it.screen as MapScreen).raise(1.0) }
				waitTicks(40)
				check(computeOnClient { (it.screen as MapScreen).galaxy != null }) { "raised all the way, it's not the galaxy" }
				takeScreenshot("map_screen_dial")
				runOnClient { (it.screen as MapScreen).raise(0.15) }
				waitTicks(40)
				check(computeOnClient { (it.screen as MapScreen).galaxy == null }) { "lowered, it's not the ground" }
				runOnClient { config.grid = false; it.setScreen(MapOptionsScreen(it.screen as MapScreen)) }
				waitTicks(20)
				takeScreenshot("map_options")
				runOnClient { mc -> mc.setScreen(WaypointScreen(MapScreen(MapClient.here!!), MapClient.here!!.waypoints, null, Waypoint("Lookout", px, 90, pz))) }
				waitTicks(20)
				takeScreenshot("map_waypoint")
				runOnClient { it.setScreen(null) }

				// (Left and come back to: the map as it was, from its files.)
				val folder = computeOnClient { MapClient.here!!.map.dir }
				reopen()
				check(Files.isDirectory(folder.resolve("0")) && Files.isDirectory(folder.resolve("10"))) { "nothing of the map kept in $folder" }
				runOnClient { ClientTestInput.lock(it) }
				for (i in 0 until 200) { if (computeOnClient { MapClient.here != null }) break; waitTick() }
				val after = at(px, pz) ?: error("the map's forgotten where it began")
				check(after.height == before.height && after.block == before.block && after.biome == before.biome) { "the map's changed: $before, $after" }
				check(computeOnClient { MapClient.here!!.waypoints.all.map { it.name } } == listOf("Camp", "Far Hill")) { "waypoints not kept" }

				// (Another world's another map: the Nether's, under its roof.)
				command("execute in minecraft:the_nether run tp @a 40 60 40 30 20")
				waitTicks(100)
				for (i in 0 until 200) { if (computeOnClient { MapClient.here?.map?.dir != folder && MapClient.here != null }) break; waitTick() }
				mapped()
				runOnClient { it.setScreen(MapScreen(MapClient.here!!)) }
				waitTicks(40)
				takeScreenshot("map_screen_nether")
			} finally {
				runOnClient {
					it.setScreen(null)
					config.minimap = kept[0]; config.minimapTurns = kept[1]; config.grid = kept[2]; config.minimapShape = shape; config.scale = scale
					Minimap.hidden = true
					it.options.renderDistance().set(distance)
				}
			}
		}
	}
}
