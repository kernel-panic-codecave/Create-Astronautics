package net.kernelpanicsoft.astronautics.mixin.compat.iris;

import net.irisshaders.iris.gl.uniform.UniformHolder;
import net.irisshaders.iris.shaderpack.properties.PackDirectives;
import net.irisshaders.iris.uniforms.MatrixUniforms;
import net.kernelpanicsoft.astronautics.client.pack.PackFar;
import net.kernelpanicsoft.astronautics.client.pack.PackSky;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** How the far ground's seen, for all of a shader pack's programs ({@link PackFar}). */
@Mixin(value = MatrixUniforms.class, remap = false)
public abstract class PackUniformsMixin {
	@Inject(method = "addMatrixUniforms", at = @At("TAIL"))
	private static void astronautics$far(UniformHolder uniforms, PackDirectives directives, CallbackInfo ci) {
		PackFar.uniforms(uniforms);
		PackSky.uniforms(uniforms);
	}
}
