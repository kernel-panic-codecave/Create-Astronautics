package net.kernelpanicsoft.astronautics.mixin.compat.iris;

import com.google.common.collect.ImmutableSet;
import net.irisshaders.iris.shaderpack.properties.PackRenderTargetDirectives;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;

/** Twenty colour buffers for shader packs, not sixteen: those with code for far ground keep some of it past the sixteenth. (Only those a pack uses are made.) */
@Mixin(value = PackRenderTargetDirectives.class, remap = false)
public abstract class PackBuffersMixin {
	@Shadow
	@Final
	@Mutable
	public static Set<Integer> BASELINE_SUPPORTED_RENDER_TARGETS;

	@Inject(method = "<clinit>", at = @At("TAIL"))
	private static void astronautics$more(CallbackInfo ci) {
		BASELINE_SUPPORTED_RENDER_TARGETS = ImmutableSet.<Integer>builder().addAll(BASELINE_SUPPORTED_RENDER_TARGETS).add(16, 17, 18, 19).build();
	}
}
