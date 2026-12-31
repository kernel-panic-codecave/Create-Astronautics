package net.kernelpanicsoft.astronautics.gametest

import kotlin.math.pow
import net.kernelpanicsoft.astronautics.client.map.MapClient
import net.kernelpanicsoft.astronautics.client.map.MapScreen
import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.galaxy.GalaxyGas
import net.kernelpanicsoft.astronautics.client.galaxy.GalaxyMapScreen
import net.kernelpanicsoft.astronautics.client.galaxy.Novas
import net.kernelpanicsoft.astronautics.client.pack.PackPatches
import net.kernelpanicsoft.astronautics.client.space.Globes
import net.kernelpanicsoft.astronautics.client.space.SpaceSky
import net.kernelpanicsoft.astronautics.client.space.SurfaceSky
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Death
import net.kernelpanicsoft.astronautics.physics.galaxy.DeathSort
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.physics.galaxy.Star
import net.kernelpanicsoft.astronautics.physics.galaxy.StarId
import net.kernelpanicsoft.astronautics.physics.galaxy.StarSystem
import net.kernelpanicsoft.astronautics.physics.galaxy.Stellar
import net.kernelpanicsoft.astronautics.physics.galaxy.StellarKind
import net.kernelpanicsoft.astronautics.physics.galaxy.Wreck
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.LocalTime
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.client.gui.components.Button
import net.minecraft.commands.arguments.EntityAnchorArgument
import net.minecraft.core.BlockPos
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.level.GameType
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.phys.Vec3
import net.neoforged.fml.ModList
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Stars of every age from space (StarView): a picture of each, near and farther. */
@Suppress("unused")
class StarsClientTest {
	/** Each: what `space orbit` calls it (a supergiant or a stripped star, too few to be looked for, is made up and shown in the Sun's place), how far from its middle (its radii; its disk's, for a newborn's), how high over its system's plane (radians), its picture's name. */
	private class Shot(val kind: String, val radii: Double, val above: Double, val name: String)

	private val shots = listOf(
		Shot("newborn", -1.5, 0.35, "a_newborn_disk"), Shot("newborn", 3.0, 0.15, "b_newborn"),
		Shot("sun", 3.0, 0.15, "c_sun"), Shot("sun", 30.0, 0.15, "d_sun_far"),
		Shot("giant", 3.0, 0.15, "e_giant"), Shot("supergiant", 3.0, 0.15, "f_supergiant"), Shot("supergiant", 1.3, 0.15, "g_supergiant_by"),
		Shot("wolf_rayet", 3.0, 0.15, "h_wolf_rayet"), Shot("white_dwarf", 4.0, 0.15, "i_white_dwarf"),
	)

	/** Those made up: their mass at birth (suns), and how much of their lives is behind them. */
	private val made = mapOf("supergiant" to (15.0 to 0.99), "wolf_rayet" to (40.0 to 0.99))

	private fun madeUp(galaxy: Galaxy, mass: Double, life: Double): PlaySystem {
		val age = life * Stellar.lifetime(mass)
		val now = Stellar.evolve(mass, age)
		val star = Star(StarId.of(3, 0, 5, mass.toInt()), 100.0, 0.0, 0.0, 0.0, 0.0, mass, age, now.kind, now.mass, now.luminosity, now.radius, now.temperature)
		return SystemDimensions.play(StarSystem.generate(galaxy, star))
	}

