package net.kernelpanicsoft.astronautics.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.kernelpanicsoft.astronautics.client.space.SurfaceSky;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A night's brighter while a star explodes over it (SurfaceSky.lit). */
@Mixin(ClientLevel.class)
public abstract class NightLightMixin {
	@ModifyReturnValue(method = "getSkyDarken", at = @At("RETURN"))
	private float astronautics$nova(float own) {
		return SurfaceSky.lit((ClientLevel) (Object) this, own);
	}
}
