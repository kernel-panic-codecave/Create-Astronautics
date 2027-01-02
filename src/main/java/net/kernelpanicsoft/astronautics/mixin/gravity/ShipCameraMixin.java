package net.kernelpanicsoft.astronautics.mixin.gravity;

import net.kernelpanicsoft.astronautics.content.gravity.ShipGravity;
import net.minecraft.client.Camera;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** As a turned player (ShipGravity) crouches, the camera comes down toward its own feet, not its level's ground. */
@Mixin(Camera.class)
public abstract class ShipCameraMixin {
	@Shadow private Entity entity;
	@Shadow private float eyeHeight;
	@Shadow private float eyeHeightOld;
	@Shadow private float partialTickTime;

	@ModifyArg(method = "setPosition(DDD)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setPosition(Lnet/minecraft/world/phys/Vec3;)V"))
	private Vec3 astronautics$crouches(Vec3 at) {
		if (!(this.entity instanceof LocalPlayer)) return at;
		double over = Mth.lerp(this.partialTickTime, this.eyeHeightOld, this.eyeHeight) - this.entity.getEyeHeight();
		if (Math.abs(over) < 1e-4) return at;
		Quaterniondc body = ShipGravity.body(this.entity, 1.0F);
		if (body == null) return at;
		Vector3d by = body.transform(new Vector3d(0.0, 1.0, 0.0)).sub(0.0, 1.0, 0.0).mul(over);
		return at.add(by.x, by.y, by.z);
	}
}
