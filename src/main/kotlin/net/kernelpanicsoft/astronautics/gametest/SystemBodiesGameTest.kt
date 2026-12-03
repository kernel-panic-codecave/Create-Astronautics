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
}
