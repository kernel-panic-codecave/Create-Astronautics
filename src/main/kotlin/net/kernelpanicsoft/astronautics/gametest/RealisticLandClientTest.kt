package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.space.VoxelLod
import net.kernelpanicsoft.astronautics.physics.land.Land
import net.kernelpanicsoft.astronautics.world.PlanetLand
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.kernelpanicsoft.astronautics.world.PlanetNoise
import net.minecraft.client.CloudStatus
import net.minecraft.world.level.levelgen.DensityFunction
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The Realistic world type seen: a world of it made as from the world screen, shot by its rivers and over its ranges. */
@Suppress("unused")
class RealisticLandClientTest {
	/** What's looked for: a place [fits] says is one, seen from [up] blocks over its river or ground, looking [down] degrees; where the ground's roughly as high as [high], and its climate as warm as [warm]. */
	private class View(val name: String, val up: Int, val down: Int, val high: IntRange, val warm: ClosedFloatingPointRange<Double>, val fits: (PlanetLand, Int, Int) -> Boolean)

	private companion object {
		fun round(land: PlanetLand, x: Int, z: Int, far: Int): List<PlanetLand.Column> = (0 until 8).map { land.column(x + (far * cos(it * PI / 4)).toInt(), z + (far * sin(it * PI / 4)).toInt()) }

		val VIEWS = listOf(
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
		)
	}

	@ClientGameTest
	fun ClientGameTestContext.realisticLand() {
		if (!ClientTestInput.selected("realisticLand")) return
		withTestWorld(seed = "20", ponderflat = false, sceneView = true, preset = PlanetLand.PRESET) {
			command("gamemode spectator @a")
			command("time set noon")
			runOnClient { it.options.cloudStatus().set(CloudStatus.OFF); it.options.renderDistance().set(12) }
			for (view in VIEWS) {
				var at: IntArray? = null
				onServer { server ->
					val land = PlanetSurfaces.land(server.overworld().chunkSource.randomState()) ?: error("no realistic land")
					val shape = PlanetSurfaces.shape(server.overworld().dimension())!!
					val raw = server.overworld().chunkSource.randomState().sampler().temperature()
					fun warm(x: Int, z: Int) = PlanetNoise.temperature(shape, raw.compute(DensityFunction.SinglePointContext(x, 0, z)), x, z)
					val random = Random(view.name.hashCode().toLong())
					// (Somewhere roughly right, then all about it: ground worked out near ground that is costs far less.)
					var x0 = 0; var z0 = 0
					for (tried in 0 until 60_000) {
						if (tried % 600 == 0) {
							// (Its climate told first, which costs least; none so warm and so high in a while, and any climate will do.)
							var looked = 0
							do { x0 = random.nextInt(2_400_000) - 1_200_000; z0 = random.nextInt(1_600_000) - 800_000 }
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
				var waited = 0; var still = 0
				while (waited < 700 && still < 3) {
					waitTicks(20); waited += 20
					val ready = computeOnClient { mc ->
						val p = mc.player!!.blockPosition()
						VoxelLod.progress(mc.level!!).second == 0 && mc.levelRenderer.hasRenderedAllSections() && (view.up > 300 || (-10..10).all { dx -> (-10..10).all { dz -> mc.level!!.hasChunk((p.x shr 4) + dx, (p.z shr 4) + dz) } })
					}
					still = if (ready) still + 1 else 0
				}
				CreateAstronautics.LOGGER.info("Realistic land: {} {} after {} ticks", view.name, if (still >= 3) "settled" else "still coming", waited)
				takeScreenshot("realistic_${view.name}")
			}
		}
	}
}
