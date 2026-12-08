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
	 * A planet's sphere of influence (SphereFrames): its dimension's origin is the planet's place and velocity on its
	 * rails; a place in it is where that place is in the system (so its globe's drawn round its origin); and the planet
	 * pulls in it, toward the origin, GM/r² (the field's own small corrections aside), the star's pull gone.
	 */
	@GameTest(template = SMALL, batch = "relativity_space_bodies", timeoutTicks = 100)
	fun GameTestHelper.sphereOfInfluenceFollowsItsPlanet() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val play = SystemDimensions.play(galaxy.system(galaxy.home))
		val mars = play.body("4")!!
		val sphere = net.kernelpanicsoft.astronautics.space.SphereFrames.level(server, galaxy.home.id, "4")
		try {
			val t = SystemBodies.seconds(sphere)
			val r = DoubleArray(3)
			val v = DoubleArray(3)
			val parent = net.kernelpanicsoft.astronautics.space.SphereFrames.origin(sphere, t, r, v)
			val place = SystemBodies.place(play, mars, t)
			val velocity = DoubleArray(3).also { play.velocity(mars, t, it) }
			assertTrue(parent == SystemDimensions.key(galaxy.home.id)) { "its parent is $parent" }
			assertTrue(Vector3d(r[0], r[1], r[2]).distance(place) < 1e-6 && (0..2).all { kotlin.math.abs(v[it] - velocity[it]) < 1e-9 }) {
				"its origin is at ${r.toList()} moving ${v.toList()}; Mars at $place moving ${velocity.toList()}" }
			val at = net.minecraft.world.phys.Vec3(1.5 * mars.radius, 10.0, -20.0)
			val inSphere = net.kernelpanicsoft.astronautics.space.SpaceDimensions.lyAt(galaxy, sphere, at)!!
			val inSystem = net.kernelpanicsoft.astronautics.space.SpaceDimensions.lyAt(galaxy, SystemDimensions.key(galaxy.home.id),
				at.add(place.x, place.y, place.z))!!
			assertTrue((0..2).all { kotlin.math.abs(inSphere[it] - inSystem[it]) < 1e-12 }) { "in light years ${inSphere.toList()} against ${inSystem.toList()}" }
			val probe = Vector3d(at.x, at.y, at.z)
			val pull = SpacetimeField.acceleration(sphere, probe, Vector3d(), Vector3d())
			val newton = Vector3d(probe).negate().normalize().mul(mars.gm / probe.lengthSquared())
			val off = Vector3d(pull).sub(newton).length() / newton.length()
			net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Mars's sphere: origin {}, pull at {} {} (Newton's {}, {}% off)", place, probe, pull, newton, "%.2f".format(100 * off))
			assertTrue(off < 0.05) { "Mars pulls $pull at $probe in its sphere, Newton's $newton" }
		} finally {
			net.kernelpanicsoft.astronautics.world.DynamicDimensions.remove(server, sphere.dimension(), delete = true)
		}
		succeed()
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
		val folder = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("data/create_astronautics/globes")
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
