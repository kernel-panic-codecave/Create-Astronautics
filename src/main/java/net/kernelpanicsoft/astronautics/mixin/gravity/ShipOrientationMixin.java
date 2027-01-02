package net.kernelpanicsoft.astronautics.mixin.gravity;

import dev.ryanhcode.sable.api.entity.EntitySubLevelUtil;
import net.kernelpanicsoft.astronautics.content.gravity.ShipGravity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.joml.Quaterniondc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * What lies on a ship's deck that isn't level has the deck's orientation for all Sable does by one (drawn by it, pushed off by it). Not a player, whose frame (PlayerOrientation)
 * is its own way of it, its motion along its own axes; only, in a field, the ship's turning isn't to turn it too: its frame's carried round already.
 */
@Mixin(value = EntitySubLevelUtil.class, remap = false)
public abstract class ShipOrientationMixin {
	@Inject(method = "getCustomEntityOrientation", at = @At("HEAD"), cancellable = true)
	private static void astronautics$lies(Entity entity, float part, CallbackInfoReturnable<Quaterniondc> cir) {
		if (entity == null || entity instanceof Player) return;
		Quaterniondc body = ShipGravity.body(entity, part);
		if (body != null) cir.setReturnValue(body);
	}

	@Inject(method = "hasCustomEntityOrientation", at = @At("HEAD"), cancellable = true)
	private static void astronautics$carried(Entity entity, CallbackInfoReturnable<Boolean> cir) {
		if (entity instanceof Player && ShipGravity.holds(entity)) cir.setReturnValue(true);
	}
}
