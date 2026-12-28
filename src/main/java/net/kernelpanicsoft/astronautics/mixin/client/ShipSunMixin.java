package net.kernelpanicsoft.astronautics.mixin.client;

import dev.ryanhcode.sable.sublevel.render.dispatcher.VanillaSubLevelRenderDispatcher;
import net.kernelpanicsoft.astronautics.client.space.SpaceLight;
import net.minecraft.client.renderer.ShaderInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells ships' shader which way their star is, whenever Sable tells it it's drawing ships (SpaceLight). */
@Mixin(value = VanillaSubLevelRenderDispatcher.class, remap = false)
public abstract class ShipSunMixin {
	@Inject(method = "setupDynamicEffects", at = @At("TAIL"))
	private static void astronautics$sun(ShaderInstance shader, boolean onSubLevel, boolean upload, CallbackInfo ci) {
		SpaceLight.ships(shader, onSubLevel, upload);
	}
}
