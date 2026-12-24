package net.kernelpanicsoft.astronautics.mixin.world;

import net.kernelpanicsoft.astronautics.space.Weather;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Weather set for a level (/weather, or another mod's) is a planet's own's instead for as long ({@link Weather#give}). */
@Mixin(ServerLevel.class)
public abstract class WeatherServerMixin {
	@Inject(method = "setWeatherParameters", at = @At("HEAD"), cancellable = true)
	private void astronautics$give(int clearTime, int rainTime, boolean raining, boolean thundering, CallbackInfo ci) {
		if (Weather.give((ServerLevel) (Object) this, raining, thundering, raining ? rainTime : clearTime)) ci.cancel();
	}

	@Inject(method = "resetWeatherCycle", at = @At("HEAD"), cancellable = true)
	private void astronautics$ungive(CallbackInfo ci) {
		if (Weather.ungive((ServerLevel) (Object) this)) ci.cancel();
	}
}
