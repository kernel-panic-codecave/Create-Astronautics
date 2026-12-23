package net.kernelpanicsoft.astronautics.mixin.portal;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.chunk_loading.ChunkVisibility;
import qouteall.imm_ptl.core.portal.Portal;

/**
 * Chunks past a planet's edge loaded as far off as they'd be were it no edge. Immersive Portals loads, through a global
 * portal, round where the player would be across it, a radius less by how far off the portal is; that place is as far
 * again outside the far side, so from half the render distance off nothing of the far side came. Through a planet's edge
 * portals the radius is whole: what's in view past the edge is just what's in view before it.
 */
@Mixin(value = ChunkVisibility.class, remap = false)
public class EdgePortalLoadingMixin {
	@ModifyExpressionValue(method = "getGeneralDirectPortalLoader", at = @At(value = "INVOKE", target = "Ljava/lang/Math;floorDiv(II)I"))
	private static int astronautics$whole(int lessBy, @Local(argsOnly = true) Portal portal) {
		return PlanetSurfaces.EDGE_TAG.equals(portal.portalTag) ? 0 : lessBy;
	}
}
