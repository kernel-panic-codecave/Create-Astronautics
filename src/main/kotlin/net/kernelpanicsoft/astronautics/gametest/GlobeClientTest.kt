package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.astronautics.client.space.Clouds
import net.kernelpanicsoft.astronautics.client.space.CloudShell
import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.archie.gametest.TestSingleplayerContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.lod.LodGpu
import net.kernelpanicsoft.astronautics.client.space.Globes
import net.kernelpanicsoft.astronautics.client.space.SpaceSky
import net.kernelpanicsoft.astronautics.client.space.SurfaceSky
import net.kernelpanicsoft.astronautics.client.space.VoxelLod
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.physics.toDegrees
import net.kernelpanicsoft.astronautics.physics.toRadians
import net.kernelpanicsoft.astronautics.space.GlobeMaps
import net.kernelpanicsoft.astronautics.space.Grid
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SurfaceCrossing
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.client.CloudStatus
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.ViewportEvent
import net.neoforged.neoforge.common.NeoForge
import org.joml.Matrix4d
import org.joml.Quaterniond
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A star system's globes from inside it (Globes): a spectator put in home's system three radii off a body on its
 * sunward side, facing it (Earth, then Jupiter), and then facing the Sun: each fills a good part of the view
 * (screenshots kept to look at).
 */
