package net.kernelpanicsoft.astronautics.mixin.gravity;

import net.kernelpanicsoft.astronautics.content.gravity.ShipGravity;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A turned body (ShipGravity) hangs from its eyes: crouched or stood up again, a player's moved so that its feet stay where they were. */
@Mixin(Entity.class)
public abstract class ShipCrouchMixin {
	@Unique
	private float astronautics$eyes;

	@Inject(method = "refreshDimensions", at = @At("HEAD"))
	private void astronautics$before(CallbackInfo ci) {
		this.astronautics$eyes = ((Entity) (Object) this).getEyeHeight();
	}

	@Inject(method = "refreshDimensions", at = @At("TAIL"))
	private void astronautics$feetStay(CallbackInfo ci) {
		Entity self = (Entity) (Object) this;
		float lower = this.astronautics$eyes - self.getEyeHeight();
		if (lower == 0.0F || !(self instanceof LocalPlayer) || self.level() == null) return;
		Quaterniondc body = ShipGravity.body(self, 1.0F);
		if (body == null) return;
		Vector3d by = body.transform(new Vector3d(0.0, 1.0, 0.0)).negate().add(0.0, 1.0, 0.0).mul(lower);
		self.setPos(self.getX() + by.x, self.getY() + by.y, self.getZ() + by.z);
		self.xo += by.x; self.yo += by.y; self.zo += by.z;
		self.xOld += by.x; self.yOld += by.y; self.zOld += by.z;
	}
}
