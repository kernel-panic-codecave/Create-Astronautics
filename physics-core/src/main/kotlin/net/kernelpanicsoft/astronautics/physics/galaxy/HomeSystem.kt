package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI

/**
 * The home system, modelled on ours: the eight planets on their real (J2000) orbits, the larger moons, the asteroid
 * belt and the Kuiper belt — and Vulkan, a hell world of our own inside Mercury's (what Vulcan would have been: a
 * scorched, toxic super-Earth). Earth is the overworld. Distances and sizes are the real ones here; how they're scaled
 * for play is the world's business.
 */
object HomeSystem {
	private fun deg(d: Double) = d * PI / 180.0

	/**
	 * A planet from its elements: [a] AU, [e], inclination [i], node [node], longitude of perihelion [perihelion] and
	 * mean longitude [longitude] at J2000 (degrees).
	 */
	private fun orbit(a: Double, e: Double, i: Double, node: Double, perihelion: Double, longitude: Double, mass: Double) =
		KeplerOrbit(a, e, deg(i), deg(node), deg(perihelion - node), deg(longitude - perihelion), 1.0, mass * StarSystem.EARTH_MASS)

	private fun moon(path: String, name: String, build: BodyBuild, planetClass: PlanetClass, a: Double, e: Double, i: Double, mass: Double,
		radius: Double, planetMass: Double, phase: Double) =
		Body(path, name, build, planetClass, mass, radius,
			KeplerOrbit(a, e, deg(i), 0.0, 0.0, deg(phase), planetMass * StarSystem.EARTH_MASS, mass * StarSystem.EARTH_MASS), emptyList())

	fun of(galaxy: Galaxy): StarSystem {
		val classes = galaxy.classes
		val rocky = BodyBuild.ROCKY
		val gas = BodyBuild.GAS_GIANT
		val ice = BodyBuild.ICE_GIANT
		val planets = listOf(
			// (Our own: a scorched super-Earth just outside the Sun, where Vulcan was looked for: air of sulphur and
			// metal vapour, the ground cracked and molten. Class Y, the nether's demon world. Its path is 0 so the real
			// planets keep theirs.)
			Body("0", "Vulkan", rocky, classes.own(PlanetClass.Y), 2.2, 1.25, orbit(0.2, 0.03, 4.0, 25.0, 60.0, 15.0, 2.2), emptyList(), nether = true),
			Body("1", "Mercury", rocky, classes.own(PlanetClass.D), 0.0553, 0.383, orbit(0.387, 0.2056, 7.0, 48.3, 77.46, 252.25, 0.0553), emptyList()),
			// (Turning slowly backwards, 243 days a turn: why isn't known.)
			Body("2", "Venus", rocky, classes.own(PlanetClass.N), 0.815, 0.949, orbit(0.723, 0.0068, 3.39, 76.68, 131.6, 181.98, 0.815), emptyList(), turning = -224.7 / 243.0),
			Body("3", "Earth", rocky, classes.own(PlanetClass.M), 1.0, 1.0, orbit(1.0, 0.0167, 0.0, 0.0, 102.94, 100.46, 1.0), listOf(
				moon("3.1", "Moon", rocky, classes.own(PlanetClass.D), 0.00257, 0.0549, 5.1, 0.0123, 0.273, 1.0, 0.0),
			), overworld = true),
			Body("4", "Mars", rocky, classes.own(PlanetClass.K), 0.107, 0.532, orbit(1.524, 0.0934, 1.85, 49.56, 336.06, 355.45, 0.107), emptyList(), struck = true),
			Body("5", "Jupiter", gas, classes.own(PlanetClass.J), 317.8, 11.21, orbit(5.203, 0.0484, 1.30, 100.47, 14.73, 34.40, 317.8), listOf(
				moon("5.1", "Io", rocky, classes.own(PlanetClass.D), 0.00282, 0.004, 0.05, 0.015, 0.286, 317.8, 0.0),
				moon("5.2", "Europa", rocky, classes.own(PlanetClass.P), 0.00449, 0.009, 0.47, 0.008, 0.245, 317.8, 90.0),
				moon("5.3", "Ganymede", rocky, classes.own(PlanetClass.P), 0.00716, 0.0013, 0.2, 0.025, 0.413, 317.8, 180.0),
				moon("5.4", "Callisto", rocky, classes.own(PlanetClass.P), 0.01259, 0.0074, 0.19, 0.018, 0.378, 317.8, 270.0),
			)),
			Body("6", "Saturn", gas, classes.own(PlanetClass.J), 95.2, 9.45, orbit(9.537, 0.0539, 2.49, 113.66, 92.60, 49.94, 95.2), listOf(
				moon("6.1", "Titan", rocky, classes.own(PlanetClass.P), 0.00817, 0.0288, 0.35, 0.0225, 0.404, 95.2, 0.0),
			)),
			Body("7", "Uranus", ice, classes.own(PlanetClass.J), 14.5, 4.01, orbit(19.19, 0.0473, 0.77, 74.02, 170.95, 313.23, 14.5), emptyList()),
			Body("8", "Neptune", ice, classes.own(PlanetClass.J), 17.1, 3.88, orbit(30.07, 0.0086, 1.77, 131.78, 44.96, 304.88, 17.1), listOf(
				moon("8.1", "Triton", rocky, classes.own(PlanetClass.P), 0.00237, 0.0, 157.0, 0.00359, 0.212, 17.1, 0.0),
			)),
		)
		val belts = listOf(
			Belt("Asteroid belt", 2.1, 3.3, false),
			Belt("Kuiper belt", 30.0, 50.0, true),
		)
		return StarSystem(galaxy.home, "Sol", planets, belts, galaxy)
	}
}