@Suppress("unused")
class GlobeClientTest {
	@ClientGameTest
	fun ClientGameTestContext.globesFromNearby() {
		if (!ClientTestInput.selected("globesFromNearby")) return
		withTestWorld(seed = "astronautics", ponderflat = false) {
			command("gamemode spectator @a")
			val galaxy = computeOnClient { GalaxyWorld.client!! }
			val id = galaxy.home.id
			onServer { server -> SystemDimensions.level(server, id) }
			val key = SystemDimensions.key(id).location()
			val play = SystemDimensions.play(galaxy.system(galaxy.home))
			fun body(pick: (PlayBody) -> Boolean) = play.bodies.first(pick)

			/** To three of [target]'s radii off it on its sunward side (where it'll be a second on), facing it (or the Sun). */
			fun visit(target: PlayBody, name: String, faceSun: Boolean = false, radii: Double = 3.0): Double {
				var seconds = 0.0
				onServer { server -> seconds = LocalFrames.now(server) + 1.0 }
				val at = DoubleArray(3).also { play.position(target, seconds, it) }
				val sun = DoubleArray(3).also { play.position(play.stars[0], seconds, it) }
				val toSun = DoubleArray(3) { sun[it] - at[it] }.let { v -> val l = sqrt(v.sumOf { it * it }); DoubleArray(3) { v[it] / l } }
				val eye = DoubleArray(3) { at[it] + toSun[it] * radii * target.radius }
				val look = if (faceSun) toSun else DoubleArray(3) { -toSun[it] }
				val yaw = toDegrees(atan2(-look[0], look[2]))
				val pitch = toDegrees(-asin(look[1].coerceIn(-1.0, 1.0)))
				command("execute in $key run tp @p ${eye[0]} ${eye[1]} ${eye[2]} ${"%.2f".format(yaw)} ${"%.2f".format(pitch)}")
				for (i in 0 until 600) {
					if (computeOnClient { it.level?.dimension()?.location() == key && SpaceSky.ready }) break
					waitTick()
				}
				waitTicks(20)
				val shot = takeScreenshot("globe_$name")
				// (How much of the middle of the view isn't black space: the globe, lit.)
				val filled = fraction(shot) { r, g, b -> r + g + b > 60 }
				CreateAstronautics.LOGGER.info("Globes: {} from {} blocks ({} radii), {} of the view lit", name, radii * target.radius, radii, "%.3f".format(filled))
				return filled
			}

			val home = body { it.body?.overworld == true }
			val mars = body { it.name == "Mars" }
			// (From their own voxels, each from three radii, then nearer.)
			fun settle(name: String): Int {
				var waited = 0
				var still = 0
				while (waited < 6000 && still < 3) {
					waitTicks(20); waited += 20
					still = if (computeOnClient { VoxelLod.progress(name).let { (drawn, coming, tiles) -> drawn > 0 && coming == 0 && tiles > 0 } }) still + 1 else 0
				}
				CreateAstronautics.LOGGER.info("Globes: {} in voxels after {} ticks: {}", name, waited, computeOnClient { VoxelLod.progress(name) })
				return waited
			}
			val shots = ArrayList<Pair<String, Double>>()
			for ((target, level) in listOf(home to "minecraft:overworld", mars to "astronautics:planet/home_${mars.path}")) for ((far, radii) in listOf("" to 3.0, "_close" to 1.6)) {
				val name = "${target.name.lowercase()}_voxels$far"
				visit(target, "${name}_coming", radii = radii)
				check(settle(level) < 6000) { "${target.name}'s globe never settled: ${computeOnClient { VoxelLod.progress(level) }}" }
				shots += name to visit(target, name, radii = radii)
				check(computeOnClient { VoxelLod.lastView?.first } == "globe $level") { "${target.name} not drawn in voxels: ${computeOnClient { VoxelLod.lastView?.first }}" }
			}
			for ((name, lit) in shots) check(lit > 0.05) { "$name fills only $lit of the view" }
			// (Far terrain off: painted, as below.)
			runOnClient { AstronauticsConfig.Client.Render.farTerrain = false }
			// (Earth's map made on the server from its generator: asked for when Earth's first drawn, waited for.)
			visit(home, "earth_before_map")
			var waited = 0
			while (waited < 2400 && computeOnClient { GlobeMaps.received.containsKey(id to home.path) } != true) { waitTick(); waited++ }
			check(waited < 2400) { "Earth's globe map never came" }
			CreateAstronautics.LOGGER.info("Globes: Earth's map came after {} ticks", waited)
			val earth = visit(home, "earth")
			visit(home, "earth_close", radii = 1.6)
			// (Mars: class K, its own surface (PlanetStyles.RUST): its map made from that, dry.)
			visit(mars, "mars_before_map")
			var marsWaited = 0
			while (marsWaited < 2400 && computeOnClient { GlobeMaps.received.containsKey(id to mars.path) } != true) { waitTick(); marsWaited++ }
			check(marsWaited < 2400) { "Mars's globe map never came" }
			val marsLit = visit(mars, "mars")
			check(marsLit > 0.05) { "Mars fills only $marsLit of the view from three radii" }
			val jupiter = visit(body { it.name == "Jupiter" }, "jupiter")
			val sun = visit(body { it.name == "Venus" }, "sun_from_venus", faceSun = true)
			check(earth > 0.05) { "Earth fills only $earth of the view from three radii" }
			check(jupiter > 0.05) { "Jupiter fills only $jupiter of the view from three radii" }
			check(sun > 0.002) { "the Sun shows in only $sun of the view from Venus" }
			runOnClient { AstronauticsConfig.Client.Render.farTerrain = true }
		}
	}

