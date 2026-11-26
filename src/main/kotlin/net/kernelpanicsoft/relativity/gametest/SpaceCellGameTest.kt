package net.kernelpanicsoft.relativity.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.relativity.galaxy.GalaxyWorld
import net.kernelpanicsoft.relativity.space.SpaceDimensions
import net.kernelpanicsoft.relativity.world.DynamicDimensions
import net.kernelpanicsoft.relativity.world.RelativityDimensions
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.Level
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage

/** The galaxy's space cells as dimensions (SpaceDimensions): faces made into portals to their neighbours on approach. */
@Suppress("unused")
class SpaceCellGameTest {
	/**
	 * Home's cell: its dimension made (of the space type); a player's place near one face makes that face's portal and the
	 * neighbour's dimension. The portal faces into the cell and takes a point on the face to the same place in light years
	 * in the neighbour's blocks. Removed after (portals, dimensions, files).
	 */
	@GameTest(template = SMALL, batch = "relativity_space_cells", timeoutTicks = 60)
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
				assertTrue(home.dimensionTypeRegistration().`is`(RelativityDimensions.SPACE), "the cell's level isn't of the space type")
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
}
