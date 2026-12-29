package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.space.VoxelLod
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass
import net.kernelpanicsoft.astronautics.physics.land.Land
import net.kernelpanicsoft.astronautics.world.PlanetLand
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.kernelpanicsoft.astronautics.world.PlanetNoise
import net.kernelpanicsoft.astronautics.world.PlanetStyles
import net.minecraft.client.CloudStatus
import net.minecraft.world.level.levelgen.DensityFunction
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The Realistic world type seen: a world of it made as from the world screen, shot by its rivers and over its ranges. */
@Suppress("unused")
class RealisticLandClientTest {
	/** What's looked for: a place [fits] says is one, seen from [up] blocks over its river or ground, looking [down] degrees; where the ground's roughly as high as [high], and its climate as warm as [warm]; [pole]: toward one, where it's cold; or a [volcano], seen from its foot. */
	private class View(val name: String, val up: Int, val down: Int, val high: IntRange, val warm: ClosedFloatingPointRange<Double>, val pole: Boolean = false, val volcano: ((Land.Volcano) -> Boolean)? = null, val spring: ((Land.Pool) -> Boolean)? = null, val fits: (PlanetLand, Int, Int) -> Boolean = { _, _, _ -> true })

	private companion object {
		fun round(land: PlanetLand, x: Int, z: Int, far: Int): List<PlanetLand.Column> = (0 until 8).map { land.column(x + (far * cos(it * PI / 4)).toInt(), z + (far * sin(it * PI / 4)).toInt()) }

		private fun volcano(name: String, up: Int, down: Int, which: (Land.Volcano) -> Boolean) = View("volcano_$name", up, down, 0..320, -1.0..1.0, volcano = which)

		/** Whether there's a cliff over ([x], [z]) and open ground before it. */
		fun cliff(land: PlanetLand, x: Int, z: Int): Boolean = land.column(x, z).height.let { h -> round(land, x, z, 80).count { it.height > h + 40 } >= 2 && round(land, x, z, 50).count { it.height < h + 8 } >= 3 }

		val VIEWS = listOf(
			View("cliff_desert", 28, 2, 66..160, 0.6..1.0, fits = ::cliff),
			View("cliff_tropical", 28, 2, 66..160, 0.25..0.5) { land, x, z -> land.bed(x, z).wet > 0.8 && cliff(land, x, z) },
			View("cliff_temperate", 28, 2, 66..160, -0.1..0.15, fits = ::cliff),
			View("cliff_snowy", 28, 2, 66..160, -0.9..-0.5, pole = true, fits = ::cliff),
			View("table_cliffs", 26, 2, 66..150, -0.2..0.6) { land, x, z -> land.column(x, z).let { c -> c.table > 0.5 && round(land, x, z, 80).count { it.height > c.height + 28 } >= 2 && round(land, x, z, 50).count { it.height < c.height + 8 } >= 3 } },
			View("range_cliffs", 45, 4, 110..180, -0.2..0.2) { land, x, z -> land.column(x, z).let { c -> c.range > 0.7 && round(land, x, z, 90).count { it.height > c.height + 60 } >= 2 && round(land, x, z, 60).count { it.height < c.height + 10 } >= 3 } },
			View("mountain_lake", 55, 16, 80..160, -0.4..0.1) { land, x, z -> land.column(x, z).let { c -> c.lake && c.water > 72 && !land.column(x + 24, z).lake && round(land, x, z, 260).count { it.height > c.water + 60 } >= 3 } },
			View("lowland_lake", 70, 18, 60..90, -0.1..0.4) { land, x, z -> land.column(x, z).lake && !land.column(x + 24, z).lake && round(land, x, z, 220).count { it.lake } >= 3 },
			View("lake_from_high", 700, 45, 60..200, -0.4..0.3) { land, x, z -> land.column(x, z).lake && round(land, x, z, 150).count { it.lake } >= 5 },
			View("range", 90, 14, 180..300, -1.0..-0.15) { land, x, z -> land.column(x, z).height > 215 },
			View("from_high", 1400, 40, 140..300, -0.4..0.1) { land, x, z -> land.column(x, z).water > 80 && round(land, x, z, 800).count { it.height > 170 } >= 3 },
			View("mountain_river", 30, 8, 130..300, -0.4..0.1) { land, x, z -> land.column(x, z).let { c -> c.water > 72 && round(land, x, z, 220).count { it.height > c.water + 70 } >= 4 } },
			View("great_river", 45, 14, 66..110, 0.0..0.4) { land, x, z -> land.column(x, z).water > 64 && round(land, x, z, 14).all { it.water != Land.NONE } },
			View("hills", 40, 10, 85..130, -0.1..0.3) { land, x, z -> land.column(x, z).let { c -> c.water > 66 && round(land, x, z, 150).let { r -> r.count { it.height > c.water + 25 } >= 4 && r.none { it.height > c.water + 60 } } } },
			View("coast", 60, 14, 50..66, 0.0..0.4) { land, x, z -> land.column(x, z).height < 62 && round(land, x, z, 120).count { it.height > 66 } in 3..5 },
			View("hot_springs", 22, 32, 0..320, -1.0..1.0, spring = { !it.sour && it.wide > 17 }),
			View("acid_springs", 22, 32, 0..320, -1.0..1.0, spring = { it.sour && it.wide > 15 }),
			View("sulfur_lake", 230, 42, 0..320, -1.0..1.0, volcano = { it.sour && it.high > 110 }),
			View("dunes", 30, 6, 64..220, 0.6..1.0) { land, x, z -> land.column(x, z).sand > 14 && round(land, x, z, 120).all { it.sand > 1 } },
			View("dunes_from_high", 220, 25, 64..220, 0.6..1.0) { land, x, z -> land.column(x, z).sand > 14 && round(land, x, z, 300).count { it.sand > 1 } in 5..7 },
			View("glacier", 45, 8, 100..260, -0.8..-0.2) { land, x, z -> land.column(x, z).let { c -> c.ice != null && c.range > 0.7 && c.height - c.ground > 20 && round(land, x, z, 260).count { it.ice == null && it.height > c.height + 40 } >= 4 } },
			View("glacier_from_high", 900, 40, 100..260, -0.8..-0.2) { land, x, z -> land.column(x, z).let { c -> c.ice != null && c.range > 0.7 && c.height - c.ground > 20 && round(land, x, z, 500).count { it.ice == null } in 3..6 } },
			View("glacier_snout", 30, 8, 90..200, -0.6..0.1) { land, x, z -> land.column(x, z).water > 72 && round(land, x, z, 90).any { it.ice != null && it.height > land.column(x, z).height + 12 } },
			View("ice_sheet", 40, 6, 90..240, -1.0..-0.5, pole = true) { land, x, z -> land.column(x, z).let { c -> c.ice != null && c.height - c.ground > 45 && round(land, x, z, 300).count { it.ice == null && it.height > c.height + 15 } in 1..4 } },
			View("ice_shelf", 22, 2, 0..64, -1.0..-0.5, pole = true) { land, x, z -> land.column(x, z).let { c -> c.ice == null && c.height < 58 && round(land, x, z, 110).count { it.ice != null && it.height > 70 } in 3..5 } },
			View("icebergs", 60, 14, 0..64, -1.0..-0.3, pole = true) { land, x, z -> land.column(x, z).let { c -> c.ice == null && c.height < 58 && round(land, x, z, 120).count { it.ice != null } in 1..3 && round(land, x, z, 260).count { it.ice != null } in 1..4 } },
			volcano("cone", 40, 0) { it.kind == "cone" && it.active && it.lake == Land.NONE && it.high in 120.0..190.0 },
			volcano("crater", 260, 28) { it.kind == "cone" && it.active && it.high in 120.0..190.0 },
			volcano("caldera", 280, 24) { it.kind == "caldera" && it.lake > 80.0 && it.high < 235.0 },
			volcano("island", 170, 10) { it.kind == "shield" && it.active && it.high > 160.0 },
			volcano("reef", 160, 30) { it.kind == "reef" && it.old < 0.84 },
			volcano("chain", 1900, 35) { it.kind == "shield" && it.active && it.old < 0.1 && it.high > 160.0 },
		)
	}

