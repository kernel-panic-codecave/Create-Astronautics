package net.kernelpanicsoft.astronautics.mixin.client;

import net.kernelpanicsoft.astronautics.client.lens.capture.LensCaptures;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A wormhole view's faces (LensCaptures: what's round a mouth) are seen at 90° across, square: the six together
 * cover all round, edge to edge. (Immersive Portals draws each window-sized; squeezed square into its atlas after.)
 */
@Mixin(GameRenderer.class)
public abstract class CaptureProjectionMixin {
	@Inject(method = "getProjectionMatrix", at = @At("HEAD"), cancellable = true)
	private void create_astronautics$faceProjection(double fov, CallbackInfoReturnable<Matrix4f> cir) {
		if (!LensCaptures.getCapturing()) return;
		cir.setReturnValue(new Matrix4f().perspective((float) Math.toRadians(90.0), 1.0f, LensCaptures.CAPTURE_NEAR, LensCaptures.getCaptureFar()));
	}
}