	/** Planets' air from space (SpaceAir), in screenshots: Earth and Mars from the side, half in the dark; Earth's rim from low over it, by day and at its day's edge; and the Nether, which has no sky. */
	@ClientGameTest
	fun ClientGameTestContext.airFromSpace() {
		if (!ClientTestInput.selected("airFromSpace")) return
		withTestWorld(seed = "astronautics", ponderflat = false) {
			command("gamemode spectator @a")
			val galaxy = computeOnClient { GalaxyWorld.client!! }
			onServer { server -> SystemDimensions.level(server, galaxy.home.id) }
			val key = SystemDimensions.key(galaxy.home.id).location()
			val play = SystemDimensions.play(galaxy.system(galaxy.home))
			/** [radii] off [name]'s middle, [round] (degrees) from over its midday, looking [off] degrees from its middle toward its Sun. */
			fun shot(name: String, radii: Double, round: Double, off: Double, file: String) {
				val target = play.bodies.first { it.name == name }
				for (pass in 0..1) {
					var seconds = 0.0
					onServer { server -> seconds = LocalFrames.now(server) + if (pass == 0) 1.0 else 0.8 }
					val at = DoubleArray(3).also { play.position(target, seconds, it) }
					val sun = DoubleArray(3).also { play.position(play.stars[0], seconds, it) }
					val a = atan2(sun[2] - at[2], sun[0] - at[0])
					val b = a + toRadians(round)
					val eye = doubleArrayOf(at[0] + cos(b) * radii * target.radius, at[1], at[2] + sin(b) * radii * target.radius)
					val look = b + PI + toRadians(off)
					val yaw = toDegrees(atan2(-cos(look), sin(look)))
					command("execute in $key run tp @p ${eye[0]} ${eye[1]} ${eye[2]} ${"%.3f".format(yaw)} 0")
					waitTicks(if (pass == 0) 200 else 15)
				}
				takeScreenshot("sky_$file")
			}
			shot("Earth", 3.0, 90.0, 0.0, "a_earth_side")
			shot("Earth", 3.0, 150.0, 0.0, "b_earth_crescent")
			shot("Mars", 3.0, 90.0, 0.0, "c_mars_side")
			shot("Earth", 1.04, 40.0, 65.0, "d_low_day")
			shot("Earth", 1.04, 95.0, 65.0, "e_low_edge")
			command("execute in minecraft:the_nether run tp @p 0 90 0 0 0")
			waitTicks(200)
			takeScreenshot("sky_f_nether")
		}
	}

	/**
	 * Down through Earth's shell (SurfaceCrossing), its globe on one side and its surface's far terrain on the other: seen
	 * from the same place on its map, turned the same way, by the last frame before and the first after (their views told
	 * apart: a few blocks, a hair's turn), and shot either side. Its far terrain settled first from the surface's side,
	 * then the player put three hundred blocks over the shell there, going round with the ground, to fall.
	 */
	@ClientGameTest
	fun ClientGameTestContext.globeMeetsSurface() {
		if (!ClientTestInput.selected("globeMeetsSurface")) return
		withTestWorld(seed = "astronautics", ponderflat = false, sceneView = true) {
			command("gamemode spectator @a")
			runOnClient { it.options.cloudStatus().set(CloudStatus.OFF) }
			val top = computeOnClient { SurfaceCrossing.top(it.level!!) }
			val overworld = "minecraft:overworld"
			// (Where it's about midday, to see it by.)
			val px = computeOnClient { mc ->
				val level = mc.level!!; val planet = PlanetGravity.of(level)!!
				(-39..39).map { it * 100_000.0 }.maxBy { Globes.sunOver(level, planet, it, 3000.0, 0f, 1f)[1] }
			}
			command("execute in $overworld run tp @p $px ${top - 20} 3000 30 50")
			var waited = 0; var still = 0
			while (waited < 6000 && still < 3) { waitTicks(20); waited += 20; still = if (computeOnClient { VoxelLod.progress(overworld).let { it.first > 0 && it.second == 0 } }) still + 1 else 0 }
			check(waited < 6000) { "the far terrain never settled: ${computeOnClient { VoxelLod.progress(overworld) }}" }
			takeScreenshot("globe_meets_surface_settled")
			onServer { server ->
				val galaxy = GalaxyWorld.of(server)
				val play = SystemDimensions.play(galaxy.system(galaxy.home))
				val earth = play.bodies.single { it.body?.overworld == true }
				val map = SphereFrames.mapKey(galaxy.home.id, earth.path)
				val grid = Grid.scale(galaxy, map)
				val shape = GlobeMaps.shapeOf(earth)
				val chart = GlobeChart(shape.globe).also { it.startAt((px - (shape.centreX - shape.half)) / shape.side, (3000.0 - (shape.centreZ - shape.halfZ)) / shape.sideZ) }
				val f = DoubleArray(9).also { chart.frame(SphereFrames.spin(play, earth, LocalFrames.now(server)), it) }
				val r = SphereFrames.shell(server, galaxy.home.id, earth)!! + 300.0
				val at = Vec3(f[0] * r, f[1] * r, f[2] * r)
				val v = SurfaceCrossing.ground(at, SphereFrames.day(earth)).scale(20.0)
				val (_, level) = LocalFrames.make(server, map, doubleArrayOf(at.x / grid, at.y / grid, at.z / grid), doubleArrayOf(v.x / grid, v.y / grid, v.z / grid))
				val player = server.playerList.players.first()
				player.teleportTo(level, 0.5, 0.0, 0.5, setOf(), 0f, 0f)
				// (Its frame the ground's there, east, up and south: its look, a yaw and pitch over it, the same either side.)
				PlayerOrientation.reset(player, level.dimension())
				PlayerOrientation.turn(player, Quaterniond().setFromNormalized(SurfaceCrossing.shellToPlane(f).transpose()), level.dimension())
			}
			var before: LodGpu.View? = null
			var after: LodGpu.View? = null
			var shot = false
			for (i in 0 until 400) {
				runOnClient { it.player!!.yRot = 30f; it.player!!.xRot = 50f }
				waitTick()
				val (name, view) = computeOnClient { VoxelLod.lastView } ?: continue
				if (name == "globe $overworld") {
					before = view
					if (!shot && i > 15) { takeScreenshot("sky_meets_over"); shot = true }
				} else if (before != null && computeOnClient { it.level!!.dimension().location().toString() } == overworld) { after = view; break }
			}
			check(before != null) { "never drawn as a globe over the shell" }
			check(after != null) { "never came down: in ${computeOnClient { it.level!!.dimension().location() }}" }
			takeScreenshot("sky_meets_under")
			val b = before; val a = after
			val moved = doubleArrayOf(a.cx - b.cx, a.cy - b.cy, a.cz - b.cz)
			val turn = toDegrees(Quaterniond().setFromNormalized(Matrix4d(b.modelView)).difference(Quaterniond().setFromNormalized(Matrix4d(a.modelView))).normalize().angle())
				.let { minOf(it, 360.0 - it) }
			val coming = computeOnClient { VoxelLod.progress(overworld) }
			CreateAstronautics.LOGGER.info("Globe meets surface: seen from {} blocks on, turned {} degrees; sun {} then {}; {}", moved.toList(), turn, b.sun.toList(), a.sun.toList(), coming)
			check(moved.all { abs(it) < 60.0 }) { "the surface is seen from ${moved.toList()} blocks away from where its globe was" }
			check(turn < 0.5) { "the surface is seen turned $turn degrees from its globe" }
			check((0..2).all { abs(a.sun[it] - b.sun[it]) < 0.01 }) { "the sun over the surface is ${a.sun.toList()}, over its globe ${b.sun.toList()}" }
		}
	}

