package net.kernelpanicsoft.astronautics.space

import net.minecraft.server.level.ServerLevel
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.level.LevelEvent
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage

/**
 * A planet's boundary's old views (the ceiling's, into a sphere level): gone, spheres being maps (docs/space.md: the
 * view across the planet ↔ space boundary). What's over a surface is drawn as stand-ins, the sky fading to space's as
 * one climbs; from over the shell, the ground's its globe's and its LOD. Old worlds' views are taken away as they load.
 */
object SurfacePortals {
	const val TAG = "astronautics:surface_view"

	fun init() {
		NeoForge.EVENT_BUS.addListener<LevelEvent.Load> { event ->
			val level = event.level as? ServerLevel ?: return@addListener
			val storage = GlobalPortalStorage.get(level)
			if (storage.data.any { it.portalTag == TAG }) storage.removePortals { it.portalTag == TAG }
		}
	}
}
