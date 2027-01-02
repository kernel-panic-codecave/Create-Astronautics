package net.kernelpanicsoft.astronautics.mixin.gravity;

import dev.ryanhcode.sable.ActiveSableCompanion;
import net.kernelpanicsoft.astronautics.content.gravity.ShipGravity;
import net.minecraft.world.entity.Entity;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Where the feet of an entity whose body's turned are (ShipGravity.body): what it's standing on, its steps' sounds and crumbs, are there. */
@Mixin(value = ActiveSableCompanion.class, remap = false)
public abstract class ShipFeetMixin {
	@Inject(method = "getFeetPos(Lnet/minecraft/world/entity/Entity;F)Lorg/joml/Vector3d;", at = @At("HEAD"), cancellable = true)
	private void astronautics$feet(Entity entity, float down, CallbackInfoReturnable<Vector3d> cir) {
		Quaterniondc body = ShipGravity.body(entity, 1.0F);
		if (body != null) cir.setReturnValue(ShipGravity.feet(entity, body, down));
	}
}
