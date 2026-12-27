package net.kernelpanicsoft.astronautics.mixin.compat.iris;

import net.irisshaders.iris.shaderpack.ShaderPack;
import net.kernelpanicsoft.astronautics.client.pack.PackPatches;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.nio.file.Path;

/** A shader pack's properties as they're patched ({@link PackPatches}): read apart from its shaders. */
@Mixin(value = ShaderPack.class, remap = false)
public abstract class PackPropertiesMixin {
	@Inject(method = "readProperties", at = @At("HEAD"), cancellable = true)
	private static void astronautics$patched(Path root, String name, CallbackInfoReturnable<String> cir) {
		String text = PackPatches.file(root.resolve(name));
		if (text != null) cir.setReturnValue(text);
	}
}