	private companion object {
		/** How far to the side the folded globes' slopes are lit from (degrees). */
		const val ASIDE = 60.0
	}

	/**
	 * Folding globes, Earth's and the Moon's (all land), from over places on their ground, from low orbit up to where it's all
	 * as it truly is: a pole, and by a corner. Shot straight down, for the eye: round, whole, nothing seen twice over.
	 */
	@ClientGameTest
	fun ClientGameTestContext.foldedGlobe() {
		if (!ClientTestInput.selected("foldedGlobe")) return
		withTestWorld(seed = "20", ponderflat = false, sceneView = true) {
			command("gamemode spectator @a")
			val play = computeOnClient { val galaxy = GalaxyWorld.client!!; SystemDimensions.play(galaxy.system(galaxy.home)) }
			// (The ground's what's looked at: no clouds over it.)
			runOnClient { Globes.litAside = 0.0; it.options.cloudStatus().set(CloudStatus.OFF) }
			/** A place on a body's map ([u] of its width, [v] of its height), and how far up (blocks) to see it from. */
			class Look(val body: String, val name: String, val u: Double, val v: Double, val up: Double, val wait: Int = 900)
			val looks = listOf(Look("Earth", "corner", 0.72, 0.06, 260_000.0, 3000), Look("Earth", "corner", 0.72, 0.06, 2_000_000.0),
				Look("Earth", "pole", 0.5, 0.0, 90_000.0, 2400), Look("Moon", "corner", 0.72, 0.06, 90_000.0, 8000), Look("Moon", "corner", 0.72, 0.06, 700_000.0),
				Look("Moon", "middle", 0.5, 0.5, 20_000.0, 2400), Look("Moon", "middle", 0.5, 0.5, 700_000.0), Look("Mars", "middle", 0.5, 0.5, 90_000.0, 2400), Look("Mars", "middle", 0.5, 0.5, 1_400_000.0), Look("Mars", "pole", 0.5, 0.0, 1_400_000.0))
				// (Only some bodies', by name, or only one look at one: `-Dastronautics.looks=Moon,Mars_middle_90,…`.)
				.filter { look -> System.getProperty("astronautics.looks")?.let { only -> only.split(',').any { it == look.body || it == "${look.body}_${look.name}_${(look.up / 1000).toInt()}" } } != false }
			for (look in looks) {
				val (name, u, v) = Triple(look.name, look.u, look.v)
				val up = look.up
				val body = play.bodies.first { if (look.body == "Earth") it.body?.overworld == true else it.name == look.body }
				val shape = GlobeMaps.shapeOf(body)
				holdOver(play, body, u, v, up)
				// (Looking down before anything's waited for: what's loaded is what's in view. Each look round, as the
				// teleport, when it comes, turns the player its own way.)
				waitTicks(20)
				fun down() = runOnClient { it.player!!.yRot = 180f; it.player!!.xRot = 90f }
				down()
				val level = if (look.body == "Earth") "minecraft:overworld" else "astronautics:planet/home_${body.path}"
				var waited = 0; var still = 0
				// (Still for ten seconds: finer ground's only asked for once what's over it has come, with a moment of nothing between.)
				while (waited < look.wait && still < 10) { down(); waitTicks(20); waited += 20; still = if (computeOnClient { VoxelLod.progress(level).let { it.first > 0 && it.second == 0 } }) still + 1 else 0
					// (How it comes along; and as it is a minute in, its edges to be as fine as its middle.)
					if (waited % 600 == 0) CreateAstronautics.LOGGER.info("Folded globe: {} {} from {} up, {} ticks in: {}, {} fps", level, name, up, waited, computeOnClient { VoxelLod.progress(level) }, computeOnClient { it.fps })
					if (waited == 1200) takeScreenshot("folded_globe_${look.body.lowercase()}_${name}_${(up / 1000).toInt()}_minute") }
				check(computeOnClient { it.player!!.xRot } == 90f) { "$name from $up: the camera turned away" }
				waitTicks(2)
				val view = computeOnClient { VoxelLod.lastView }
				CreateAstronautics.LOGGER.info("Folded globe: {} {} from {} up, after {} ticks: over ({}, {}), {} of it true; {}", level, name, up, waited, view?.second?.cx, view?.second?.cz, view?.second?.globe?.much, computeOnClient { VoxelLod.progress(level) })
				check(view?.first == "globe $level" && view.second.globe != null) { "$name from $up: not drawn as a globe" }
				// (How fast it's drawn with all of it there: over five seconds, each its own second's count.)
				val fps = List(5) { waitTicks(20); computeOnClient { it.fps } }
				CreateAstronautics.LOGGER.info("Folded globe: {} {} from {} up, all there: {} fps", level, name, up, fps)
				val shot = "folded_globe_${look.body.lowercase()}_${name}_${(up / 1000).toInt()}"
				takeScreenshot(shot)
				// (Lit from the side: its ground's slopes.)
				runOnClient { Globes.litAside = ASIDE }
				waitTicks(5)
				takeScreenshot("${shot}_aside")
				// (And painted from its map, as it's seen from too far for voxels: the Moon from Earth.)
				if (up > 500_000.0) {
					runOnClient { AstronauticsConfig.Client.Render.farTerrain = false }
					waitTicks(20)
					takeScreenshot("${shot}_painted")
					runOnClient { AstronauticsConfig.Client.Render.farTerrain = true }
				}
				runOnClient { Globes.litAside = 0.0 }
			}
			runOnClient { Globes.litAside = null }
		}
	}

