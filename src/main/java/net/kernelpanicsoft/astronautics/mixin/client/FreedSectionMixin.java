package net.kernelpanicsoft.astronautics.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A chunk section whose buffers have been freed is never built again: its buffers are gone for good (another's made if
 * its place comes back into view), but freeing it leaves it marked to be rebuilt. What's visible is worked out on
 * another thread, so one just freed (Immersive Portals' view area, sooner by {@link ViewAreaChurnMixin}) can still be
 * among it: it was rebuilt, its mesh dropped for want of a buffer, and drawn from one never filled, and the game crashed.
 */
@Mixin(SectionRenderDispatcher.RenderSection.class)
public abstract class FreedSectionMixin {
	@Unique
	private volatile boolean astronautics$freed;

	@Inject(method = "releaseBuffers", at = @At("HEAD"))
	private void astronautics$freed(CallbackInfo ci) {
		astronautics$freed = true;
	}

	/** (What the game asks before it builds one.) */
	@ModifyReturnValue(method = "isDirty", at = @At("RETURN"))
	private boolean astronautics$notFreed(boolean dirty) {
		return dirty && !astronautics$freed;
	}
}
