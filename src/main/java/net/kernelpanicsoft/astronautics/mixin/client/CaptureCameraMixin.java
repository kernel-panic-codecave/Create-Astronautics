package net.kernelpanicsoft.astronautics.mixin.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.kernelpanicsoft.astronautics.client.lens.capture.LensCaptures;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.ducks.IECamera;
import qouteall.imm_ptl.core.render.GuiPortalRendering;
import qouteall.imm_ptl.core.render.context_management.WorldRenderInfo;

/**
 * Immersive Portals draws a wormhole view's face (LensCaptures) by moving the game's own camera to it, and leaves it
 * there: until the next frame sets it up, anything reading the camera between frames (the lens's scene each tick, the
 * sound listener) would be at the mouth or hole. Put back as it was after each; and the face noted as drawn.
 */
@Mixin(value = GuiPortalRendering.class, remap = false)
public abstract class CaptureCameraMixin {
	@Unique
	private static Vec3 create_astronautics$cameraWas;

	@Inject(method = "renderWorldIntoFrameBuffer", at = @At("HEAD"))
	private static void create_astronautics$keepCamera(WorldRenderInfo info, RenderTarget target, CallbackInfo ci) {
		create_astronautics$cameraWas = LensCaptures.isOurs(target) ? Minecraft.getInstance().gameRenderer.getMainCamera().getPosition() : null;
	}

	@Inject(method = "renderWorldIntoFrameBuffer", at = @At("RETURN"))
	private static void create_astronautics$restoreCamera(WorldRenderInfo info, RenderTarget target, CallbackInfo ci) {
		LensCaptures.rendered(target);
		Vec3 was = create_astronautics$cameraWas;
		create_astronautics$cameraWas = null;
		Minecraft minecraft = Minecraft.getInstance();
		if (was == null || minecraft.level == null) return;
		((IECamera) minecraft.gameRenderer.getMainCamera()).ip_resetState(was, minecraft.level);
	}
}
