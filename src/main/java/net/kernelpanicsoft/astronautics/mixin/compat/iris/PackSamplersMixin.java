package net.kernelpanicsoft.astronautics.mixin.compat.iris;

import com.google.common.collect.ImmutableSet;
import net.irisshaders.iris.gl.sampler.SamplerHolder;
import net.irisshaders.iris.pipeline.WorldRenderingPipeline;
import net.irisshaders.iris.samplers.IrisSamplers;
import net.irisshaders.iris.targets.RenderTargets;
import net.kernelpanicsoft.astronautics.client.pack.PackFar;
import net.kernelpanicsoft.astronautics.client.pack.PackSky;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Supplier;

/** The far ground's depths, for all of a shader pack's programs ({@link PackFar}). */
@Mixin(value = IrisSamplers.class, remap = false)
public abstract class PackSamplersMixin {
	@Inject(method = "addRenderTargetSamplers", at = @At("TAIL"))
	private static void astronautics$far(SamplerHolder samplers, Supplier<ImmutableSet<Integer>> flipped, RenderTargets targets, boolean fullscreen, WorldRenderingPipeline pipeline, CallbackInfo ci) {
		if (!(pipeline instanceof PackFar.Has has)) return;
		samplers.addDynamicSampler(() -> has.astronautics$far().getOpaqueDepth(), "vxDepthTexOpaque");
		samplers.addDynamicSampler(() -> has.astronautics$far().getBehind(), "vxDepthTexTrans");
		PackSky.samplers(samplers);
	}
}
