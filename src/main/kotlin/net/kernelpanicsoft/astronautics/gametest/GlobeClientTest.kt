package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.lod.LodGpu
import net.kernelpanicsoft.astronautics.client.space.Globes
import net.kernelpanicsoft.astronautics.client.space.SpaceSky
import net.kernelpanicsoft.astronautics.client.space.VoxelLod
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.space.GlobeMaps
import net.kernelpanicsoft.astronautics.space.Grid
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SurfaceCrossing
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.world.phys.Vec3
import org.joml.Matrix4d
import org.joml.Quaterniond
import kotlin.math.asin
import kotlin.math.atan2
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
				val yaw = Math.toDegrees(atan2(-look[0], look[2]))
				val pitch = Math.toDegrees(-asin(look[1].coerceIn(-1.0, 1.0)))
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
					val b = a + Math.toRadians(round)
					val eye = doubleArrayOf(at[0] + Math.cos(b) * radii * target.radius, at[1], at[2] + Math.sin(b) * radii * target.radius)
					val look = b + Math.PI + Math.toRadians(off)
					val yaw = Math.toDegrees(atan2(-Math.cos(look), Math.sin(look)))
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
			runOnClient { it.options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF) }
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
			val turn = Math.toDegrees(Quaterniond().setFromNormalized(Matrix4d(b.modelView)).difference(Quaterniond().setFromNormalized(Matrix4d(a.modelView))).normalize().angle())
				.let { minOf(it, 360.0 - it) }
			val coming = computeOnClient { VoxelLod.progress(overworld) }
			CreateAstronautics.LOGGER.info("Globe meets surface: seen from {} blocks on, turned {} degrees; sun {} then {}; {}", moved.toList(), turn, b.sun.toList(), a.sun.toList(), coming)
			check(moved.all { kotlin.math.abs(it) < 60.0 }) { "the surface is seen from ${moved.toList()} blocks away from where its globe was" }
			check(turn < 0.5) { "the surface is seen turned $turn degrees from its globe" }
			check((0..2).all { kotlin.math.abs(a.sun[it] - b.sun[it]) < 0.01 }) { "the sun over the surface is ${a.sun.toList()}, over its globe ${b.sun.toList()}" }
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
			runOnClient { Globes.litAside = 0.0 }
			/** A place on a body's map ([u] of its width, [v] of its height), and how far up (blocks) to see it from. */
			class Look(val body: String, val name: String, val u: Double, val v: Double, val up: Double, val wait: Int = 900)
			val looks = listOf(Look("Earth", "corner", 0.72, 0.06, 260_000.0, 3000), Look("Earth", "corner", 0.72, 0.06, 2_000_000.0),
				Look("Earth", "pole", 0.5, 0.0, 90_000.0, 2400), Look("Moon", "corner", 0.72, 0.06, 90_000.0, 3000), Look("Moon", "corner", 0.72, 0.06, 700_000.0))
			for (look in looks) {
				val (name, u, v) = Triple(look.name, look.u, look.v)
				val up = look.up
				val body = play.bodies.first { if (look.body == "Earth") it.body?.overworld == true else it.name == look.body }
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
				// (Looking down before anything's waited for: what's loaded is what's in view. Each look round, as the
				// teleport, when it comes, turns the player its own way.)
				waitTicks(20)
				fun down() = runOnClient { it.player!!.yRot = 180f; it.player!!.xRot = 90f }
				down()
				val level = if (look.body == "Earth") "minecraft:overworld" else "astronautics:planet/home_${body.path}"
				var waited = 0; var still = 0
				// (Still for ten seconds: finer ground's only asked for once what's over it has come, with a moment of nothing between.)
				while (waited < look.wait && still < 10) { down(); waitTicks(20); waited += 20; still = if (computeOnClient { VoxelLod.progress(level).let { it.first > 0 && it.second == 0 } }) still + 1 else 0 }
				check(computeOnClient { it.player!!.xRot } == 90f) { "$name from $up: the camera turned away" }
				waitTicks(2)
				val view = computeOnClient { VoxelLod.lastView }
				CreateAstronautics.LOGGER.info("Folded globe: {} {} from {} up, after {} ticks: over ({}, {}), {} of it true; {}", level, name, up, waited, view?.second?.cx, view?.second?.cz, view?.second?.globe?.much, computeOnClient { VoxelLod.progress(level) })
				check(view?.first == "globe $level" && view.second.globe != null) { "$name from $up: not drawn as a globe" }
				val shot = "folded_globe_${look.body.lowercase()}_${name}_${(up / 1000).toInt()}"
				takeScreenshot(shot)
				// (Lit from the side: its ground's slopes.)
				runOnClient { Globes.litAside = ASIDE }
				waitTicks(5)
				takeScreenshot("${shot}_aside")
				runOnClient { Globes.litAside = 0.0 }
			}
			runOnClient { Globes.litAside = null }
		}
	}
}
