package net.kernelpanicsoft.astronautics.mixin;

import net.kernelpanicsoft.astronautics.entity.PlayerOrientation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A player's look (and up) turned by its frame (PlayerOrientation): what it's looking at is where it looks. */
@Mixin(Entity.class)
public abstract class EntityOrientationMixin {
	@Inject(method = "calculateViewVector", at = @At("RETURN"), cancellable = true)
	private void create_astronautics$lookByFrame(float xRot, float yRot, CallbackInfoReturnable<Vec3> cir) {
		Entity self = (Entity) (Object) this;
		if (PlayerOrientation.frame(self) != null) cir.setReturnValue(PlayerOrientation.toLevel(self, cir.getReturnValue()));
	}

	@Inject(method = "calculateUpVector", at = @At("RETURN"), cancellable = true)
	private void create_astronautics$upByFrame(float xRot, float yRot, CallbackInfoReturnable<Vec3> cir) {
		Entity self = (Entity) (Object) this;
		if (PlayerOrientation.frame(self) != null) cir.setReturnValue(PlayerOrientation.toLevel(self, cir.getReturnValue()));
	}
}