	@ClientGameTest
	fun ClientGameTestContext.realisticLand() {
		if (!ClientTestInput.selected("realisticLand")) return
		withTestWorld(seed = "20", ponderflat = false, sceneView = true, preset = PlanetLand.PRESET) {
			command("gamemode spectator @a")
			command("time set noon")
			runOnClient { it.options.cloudStatus().set(CloudStatus.OFF); it.options.renderDistance().set(12) }
			// (Only some: `-Dastronautics.views=cliff_desert,range`.)
			for (view in VIEWS.filter { view -> System.getProperty("astronautics.views")?.let { view.name in it.split(',') } != false }) {
				var at: IntArray? = null
				onServer { server ->
					val land = PlanetSurfaces.land(server.overworld().chunkSource.randomState()) ?: error("no realistic land")
					val shape = PlanetSurfaces.shape(server.overworld().dimension())!!
					val raw = server.overworld().chunkSource.randomState().sampler().temperature()
					fun warm(x: Int, z: Int) = PlanetNoise.temperature(shape, raw.compute(DensityFunction.SinglePointContext(x, 0, z)), x, z)
					val random = Random(view.name.hashCode().toLong())
					// (Somewhere roughly right, then all about it: ground worked out near ground that is costs far less.)
					var x0 = 0; var z0 = 0
					view.volcano?.let { which ->
						val found = generateSequence { land.volcanoes(random.nextInt(2_400_000) - 1_200_000, random.nextInt(1_600_000) - 800_000) }.take(60_000).flatten().firstOrNull(which) ?: return@let
						// (From past its foot; over it if it's its crater that's looked into.)
						val away = if (view.up in 200..1000) 0.45 * found.wide + 60 else 1.05 * found.wide + 60
						val a = random.nextDouble() * 2 * PI
						val x = (found.x + sin(a) * away).toInt(); val z = (found.z - cos(a) * away).toInt()
						at = intArrayOf(x, if (view.up in 200..1000) round(land, found.x.toInt(), found.z.toInt(), (0.3 * found.wide).toInt()).maxOf { it.height }.toInt() + (0.3 * away).toInt() + 40 else maxOf(63, land.column(x, z).height.toInt()) + view.up, z, Math.toDegrees(a).toInt())
						CreateAstronautics.LOGGER.info("Realistic land: {} at {}, {}: {} high, {} wide, {} old, lake {}", view.name, found.x, found.z, found.high, found.wide, found.old, found.lake)
					}
					view.spring?.let { which ->
						val found = generateSequence { land.springs(random.nextInt(2_400_000) - 1_200_000, random.nextInt(1_600_000) - 800_000) }.take(60_000).flatten().firstOrNull(which) ?: return@let
						// (From whichever side's lowest.)
						val away = found.wide + 26
						val a = (0 until 24).map { it * PI / 12 }.minBy { land.column((found.x + sin(it) * away).toInt(), (found.z - cos(it) * away).toInt()).height }
						at = intArrayOf((found.x + sin(a) * away).toInt(), found.level.toInt() + view.up, (found.z - cos(a) * away).toInt(), Math.toDegrees(a).toInt())
						CreateAstronautics.LOGGER.info("Realistic land: {} at {}, {}: {} high, {} wide", view.name, found.x, found.z, found.level, found.wide)
					}
					for (tried in 0 until if (view.volcano != null || view.spring != null) 0 else 60_000) {
						if (tried % 600 == 0) {
							// (Its climate told first, which costs least; none so warm and so high in a while, and any climate will do.)
							var looked = 0
							do { x0 = random.nextInt(2_400_000) - 1_200_000; z0 = random.nextInt(1_600_000) - 800_000; if (view.pole) z0 = z0 / 4 - 1_600_000 }
							while (looked++ < 3000 && (looked < 2000 && warm(x0, z0) !in view.warm || land.column(x0, z0).height.toInt() !in view.high))
						}
						val x = x0 + random.nextInt(4000) - 2000; val z = z0 + random.nextInt(4000) - 2000
						if (!view.fits(land, x, z)) continue
						// (Along the river, the way most of it goes; else to the highest ground.)
						val turn = (0 until 36).maxBy { t ->
							val a = t * PI / 18
							val seen = (1..12).map { land.column(x - (sin(a) * 14 * it).toInt(), z + (cos(a) * 14 * it).toInt()) }
							if (land.column(x, z).water != Land.NONE) seen.count { it.water != Land.NONE }.toDouble() else seen.maxOf { it.height }
						}
						val column = land.column(x, z)
						at = intArrayOf(x, maxOf(column.height, column.water, 63.0).toInt() + view.up, z, turn * 10)
						CreateAstronautics.LOGGER.info("Realistic land: {} at {}, {} after {} tries: ground {}, river {}", view.name, x, z, tried, column.height, column.water)
						break
					}
				}
				val (x, y, z, yaw) = at ?: run { CreateAstronautics.LOGGER.warn("Realistic land: no {}", view.name); continue }
				command("execute in minecraft:overworld run tp @p $x.5 $y $z.5 $yaw ${view.down}")
				var waited = 0; var still = 0; var quiet = 0; var last = Triple(0, 0, 0)
				// (High up there's more to come.)
				while ((if (view.up > 80) 5000 else 2000) > waited && still < 3) {
					waitTicks(20); waited += 20
					val ready = computeOnClient { mc ->
						val p = mc.player!!.blockPosition()
						VoxelLod.progress(mc.level!!).second == 0 && mc.levelRenderer.hasRenderedAllSections() && (view.up > 300 || (-10..10).all { dx -> (-10..10).all { dz -> mc.level!!.hasChunk((p.x shr 4) + dx, (p.z shr 4) + dz) } })
					}
					// (Or nothing more's come of it in a while.)
					val far = computeOnClient { mc -> VoxelLod.progress(mc.level!!) }
					quiet = if (far == last && far.second == 0) quiet + 1 else 0
					last = far
					still = if (ready || quiet >= 15) still + 1 else 0
					if (waited % 400 == 0) CreateAstronautics.LOGGER.info("Realistic land: {} after {}: {}", view.name, waited, computeOnClient { mc -> VoxelLod.toCome(mc.level!!) })
				}
				CreateAstronautics.LOGGER.info("Realistic land: {} {} after {} ticks", view.name, if (still >= 3) "settled" else "still coming", waited)
				takeScreenshot("realistic_${view.name}")
			}
		}
	}