	private fun ClientGameTestContext.pictures(prefix: String, problems: MutableList<String>, pack: Boolean) = withTestWorld(seed = "astronautics", ponderflat = false, sceneView = true) {
		command("gamemode spectator @a")
		if (pack) { PackSeen.reload(); waitTicks(60) }
		var last = ""
		for (shot in shots) {
			if (shot.kind != last) {
				if (shot.kind == "sun" || shot.kind in made) onServer { server ->
					val (_, level) = LocalFrames.make(server, SystemDimensions.key(StarId.HOME), doubleArrayOf(1.0e5, 0.0, 0.0), DoubleArray(3))
					server.playerList.players.first().teleportTo(level, 0.0, 0.0, 0.0, setOf(), 90f, 0f)
				} else command("execute as @p at @p run astronautics space orbit ${shot.kind}")
				waitTicks(40)
				last = shot.kind
			}
			onServer { server ->
				val frame = LocalFrames.frames(server).last()
				val galaxy = GalaxyWorld.of(server)
				val found = SystemDimensions.play(galaxy.system(galaxy.star(SystemDimensions.starOf(frame.parent)!!)!!))
				val play = made[shot.kind]?.let { (mass, life) -> madeUp(galaxy, mass, life) } ?: found
				val star = play.system.star
				Globes.posing = if (shot.kind in made) play else null
				val wanted = if (shot.kind == "sun") "main_sequence" else shot.kind
				if (star.kind.id != wanted) problems += "${shot.name}: round a ${star.kind.id}"
				// (Not out of its system: the frame'd be its cell's then.)
				val far = (if (shot.radii < 0.0) -shot.radii * play.disk else shot.radii * play.stars[0].radius).coerceAtMost(0.9 * minOf(play.boundary, found.boundary))
				val r = doubleArrayOf(far * cos(shot.above), far * sin(shot.above), 0.0)
				LocalFrames.hold(server, frame, r, DoubleArray(3))
				server.playerList.players.first().lookAt(EntityAnchorArgument.Anchor.EYES, Vec3(-r[0], -r[1], -r[2]).normalize().scale(1000.0))
				CreateAstronautics.LOGGER.info("Stars: {}: {} of {} suns, {} years, {} K, {} solar radii, its play radius {}; round it {}", shot.name, galaxy.fullName(star), star.initialMass, star.age,
					star.temperature, star.radius, play.stars[0].radius * SphereFrames.SYSTEM_GRID, play.system.planets)
			}
			waitTicks(if (pack) 100 else 60)
			if (pack && !computeOnClient { PackSeen.inUse() && PackPatches.patched != null }) problems += "${shot.name}: no pack in use, or it's not patched"
			takeScreenshot("${prefix}_${shot.name}")
		}
	}

	@ClientGameTest
	fun ClientGameTestContext.starStages() {
		if (!ClientTestInput.selected("starStages")) return
		val problems = ArrayList<String>()
		pictures("stars", problems, false)
		check(problems.isEmpty()) { problems.joinToString("; ") }
	}

	/** The same under a shader pack (-PwithIris). */
	@ClientGameTest
	fun ClientGameTestContext.starStagesPack() {
		if (!ClientTestInput.selected("starStagesPack") || !ModList.get().isLoaded("iris")) return
		val problems = ArrayList<String>()
		pictures("pack_stars", problems, true)
		check(problems.isEmpty()) { problems.joinToString("; ") }
	}

