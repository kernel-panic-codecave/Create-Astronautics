package net.kernelpanicsoft.astronautics.space

import net.minecraft.server.level.ServerLevel
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.level.LevelEvent
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage

/**
 * Ships' old patches through a planet's boundary (pairs of flat portals they straddled): gone, a ship crossing whole
 * now (SurfaceCrossing). Old worlds' patches are taken away as they load.
 */
object BoundaryPatches {
	const val TAG = "astronautics:system_boundary_patch"

	fun init() {
		NeoForge.EVENT_BUS.addListener<LevelEvent.Load> { event ->
			val level = event.level as? ServerLevel ?: return@addListener
			val storage = GlobalPortalStorage.get(level)
			if (storage.data.any { it.portalTag == TAG }) storage.removePortals { it.portalTag == TAG }
		}
	}
}
