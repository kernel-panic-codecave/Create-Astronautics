package net.kernelpanicsoft.astronautics.mixin.world;

import net.kernelpanicsoft.astronautics.space.PlanetGravity;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * High over a planet's ground (PlanetGravity.isHigh: over its build height, nothing built there), a player loads no
 * chunks round it, as a spectator needn't: climbing, coming down or going round at orbital speed, the ground under it
 * would be made as fast as it flies, for nothing (it's drawn far off). Vanilla's own switch for spectators, so it's
 * taken up and let go as the player moves.
 */
@Mixin(ChunkMap.class)
public class HighPlayerChunksMixin {
	@Inject(method = "skipPlayer", at = @At("RETURN"), cancellable = true)
	private void astronautics$skipHigh(ServerPlayer player, CallbackInfoReturnable<Boolean> cir) {
		if (!cir.getReturnValueZ() && PlanetGravity.isHigh(player.level(), player.getY())) cir.setReturnValue(true);
	}
}
