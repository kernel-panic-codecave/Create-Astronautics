package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.world.DynamicDimensions
import net.kernelpanicsoft.astronautics.world.AstronauticsDimensions
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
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
	 * Home's system: nearing its star in its cell makes its system's dimension and both boundary spheres, unscaled: the
	 * cell's takes a point on it to the same place in the system, and the system's takes it back. (Home's cell and
	 * system as an earlier run may have left them are removed first; what's made is removed before anything's judged.)
	 */
	@GameTest(template = SMALL, batch = "relativity_space_systems", timeoutTicks = 80)
	fun GameTestHelper.systemBoundary() {
		val server = level.server
		var tick = 0
		val made = ArrayList<ResourceKey<Level>>()
		val problems = ArrayList<String>()
		onEachTick {
			tick++
			if (tick == 1) clearHomeSystem(server)
			if (tick == 3) {
				val galaxy = GalaxyWorld.of(server)
				val id = galaxy.home.id
				val cell = SpaceDimensions.level(server, galaxy, id)
				made += cell.dimension()
				val r = SystemDimensions.boundary(galaxy.system(galaxy.home))
				SystemDimensions.approach(cell, Vec3(2.0 * r, 0.0, 0.0))
				val system = server.getLevel(SystemDimensions.key(id))
				if (system == null) problems += "the system's dimension wasn't made"
				else {
					made += system.dimension()
					val inward = GlobalPortalStorage.get(cell).data.filter { it.destDim == system.dimension() }
					val outward = GlobalPortalStorage.get(system).data.filter { it.destDim == cell.dimension() }
					if (inward.size != 1 || outward.size != 1) problems += "boundary spheres: ${inward.size} in the cell, ${outward.size} in the system (not one each)"
					else {
						val onSphere = Vec3(0.6, 0.0, 0.8).scale(r)
						val inside = inward[0].transformPoint(onSphere)
						if (inside.distanceTo(onSphere) >= 1e-3) problems += "into the system at $inside, not $onSphere"
						if (inward[0].scale != 1.0 || outward[0].scale != 1.0) problems += "a boundary is scaled"
						if (outward[0].transformPoint(inside).distanceTo(onSphere) >= 1e-3) problems += "back out at the wrong place"
					}
					if (!SpaceDimensions.isSpace(system)) problems += "the system isn't space"
				}
				removeAll(server, made)
			}
			if (tick == 5) {
				for (key in made) if (server.getLevel(key) != null) problems += "${key.location()} wasn't removed"
				assertTrue(problems.isEmpty(), problems.joinToString("; "))
				succeed()
			}
		}
	}
}

/** Home's cell and system, as an earlier run may have left them (portals and all), removed. */
internal fun clearHomeSystem(server: net.minecraft.server.MinecraftServer) {
	val galaxy = GalaxyWorld.of(server)
	removeAll(server, listOf(SystemDimensions.key(galaxy.home.id), SpaceDimensions.key(galaxy, galaxy.home.id)).filter { server.getLevel(it) != null })
}

/** [keys]' dimensions removed: their portals, then them (files and all). */
internal fun removeAll(server: net.minecraft.server.MinecraftServer, keys: List<ResourceKey<Level>>) {
	for (key in keys) server.getLevel(key)?.let { l -> GlobalPortalStorage.get(l).removePortals { true } }
	for (key in keys) DynamicDimensions.remove(server, key, delete = true)
}