	/**
	 * Earth's clouds from space (CloudShell): over one place at the height its ground's sky ends, from under it and over it, the
	 * same clouds either side; over a corner of its map and its edge, no seam; and from farther and farther off, by day and at its edge.
	 */
	@ClientGameTest
	fun ClientGameTestContext.cloudsFromSpace() {
		if (!ClientTestInput.selected("cloudsFromSpace")) return
		withTestWorld(seed = "20", ponderflat = false, sceneView = true) {
			command("gamemode spectator @a")
			command("gamerule doWeatherCycle false")
			val play = computeOnClient { val galaxy = GalaxyWorld.client!!; SystemDimensions.play(galaxy.system(galaxy.home)) }
			val earth = play.bodies.first { it.body?.overworld == true }
			val name = "${play.system.star.id}/${earth.path}"
			val shape = GlobeMaps.shapeOf(earth)
			runOnClient { Globes.litAside = 0.0; it.options.cloudStatus().set(CloudStatus.FANCY) }
			fun down() = runOnClient { it.player!!.yRot = 180f; it.player!!.xRot = 90f }
			class Look(val name: String, val u: Double, val v: Double, val up: Double)
			val edge = PlanetGravity.BOUNDARY_SHARE * SphereFrames.trueRadius(earth)
			// (The same place from just under its boundary, on its own ground's side.)
			command("tp @a ${(0.45 - 0.5) * shape.side} ${(0.95 * edge).toInt()} ${(0.4 - 0.5) * shape.sideZ} 180 90")
			var waited = 0
			while (waited < 600 && !computeOnClient { Clouds.drawn(it.level!!) }) { waitTicks(20); waited += 20 }
			waitTicks(300); down(); waitTicks(5)
			takeScreenshot("clouds_space_under")
			for (look in listOf(Look("over", 0.45, 0.4, 1.05 * edge), Look("over", 0.45, 0.4, 150_000.0), Look("over", 0.45, 0.4, 600_000.0), Look("over", 0.45, 0.4, 2_500_000.0), Look("over", 0.45, 0.4, 12_000_000.0),
					Look("corner", 0.72, 0.06, 260_000.0), Look("edge", 0.4, 0.003, 150_000.0), Look("edge", 0.4, 0.003, 600_000.0))) {
				holdOver(play, earth, look.u, look.v, look.up)
				waitTicks(20)
				waited = 0
				val far = look.up > 10_000_000.0
				while (waited < 1200 && !(waited >= 300 && (far || computeOnClient { CloudShell.drawn(name) }))) { down(); waitTicks(20); waited += 20 }
				check(far || computeOnClient { CloudShell.drawn(name) }) { "${look.name} from ${look.up}: no clouds" }
				val shot = "clouds_space_${look.name}_${(look.up / 1000).toInt()}"
				takeScreenshot(shot)
				val fps = List(3) { waitTicks(20); computeOnClient { it.fps } }
				runOnClient { it.options.cloudStatus().set(CloudStatus.OFF) }
				val without = List(3) { waitTicks(20); computeOnClient { it.fps } }
				takeScreenshot("${shot}_none")
				runOnClient { it.options.cloudStatus().set(CloudStatus.FANCY) }
				CreateAstronautics.LOGGER.info("Clouds from space: {} from {} up: {} fps, {} without", look.name, look.up, fps, without)
				// (Half a minute on: gone with the wind.)
				if (look.up < 100_000.0) {
					waitTicks(600); down(); waitTicks(2)
					takeScreenshot("${shot}_later")
				}
				if (look.up in 500_000.0..3_000_000.0) {
					runOnClient { Globes.litAside = ASIDE }
					waitTicks(5)
					takeScreenshot("${shot}_aside")
					runOnClient { Globes.litAside = 0.0 }
				}
			}
			// (And in the other styles, near enough to tell them apart.)
			try {
				for (style in listOf(AstronauticsConfig.CloudStyle.STYLIZED, AstronauticsConfig.CloudStyle.REALISTIC)) {
					runOnClient { AstronauticsConfig.Client.Render.cloudStyle = style }
					for (up in listOf(1.05 * edge, 150_000.0)) {
						holdOver(play, earth, 0.45, 0.4, up)
						waitTicks(20)
						waited = 0
						while (waited < 1200 && !(waited >= 300 && computeOnClient { CloudShell.drawn(name) })) { down(); waitTicks(20); waited += 20 }
						check(computeOnClient { CloudShell.drawn(name) }) { "$style from $up: no clouds" }
						takeScreenshot("clouds_space_${style.name.lowercase()}_${(up / 1000).toInt()}")
						CreateAstronautics.LOGGER.info("Clouds from space: {} from {} up: {} fps", style, up, List(3) { waitTicks(20); computeOnClient { it.fps } })
					}
				}
			} finally {
				runOnClient { AstronauticsConfig.Client.Render.cloudStyle = AstronauticsConfig.CloudStyle.VANILLA }
			}
			runOnClient { Globes.litAside = null }
		}
	}

