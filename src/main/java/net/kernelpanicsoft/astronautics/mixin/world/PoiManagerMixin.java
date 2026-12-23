package net.kernelpanicsoft.astronautics.mixin.world;

import net.kernelpanicsoft.astronautics.world.DynamicDimensions;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A level removed while the server goes on has no more points of interest put in or taken out ({@link DynamicDimensions#closed}). */
@Mixin(PoiManager.class)
public abstract class PoiManagerMixin {
	@Inject(method = {"add", "remove"}, at = @At("HEAD"), cancellable = true)
	private void astronautics$closed(CallbackInfo ci) {
		if (DynamicDimensions.closed((PoiManager) (Object) this)) ci.cancel();
	}
}
