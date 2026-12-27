package net.kernelpanicsoft.astronautics.mixin.compat.iris;

import com.google.common.collect.ImmutableList;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.gl.buffer.ShaderStorageBufferHolder;
import net.irisshaders.iris.helpers.StringPair;
import net.irisshaders.iris.pipeline.IrisRenderingPipeline;
import net.irisshaders.iris.shaderpack.ShaderPack;
import net.irisshaders.iris.shaderpack.programs.ProgramSet;
import net.irisshaders.iris.shaderpack.materialmap.NamespacedId;
import net.kernelpanicsoft.astronautics.client.pack.PackFar;
import net.kernelpanicsoft.astronautics.client.pack.PackPatches;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;

/** Shader packs patched as they're loaded ({@link PackPatches}); without it, one that won't compile so. */
@Mixin(value = Iris.class, remap = false)
public abstract class IrisMixin {
	@Shadow
	private static ShaderPack currentPack;

	@Unique
	private static PackPatches.Again astronautics$again;

	@WrapOperation(method = "loadExternalShaderpack", at = @At(value = "NEW", target = "(Ljava/nio/file/Path;Ljava/util/Map;Lcom/google/common/collect/ImmutableList;Z)Lnet/irisshaders/iris/shaderpack/ShaderPack;"))
	private static ShaderPack astronautics$patch(Path root, Map<String, String> settings, ImmutableList<StringPair> environment, boolean zip, Operation<ShaderPack> original) {
		ImmutableList<StringPair> defines = PackFar.defines(environment);
		astronautics$again = new PackPatches.Again(root, Map.copyOf(settings), defines, zip);
		PackPatches.begin(root);
		try {
			return original.call(root, settings, defines, zip);
		} catch (RuntimeException e) {
			if (!PackPatches.refuse(e)) throw e;
			PackPatches.begin(root);
			return original.call(root, settings, defines, zip);
		}
	}

	@WrapOperation(method = "createPipeline", at = @At(value = "NEW", target = "(Lnet/irisshaders/iris/shaderpack/programs/ProgramSet;)Lnet/irisshaders/iris/pipeline/IrisRenderingPipeline;"))
	private static IrisRenderingPipeline astronautics$withoutIt(ProgramSet programs, Operation<IrisRenderingPipeline> original, @Local(argsOnly = true) NamespacedId dimension) {
		try {
			return original.call(programs);
		} catch (RuntimeException e) {
			PackPatches.Again again = astronautics$again;
			if (again == null || !PackPatches.refuse(e)) throw e;
			ShaderStorageBufferHolder.forceDeleteBuffers();
			PackPatches.begin(again.getRoot());
			try {
				currentPack = new ShaderPack(again.getRoot(), again.getSettings(), again.getDefines(), again.getZip());
			} catch (IOException io) {
				throw e;
			}
			return original.call(currentPack.getProgramSet(dimension));
		}
	}
}
