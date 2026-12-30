package net.kernelpanicsoft.astronautics.mixin.compat.ip_aeronautics;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import qouteall.imm_ptl.core.compat.create_integration.IPCreateShipContraptions;

import java.util.Map;
import java.util.UUID;

/** The contraptions Immersive Portals last found on each ship, which keep the ship and its level ({@code LeftWorlds} lets go of them). */
@Mixin(value = IPCreateShipContraptions.class, remap = false)
public interface ShipContraptionsAccessor {
	@Accessor("FOUND")
	static Map<UUID, ?> astronautics$found() { throw new AssertionError(); }
}
