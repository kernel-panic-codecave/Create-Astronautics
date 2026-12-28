package net.kernelpanicsoft.astronautics.mixin.portal;

import net.kernelpanicsoft.astronautics.world.EndPortals;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.portal.EndPortalEntity;

/** Immersive Portals opens a view of the End in a stronghold's frame as it's filled: not while the portal doesn't lead there (EndPortals). */
@Mixin(EndPortalEntity.class)
public class EndPortalViewMixin {
	@Inject(method = "onEndPortalComplete", at = @At("HEAD"), cancellable = true)
	private static void astronautics$notTheEnd(ServerLevel level, Vec3 middle, CallbackInfo ci) {
		if (EndPortals.vanilla(level)) return;
		EndPortals.completed(level, middle);
		ci.cancel();
	}
}
