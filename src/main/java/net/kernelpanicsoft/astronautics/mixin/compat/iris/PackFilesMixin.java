package net.kernelpanicsoft.astronautics.mixin.compat.iris;

import net.irisshaders.iris.shaderpack.include.IncludeGraph;
import net.kernelpanicsoft.astronautics.client.pack.PackPatches;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.nio.file.Path;

/** A shader pack's files as they're patched ({@link PackPatches}). */
@Mixin(value = IncludeGraph.class, remap = false)
public abstract class PackFilesMixin {
	@Inject(method = "readFile", at = @At("HEAD"), cancellable = true)
	private static void astronautics$patched(Path path, CallbackInfoReturnable<String> cir) {
		String text = PackPatches.file(path);
		if (text != null) cir.setReturnValue(text);
	}
}
