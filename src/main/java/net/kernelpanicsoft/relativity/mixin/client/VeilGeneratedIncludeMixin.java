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
 * Includes made at runtime, not files: the generated field, `create_relativity:generated_fields` (every registered
 * field type's compiled metric and the light's march through them: GeneratedFields' include and lens_fields/march.glsl),
 * and the stylized lens's modules, `create_relativity:lens_modules` (every registered LensModule's GLSL: StylizedLens). Veil caches each include's text before parsing it; this one's text is put there from the registry.
 */
@Mixin(value = ShaderImporterImpl.class, remap = false)
public abstract class VeilGeneratedIncludeMixin {
	@Shadow
	@Final
	private Map<ResourceLocation, String> imports;

	@Inject(method = "loadImport", at = @At("HEAD"))
	private void create_relativity$generated(ShaderPreProcessor.Context context, ResourceLocation name, boolean force, CallbackInfoReturnable<?> cir) {
		if (name.getNamespace().equals("create_relativity") && name.getPath().equals("generated_fields") && !this.imports.containsKey(name)) {
			this.imports.put(name, net.kernelpanicsoft.relativity.client.lens.field.GeneratedFields.INSTANCE.getIncludeWithMarch());
		}
		if (name.getNamespace().equals("create_relativity") && name.getPath().equals("lens_modules") && !this.imports.containsKey(name)) {
			this.imports.put(name, net.kernelpanicsoft.relativity.client.lens.look.StylizedLens.modules());
		}
	}
}
