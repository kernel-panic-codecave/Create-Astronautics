package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.physics.galaxy.StarSystem
import net.kernelpanicsoft.astronautics.space.GlobeMaps
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SurfaceCrossing
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import kotlin.math.floor

/** Real proportions hold for the procedural systems too, not only home's (docs/space.md: real proportions). */
@Suppress("unused")
class ProceduralPlacesGameTest {
	/**
	 * Every system with planets in the cells round home's (up to [SYSTEMS]), laid out as play has it, and each body's
	 * places (SphereFrames) checked against what the scheme needs: the system uncompressed in its map; a surface that fits
	 * a world; a globe and its shell inside its sphere; a moon's orbit and reach inside its planet's reach, and outside
	 * its planet's true-size sphere if that's inside a map (else it'd be in two places). What breaks is counted by kind,
	 * with the worst case of each logged.
	 */
	@GameTest(template = SMALL, batch = "relativity_procedural_places", timeoutTicks = 200)
	fun GameTestHelper.proceduralSystemsFit() {
		val galaxy = GalaxyWorld.of(level.server)
		val at = DoubleArray(3).also { galaxy.position(galaxy.home, 0.0, it) }
		val s = galaxy.cellSize
		val (cx, cy, cz) = at.map { floor(it / s).toInt() }
		val systems = ArrayList<StarSystem>()
		search@ for (r in 0..12) for (dx in -r..r) for (dy in -1..1) for (dz in -r..r) {
			if (maxOf(kotlin.math.abs(dx), kotlin.math.abs(dz)) != r) continue
			for (star in galaxy.cell(cx + dx, cy + dy, cz + dz)) {
				val system = galaxy.system(star)
				if (system.planets.isNotEmpty()) systems += system
				if (systems.size >= SYSTEMS) break@search
			}
		}
		val counts = LinkedHashMap<String, Int>()
		val worst = HashMap<String, Pair<Double, String>>()
		fun flag(kind: String, how: Double, what: String) {
			counts.merge(kind, 1, Int::plus)
			if (how > (worst[kind]?.first ?: Double.NEGATIVE_INFINITY)) worst[kind] = how to what
		}
		var bodies = 0
		var maps = 0
		var nested = 0
		var moonsInSpheres = 0
		for (system in systems) {
			val play = SystemDimensions.play(system)
			val name = system.name
			if (play.compression < 1.0) flag("compressed", system.extentAu, "$name: farthest ${system.extentAu} AU, power ${play.compression}")
			for (body in play.bodies.filter { it.star < 0 }) {
				bodies++
				val giant = body.body?.build?.giant == true
				val radius = SphereFrames.trueRadius(body)
				val parent = SphereFrames.parentOf(play, body)
				if (SphereFrames.hasMap(body)) {
					maps++
					if (parent != null) nested++
				}
				if (!giant) {
					val half = GlobeMaps.shapeOf(body).half.toDouble()
					if (half > WORLD) flag("surface too wide", half, "${body.name} in $name: half its surface $half blocks (radius ${body.radius} of Earth's)")
				}
				// (A body with ground's globe and shell inside its sphere, with room for low orbit; a giant's none, only a map.)
				if (giant != !SphereFrames.hasSphere(body) || giant && !SphereFrames.hasMap(body)) flag("giant with a sphere, or ground without", 1.0, "${body.name} in $name")
				val top = 1.5 * radius + (SurfaceCrossing.PLANE + 64).toDouble()
				if (!giant && top >= SphereFrames.sphereReach(play, body)) flag("globe outgrows its sphere",
					top / SphereFrames.sphereReach(play, body), "${body.name} in $name: globe $radius, sphere ${SphereFrames.sphereReach(play, body)}")
				if (parent != null && SphereFrames.inPlanetsSphere(play, body)) moonsInSpheres++
				if (parent != null) moonChecks(play, body, parent, name, ::flag)
			}
		}
		val summary = counts.entries.joinToString("; ") { (kind, n) -> "$kind ×$n (worst: ${worst[kind]!!.second})" }
		CreateAstronautics.LOGGER.info("Procedural places: {} systems, {} bodies, {} with maps ({} moons'), {} moons in their planets' spheres; {}", systems.size, bodies, maps, nested, moonsInSpheres,
			summary.ifEmpty { "nothing breaks" })
		assertTrue(systems.size >= 50) { "only ${systems.size} systems with planets found" }
		assertTrue(counts.isEmpty()) { summary }
		succeed()
	}

	/** [moon]'s orbit round [planet] against [planet]'s places (true blocks): inside its reach, and wholly in or out of its sphere if that's in a map. */
	private fun moonChecks(play: PlaySystem, moon: PlayBody, planet: PlayBody, name: String, flag: (String, Double, String) -> Unit) {
		val o = moon.orbit ?: return
		val grid = SphereFrames.SYSTEM_GRID
		val apo = o.a * (1.0 + o.e) * grid
		val peri = o.a * (1.0 - o.e) * grid
		val reach = SphereFrames.reachTrue(moon)
		if (apo + reach > SphereFrames.reachTrue(planet)) flag("moon outside its planet's reach", (apo + reach) / SphereFrames.reachTrue(planet),
			"${moon.name} in $name: out to ${apo + reach}, ${planet.name}'s reach ${SphereFrames.reachTrue(planet)}")
		val sphere = SphereFrames.sphereReach(play, planet)
		if (SphereFrames.hasSphere(planet) && SphereFrames.hasMap(planet) && peri - reach < sphere && apo + reach > sphere) flag("moon across its planet's sphere's edge",
			1.0, "${moon.name} in $name: ${peri - reach} to ${apo + reach}, ${planet.name}'s sphere $sphere")
		if (peri < SphereFrames.trueRadius(planet) + SphereFrames.trueRadius(moon)) flag("moon grazes its planet", SphereFrames.trueRadius(planet) / peri,
			"${moon.name} in $name: periapsis $peri, ${planet.name}'s globe ${SphereFrames.trueRadius(planet)}")
	}

	companion object {
		/** How many systems with planets it looks at. */
		const val SYSTEMS = 400

		/** The most half a surface may span (blocks): inside the world's border with room to spare. */
		const val WORLD = 14_000_000.0
	}
}
