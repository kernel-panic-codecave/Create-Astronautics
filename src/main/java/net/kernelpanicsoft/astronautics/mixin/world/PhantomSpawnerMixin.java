package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.kernelpanicsoft.astronautics.space.LocalTime;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.PhantomSpawner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/** Phantoms come to each player by the night where it is, not by a level's one night (LocalTime). */
@Mixin(PhantomSpawner.class)
public abstract class PhantomSpawnerMixin {
	@ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getSkyDarken()I"))
	private int astronautics$askedEach(int darken, @Local(argsOnly = true) ServerLevel level) {
		return LocalTime.has(level) ? 15 : darken;
	}

	@ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;players()Ljava/util/List;"))
	private List<ServerPlayer> astronautics$whereItsNight(List<ServerPlayer> players, @Local(argsOnly = true) ServerLevel level) {
		if (!LocalTime.has(level)) return players;
		return players.stream().filter(player -> LocalTime.phantoms(level, player.getX(), player.getZ())).toList();
	}
}
