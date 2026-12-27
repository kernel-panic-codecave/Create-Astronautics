package net.kernelpanicsoft.astronautics.mixin.compat.iris;

import net.irisshaders.iris.shaderpack.ShaderPack;
import net.irisshaders.iris.shaderpack.include.AbsolutePackPath;
import net.irisshaders.iris.shaderpack.programs.ProgramSet;
import net.irisshaders.iris.shaderpack.properties.ShaderProperties;
import net.kernelpanicsoft.astronautics.client.pack.PackFar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Function;

/** A dimension's programs of a shader pack, with its code for far ground ({@link PackFar}). */
@Mixin(value = ProgramSet.class, remap = false)
public abstract class ProgramSetMixin implements PackFar.HasFiles {
	@Unique
	private PackFar.Files astronautics$files;

	@Inject(method = "<init>", at = @At("RETURN"))
	private void astronautics$read(AbsolutePackPath directory, Function<AbsolutePackPath, String> source, ShaderProperties properties, ShaderPack pack, CallbackInfo ci) {
		String asks = source.apply(directory.resolve("voxy.json"));
		astronautics$files = asks == null ? new PackFar.Files(null, null, null)
			: new PackFar.Files(asks, source.apply(directory.resolve("voxy_opaque.glsl")), source.apply(directory.resolve("voxy_translucent.glsl")));
	}

	@Override
	public PackFar.Files astronautics$files() {
		return astronautics$files;
	}
}
