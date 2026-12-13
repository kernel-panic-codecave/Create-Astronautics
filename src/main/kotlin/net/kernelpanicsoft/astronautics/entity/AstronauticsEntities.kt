package net.kernelpanicsoft.astronautics.entity

import dev.nyon.klf.MOD_BUS
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.portal.WormholePortal
import net.minecraft.core.registries.Registries
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.MobCategory
import net.neoforged.neoforge.registries.DeferredHolder
import net.neoforged.neoforge.registries.DeferredRegister
import net.kernelpanicsoft.astronautics.space.CellFacePortal
import qouteall.imm_ptl.core.portal.Portal

object AstronauticsEntities {
	private val REGISTER: DeferredRegister<EntityType<*>> = DeferredRegister.create(Registries.ENTITY_TYPE, CreateAstronautics.MOD_ID)

	/** Tracked far out (32 chunks): big holes bend light and pull from well beyond normal entity range. */
	val BLACK_HOLE: DeferredHolder<EntityType<*>, EntityType<BlackHoleEntity>> = REGISTER.register("black_hole") { ->
		EntityType.Builder.of(::BlackHoleEntity, MobCategory.MISC)
			.sized(1f, 1f)
			.clientTrackingRange(32)
			.updateInterval(10)
			.fireImmune()
			.build("black_hole")
	}

	/** A wormhole mouth's portal (Immersive Portals: what's round its twin shows on it; WormholePortal). */
	val WORMHOLE_PORTAL: DeferredHolder<EntityType<*>, EntityType<WormholePortal>> = REGISTER.register("wormhole_portal") { ->
		Portal.createPortalEntityType { type, level -> WormholePortal(type, level) }
	}

	/** A space cell's face (SpaceDimensions): a portal to the neighbouring cell's dimension. */
	val CELL_FACE_PORTAL: DeferredHolder<EntityType<*>, EntityType<CellFacePortal>> = REGISTER.register("cell_face_portal") { ->
		Portal.createPortalEntityType { type, level -> CellFacePortal(type, level) }
	}

	/** A sphere of influence's edge (SphereEdges): a scaled sphere portal between its grid and the one it's in. */
	val SPHERE_EDGE_PORTAL: DeferredHolder<EntityType<*>, EntityType<net.kernelpanicsoft.astronautics.space.SphereEdgePortal>> = REGISTER.register("sphere_edge_portal") { ->
		Portal.createPortalEntityType { type, level -> net.kernelpanicsoft.astronautics.space.SphereEdgePortal(type, level) }
	}

	/** A planet's boundary's view (SurfacePortals): its ceiling, or its shell. */
	val SURFACE_PORTAL: DeferredHolder<EntityType<*>, EntityType<net.kernelpanicsoft.astronautics.space.SurfacePortal>> = REGISTER.register("surface_portal") { ->
		Portal.createPortalEntityType { type, level -> net.kernelpanicsoft.astronautics.space.SurfacePortal(type, level) }
	}

	fun register() {
		REGISTER.register(MOD_BUS)
	}
}
