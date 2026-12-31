package net.kernelpanicsoft.astronautics.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.kernelpanicsoft.astronautics.sable.PlanetOrbitForces;
import net.minecraft.server.level.ServerLevel;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Sable's physics takes one pull for a whole level as that's made, before it's known which planet's it is: Sable's own, then,
 * whatever's asked of it after. It's kept, so that ships are given the difference (PlanetOrbitForces).
 */
@Mixin(value = SubLevelPhysicsSystem.class, remap = false)
public class ShipGravityMixin {
	@Shadow @Final private ServerLevel level;

	@WrapOperation(method = "initialize", at = @At(value = "INVOKE",
		target = "Ldev/ryanhcode/sable/api/physics/PhysicsPipeline;init(Lorg/joml/Vector3dc;D)V"))
	private void astronautics$began(PhysicsPipeline pipeline, Vector3dc gravity, double drag, Operation<Void> original) {
		PlanetOrbitForces.INSTANCE.began(this.level, gravity.y());
		original.call(pipeline, gravity, drag);
	}
}
