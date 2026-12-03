package net.kernelpanicsoft.astronautics.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import foundry.veil.impl.client.render.dynamicbuffer.VanillaShaderCompiler;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.io.BufferedReader;

/**
 * Veil recompiles every core shader from its sources, but names a program's source in the minecraft namespace when its
 * shader names it without one; mods' core shaders (Immersive Portals': portal_area and the like) name theirs that way
 * and keep them in their own namespace, so Veil couldn't find them ("Couldn't load vanilla shader from
 * minecraft:shaders/core/portal_area.vsh") and left them out. A minecraft: source that isn't there is looked for in the
 * other namespaces instead.
 */
@Mixin(value = VanillaShaderCompiler.class, remap = false)
public abstract class VeilShaderNamespaceMixin {
	@WrapOperation(method = "compileShader", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/resources/ResourceManager;openAsReader(Lnet/minecraft/resources/ResourceLocation;)Ljava/io/BufferedReader;"))
	private BufferedReader create_astronautics$ownNamespace(ResourceManager manager, ResourceLocation path, Operation<BufferedReader> original) {
		if (ResourceLocation.DEFAULT_NAMESPACE.equals(path.getNamespace()) && manager.getResource(path).isEmpty()) {
			for (String namespace : manager.getNamespaces()) {
				if (namespace.equals(ResourceLocation.DEFAULT_NAMESPACE)) continue;
				ResourceLocation other = ResourceLocation.fromNamespaceAndPath(namespace, path.getPath());
				if (manager.getResource(other).isPresent()) return original.call(manager, other);
			}
		}
		return original.call(manager, path);
	}
}
