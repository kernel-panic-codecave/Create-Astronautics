package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.CelestialKind
import net.kernelpanicsoft.astronautics.space.SystemBodies
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.spacetime.SpacetimeField
import net.kernelpanicsoft.astronautics.spacetime.ofKind
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import org.joml.Vector3d

/** A star system's bodies as gravity (SystemBodies): in its dimension, on their rails, pulling as Newton says. */
@Suppress("unused")
class SystemBodiesGameTest {
	/**
	 * Home's system's dimension made: every star, planet and moon is a source there; and the field's pull just above
	 * Earth's globe, and far out between the planets, is every body's Newtonian pull added (GM/r²), as weak-field GR has
	 * it at rest: times 1 + 6Φ, Φ the potential there (−Σ GM/c²r: at 1 AU the Sun's −0.003, as (v/c)² for Earth's 3.5
	 * blocks a second at c = 64, so about 2% less), within 1% (the softening, under 1% just above Earth).
	 */
	@GameTest(template = SMALL, batch = "relativity_space_bodies", timeoutTicks = 200)
	fun GameTestHelper.bodiesPullAsNewtonSays() {
		val server = level.server
		clearHomeSystem(server)
		val galaxy = GalaxyWorld.of(server)
		val system = SystemDimensions.level(server, galaxy.home.id)
		try {
			val play = SystemBodies.system(system)!!
			val sources = SpacetimeField.fieldSources(system).ofKind(CelestialKind)
			assertTrue(sources.size == play.bodies.size, "${sources.size} bodies as sources, the system has ${play.bodies.size}")
			val t = SystemBodies.seconds(system)
			val earth = play.bodies.single { it.body?.overworld == true }
			val near = SystemBodies.place(play, earth, t).add(1.5 * earth.radius, 0.0, 0.0)
			val far = Vector3d(3.3 * 2000.0, 400.0, -1500.0)
			for (at in listOf(near, far)) {
				val newton = Vector3d()
				val c = net.kernelpanicsoft.astronautics.config.AstronauticsConfig.speedOfLight(system.dimension())
				var phi = 0.0
				for (body in play.bodies) {
					val d = SystemBodies.place(play, body, t).sub(at)
					val r = d.length()
					newton.add(d.mul(body.gm / (r * r * r)))
					phi -= body.gm / (c * c * r)
				}
				newton.mul(1.0 + 6.0 * phi)
				val field = SpacetimeField.acceleration(system, at, Vector3d(), Vector3d())
				val off = Vector3d(field).sub(newton).length() / newton.length()
				assertTrue(off < 0.01, "at $at the field pulls $field, Newton's (1 + 6Φ) ${newton} (${"%.1f".format(100 * off)}% off)")
			}
		} finally {
			clearHomeSystem(server)
		}
		succeed()
	}

