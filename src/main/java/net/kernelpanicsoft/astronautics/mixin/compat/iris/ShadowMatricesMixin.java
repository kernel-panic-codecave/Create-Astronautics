package net.kernelpanicsoft.astronautics.mixin.compat.iris;

import com.mojang.blaze3d.vertex.PoseStack;
import net.irisshaders.iris.shadows.ShadowMatrices;
import net.irisshaders.iris.uniforms.CelestialUniforms;
import net.kernelpanicsoft.astronautics.client.pack.PackSun;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Shader packs' shadows seen from where their light is ({@link PackSun}). */
@Mixin(value = ShadowMatrices.class, remap = false)
public abstract class ShadowMatricesMixin {
	@Inject(method = "createBaselineModelViewMatrix", at = @At("TAIL"))
	private static void astronautics$fromTheLight(PoseStack target, float shadowAngle, float sunPathRotation, float near, float far, CallbackInfo ci) {
		Vector3f way = PackSun.way();
		if (way == null) return;
		Vector3f light = CelestialUniforms.isDay() ? way : new Vector3f(way).negate();
		target.last().pose().set(PackSun.turned(light, 2));
	}
}
