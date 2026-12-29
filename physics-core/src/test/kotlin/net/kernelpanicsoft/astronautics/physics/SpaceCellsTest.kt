package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyParameters
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyPresets
import net.kernelpanicsoft.astronautics.physics.galaxy.SeededRandom
import net.kernelpanicsoft.astronautics.physics.galaxy.SpaceCell
import net.kernelpanicsoft.astronautics.physics.galaxy.StarId
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The galaxy's space cells (SpaceCells): nearest-seed lookup, faces halfway and shared, even size where sparse. */
class SpaceCellsTest {
	private val galaxy = Galaxy(GalaxyParameters(11L, GalaxyPresets.MILKY_WAY, stars = 1e6))
	private val cells = galaxy.spaceCells

	private fun dist(a: DoubleArray, b: DoubleArray) = sqrt((a[0] - b[0]).pow(2) + (a[1] - b[1]).pow(2) + (a[2] - b[2]).pow(2))

	/** Places to test: home, the disk's middle, an arm's radius, above the disk, and the halo (sparse). */
	private val places: List<DoubleArray> by lazy {
		val r = galaxy.radius
		listOf(galaxy.position(galaxy.home, 0.0), doubleArrayOf(0.02 * r, 0.0, 0.0), doubleArrayOf(0.4 * r, 0.0, 0.1 * r),
			doubleArrayOf(0.3 * r, 0.05 * r, 0.0), doubleArrayOf(1.4 * r, 0.3 * r, 0.2 * r))
	}

	@Test
	fun theSpacingIsTheStarsRoundHome() {
		val big = Galaxy(GalaxyParameters(11L, GalaxyPresets.MILKY_WAY, stars = GalaxyPresets.MILKY_WAY_STARS)).spaceCells
		println("Space cells: spacing ${"%.2f".format(cells.spacing)} ly (Milky Way size ${"%.2f".format(big.spacing)} ly)")
		assertTrue(cells.spacing in 1.0..30.0, "spacing ${cells.spacing}")
		assertEquals(cells.spacing, big.spacing, 0.2 * cells.spacing)
	}

	@Test
	fun aPlaceIsInItsNearestSeedsCell() {
		val random = SeededRandom(3L)
		for (p in places) repeat(20) {
			val q = DoubleArray(3) { p[it] + (random.nextDouble() - 0.5) * 4.0 * cells.spacing }
			val id = cells.cellAt(q[0], q[1], q[2])
			val seed = assertNotNull(cells.seed(id))
			// (No star nor interstellar seed nearer: the stars within that distance all farther.)
			val d = dist(seed, q)
			for (star in galaxy.near(q[0], q[1], q[2], d * 0.999)) assertTrue(star.id == id, "star ${StarId.format(star.id)} nearer than its cell's seed")
		}
	}

	@Test
	fun facesAreHalfwayAndShared() {
		for (p in places) {
			val id = cells.cellAt(p[0], p[1], p[2])
			val cell = assertNotNull(cells.cell(id))
			assertTrue(cell.faces.size >= 4, "a cell of ${cell.faces.size} faces")
			for (face in cell.faces) {
				val other = assertNotNull(cells.seed(face.neighbour))
				for (c in face.corners) assertEquals(dist(c, cell.centre), dist(c, other), 1e-6 * (1.0 + dist(c, other)), "a corner not halfway")
				// (Its neighbour has a face back to it, the same plane.)
				val back = assertNotNull(cells.cell(face.neighbour)).faces.firstOrNull { it.neighbour == id }
				assertNotNull(back, "no face back from ${face.neighbour}")
				assertEquals(-face.offset, back.offset, 1e-6 * (1.0 + abs(face.offset)))
			}
			// (Inside it, every place is its.)
			val random = SeededRandom(id)
			repeat(30) {
				val q = inside(cell, random)
				assertEquals(id, cells.cellAt(q[0], q[1], q[2]), "a place inside the cell isn't in it")
			}
		}
	}

	@Test
	fun sparseSpaceHasInterstellarCellsAboutTheSpacing() {
		val far = places.last()
		val id = cells.cellAt(far[0], far[1], far[2])
		assertTrue(cells.isInterstellar(id), "the halo's cell is a star's")
		assertEquals(null, galaxy.star(id))
		val cell = assertNotNull(cells.cell(id))
		println("Space cells: an interstellar cell reaches ${"%.2f".format(cell.reach)} ly (spacing ${"%.2f".format(cells.spacing)})")
		assertTrue(cell.reach < 2.5 * cells.spacing, "an interstellar cell ${cell.reach} ly across")
		for (p in places.dropLast(1)) {
			val c = assertNotNull(cells.cell(cells.cellAt(p[0], p[1], p[2])))
			assertTrue(c.reach < 2.5 * cells.spacing, "a cell ${c.reach} ly across at (${p.joinToString()})")
		}
		assertTrue(!cells.isInterstellar(galaxy.home.id))
	}

	/** A random place inside [cell]: its centre moved toward a random corner, a random part of the way. */
	private fun inside(cell: SpaceCell, random: SeededRandom): DoubleArray {
		val corners = cell.faces.flatMap { it.corners }
		val c = corners[(random.nextDouble() * corners.size).toInt().coerceAtMost(corners.size - 1)]
		val t = 0.95 * random.nextDouble()
		return DoubleArray(3) { cell.centre[it] + (c[it] - cell.centre[it]) * t }
	}

	@Test
	fun theCentralBlackHoleHasItsMassAndItsCell() {
		val big = Galaxy(GalaxyParameters(11L, GalaxyPresets.MILKY_WAY, stars = GalaxyPresets.MILKY_WAY_STARS))
		assertEquals(4.3e6, big.core.mass, 0.01 * 4.3e6)
		// (Heavier the bigger its galaxy, and supermassive in the smallest; a 20-block ship whole at its horizon, its tide c²/r_s² a block.)
		val sizes = listOf(1.0, 1e4, 1e6, 1e8, GalaxyPresets.MILKY_WAY_STARS).map { Galaxy(GalaxyParameters(11L, GalaxyPresets.MILKY_WAY, stars = it)).core.mass }
		println("Central black holes, in suns, from the smallest galaxy up: ${sizes.map { "%.3g".format(it) }}")
		assertTrue(sizes.zipWithNext().all { (a, b) -> b > a }, "not heavier with size: $sizes")
		for (preset in GalaxyPresets.ALL) {
			val mass = Galaxy(GalaxyParameters(11L, preset, stars = 1e4)).core.mass
			assertTrue(mass >= 1e6, "a small ${preset.id}'s hole: $mass")
			assertTrue(20.0 * (3e8 / (119.8 * mass)).pow(2) < 200.0, "a ship's torn at a small ${preset.id}'s horizon")
		}
		val elliptical = Galaxy(GalaxyParameters(11L, GalaxyPresets.ELLIPTICAL, stars = 1e6))
		assertTrue(elliptical.core.mass > 3.0 * galaxy.core.mass, "an elliptical's hole isn't bigger: ${elliptical.core.mass}")
		assertEquals(StarId.CORE, cells.cellAt(1e-3, 0.0, -1e-3))
		assertTrue(!cells.isInterstellar(StarId.CORE))
		val core = assertNotNull(cells.cell(StarId.CORE))
		assertTrue(core.faces.size >= 4)
		for (face in core.faces) {
			val other = assertNotNull(cells.seed(face.neighbour))
			for (c in face.corners) assertEquals(dist(c, core.centre), dist(c, other), 1e-6 * (1.0 + dist(c, other)))
		}
	}
}
