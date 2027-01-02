package net.kernelpanicsoft.astronautics.mixin.gravity;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.kernelpanicsoft.astronautics.content.gravity.ShipGravity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** What's aimed at, or hit, is where its body is, turned with a ship's deck or not (ShipGravity). */
@Mixin(ProjectileUtil.class)
public abstract class ShipAimMixin {
	@WrapOperation(method = "getEntityHitResult*", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getBoundingBox()Lnet/minecraft/world/phys/AABB;"), require = 2)
	private static AABB astronautics$body(Entity entity, Operation<AABB> original) {
		AABB body = ShipGravity.box(entity);
		return body != null ? body : original.call(entity);
	}
}
