package net.kernelpanicsoft.astronautics.mixin.client;

import net.kernelpanicsoft.astronautics.client.space.SurfaceSky;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.world.level.material.FogType;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A planet's surface has its own sky ({@link SurfaceSky}), where the game would draw one. */
@Mixin(LevelRenderer.class)
public abstract class SurfaceSkyMixin {
	@Shadow
	private ClientLevel level;

	@Shadow
	private boolean doesMobEffectBlockSky(Camera camera) {
		throw new AssertionError();
	}

	@Inject(method = "renderSky", at = @At("HEAD"), cancellable = true)
	private void astronautics$surfaceSky(Matrix4f modelView, Matrix4f projection, float partialTick, Camera camera, boolean foggy, Runnable setupFog, CallbackInfo ci) {
		if (foggy || level == null || camera.getFluidInCamera() != FogType.NONE || doesMobEffectBlockSky(camera)) return;
		if (SurfaceSky.render(level, partialTick, modelView, projection, camera)) {
			setupFog.run();
			ci.cancel();
		}
	}
}
