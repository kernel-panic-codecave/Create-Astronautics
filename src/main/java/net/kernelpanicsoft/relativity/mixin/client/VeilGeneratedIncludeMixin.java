package net.kernelpanicsoft.relativity.mixin.client;

import foundry.veil.api.client.render.shader.processor.ShaderPreProcessor;
import foundry.veil.impl.client.render.shader.ShaderImporterImpl;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;

/**
 * The lens's modules as Veil includes made at runtime, not files: `create_relativity:lens_modules`, every registered
 * LensModule's GLSL, and `create_relativity:lens_tables`, their tables' (StylizedLens). Veil caches each include's text before parsing it; this one's is put there.
 */
@Mixin(value = ShaderImporterImpl.class, remap = false)
public abstract class VeilGeneratedIncludeMixin {
	@Shadow
	@Final
	private Map<ResourceLocation, String> imports;

	@Inject(method = "loadImport", at = @At("HEAD"))
	private void create_relativity$generated(ShaderPreProcessor.Context context, ResourceLocation name, boolean force, CallbackInfoReturnable<?> cir) {
		if (!name.getNamespace().equals("create_relativity") || this.imports.containsKey(name)) return;
		if (name.getPath().equals("lens_modules")) this.imports.put(name, net.kernelpanicsoft.relativity.client.lens.look.StylizedLens.modules());
		else if (name.getPath().equals("lens_tables")) this.imports.put(name, net.kernelpanicsoft.relativity.client.lens.look.StylizedLens.tables());
	}
}
