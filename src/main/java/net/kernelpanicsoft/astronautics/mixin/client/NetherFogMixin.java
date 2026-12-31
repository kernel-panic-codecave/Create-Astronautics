package net.kernelpanicsoft.astronautics.mixin.client;

import com.mojang.blaze3d.systems.RenderSystem;
import net.kernelpanicsoft.astronautics.world.Vulkan;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.material.FogType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vulkan's upper Nether (and that of worlds made as it is) keeps the old caves' fog but lets the new surface clear above the crust. */
@Mixin(FogRenderer.class)
public class NetherFogMixin {
	private static final int CRUST_TOP = 128;

	@Inject(method = "setupFog", at = @At("TAIL"))
	private static void astronautics$clearNetherSurfaceFog(Camera camera, FogRenderer.FogMode fogMode, float farPlaneDistance, boolean shouldCreateFog, float partialTick, CallbackInfo ci) {
		if (!Vulkan.is(camera.getEntity().level())) return;
		if (camera.getFluidInCamera() != FogType.NONE) return;
		float surface = Mth.clamp((float) (camera.getPosition().y - CRUST_TOP) / 16.0F, 0.0F, 1.0F);
		if (surface <= 0.0F) return;
		float thick = farPlaneDistance * 0.05F;
		float thickEnd = Math.min(farPlaneDistance, 192.0F) * 0.5F;
		// (With the far terrain drawn, as far out as its haze, already set (LodTerrain): the chunks don't fade out before it.)
		boolean far = RenderSystem.getShaderFogEnd() > farPlaneDistance;
		float normalStart = far ? RenderSystem.getShaderFogStart() : farPlaneDistance - Mth.clamp(farPlaneDistance / 10.0F, 4.0F, 64.0F);
		float normalEnd = far ? RenderSystem.getShaderFogEnd() : farPlaneDistance;
		float thickness = 1.0F - surface;
		RenderSystem.setShaderFogStart(Mth.lerp(thickness, normalStart, thick));
		RenderSystem.setShaderFogEnd(Mth.lerp(thickness, normalEnd, thickEnd));
	}
}
