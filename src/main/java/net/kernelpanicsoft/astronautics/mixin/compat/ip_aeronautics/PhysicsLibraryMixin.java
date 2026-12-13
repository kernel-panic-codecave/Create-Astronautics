package net.kernelpanicsoft.astronautics.mixin.compat.ip_aeronautics;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.compat.sable_physics.IPPhysicsBackend;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Immersive Portals' physics library (its own build of Sable's natives, which ships straddle portals with) taken from
 * the file named by {@code -Dastronautics.physicsLibrary}, in place of the one in its jar: a build of the same source
 * at another precision (f64, for ships far from the origin). Without the property, its own.
 */
@Mixin(value = IPPhysicsBackend.class, remap = false)
public abstract class PhysicsLibraryMixin {
	@Inject(method = "extract", at = @At("HEAD"), cancellable = true)
	private static void astronautics$ownLibrary(String nativeName, CallbackInfoReturnable<Path> cir) {
		String named = System.getProperty("astronautics.physicsLibrary");
		if (named == null || named.isBlank()) return;
		Path file = Path.of(named).toAbsolutePath().normalize();
		if (!Files.isRegularFile(file)) throw new IllegalStateException("-Dastronautics.physicsLibrary: no library at " + file);
		org.slf4j.LoggerFactory.getLogger("astronautics").info("Physics library: {} in place of Immersive Portals' {}", file, nativeName);
		cir.setReturnValue(file);
	}
}