	/**
	 * Every body's map (SphereFrames, docs/space.md: real proportions): its grid as coarse as its reach needs to fit the
	 * room (Earth's reaching some 145 of its radii); a body with ground's globe its system's times the system's grid (to
	 * its surface's rounding).
	 */
	@GameTest(template = SMALL, batch = "relativity_space_bodies", timeoutTicks = 20)
	fun GameTestHelper.mapsInTheirGrids() {
		val galaxy = GalaxyWorld.of(level.server)
		val play = SystemDimensions.play(galaxy.system(galaxy.home))
		val sf = net.kernelpanicsoft.astronautics.space.SphereFrames
		val problems = ArrayList<String>()
		for (body in play.bodies.filter { it.star < 0 }) {
			val giant = body.body?.build?.giant == true
			val map = sf.reachScale(body)
			if (sf.reachTrue(body) / map > sf.ROOM * 1.0001) problems += "${body.name}'s map reaches ${sf.reachTrue(body) / map} of its blocks, past ${sf.ROOM}"
			if (!giant && kotlin.math.abs(sf.trueRadius(body) - body.radius * sf.SYSTEM_GRID) > 64.0) problems += "${body.name}: true radius ${sf.trueRadius(body)}, not ${body.radius * sf.SYSTEM_GRID}"
			val lowOrbit = kotlin.math.sqrt(sf.gm(body) / sf.trueRadius(body))
			net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Places: {} ({}) globe {}, reach {} radii, a map at {}, low orbit {} true blocks a second, a day {} h",
				body.name, if (giant) "giant" else "ground", sf.trueRadius(body), sf.reachTrue(body) / sf.trueRadius(body), map, lowOrbit, sf.day(body) / 3600.0)
		}
		val earth = play.bodies.single { it.body?.overworld == true }
		if (kotlin.math.abs(sf.reachTrue(earth) / sf.trueRadius(earth) - 145.0) > 15.0) problems += "Earth's reach is ${sf.reachTrue(earth) / sf.trueRadius(earth)} of its radii"
		assertTrue(problems.isEmpty()) { problems.joinToString("; ") }
		succeed()
	}

	/**
	 * The Moon's map is in Earth's (SphereFrames: containerOf), its origin its offset from Earth in Earth's map's grid;
	 * a place in it carried out through Earth's map (outward, lyAt) is where that place is in the system.
	 */
	@GameTest(template = SMALL, batch = "relativity_space_bodies", timeoutTicks = 20)
	fun GameTestHelper.moonsMapIsInItsPlanets() {
		val galaxy = GalaxyWorld.of(level.server)
		val play = SystemDimensions.play(galaxy.system(galaxy.home))
		val earth = play.bodies.single { it.body?.overworld == true }
		val moon = play.bodies.first { it.parent === earth }
		val sf = net.kernelpanicsoft.astronautics.space.SphereFrames
		val moonMap = sf.mapKey(galaxy.home.id, moon.path)
		val t = SystemBodies.seconds(level)
		val r = DoubleArray(3)
		val parent = sf.origin(galaxy, { null }, moonMap, t, r, null)
		assertTrue(parent == sf.mapKey(galaxy.home.id, earth.path)) { "the Moon's map is in $parent, not Earth's" }
		val m = DoubleArray(3).also { play.position(moon, t, it) }
		val e = DoubleArray(3).also { play.position(earth, t, it) }
		val k = sf.SYSTEM_GRID / sf.reachScale(earth)
		assertTrue((0..2).all { kotlin.math.abs(r[it] - (m[it] - e[it]) * k) < 1e-3 * (1.0 + kotlin.math.abs(r[it])) }) {
			"its origin is ${r.toList()} in Earth's map, not ${(0..2).map { (m[it] - e[it]) * k }}" }
		// (A place in the Moon's map, carried out through Earth's to the system: its offset over each grid's ratio.)
		val at = net.minecraft.world.phys.Vec3(2.0 * sf.trueRadius(moon), 30.0, -40.0)
		val inMoon = net.kernelpanicsoft.astronautics.space.SpaceDimensions.lyAt(galaxy, moonMap, at, t)!!
		val ratio = sf.reachScale(earth) / sf.reachScale(moon)
		val inEarth = net.minecraft.world.phys.Vec3(r[0] + at.x / ratio, r[1] + at.y / ratio, r[2] + at.z / ratio)
		val inSystem = net.kernelpanicsoft.astronautics.space.SpaceDimensions.lyAt(galaxy, SystemDimensions.key(galaxy.home.id),
			inEarth.scale(1.0 / k).add(e[0], e[1], e[2]))!!
		assertTrue((0..2).all { kotlin.math.abs(inMoon[it] - inSystem[it]) < 1e-12 }) { "in light years ${inMoon.toList()} against ${inSystem.toList()}" }
		succeed()
	}

	/**
	 * Mars's map is on its rails (its place and velocity in the system); a place in it carried out is that over the
	 * system's grid from it there; and a frame in it falls round Mars (LocalFrames.pull: its true GM in the map's grid).
	 */
	@GameTest(template = SMALL, batch = "relativity_space_bodies", timeoutTicks = 20)
	fun GameTestHelper.mapFollowsItsPlanet() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val play = SystemDimensions.play(galaxy.system(galaxy.home))
		val mars = play.body("4")!!
		val sf = net.kernelpanicsoft.astronautics.space.SphereFrames
		val map = sf.mapKey(galaxy.home.id, "4")
		val t = SystemBodies.seconds(level)
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		val parent = sf.origin(galaxy, { null }, map, t, r, v)
		val place = SystemBodies.place(play, mars, t)
		val velocity = DoubleArray(3).also { play.velocity(mars, t, it) }
		assertTrue(parent == SystemDimensions.key(galaxy.home.id)) { "its map's parent is $parent" }
		assertTrue(Vector3d(r[0], r[1], r[2]).distance(place) < 1e-6 && (0..2).all { kotlin.math.abs(v[it] - velocity[it]) < 1e-9 }) {
			"its map's at ${r.toList()} moving ${v.toList()}; Mars at $place moving ${velocity.toList()}" }
		val grid = sf.reachScale(mars)
		val at = net.minecraft.world.phys.Vec3(1.5 * sf.trueRadius(mars) / grid, 10.0, -20.0)
		val inMap = net.kernelpanicsoft.astronautics.space.SpaceDimensions.lyAt(galaxy, map, at, t)!!
		val inSystem = net.kernelpanicsoft.astronautics.space.SpaceDimensions.lyAt(galaxy, SystemDimensions.key(galaxy.home.id),
			at.scale(grid / sf.SYSTEM_GRID).add(place.x, place.y, place.z))!!
		assertTrue((0..2).all { kotlin.math.abs(inMap[it] - inSystem[it]) < 1e-12 }) { "in light years ${inMap.toList()} against ${inSystem.toList()}" }
		val pull = net.kernelpanicsoft.astronautics.space.LocalFrames.pull(server, map)
		val expected = sf.gm(mars) / (grid * grid * grid)
		assertTrue(kotlin.math.abs(pull - expected) < 1e-9 * expected) { "a frame in Mars's map falls round $pull, not $expected" }
		succeed()
	}

	/**
	 * The planet ↔ space boundary (SurfaceCrossing), with Earth: a loose thing in a frame over its shell falling in through
	 * it comes out just under the overworld's top plane, at the map's place that was under it (its own latitude and
	 * longitude, going straight in), still going down; one going up through the plane comes out in a frame over that
	 * place's own latitude and longitude, as high over the shell as it went over the plane, still going out. (Places
	 * and motions from Earth's centre: a frame's origin's and its own in it.)
	 */
	@GameTest(template = SMALL, batch = "relativity_space_bodies", timeoutTicks = 400)
	fun GameTestHelper.throughTheShell() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val play = SystemDimensions.play(galaxy.system(galaxy.home))
		val earth = play.bodies.single { it.body?.overworld == true }
		val sf = net.kernelpanicsoft.astronautics.space.SphereFrames
		val frames = net.kernelpanicsoft.astronautics.space.LocalFrames
		val map = sf.mapKey(galaxy.home.id, earth.path)
		val grid = net.kernelpanicsoft.astronautics.space.Grid.scale(galaxy, map)
		val overworld = server.overworld()
		val shape = net.kernelpanicsoft.astronautics.space.GlobeMaps.shapeOf(earth)
		val shell = sf.trueRadius(earth) + net.kernelpanicsoft.astronautics.space.SurfaceCrossing.shellHeight(overworld)
		val top = net.kernelpanicsoft.astronautics.space.SurfaceCrossing.top(overworld).toDouble()
		// (A loose thing, which moves as it's set going (a mob with no AI doesn't move at all), never picked up.)
		fun pig(level: net.minecraft.server.level.ServerLevel, at: net.minecraft.world.phys.Vec3, motion: net.minecraft.world.phys.Vec3) =
			net.minecraft.world.entity.item.ItemEntity(level, at.x, at.y, at.z, net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STONE)).also {
				it.isNoGravity = true
				it.setNeverPickUp()
				it.moveTo(at.x, at.y - it.bbHeight / 2.0, at.z)
				it.deltaMovement = motion
				level.addFreshEntity(it)
			}
		/** [e]'s middle from Earth's centre (true blocks), and how it moves (a tick): its frame's origin's and its own. */
		fun fromCentre(e: net.minecraft.world.entity.Entity): Pair<net.minecraft.world.phys.Vec3, net.minecraft.world.phys.Vec3> {
			val f = frames.frame(server, e.level().dimension())!!
			val r = DoubleArray(3)
			val v = DoubleArray(3)
			f.at(SystemBodies.seconds(e.level()), r, v)
			val c = e.position().add(0.0, e.bbHeight / 2.0, 0.0)
			return net.minecraft.world.phys.Vec3(r[0] * grid + c.x, r[1] * grid + c.y, r[2] * grid + c.z) to
				e.deltaMovement.add(v[0] * grid / 20.0, v[1] * grid / 20.0, v[2] * grid / 20.0)
		}
		/** The map's place under [at] (from Earth's centre: its own latitude and longitude) at play time [t]. */
		fun under(at: net.minecraft.world.phys.Vec3, t: Double): Pair<Double, Double> {
			val own = net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart.toPlanet(doubleArrayOf(at.x, at.y, at.z), sf.spin(play, earth, t))
			val l = kotlin.math.sqrt(own[0] * own[0] + own[1] * own[1] + own[2] * own[2])
			val lambda = kotlin.math.atan2(own[2], own[0])
			val u = -lambda / (2 * Math.PI); val v = 0.5 - kotlin.math.asin(own[1] / l) / Math.PI
			return (u - kotlin.math.floor(u)) to v
		}
		val way = net.minecraft.world.phys.Vec3(0.6, 0.35, -0.72).normalize()
		val start = way.scale(shell + 30.0)
		// (A frame there, at rest in Earth's map for now (Earth's pull barely moves it in the test's seconds): the thing
		// at its origin, going straight in.)
		val (frame, inFrame) = frames.make(server, map, doubleArrayOf(start.x / grid, start.y / grid, start.z / grid), DoubleArray(3))
		// (Its way in loaded, a little past the shell: it goes −x, −y, +z.)
		val path = (-4..1).flatMap { x -> (-1..4).map { z -> net.minecraft.world.level.ChunkPos(x, z) } }
		for (c in path) inFrame.setChunkForced(c.x, c.z, true)
		val down = pig(inFrame, net.minecraft.world.phys.Vec3.ZERO, way.scale(-1.0))
		val upFrom = net.minecraft.world.phys.Vec3(absolutePos(net.minecraft.core.BlockPos(1, 1, 1)).x + 0.5, top - 6.0, absolutePos(net.minecraft.core.BlockPos(1, 1, 1)).z + 0.5)
		var up: net.minecraft.world.entity.Entity? = null
		var leftAt = Double.NaN
		/** How far apart two places on the map are, round it. */
		fun apart(a: Double, b: Double) = kotlin.math.abs(((a - b) % 1.0 + 1.5) % 1.0 - 0.5)
		var lastUnder: Pair<Double, Double>? = null
		var landed = false
		val problems = ArrayList<String>()
		fun finish() {
			for (c in path) inFrame.setChunkForced(c.x, c.z, false)
			for (f in frames.frames(server).filter { it.parent == map }.toList()) frames.remove(server, f.id)
			assertTrue(problems.isEmpty()) { problems.joinToString("; ") }
			succeed()
		}
		onEachTick {
			if (!landed) {
				if (!down.isRemoved && down.level() === inFrame) {
					lastUnder = under(fromCentre(down).first, SystemBodies.seconds(inFrame))
					return@onEachTick
				}
				val arrived = overworld.getEntity(down.uuid) ?: return@onEachTick
				landed = true
				val (u, v) = lastUnder ?: (0.0 to 0.0)
				val x = shape.centreX - shape.half + u * shape.side
				val z = shape.centreZ - shape.halfZ + v * shape.sideZ
				val at = arrived.position().add(0.0, arrived.bbHeight / 2.0, 0.0)
				net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Down through the shell: under ({}, {}), to ({}, {}); came out at {} moving {}", u, v, x, z, at, arrived.deltaMovement)
				// (Read a tick before it crossed: the planet's turned a tick's worth since, some 12 blocks at its true size.)
				if (kotlin.math.abs(at.x - x) > 200.0 || kotlin.math.abs(at.z - z) > 64.0) problems += "came down at (${at.x}, ${at.z}), not under where it was (${x}, ${z})"
				// (As far under as it was past the shell, a tick's fall at most, and a little more; found a tick or two after.)
				if (at.y > top || at.y < top - 12.0) problems += "came down at y ${at.y}, not just under the top plane ($top)"
				// (Straight in, at rest over the turning ground but for that: down, and drifting west over the ground (−x),
				// the ground's speed under it.)
				val groundSpeed = net.kernelpanicsoft.astronautics.space.SurfaceCrossing.ground(way.scale(shell), sf.day(earth)).length()
				val drift = net.minecraft.world.phys.Vec3(arrived.deltaMovement.x, 0.0, arrived.deltaMovement.z)
				if (arrived.deltaMovement.y >= 0.0) problems += "came down moving ${arrived.deltaMovement}, not down"
				if (kotlin.math.abs(drift.length() - groundSpeed) > 0.3 * groundSpeed || drift.x > -0.7 * drift.length())
					problems += "came down drifting $drift over the ground, not west at $groundSpeed a tick"
				arrived.discard()
				up = pig(overworld, upFrom, net.minecraft.world.phys.Vec3(0.0, 1.0, 0.0))
				return@onEachTick
			}
			val rising = up ?: return@onEachTick
			if (!rising.isRemoved && rising.level() === overworld) return@onEachTick
			if (leftAt.isNaN()) leftAt = SystemBodies.seconds(overworld)
			val arrived = frames.frames(server).filter { it.parent == map }.firstNotNullOfOrNull { f -> server.getLevel(f.key)?.getEntity(rising.uuid) } ?: return@onEachTick
			val (at, moving) = fromCentre(arrived)
			val u = (upFrom.x - (shape.centreX - shape.half)) / shape.side
			val v = (upFrom.z - (shape.centreZ - shape.halfZ)) / shape.sideZ
			// (Where it came out over as the planet was turned when it left: it may be found a few ticks after.)
			val (au, av) = under(at, leftAt)
			net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Up through the plane: from ({}, {}), map ({}, {}); came out at {} over ({}, {}), {} from the centre, moving {}",
				upFrom.x, upFrom.z, u, v, at, au, av, at.length(), moving)
			if (apart(au, u) + apart(av, v) > 1e-4) problems += "came out over ($au, $av), not ($u, $v)"
			// (Just over the shell as it came out, and out a block a tick since: found a tick or more after.)
			val since = 20.0 * (SystemBodies.seconds(overworld) - leftAt)
			if (at.length() < shell || at.length() > shell + 6.0 + 1.1 * since) problems += "came out ${at.length()} from the centre, not just over the shell ($shell), $since ticks since"
			// (Out, and across the way out as the ground.)
			val out = at.normalize()
			val ground = net.kernelpanicsoft.astronautics.space.SurfaceCrossing.ground(at, sf.day(earth))
			val across = moving.subtract(out.scale(moving.dot(out)))
			// (Out at its block a tick, less what the air under the plane took of it, and slowed by the planet's pull since: it's
			// found some seconds after, near its height's top or past it.)
			val slowed = sf.gm(earth) / at.lengthSqr() / 400.0 * since
			net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Up through the plane: {} ticks since, going out at {}, slowed by {}", since, moving.dot(out), slowed)
			if (moving.dot(out) + slowed !in 0.8..1.05) problems += "came out moving $moving, ${moving.dot(out)} out, not a block a tick less $slowed in $since ticks"
			if (across.distanceTo(ground) > 0.12 * ground.length()) problems += "came out moving $moving, $across across the way out, not the ground's $ground"
			arrived.discard()
			finish()
		}
	}

	/**
	 * Globes' maps (GlobeMaps) are made off the server's thread, and let go of when it stops (as leaving a world does):
	 * one asked for is made; after cancelAll (what stopping does) one being made stops within a couple of seconds and
	 * nothing's kept, so a world left never waits on its maps, nor the next one gets them. (Timed by the clock, not
	 * ticks: the test server ticks as fast as it can when idle, hundreds a second, while the map's made off its thread.)
	 */
	@GameTest(template = SMALL, batch = "relativity_space_bodies", timeoutTicks = 1_000_000)
	fun GameTestHelper.globeMapsStopWithTheServer() {
		val server = level.server
		val home = GalaxyWorld.of(server).home.id
		val folder = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("data/astronautics/globes")
		// (Made afresh, not read back from an earlier run's file.)
		for (path in listOf("4", "2")) java.nio.file.Files.deleteIfExists(folder.resolve("${java.lang.Long.toHexString(home)}_$path.map"))
		val mars = net.kernelpanicsoft.astronautics.space.GlobeMaps.map(server, home, "4")!!
		var venus: java.util.concurrent.CompletableFuture<net.kernelpanicsoft.astronautics.space.GlobeMaps.Map>? = null
		var cancelledAt = 0L
		val asked = System.nanoTime()
		onEachTick {
			if (venus == null) {
				if (!mars.isDone) {
					assertTrue(System.nanoTime() - asked < 120_000_000_000L) { "Mars's map isn't made 2 minutes after it was asked for" }
					return@onEachTick
				}
				val made = mars.join()
				assertTrue(made.width == net.kernelpanicsoft.astronautics.space.GlobeMaps.WIDE && made.height == net.kernelpanicsoft.astronautics.space.GlobeMaps.HIGH) { "Mars's map is ${made.width} by ${made.height}" }
				venus = net.kernelpanicsoft.astronautics.space.GlobeMaps.map(server, home, "2")!!
				net.kernelpanicsoft.astronautics.space.GlobeMaps.cancelAll()
				cancelledAt = System.nanoTime()
				return@onEachTick
			}
			if (!venus!!.isDone) {
				assertTrue(System.nanoTime() - cancelledAt < 5_000_000_000L) { "Venus's map's still being made 5 s after it was let go" }
				return@onEachTick
			}
			val ms = (System.nanoTime() - cancelledAt) / 1_000_000
			net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Globe maps: Mars's made; Venus's let go, done {} ms after (cancelled: {})", ms, venus!!.isCompletedExceptionally)
			assertTrue(venus!!.isCompletedExceptionally) { "Venus's map was made after all" }
			assertTrue(!net.kernelpanicsoft.astronautics.space.GlobeMaps.anyKept()) { "maps are still kept" }
			succeed()
		}
	}
}
