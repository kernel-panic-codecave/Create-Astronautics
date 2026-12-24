package net.kernelpanicsoft.astronautics.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.kernelpanicsoft.astronautics.client.space.Clouds;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A planet's surface has its own clouds ({@link Clouds}), where the game would draw its. */
@Mixin(LevelRenderer.class)
public abstract class CloudsMixin {
	@Shadow
	private ClientLevel level;

	@Inject(method = "renderClouds", at = @At("HEAD"), cancellable = true)
	private void astronautics$clouds(PoseStack poses, Matrix4f modelView, Matrix4f projection, float partialTick, double x, double y, double z, CallbackInfo ci) {
		if (level != null && Clouds.near(level, modelView, projection, new Vec3(x, y, z))) ci.cancel();
	}
}
