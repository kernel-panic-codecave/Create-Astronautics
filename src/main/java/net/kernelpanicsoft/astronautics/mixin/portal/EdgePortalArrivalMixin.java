package net.kernelpanicsoft.astronautics.mixin.portal;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.teleportation.ServerTeleportationManager;

/**
 * What a planet's edge (PlanetSurfaces.edges) carries comes in just inside the far one. Immersive Portals carries what's
 * thrown a tick before it's there, so it'd be short of it as far as it was of this one: out where nothing need tick, and
 * a slow one stay for good.
 */
@Mixin(value = ServerTeleportationManager.class, remap = false)
public abstract class EdgePortalArrivalMixin {
	@ModifyReturnValue(method = "getRegularEntityTeleportedEyePos", at = @At("RETURN"))
	private static Vec3 astronautics$inside(Vec3 eye, Entity entity, Portal portal) {
		if (!PlanetSurfaces.EDGE_TAG.equals(portal.portalTag)) return eye;
		Vec3 in = portal.getContentDirection();
		double past = eye.subtract(portal.getDestPos()).dot(in);
		return past < 0.01 ? eye.add(in.scale(0.01 - past)) : eye;
	}
}
