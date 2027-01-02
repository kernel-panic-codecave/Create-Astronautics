package net.kernelpanicsoft.astronautics.mixin.gravity;

import com.llamalad7.mixinextras.sugar.Local;
import net.kernelpanicsoft.astronautics.content.gravity.ShipGravity;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** A player's fall, told the server as its moves: as ShipFallMixin's, and not how its ship carried it meanwhile. */
@Mixin(ServerPlayer.class)
public abstract class ShipFallServerMixin {
	@ModifyVariable(method = "doCheckFallDamage", at = @At("HEAD"), argsOnly = true, ordinal = 1)
	private double astronautics$fell(double y, @Local(argsOnly = true, ordinal = 0) double x, @Local(argsOnly = true, ordinal = 2) double z) {
		return ShipGravity.rise((ServerPlayer) (Object) this, x, y, z, true);
	}
}