	/** What dead stars leave, seen from other stars' systems, from in it, from the ground at night, and on the map. */
	private fun ClientGameTestContext.clouds(prefix: String, problems: MutableList<String>, pack: Boolean) = withTestWorld(seed = "astronautics", ponderflat = false, sceneView = true) {
		command("gamemode spectator @a")
		if (pack) { PackSeen.reload(); waitTicks(60) }
		fun sky() {
			for (i in 0 until 1200) { if (computeOnClient { SpaceSky.ready }) break; waitTick() }
			waitTicks(30)
		}
		fun away(a: DoubleArray, b: DoubleArray) = sqrt((0..2).sumOf { (a[it] - b[it]) * (a[it] - b[it]) })
		val galaxy = computeOnClient { GalaxyWorld.client!! }
		fun past(sort: DeathSort, from: Double, to: Double) = galaxy.deaths.all.filter { it.sort === sort && -it.years in from..to }.maxBy { it.years }
		val young = past(DeathSort.COLLAPSE, 300.0, 6000.0)
		val old = past(DeathSort.COLLAPSE, 9000.0, 20000.0)
		val shed = past(DeathSort.SHED, 2000.0, 12000.0)
		for ((name, death, reaches) in listOf(Triple("a_young", young, 2.2), Triple("c_young_in", young, 0.0), Triple("d_old", old, 2.2), Triple("e_old_in", old, 0.0), Triple("f_shed", shed, 2.5))) {
			val reach = death.reach(-death.years)
			// (From round a star about that far off.)
			val star = if (reaches == 0.0) galaxy.star(death.star)!! else galaxy.near(death.place[0], death.place[1], death.place[2], maxOf(reaches * reach * 1.4, 9.0)).filter { it.kind === StellarKind.MAIN_SEQUENCE }
				.minBy { abs(away(galaxy.position(it, 0.0), death.place) - reaches * reach) }
			val at = galaxy.position(star, 0.0)
			val far = away(at, death.place)
			CreateAstronautics.LOGGER.info("Stars: {}: {} of {} suns, {} years ago, {} ly wide, seen from {} at {} ly", name, death.sort, death.mass, -death.years, 2.0 * reach, galaxy.fullName(star), far)
			val way = if (reaches == 0.0) Vec3(0.3, 0.1, 1.0) else Vec3(death.place[0] - at[0], death.place[1] - at[1], death.place[2] - at[2])
			onServer { server ->
				val away = SystemDimensions.play(GalaxyWorld.of(server).system(star)).boundary * 0.6
				val out = way.normalize().scale(-away)
				val (frame, level) = LocalFrames.make(server, SystemDimensions.key(star.id), doubleArrayOf(out.x, out.y + 0.55 * away, out.z), DoubleArray(3))
				LocalFrames.hold(server, frame, doubleArrayOf(out.x, out.y + 0.55 * away, out.z), DoubleArray(3))
				server.playerList.players.first().let { it.teleportTo(level, 0.0, 0.0, 0.0, setOf(), 0f, 0f); it.lookAt(EntityAnchorArgument.Anchor.EYES, way.normalize().scale(1000.0)) }
			}
			waitTicks(if (pack) 100 else 40)
			sky()
			onServer { server -> server.playerList.players.first().lookAt(EntityAnchorArgument.Anchor.EYES, way.normalize().scale(1000.0)) }
			waitTicks(20)
			if (pack && !computeOnClient { PackSeen.inUse() && PackPatches.patched != null }) problems += "$name: no pack in use, or it's not patched"
			CreateAstronautics.LOGGER.info("Stars: {}: {} fps, {} clouds seen", name, computeOnClient { it.fps }, computeOnClient { Novas.seen(galaxy, at, true).size })
			takeScreenshot("${prefix}_$name")
		}
		if (pack) return@withTestWorld
		val home = galaxy.position(galaxy.home, 0.0)
		fun map(name: String, x: Double, y: Double, z: Double, far: Double, pitch: Double) {
			runOnClient { (it.screen as GalaxyMapScreen).look(x, y, z, far, pitch) }
			waitTicks(60)
			takeScreenshot("${prefix}_$name")
		}
		runOnClient { it.setScreen(GalaxyMapScreen(galaxy)) }
		for (i in 0 until 400) { if (computeOnClient { GalaxyGas.shows(galaxy) }) break; waitTick() }
		map("g_map", 0.0, 0.0, 0.0, 2.0 * galaxy.radius, 1.2)
		map("h_map_home", home[0], home[1], home[2], 260.0, 0.6)
		map("i_map_young", young.place[0], young.place[1], young.place[2], 6.0 * young.reach(-young.years), 0.5)
		runOnClient { it.setScreen(null) }
	}

	@ClientGameTest
	fun ClientGameTestContext.starClouds() {
		if (!ClientTestInput.selected("starClouds")) return
		val problems = ArrayList<String>()
		clouds("clouds_stars", problems, false)
		check(problems.isEmpty()) { problems.joinToString("; ") }
	}

	@ClientGameTest
	fun ClientGameTestContext.starCloudsPack() {
		if (!ClientTestInput.selected("starCloudsPack") || !ModList.get().isLoaded("iris")) return
		val problems = ArrayList<String>()
		clouds("pack_clouds_stars", problems, true)
		check(problems.isEmpty()) { problems.joinToString("; ") }
	}