	/** The player held over the place ([u] of its width, [v] of its height) of [body]'s map, [up] blocks over its sea, looking down. */
	private fun TestSingleplayerContext.holdOver(play: PlaySystem, body: PlayBody, u: Double, v: Double, up: Double) {
		val shape = GlobeMaps.shapeOf(body)
		onServer { server ->
			val galaxy = GalaxyWorld.of(server)
			val map = SphereFrames.mapKey(galaxy.home.id, body.path)
			val grid = Grid.scale(galaxy, map)
			val t = LocalFrames.now(server)
			val chart = GlobeChart(shape.globe).also { it.startAt(u, v) }
			val f = DoubleArray(9).also { chart.frame(SphereFrames.spin(play, body, t), it) }
			val r = SphereFrames.trueRadius(body) + up
			// (Held over the ground there: nothing pulls its frame, and it goes round with the ground. The one it was in is let go.)
			val at = DoubleArray(3) { f[it] * r / grid }
			val ground = SurfaceCrossing.ground(Vec3(f[0] * r, f[1] * r, f[2] * r), SphereFrames.day(body)).scale(20.0 / grid)
			val with = doubleArrayOf(ground.x, ground.y, ground.z)
			val (frame, level) = LocalFrames.make(server, map, at, with)
			LocalFrames.hold(server, frame, at, with)
			val player = server.playerList.players.first()
			val left = LocalFrames.frame(server, player.serverLevel().dimension())
			player.teleportTo(level, 0.5, 0.0, 0.5, setOf(), 180f, 90f)
			PlayerOrientation.reset(player, level.dimension())
			PlayerOrientation.turn(player, Quaterniond().setFromNormalized(SurfaceCrossing.shellToPlane(f).transpose()), level.dimension())
			left?.let { LocalFrames.remove(server, it.id) }
		}
	}

