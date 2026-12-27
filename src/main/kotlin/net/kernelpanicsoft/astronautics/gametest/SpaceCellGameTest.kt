package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.Grid
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.world.DynamicDimensions
import net.kernelpanicsoft.astronautics.world.AstronauticsDimensions
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage
import kotlin.math.abs
import kotlin.math.sqrt

/** The galaxy's space cells as dimensions (SpaceDimensions): faces made into portals to their neighbours on approach. */
@Suppress("unused")
class SpaceCellGameTest {
	/**
	 * Home's cell: its dimension made (of the space type); a player's place near one face makes that face's portal and the
	 * neighbour's dimension. The portal faces into the cell and takes a point on the face to the same place in light years
	 * in the neighbour's blocks. Removed after (portals, dimensions, files).
	 */
	@GameTest(template = SMALL, batch = "astronautics_space_cells", timeoutTicks = 60)
	fun GameTestHelper.facesLeadToTheirNeighbours() {
		val server = level.server
		var tick = 0
		val made = ArrayList<ResourceKey<Level>>()
		onEachTick {
			tick++
			if (tick == 2) {
				val galaxy = GalaxyWorld.of(server)
				val id = galaxy.home.id
				val home = SpaceDimensions.level(server, galaxy, id)
				made += home.dimension()
				assertTrue(home.dimensionTypeRegistration().`is`(AstronauticsDimensions.SPACE), "the cell's level isn't of the space type")
				val cell = galaxy.spaceCells.cell(id)!!
				val face = cell.faces.first()
				// (A place on the face (its corners' middle), and just inside it.)
				val c = DoubleArray(3) { k -> face.corners.sumOf { it[k] } / face.corners.size }
				val inside = DoubleArray(3) { c[it] - face.normal[it] * 1e-6 }
				SpaceDimensions.approach(home, SpaceDimensions.toBlocks(galaxy, cell, inside))
				val there = SpaceDimensions.key(galaxy, face.neighbour)
				made += there
				assertTrue(server.getLevel(there) != null, "the neighbour's dimension wasn't made")
				val portal = GlobalPortalStorage.get(home).data.firstOrNull { it.destDim == there }
				assertTrue(portal != null, "no portal to the neighbour")
				portal!!
				val neighbour = galaxy.spaceCells.cell(face.neighbour)!!
				val onFace = SpaceDimensions.toBlocks(galaxy, cell, c)
				val expected = SpaceDimensions.toBlocks(galaxy, neighbour, c)
				val got = portal.transformPoint(onFace)
				assertTrue(got.distanceTo(expected) < 1e-3, "a point on the face lands at $got, not $expected")
				assertTrue(portal.isInFrontOfPortal(SpaceDimensions.toBlocks(galaxy, cell, cell.centre)), "the portal doesn't face into the cell")
				assertTrue(portal.getDistanceToNearestPointInPortal(onFace) < 1.0, "the face's middle isn't in the portal's shape")
				// (Approaching again adds no second portal.)
				SpaceDimensions.approach(home, SpaceDimensions.toBlocks(galaxy, cell, inside))
				assertTrue(GlobalPortalStorage.get(home).data.count { it.destDim == there } == 1, "a second portal to the same neighbour")
				for (key in made) server.getLevel(key)?.let { l -> GlobalPortalStorage.get(l).removePortals { true } }
				for (key in made) DynamicDimensions.remove(server, key, delete = true)
			}
			if (tick == 4) {
				for (key in made) assertTrue(server.getLevel(key) == null, "a cell's dimension wasn't removed")
				succeed()
			}
		}
	}

	/**
	 * Home's system's boundary, crossed by a frame (LocalFrames) by the two maps' grids (Grid): one made in home's cell
	 * just outside the system's boundary, falling in, is in the system the moment it's crossed, as far from the star and
	 * as fast in true blocks (a second) as it was in the cell (the star's pull over that moment aside).
	 */
	@GameTest(template = SMALL, batch = "astronautics_space_systems", timeoutTicks = 200)
	fun GameTestHelper.systemBoundaryByGrids() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val id = galaxy.home.id
		val cellKey = SpaceDimensions.key(galaxy, id)
		val systemKey = SystemDimensions.key(id)
		var tick = 0
		lateinit var frame: LocalFrames.Frame
		var lastTrue = 0.0 to 0.0
		onEachTick {
			tick++
			if (tick == 1) {
				clearHomeSystem(server)
				for (f in LocalFrames.frames(server).toList()) LocalFrames.remove(server, f.id)
			}
			if (tick == 3) {
				val cellGrid = Grid.scale(galaxy, cellKey)
				val edge = SystemDimensions.boundary(galaxy.system(galaxy.home)) * Grid.scale(galaxy, systemKey) / cellGrid
				// (A hundredth of its radius outside, falling in a fortieth of it a second: across in under a second.)
				frame = LocalFrames.make(server, cellKey, doubleArrayOf(1.01 * edge, 0.0, 0.0), doubleArrayOf(-edge / 40.0, 0.0, 0.0)).first
			}
			if (tick <= 3) return@onEachTick
			val r = DoubleArray(3)
			val v = DoubleArray(3)
			frame.at(LocalFrames.now(server), r, v)
			val grid = Grid.scale(galaxy, frame.parent)
			val now = sqrt(r.sumOf { it * it }) * grid to sqrt(v.sumOf { it * it }) * grid
			if (frame.parent == systemKey) {
				CreateAstronautics.LOGGER.info("System boundary: a frame crossed at {} true blocks from the star going {} (just before: {} going {})", now.first, now.second, lastTrue.first, lastTrue.second)
				LocalFrames.remove(server, frame.id)
				clearHomeSystem(server)
				// (A tick's motion apart, at most, and its speed the same to a part in a thousand.)
				assertTrue(abs(now.first - lastTrue.first) <= lastTrue.second / 20.0 * 1.5, "crossed ${now.first} from the star, a tick after ${lastTrue.first}")
				assertTrue(abs(now.second - lastTrue.second) <= 1e-3 * lastTrue.second, "crossed going ${now.second}, a tick after ${lastTrue.second}")
				succeed()
			}
			lastTrue = now
			if (tick > 150) {
				LocalFrames.remove(server, frame.id)
				fail("the frame never crossed: in ${frame.parent.location()}")
			}
		}
	}
}

/** Home's cell and system, as an earlier run may have left them (portals and all), removed. */
internal fun clearHomeSystem(server: MinecraftServer) {
	val galaxy = GalaxyWorld.of(server)
	removeAll(server, listOf(SystemDimensions.key(galaxy.home.id), SpaceDimensions.key(galaxy, galaxy.home.id)).filter { server.getLevel(it) != null })
}

/** [keys]' dimensions removed: their portals, then them (files and all). */
internal fun removeAll(server: MinecraftServer, keys: List<ResourceKey<Level>>) {
	for (key in keys) server.getLevel(key)?.let { l -> GlobalPortalStorage.get(l).removePortals { true } }
	for (key in keys) DynamicDimensions.remove(server, key, delete = true)
}
