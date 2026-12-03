package net.kernelpanicsoft.astronautics.mixin.client;

import com.mojang.blaze3d.platform.GlStateManager;
import org.lwjgl.opengl.GL15;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Deleting a buffer that isn't one is skipped. On Linux vanilla binds and orphans a buffer before deleting it, so a
 * second delete of the same name (Immersive Portals releases its extra levels' chunk buffers, and vanilla's
 * LevelRenderer.setLevel releases them again, as it leaves a world) binds a name that's gone: GL errors
 * ("glBindBuffer(non-gen name)", "glBufferData(no buffer bound)"), harmless but loud.
 */
@Mixin(value = GlStateManager.class, remap = false)
public class DeleteBuffersGuardMixin {
	@Inject(method = "_glDeleteBuffers(I)V", at = @At("HEAD"), cancellable = true)
	private static void relativity$skipDeleted(int buffer, CallbackInfo ci) {
		if (!GL15.glIsBuffer(buffer)) ci.cancel();
	}
}