	/**
	 * Pictures of other worlds' grounds from low over them: the Moon by a fresh crater some way across (found in its craters'
	 * field), and in one of its seas of lava; and Mars.
	 */
	@ClientGameTest
	fun ClientGameTestContext.otherGrounds() {
		if (!ClientTestInput.selected("otherGrounds")) return
		withTestWorld(seed = "20", ponderflat = false, sceneView = true) {
			command("gamemode spectator @a")
			// (The Moon from Earth's ground at night, through a spyglass's narrow view: lit from the side, whatever its phase.)
			moonFromEarth(this)
			for ((name, what) in listOf("Moon" to "fresh", "Moon" to "lava", "Moon" to "highlands", "Mars" to "plains")) {
				onServer { server ->
					val galaxy = GalaxyWorld.of(server)
					val body = SystemDimensions.play(galaxy.system(galaxy.home)).bodies.first { it.name == name }.body!!
					val level = PlanetSurfaces.surface(server, galaxy.home.id, body)!!
					val field = PlanetSurfaces.craters(level.chunkSource.randomState())
					val random = Random(5)
					var x = 0; var z = 0
					// (The rim of a fresh one: rubble, higher than its floor sixty blocks on by a few.)
					for (n in 0 until 2_000_000) {
						x = random.nextInt(400_000) - 200_000; z = random.nextInt(300_000) - 150_000
						if (when (what) {
							"fresh" -> field!!.fresh(x, z) > 0.8 && field.height(x, z) - field.height(x, z - 60) > 14.0
							"lava" -> field!!.lava(x, z) && field.fresh(x, z) == 0.0
							"highlands" -> !field!!.lava(x, z) && field.fresh(x, z) == 0.0
							else -> true
						}) break
					}
					val top = level.chunkSource.generator.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, level, level.chunkSource.randomState())
					CreateAstronautics.LOGGER.info("Other grounds: {} {} at {}, {}, {}", name, what, x, top, z)
					server.playerList.players.first().teleportTo(level, x + 0.5, top + 35.0, z + 30.5, setOf(), 180f, 30f)
				}
				waitTicks(100)
				val level = computeOnClient { it.level!!.dimension().location().toString() }
				var waited = 0; var still = 0
				while (waited < 1600 && still < 5) { waitTicks(20); waited += 20; still = if (computeOnClient { VoxelLod.progress(level).let { it.first > 0 && it.second == 0 } }) still + 1 else 0 }
				CreateAstronautics.LOGGER.info("Other grounds: {} {} seen after {} ticks", name, what, waited)
				takeScreenshot("other_ground_${name.lowercase()}_$what")
			}
		}
	}

	/** The Moon from where on Earth it's high and the Sun's down, seen as through a telescope: as it is, lit from its side, and full. */
	private fun ClientGameTestContext.moonFromEarth(world: TestSingleplayerContext) {
		// (Where it's to be seen from: tried all round the ground.)
		val place = computeOnClient { mc ->
			val level = mc.level!!
			val shape = PlanetGravity.of(level)!!.shape
			var best = Vec3.ZERO; var most = -2.0
			for (i in 0 until 48) for (j in 0 until 16) {
				val at = Vec3((i / 48.0 - 0.5) * shape.side, 200.0, ((j + 0.5) / 16.0 - 0.5) * shape.sideZ)
				val good = minOf(SurfaceSky.wayTo(level, at, "Moon")!![1], 0.3 - SurfaceSky.wayTo(level, at, SystemDimensions.play(GalaxyWorld.client!!.let { it.system(it.home) }).bodies[0].name)!![1])
				if (good > most) { most = good; best = at }
			}
			best
		}
		world.onServer { server -> server.playerList.players.first().teleportTo(server.overworld(), place.x, place.y, place.z, setOf(), 0f, 0f) }
		waitTicks(100)
		narrow = 0.8
		try {
			// (Its map's to be made first.)
			for (n in 0 until 60) { waitTicks(20); if (computeOnClient { GlobeMaps.clientMap(GalaxyWorld.client!!.home.id, "3.1") != null }) break }
			for ((name, light) in listOf("moon_from_earth" to null, "moon_from_earth_aside" to 80.0, "moon_from_earth_full" to 0.0)) {
				runOnClient { mc ->
					Globes.litAside = light
					val (east, up, south) = SurfaceSky.wayTo(mc.level!!, mc.player!!.eyePosition, "Moon")!!
					mc.player!!.yRot = toDegrees(atan2(-east, south)).toFloat(); mc.player!!.xRot = toDegrees(-asin(up)).toFloat()
				}
				waitTicks(3)
				takeScreenshot("other_ground_$name")
			}
			CreateAstronautics.LOGGER.info("Other grounds: the Moon from Earth at {}, {} across", place, computeOnClient { SurfaceSky.wayTo(it.level!!, it.player!!.eyePosition, "Moon")!![3] })
		} finally {
			narrow = null
			runOnClient { Globes.litAside = null }
		}
	}

	/** How wide the client sees (degrees), if it isn't as it's set. */
	@Volatile private var narrow: Double? = null

	init {
		NeoForge.EVENT_BUS.addListener(ViewportEvent.ComputeFov::class.java) { event -> narrow?.let { event.fov = it } }
	}
}