	/** A star exploding, as its light comes to Earth: before, at its brightest by night and by day, months after; then from a system much nearer. */
	private fun ClientGameTestContext.blast(prefix: String, problems: MutableList<String>, pack: Boolean) = withTestWorld(seed = "astronautics", ponderflat = false, sceneView = true) {
		command("gamemode spectator @a")
		if (pack) { PackSeen.reload(); waitTicks(60) }
		val galaxy = computeOnClient { GalaxyWorld.client!! }
		val home = galaxy.position(galaxy.home, 0.0)
		fun away(a: DoubleArray, b: DoubleArray) = sqrt((0..2).sumOf { (a[it] - b[it]) * (a[it] - b[it]) })
		val spot = computeOnClient { it.player!!.position() }
		val eye = spot.add(0.0, 41.6, 0.0)
		val now = computeOnClient { SpaceClock.seconds(it.level!!) }
		/** The first time from now the way to [death] is well up, and the Sun is as [sun] asks. */
		fun hour(death: Death, sun: (Double) -> Boolean): Double? = computeOnClient { mc ->
			val way = DoubleArray(3) { death.place[it] - home[it] }
			(0 until 2000).map { now + 20.0 * it }.firstOrNull { t -> SurfaceSky.wayOut(mc.level!!, eye, t, way)!![1] in 0.3..0.85 && sun(SurfaceSky.wayToStar(mc.level!!, eye, t)!![1]) }
		}
		val night = { up: Double -> up < -0.35 }
		val noon = { up: Double -> up > 0.45 }
		val death = galaxy.deaths.all.filter { it.sort === DeathSort.COLLAPSE && it.years + away(it.place, home) > 10.0 }.sortedByDescending { Novas.through(galaxy, home, it)[1] / away(it.place, home) }
			.first { hour(it, night) != null && hour(it, noon) != null }
		val far = away(death.place, home)
		val star = galaxy.near(death.place[0], death.place[1], death.place[2], 12.0).filter { it.kind === StellarKind.MAIN_SEQUENCE && it.id != death.star }.minBy { abs(away(galaxy.position(it, 0.0), death.place) - 6.0) }
		val by = galaxy.position(star, 0.0)
		CreateAstronautics.LOGGER.info("Stars: blast of {} suns at {} years, {} ly from Earth ({} of its light comes through), {} ly from {}", death.mass, death.years, far, Novas.through(galaxy, home, death)[1], away(by, death.place), galaxy.fullName(star))
		/** The clock [since] years after its light has come [from] light years. */
		fun then(from: Double, since: Double) {
			onServer { server -> server.worldData.overworldData().setGameTime(((death.years + from + since) / AstronauticsConfig.Server.Galaxy.yearsPerTick).toLong()) }
			waitTicks(45)
		}
		fun shot(name: String, look: () -> Unit) {
			for (i in 0 until 1200) { if (computeOnClient { SpaceSky.ready }) break; waitTick() }
			look()
			waitTicks(6)
			if (pack && !computeOnClient { PackSeen.inUse() && PackPatches.patched != null }) problems += "$name: no pack in use, or it's not patched"
			CreateAstronautics.LOGGER.info("Stars: {}: {} years since, {} fps", name, galaxy.years - death.years, computeOnClient { it.fps })
			takeScreenshot("${prefix}_$name")
		}
		// (From another star's system, light years off.)
		val way = Vec3(death.place[0] - by[0], death.place[1] - by[1], death.place[2] - by[2]).normalize()
		then(away(by, death.place), -0.2)
		onServer { server ->
			val out = way.scale(-0.6 * SystemDimensions.play(GalaxyWorld.of(server).system(star)).boundary)
			val at = doubleArrayOf(out.x, out.y - 0.4 * out.length(), out.z)
			val (frame, level) = LocalFrames.make(server, SystemDimensions.key(star.id), at, DoubleArray(3))
			LocalFrames.hold(server, frame, at, DoubleArray(3))
			server.playerList.players.first().teleportTo(level, 0.0, 0.0, 0.0, setOf(), 0f, 0f)
		}
		waitTicks(if (pack) 100 else 40)
		for ((name, since) in listOf("a_near_before" to -0.2, "b_near_brightest" to 0.1, "c_near_months" to 0.5, "d_near_years" to 3.0)) {
			then(away(by, death.place), since)
			shot(name) { onServer { server -> server.playerList.players.first().lookAt(EntityAnchorArgument.Anchor.EYES, way.scale(1000.0)) } }
		}
		// (Then from Earth, its light still on the way: the clock never goes back. From high up, clear of the hills.)
		onServer { server -> server.playerList.players.first().teleportTo(server.overworld(), spot.x, spot.y + 40.0, spot.z, setOf(), 0f, 0f) }
		waitTicks(100)
		for ((name, since, sun) in listOf(Triple("e_night_before", -0.2, night), Triple("f_night_brightest", 0.1, night), Triple("g_day_brightest", 0.1, noon), Triple("h_night_after", 0.7, night))) {
			then(far, since)
			val t = hour(death, sun)!!
			onServer { server -> SpaceClock.skip(server, (t - SpaceClock.now(server)) * 20.0) }
			waitTicks(40)
			shot(name) {
				val way = computeOnClient { mc -> SurfaceSky.wayOut(mc.level!!, eye, SpaceClock.seconds(mc.level!!), DoubleArray(3) { death.place[it] - home[it] })!! }
				onServer { server -> server.playerList.players.first().let { it.lookAt(EntityAnchorArgument.Anchor.EYES, it.eyePosition.add(way[0] * 1000.0, way[1] * 1000.0 - 250.0, way[2] * 1000.0)) } }
			}
		}
	}