	/** Every kind of planet's rock seen: its steepest ground, of the home system's own where it has one (its sky with it), else Earth's land in its style. */
	@ClientGameTest
	fun ClientGameTestContext.realisticPlanets() {
		if (!ClientTestInput.selected("realisticPlanets")) return
		withTestWorld(seed = "20", ponderflat = false, sceneView = true, preset = PlanetLand.PRESET) {
			command("gamemode spectator @a")
			runOnClient { it.options.cloudStatus().set(CloudStatus.OFF); it.options.renderDistance().set(12) }
			for ((kind, name) in listOf(PlanetClass.K to "Mars", PlanetClass.D to "Moon", PlanetClass.N to "Venus", PlanetClass.P to "Ganymede", PlanetClass.H to null, PlanetClass.L to null, PlanetClass.O to null)
				// (Only some classes': `-Dastronautics.looks=K,D`.)
				.filter { (kind, _) -> System.getProperty("astronautics.looks")?.let { kind.letter in it.split(',') } != false }) {
				var at: IntArray? = null; var key = ""
				onServer { server ->
					val galaxy = GalaxyWorld.of(server)
					val bodies = galaxy.system(galaxy.home).bodies
					val level = if (name != null) PlanetSurfaces.surface(server, galaxy.home.id, bodies.single { it.name == name })!!
						else PlanetSurfaces.level(server, "seen_${kind.letter.lowercase()}", PlanetSurfaces.plan(server, galaxy.home.id, bodies.single { it.overworld })!!.shape,
							PlanetStyles.of(server.registryAccess(), kind)!!, 20L, PlanetSurfaces.generator(server, server.overworld().chunkSource.generator))
					key = level.dimension().location().toString()
					val land = PlanetSurfaces.land(level.chunkSource.randomState()) ?: error("no realistic land on $name")
					val half = PlanetSurfaces.shape(level.dimension())!!.half
					val random = Random(kind.id.hashCode().toLong())
					/** How much the ground rises over a stretch of it, and from where to where. */
					fun steep(x: Int, z: Int, turn: Int): Double {
						val a = turn * PI / 18
						return land.column(x - (sin(a) * 70).toInt(), z + (cos(a) * 70).toInt()).height - land.column(x, z).height
					}
					var best = -1.0
					// (Lit: by where it's day, near its map's middle at noon.)
					repeat(6000) {
						val x = random.nextInt(half) - half / 2; val z = random.nextInt(half / 2) - half / 4
						val turn = random.nextInt(36)
						if (land.column(x, z).height < 66) return@repeat
						val rise = steep(x, z, turn)
						if (rise > best) {
							best = rise
							val a = turn * PI / 18
							val bx = x + (sin(a) * 45).toInt(); val bz = z - (cos(a) * 45).toInt()
							at = intArrayOf(bx, (0..9).maxOf { land.column(bx - (sin(a) * 5 * it).toInt(), bz + (cos(a) * 5 * it).toInt()).height }.toInt() + 16, bz, turn * 10)
						 }
					}
					CreateAstronautics.LOGGER.info("Realistic rock seen: class {} at {}, rising {}", kind.letter, at?.toList(), best)
				}
				val (x, y, z, yaw) = at ?: error("nowhere steep on $name")
				command("execute in $key run tp @p $x.5 $y $z.5 $yaw 4")
				command("execute in $key positioned $x $y $z run time set noon")
				var waited = 0; var still = 0
				while (waited < 700 && still < 3) {
					waitTicks(20); waited += 20
					still = if (computeOnClient { mc -> VoxelLod.progress(mc.level!!).second == 0 && mc.levelRenderer.hasRenderedAllSections() }) still + 1 else 0
				}
				takeScreenshot("rock_${kind.letter.lowercase()}")
			}
		}
	}
}
