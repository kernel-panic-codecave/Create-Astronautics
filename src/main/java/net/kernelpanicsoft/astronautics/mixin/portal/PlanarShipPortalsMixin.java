package net.kernelpanicsoft.astronautics.mixin.portal;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.portal.Portal;

/**
 * Immersive Portals: Aeronautics' ship systems (straddling, its crossing and cut, whole-hull traversal, lasers, the
 * physics staff) work on flat portals only: an origin, two axes, a width and height. Each picks its portals by their
 * scale (1 only); a portal that isn't flat (a star system's boundary, a wormhole mouth: SpherePortalShape) reads as
 * scaled to them, so none takes it for a flat one through its centre. (A ship crosses a system's boundary through
 * flat patches tangent to it instead: BoundaryPatches.)
 */
@Mixin(targets = {
	"qouteall.imm_ptl.core.compat.sable_straddle.IPStraddleController",
	"qouteall.imm_ptl.core.compat.sable_straddle.IPStraddleCut",
	"qouteall.imm_ptl.core.compat.sable_integration.IPShipPortalTraversalImpl",
	"qouteall.imm_ptl.core.compat.sable_integration.IPLaserPortals",
	"qouteall.imm_ptl.core.compat.sable_integration.IPPhysicsStaffPortals",
}, remap = false)
public class PlanarShipPortalsMixin {
	@WrapOperation(method = "*", at = @At(value = "INVOKE", target = "Lqouteall/imm_ptl/core/portal/Portal;getScale()D"))
	private static double create_astronautics$flatOnly(Portal portal, Operation<Double> original) {
		return portal.getPortalShape().isPlanar() ? original.call(portal) : 2.0;
	}
}
