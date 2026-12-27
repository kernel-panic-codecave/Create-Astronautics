package net.kernelpanicsoft.astronautics.mixin.compat.iris;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.irisshaders.iris.pipeline.IrisRenderingPipeline;
import net.irisshaders.iris.shaderpack.programs.ProgramSet;
import net.irisshaders.iris.targets.RenderTargets;
import net.irisshaders.iris.uniforms.custom.CustomUniforms;
import net.kernelpanicsoft.astronautics.client.pack.PackFar;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The far ground in a shader pack's frame ({@link PackFar}): its passes made with the others, its depths emptied, its water in its turn. */
@Mixin(value = IrisRenderingPipeline.class, remap = false)
public abstract class IrisRenderingPipelineMixin implements PackFar.Has {
	@Shadow
	@Final
	private RenderTargets renderTargets;

	@Unique
	private PackFar astronautics$far;

	@Override
	public PackFar astronautics$far() {
		if (astronautics$far == null) astronautics$far = new PackFar((IrisRenderingPipeline) (Object) this, renderTargets);
		return astronautics$far;
	}

	@WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/irisshaders/iris/uniforms/custom/CustomUniforms;optimise()V"))
	private void astronautics$make(CustomUniforms uniforms, Operation<Void> original, @Local(argsOnly = true) ProgramSet programs) {
		astronautics$far().make(((PackFar.HasFiles) programs).astronautics$files(), programs, uniforms);
		original.call(uniforms);
	}

	@Inject(method = "beginLevelRendering", at = @At("TAIL"))
	private void astronautics$clear(CallbackInfo ci) {
		astronautics$far().clear();
	}

	@Inject(method = "beginTranslucents", at = @At("TAIL"))
	private void astronautics$translucents(CallbackInfo ci) {
		astronautics$far().translucents();
	}

	@Inject(method = "destroy", at = @At("HEAD"))
	private void astronautics$close(CallbackInfo ci) {
		if (astronautics$far != null) astronautics$far.close();
	}
}
