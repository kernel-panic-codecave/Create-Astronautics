package net.kernelpanicsoft.relativity.mixin.portal;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.kernelpanicsoft.relativity.portal.WormholeCrossing;
import net.kernelpanicsoft.relativity.portal.WormholePortal;
import net.minecraft.world.phys.Vec3;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.teleportation.TeleportationUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Immersive Portals' check whether the client's own player went through a portal this frame, and where it comes out
 * (its eye this tick and last, and where it crossed). Through a wormhole mouth: judged by the player's centre (its eye
 * path moved down to it) and to the wormhole's own exit (WormholePortal.crossing), not the portal's transform, which
 * stays what its view is drawn with. (Wormhole portals never move: the moving-portal check is left alone.)
 */
@Mixin(value = TeleportationUtil.class, remap = false)
public abstract class TeleportCrossingMixin {
	@WrapOperation(method = "checkStaticTeleportation", at = @At(value = "INVOKE", target = "Lqouteall/imm_ptl/core/portal/Portal;transformFromWorldToPortalLocal(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;"))
	private static Vec3 create_relativity$byCentre(Portal portal, Vec3 eye, Operation<Vec3> original) {
		if (!(portal instanceof WormholePortal)) return original.call(portal, eye);
		return original.call(portal, eye.subtract(0.0, WormholeCrossing.localPlayerEyeOffset.getAsDouble(), 0.0));
	}

	/** (Its eye, last tick and this.) */
	@WrapOperation(method = "checkStaticTeleportation", at = {
		@At(value = "INVOKE", target = "Lqouteall/imm_ptl/core/portal/Portal;transformPoint(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;", ordinal = 0),
		@At(value = "INVOKE", target = "Lqouteall/imm_ptl/core/portal/Portal;transformPoint(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;", ordinal = 1),
	})
	private static Vec3 create_relativity$eyeExit(Portal portal, Vec3 eye, Operation<Vec3> original) {
		if (!(portal instanceof WormholePortal wormhole)) return original.call(portal, eye);
		return wormhole.crossing(eye, WormholeCrossing.localPlayerEyeOffset.getAsDouble());
	}

	/** (Where it crossed: its centre then, as the path was judged; the eye's place there, as Immersive Portals wants.) */
	@WrapOperation(method = "checkStaticTeleportation", at = @At(value = "INVOKE", target = "Lqouteall/imm_ptl/core/portal/Portal;transformPoint(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;", ordinal = 2))
	private static Vec3 create_relativity$crossedExit(Portal portal, Vec3 centre, Operation<Vec3> original) {
		if (!(portal instanceof WormholePortal wormhole)) return original.call(portal, centre);
		return wormhole.crossingCentre(centre).add(0.0, WormholeCrossing.localPlayerEyeOffset.getAsDouble(), 0.0);
	}
}
