package net.kernelpanicsoft.astronautics.mixin.gravity;

import net.kernelpanicsoft.astronautics.content.gravity.ShipGravity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** A mob on a ship's deck that isn't near level stays where it lies (ShipGravity): which way it'd walk is its level's. */
@Mixin(LivingEntity.class)
public abstract class ShipStillMixin {
	@ModifyVariable(method = "travel", at = @At("HEAD"), argsOnly = true)
	private Vec3 astronautics$still(Vec3 wanted) {
		return (Object) this instanceof Mob mob && ShipGravity.lies(mob) ? Vec3.ZERO : wanted;
	}
}
