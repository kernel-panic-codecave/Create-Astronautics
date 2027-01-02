package net.kernelpanicsoft.astronautics.mixin.gravity;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.kernelpanicsoft.astronautics.content.gravity.ShipGravity;
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** In a ship's gravity (ShipGravity) a fall's as far as it goes down by that; and how far a turned player walks is along its own ground. */
@Mixin(value = Entity.class, priority = 1200)
public abstract class ShipFallMixin {
	@WrapOperation(method = "move", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;checkFallDamage(DZLnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)V"))
	private void astronautics$fell(Entity self, double y, boolean onGround, BlockState state, BlockPos pos, Operation<Void> original, @Local(ordinal = 1) Vec3 moved) {
		original.call(self, ShipGravity.rise(self, moved.x, moved.y, moved.z, false), onGround, state, pos);
	}

	@WrapOperation(method = "move", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/phys/Vec3;horizontalDistance()D"))
	private double astronautics$walked(Vec3 moved, Operation<Double> original) {
		Entity self = (Entity) (Object) this;
		return original.call(self instanceof Player ? PlayerOrientation.toOwn(self, moved) : moved);
	}
}
