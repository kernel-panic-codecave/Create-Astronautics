package net.kernelpanicsoft.astronautics.mixin.client;

import com.mojang.blaze3d.platform.Lighting;
import net.kernelpanicsoft.astronautics.client.space.SpaceLight;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** In space, beings, chests and the like shaded from their star's side (SpaceLight), not from the game's two fixed ones. */
@Mixin(Lighting.class)
public abstract class SpaceLightingMixin {
	@Inject(method = "setupLevel", at = @At("TAIL"))
	private static void astronautics$star(CallbackInfo ci) {
		SpaceLight.beings();
	}
}
