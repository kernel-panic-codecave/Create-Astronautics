package net.kernelpanicsoft.astronautics.mixin.compat.iris;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.irisshaders.iris.uniforms.CapturedRenderingState;
import net.irisshaders.iris.uniforms.CelestialUniforms;
import net.kernelpanicsoft.astronautics.client.pack.PackSun;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Shader packs' Sun and Moon where the star is, and across from it ({@link PackSun}). */
@Mixin(value = CelestialUniforms.class, remap = false)
public abstract class CelestialUniformsMixin {
	@ModifyReturnValue(method = "getCelestialPosition", at = @At("RETURN"))
	private Vector4f astronautics$seen(Vector4f own, float far) {
		Vector3f way = PackSun.way();
		return way == null ? own : new Matrix4f(CapturedRenderingState.INSTANCE.getGbufferModelView()).transform(new Vector4f(way.x * far, way.y * far, way.z * far, 0f));
	}

	@ModifyReturnValue(method = "getCelestialPositionInWorldSpace", at = @At("RETURN"))
	private Vector4f astronautics$there(Vector4f own, float far) {
		Vector3f way = PackSun.way();
		return way == null ? own : new Vector4f(way.x * far, way.y * far, way.z * far, 0f);
	}

	/** (Noon, whatever way up it's looked at: there's no night in space.) */
	@ModifyReturnValue(method = "getSunAngle", at = @At("RETURN"))
	private static float astronautics$noon(float own) {
		return PackSun.inSpace() ? 0.25f : own;
	}
}
