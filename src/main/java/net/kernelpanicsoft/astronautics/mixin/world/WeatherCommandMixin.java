package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.kernelpanicsoft.astronautics.space.Weather;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.commands.WeatherCommand;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** /weather on another planet sets that planet's, not the overworld's. */
@Mixin(WeatherCommand.class)
public abstract class WeatherCommandMixin {
	@WrapOperation(
		method = {"setClear", "setRain", "setThunder"},
		at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;overworld()Lnet/minecraft/server/level/ServerLevel;")
	)
	private static ServerLevel astronautics$itsPlanets(MinecraftServer server, Operation<ServerLevel> original, @Local(argsOnly = true) CommandSourceStack source) {
		return Weather.has(source.getLevel()) ? source.getLevel() : original.call(server);
	}
}
