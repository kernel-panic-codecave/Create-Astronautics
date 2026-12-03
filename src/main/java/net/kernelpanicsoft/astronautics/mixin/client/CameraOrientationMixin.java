package net.kernelpanicsoft.astronautics.mixin.client;

import net.kernelpanicsoft.astronautics.client.PlayerOrientationClient;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The local player's camera turned by its frame (PlayerOrientation: carried through a wormhole, it sees on as it saw),
 * its look, up and left with it.
 */
@Mixin(Camera.class)
public abstract class CameraOrientationMixin {
	@Shadow private Entity entity;
	@Shadow @Final private Quaternionf rotation;
	@Shadow @Final private Vector3f forwards;
	@Shadow @Final private Vector3f up;
	@Shadow @Final private Vector3f left;
	@Shadow @Final private static Vector3f FORWARDS;
	@Shadow @Final private static Vector3f UP;
	@Shadow @Final private static Vector3f LEFT;

	@Inject(method = "setRotation(FFF)V", at = @At("TAIL"))
	private void create_astronautics$turnByFrame(float yRot, float xRot, float roll, CallbackInfo ci) {
		Quaternionf frame = PlayerOrientationClient.cameraFrame(entity);
		if (frame == null) return;
		rotation.premul(frame);
		FORWARDS.rotate(rotation, forwards);
		UP.rotate(rotation, up);
		LEFT.rotate(rotation, left);
	}
}
