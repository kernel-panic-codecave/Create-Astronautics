package net.kernelpanicsoft.astronautics.mixin.compat.iris;

import com.google.common.collect.ImmutableList;
import net.irisshaders.iris.shaderpack.include.ShaderPackSourceNames;
import net.kernelpanicsoft.astronautics.client.pack.PackFar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** A shader pack's code for far ground read with its others ({@link PackFar}). */
@Mixin(value = ShaderPackSourceNames.class, remap = false)
public abstract class PackStartsMixin {
	@ModifyVariable(method = "findPresentSources", at = @At("HEAD"), argsOnly = true)
	private static ImmutableList<String> astronautics$far(ImmutableList<String> names) {
		return ImmutableList.<String>builder().addAll(names).addAll(PackFar.NAMES).build();
	}
}
