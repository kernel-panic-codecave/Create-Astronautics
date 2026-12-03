package net.kernelpanicsoft.astronautics.mixin;

import net.kernelpanicsoft.astronautics.space.SpaceDimensions;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * In space there's no "below the world": a cell reaches millions of blocks above and below the build height, so nothing
 * there takes void damage or is removed for falling out of it.
 */
@Mixin(Entity.class)
public abstract class SpaceBelowWorldMixin {
	@Inject(method = "checkBelowWorld", at = @At("HEAD"), cancellable = true)
	private void relativity$noVoidInSpace(CallbackInfo ci) {
		if (SpaceDimensions.isSpace(((Entity) (Object) this).level())) ci.cancel();
	}
}
