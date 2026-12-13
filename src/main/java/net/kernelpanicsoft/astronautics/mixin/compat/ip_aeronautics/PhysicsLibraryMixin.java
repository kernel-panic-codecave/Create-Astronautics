package net.kernelpanicsoft.astronautics.mixin.compat.ip_aeronautics;

import net.kernelpanicsoft.astronautics.sable.PhysicsLibrary;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.compat.sable_physics.IPPhysicsBackend;

import java.nio.file.Path;

/**
 * Immersive Portals' physics library (its own build of Sable's natives, which ships straddle portals with) at f64 in place
 * of its f32 one, where {@link PhysicsLibrary} has one: past about ±500 000 blocks an f32 step's move rounds away and
 * ships freeze.
 */
@Mixin(value = IPPhysicsBackend.class, remap = false)
public abstract class PhysicsLibraryMixin {
	@Inject(method = "extract", at = @At("HEAD"), cancellable = true)
	private static void astronautics$ownLibrary(String nativeName, CallbackInfoReturnable<Path> cir) {
		Path instead = PhysicsLibrary.instead(nativeName);
		if (instead != null) cir.setReturnValue(instead);
	}
}