	@ClientGameTest
	fun ClientGameTestContext.starBlast() {
		if (!ClientTestInput.selected("starBlast")) return
		val problems = ArrayList<String>()
		blast("blast_stars", problems, false)
		check(problems.isEmpty()) { problems.joinToString("; ") }
	}

	@ClientGameTest
	fun ClientGameTestContext.starBlastPack() {
		if (!ClientTestInput.selected("starBlastPack") || !ModList.get().isLoaded("iris")) return
		val problems = ArrayList<String>()
		blast("pack_blast_stars", problems, true)
		check(problems.isEmpty()) { problems.joinToString("; ") }
	}

	/** A star exploding seen from among its planets: on one's ground, then beside it as the blast comes, and what's left of it. */
	private fun ClientGameTestContext.inside(prefix: String, problems: MutableList<String>, pack: Boolean) = withTestWorld(seed = "astronautics", ponderflat = false, sceneView = true) {
		command("gamemode spectator @a")
		if (pack) { PackSeen.reload(); waitTicks(60) }
		val galaxy = computeOnClient { GalaxyWorld.client!! }
		// (One with a world with ground that will be melted, the nearest to its star.)
		val (death, world) = galaxy.deaths.all.filter { it.sort === DeathSort.COLLAPSE && it.years > 5.0 }.mapNotNull { death ->
			galaxy.system(galaxy.star(death.star)!!).planets.filter { !it.build.giant && it.orbit.a in Wreck.BREAKS..Wreck.MELTS }.minByOrNull { it.orbit.a }?.let { death to it }
		}.minBy { it.second.orbit.a }
		val yearly = AstronauticsConfig.Server.Galaxy.yearsPerTick
		val comes = death.arrives(world.orbit.a * Wreck.AU)
		CreateAstronautics.LOGGER.info("Stars: inside: {} (class {}), {} AU from a star of {} suns, struck {} minutes after", world.name, world.planetClass.letter, world.orbit.a, death.mass, comes * 20.0)
		fun then(since: Double) {
			onServer { server -> server.worldData.overworldData().setGameTime(((death.years + since) / yearly).toLong()) }
			waitTicks(45)
		}
		fun shot(name: String) {
			if (pack && !computeOnClient { PackSeen.inUse() && PackPatches.patched != null }) problems += "$name: no pack in use, or it's not patched"
			CreateAstronautics.LOGGER.info("Stars: {}: {} years since, {} fps", name, computeOnClient { GalaxyWorld.client!!.years } - death.years, computeOnClient { it.fps })
			takeScreenshot("${prefix}_$name")
		}
		/** On [path]'s ground, by day, its star well up, looking at it. */
		fun ground(path: String) {
			onServer { server ->
				val level = PlanetSurfaces.surface(server, death.star, GalaxyWorld.of(server).system(GalaxyWorld.of(server).star(death.star)!!).body(path)!!)!!
				server.playerList.players.first().teleportTo(level, 0.5, 200.0, 0.5, setOf(), 0f, 0f)
			}
			waitTicks(160)
			val wait = computeOnClient { mc -> val eye = mc.player!!.eyePosition; val now = SpaceClock.seconds(mc.level!!)
				(0 until 4000).map { 20.0 * it }.first { SurfaceSky.wayToStar(mc.level!!, eye, now + it)!![1] in 0.25..0.6 } }
			onServer { server ->
				SpaceClock.skip(server, wait * 20.0)
				val player = server.playerList.players.first()
				val top = player.serverLevel().getHeight(Heightmap.Types.MOTION_BLOCKING, player.blockX, player.blockZ)
				player.teleportTo(player.serverLevel(), player.x, top + 25.0, player.z, setOf(), 0f, 0f)
			}
			waitTicks(100)
		}
		fun atStar() {
			val way = computeOnClient { mc -> SurfaceSky.wayToStar(mc.level!!, mc.player!!.eyePosition, SpaceClock.seconds(mc.level!!))!! }
			onServer { server -> server.playerList.players.first().let { it.lookAt(EntityAnchorArgument.Anchor.EYES, it.eyePosition.add(way[0] * 1000.0, way[1] * 1000.0 - 250.0, way[2] * 1000.0)) } }
			waitTicks(6)
		}
		then(-0.1)
		ground(world.path)
		atStar()
		shot("a_ground_before")
		then(0.35 * comes)
		atStar()
		shot("b_ground_fireball")
		val old = computeOnClient { it.level!!.dimension() }
		// (Beside it, going as it goes: the star over its edge.)
		onServer { server ->
			val play = SystemDimensions.play(GalaxyWorld.of(server).system(GalaxyWorld.of(server).star(death.star)!!))
			val body = play.body(world.path)!!
			val t = SpaceClock.now(server)
			val p = DoubleArray(3).also { play.position(body, t, it) }
			val v = DoubleArray(3).also { play.velocity(body, t, it) }
			val far = sqrt(p.sumOf { it * it })
			val r = DoubleArray(3) { p[it] * (1.0 + 4.0 * body.radius / far) + (if (it == 1) 1.3 * body.radius else 0.0) }
			val (frame, level) = LocalFrames.make(server, SystemDimensions.key(death.star), r, v)
			LocalFrames.hold(server, frame, r, v)
			server.playerList.players.first().let { it.teleportTo(level, 0.0, 0.0, 0.0, setOf(), 0f, 0f); it.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3(-r[0], -r[1] - 0.05 * far, -r[2]).normalize().scale(1000.0)) }
		}
		waitTicks(if (pack) 140 else 80)
		for ((name, since) in listOf("c_near_fireball" to 0.45 * comes, "d_near_coming" to 0.9 * comes, "e_near_struck" to 1.1 * comes, "f_near_after" to 6.0, "g_near_long_after" to 60.0)) {
			then(since)
			for (i in 0 until 400) { if (computeOnClient { SpaceSky.ready }) break; waitTick() }
			waitTicks(40)
			shot(name)
			var there = false
			onServer { server -> there = server.getLevel(old) != null }
			if (since > comes && there) problems += "$name: its ground's still there"
		}
		ground("${world.path}w")
		waitTicks(200)
		shot("h_ground_after")
		check(computeOnClient { it.level!!.dimension() } != old)
	}

	@ClientGameTest
	fun ClientGameTestContext.starInside() {
		if (!ClientTestInput.selected("starInside")) return
		val problems = ArrayList<String>()
		inside("inside_stars", problems, false)
		check(problems.isEmpty()) { problems.joinToString("; ") }
	}

	@ClientGameTest
	fun ClientGameTestContext.starInsidePack() {
		if (!ClientTestInput.selected("starInsidePack") || !ModList.get().isLoaded("iris")) return
		val problems = ArrayList<String>()
		inside("pack_inside_stars", problems, true)
		check(problems.isEmpty()) { problems.joinToString("; ") }
	}

	/** Whoever's on a world its star's blast comes to dies of it, by the light first in the open; so does one who'd left the game there, as they're back; one far enough off is only burnt. */
	@ClientGameTest
	fun ClientGameTestContext.starStrikes() {
		if (ClientTestInput.selected("starStrikes")) strikes()
	}

	@ClientGameTest
	fun ClientGameTestContext.starStrikesPack() {
		if (ClientTestInput.selected("starStrikesPack") && ModList.get().isLoaded("iris")) strikes()
	}

	private fun ClientGameTestContext.strikes() {
		withTestWorld(seed = "astronautics", ponderflat = false, sceneView = false) {
			val galaxy = computeOnClient { GalaxyWorld.client!! }
			val (death, world) = galaxy.deaths.all.filter { it.sort === DeathSort.COLLAPSE && it.years > 5.0 }.sortedBy { it.years }.firstNotNullOf { death ->
				galaxy.system(galaxy.star(death.star)!!).planets.firstOrNull { !it.build.giant && it.orbit.a < Wreck.BREAKS }?.let { death to it }
			}
			val yearly = AstronauticsConfig.Server.Galaxy.yearsPerTick
			val comes = death.arrives(world.orbit.a * Wreck.AU)
			fun then(since: Double) = onServer { server -> server.worldData.overworldData().setGameTime(((death.years + since) / yearly).toLong()) }
			then(-0.05)
			onServer { server ->
				val of = GalaxyWorld.of(server)
				val level = PlanetSurfaces.surface(server, death.star, of.system(of.star(death.star)!!).body(world.path)!!)!!
				val player = server.playerList.players.first()
				player.setGameMode(GameType.SURVIVAL)
				// (Under rock: out of its light.)
				val at = BlockPos(0, 40, 0)
				for (p in BlockPos.betweenClosed(at.offset(-2, -2, -2), at.offset(2, 3, 2))) level.setBlockAndUpdate(p, Blocks.OBSIDIAN.defaultBlockState())
				for (y in 0..1) level.setBlockAndUpdate(at.above(y), Blocks.AIR.defaultBlockState())
				player.teleportTo(level, 0.5, 40.0, 0.5, setOf(), 0f, 0f)
			}
			waitTicks(60)
			then(0.8 * comes)
			waitTicks(45)
			onServer { server -> server.playerList.players.first().let { check(it.isAlive && it.health == it.maxHealth) { "Hurt under rock before it came: ${it.health}" } } }
			// (Out in the open for its last seconds, spared its light, and in pictures.)
			then(comes - 10 * 20 * yearly)
			onServer { server ->
				val player = server.playerList.players.first()
				val level = player.serverLevel()
				player.addEffect(MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 400, 4, false, false))
				val to = LocalTime.toward(level, player.x, player.z)!!
				val top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, player.blockX, player.blockZ)
				player.teleportTo(level, player.x, top + 1.0, player.z, setOf(), 0f, 0f)
				player.lookAt(EntityAnchorArgument.Anchor.EYES, player.eyePosition.add(to.x * 100.0, 12.0, to.z * 100.0))
			}
			waitTicks(80)
			for (n in 0 until 9) { takeScreenshot("strike_$n"); waitTicks(if (n < 5) 20 else 14) }
			waitTicks(60)
			takeScreenshot("strike_dead")
			val key = PlanetSurfaces.key("${death.star.toULong().toString(16)}_${world.path}")
			onServer { server ->
				check(GalaxyWorld.isGone(server, key.location().toString())) { "Not known as gone" }
				check(!server.playerList.players.first().isAlive) { "Lived through it" }
			}
			runOnClient { it.screen!!.children().filterIsInstance<Button>().first().onPress() }
			waitTicks(60)
			takeScreenshot("strike_back")
			onServer { server ->
				check(server.getLevel(key) == null) { "${world.name}'s ground's still there" }
				val back = server.playerList.players.first()
				check(back.isAlive && back.level().dimension() == Level.OVERWORLD) { "Not back in the overworld" }
				back.persistentData.putString("astronautics_left", key.location().toString())
				back.invulnerableTime = 0
				NeoForge.EVENT_BUS.post(PlayerEvent.PlayerLoggedInEvent(back))
				check(!back.isAlive) { "Left the game there, and spared" }
			}
		}
	}

	/** A star about to explode is told of as you come to it, marked on the maps and counted down; and for an hour its radiation's in the open of its neighbours' worlds, not under rock. */
	@ClientGameTest
	fun ClientGameTestContext.starWarned() {
		if (!ClientTestInput.selected("starWarned")) return
		withTestWorld(seed = "astronautics", ponderflat = false, sceneView = false) {
			val galaxy = computeOnClient { GalaxyWorld.client!! }
			fun ground(star: Star) = galaxy.system(star).planets.firstOrNull { !it.build.giant && (it.orbit.a < Wreck.BREAKS || galaxy.deaths.of(star.id) == null) }
			val (death, world, near) = galaxy.deaths.all.filter { it.sort === DeathSort.COLLAPSE && it.years > 5.0 }.sortedBy { it.years }.firstNotNullOf { death ->
				val world = ground(galaxy.star(death.star)!!) ?: return@firstNotNullOf null
				galaxy.near(death.place[0], death.place[1], death.place[2], 20.0).firstOrNull { galaxy.deaths.of(it.id) == null && ground(it) != null }?.let { Triple(death, world, it) }
			}
			val yearly = AstronauticsConfig.Server.Galaxy.yearsPerTick
			fun at(years: Double) = onServer { server -> server.worldData.overworldData().setGameTime((years / yearly).toLong()) }
			fun land(star: Long, path: String) = onServer { server ->
				val of = GalaxyWorld.of(server)
				val level = PlanetSurfaces.surface(server, star, of.system(of.star(star)!!).body(path)!!)!!
				val player = server.playerList.players.first()
				level.getChunk(0, 0)
				player.teleportTo(level, 0.5, level.getHeight(Heightmap.Types.MOTION_BLOCKING, 0, 0) + 1.0, 0.5, setOf(), 0f, 0f)
			}
			check(computeOnClient { GalaxyWorld.doomed.isEmpty() }) { "Known before anyone's been there" }
			// (An hour and five minutes before, in creative: then nine minutes.)
			at(death.years - 65 * 60 * 20 * yearly)
			land(death.star, world.path)
			waitTicks(100)
			check(computeOnClient { death.star in GalaxyWorld.doomed }) { "Not known by one who's there" }
			takeScreenshot("warned_told")
			val shown = computeOnClient { MapScreen(MapClient.here).also { screen -> it.setScreen(screen) } }
			runOnClient { shown.toSystem(far = true) }
			waitTicks(60)
			check(computeOnClient { it.screen === shown }) { "The map's closed itself" }
			takeScreenshot("warned_system")
			val map = computeOnClient { GalaxyMapScreen(galaxy).also { screen -> it.setScreen(screen) } }
			runOnClient { map.look(death.place[0], death.place[1], death.place[2], 60.0, 0.6) }
			waitTicks(100)
			takeScreenshot("warned_galaxy")
			runOnClient { it.setScreen(null) }
			at(death.years - 9 * 60 * 20 * yearly)
			waitTicks(60)
			takeScreenshot("warned_counted")
			// (Its light at a neighbour's.)
			val far = sqrt((0..2).sumOf { k -> (death.place[k] - galaxy.position(near, 0.0)[k]).pow(2) })
			at(death.years + far + 0.5)
			land(near.id, ground(near)!!.path)
			onServer { server -> server.playerList.players.first().let { it.setGameMode(GameType.SURVIVAL); it.health = it.maxHealth; it.foodData.foodLevel = 10 } }
			for (i in 0 until 26) { waitTicks(5); if (computeOnClient { it.player!!.health < 20f }) break }
			waitTicks(3)
			val open = computeOnClient { it.player!!.health }
			takeScreenshot("warned_radiation")
			check(open < 20f) { "No radiation in the open, $far light years off" }
			onServer { server ->
				val player = server.playerList.players.first()
				for (p in BlockPos.betweenClosed(player.blockPosition().offset(-2, 3, -2), player.blockPosition().offset(2, 3, 2))) player.serverLevel().setBlockAndUpdate(p, Blocks.OBSIDIAN.defaultBlockState())
				player.health = 20f
			}
			waitTicks(130)
			check(computeOnClient { it.player!!.health } == 20f) { "Radiation under rock" }
			at(death.years + far + 3.5)
			onServer { server -> server.playerList.players.first().let { p -> for (q in BlockPos.betweenClosed(p.blockPosition().offset(-2, 3, -2), p.blockPosition().offset(2, 3, 2))) p.serverLevel().setBlockAndUpdate(q, Blocks.AIR.defaultBlockState()) } }
			waitTicks(130)
			check(computeOnClient { it.player!!.health } == 20f) { "Radiation hours after" }
		}
	}
}
