package net.kernelpanicsoft.astronautics.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Common Storage Lib's two mods (common_storage_lib and common_storage_lib_resources) are constructed in parallel, and
 * each one's setup starts a class initialiser that needs the other's (FluidIngredient and FluidIngredientRegistry): a
 * deadlock at mod construction, the game stuck after "initialized". Before the main one's setup, the registry's whole
 * initialisation done on its thread (if the other thread is already in it, this one waits for it to finish there), so
 * neither waits on the other.
 */
@Mixin(targets = "earth.terrarium.common_storage_lib.CommonStorageLib", remap = false)
public abstract class CommonStorageLibInitMixin {
	@Inject(method = "init", at = @At("HEAD"))
	private static void create_astronautics$initialiseInOrder(CallbackInfo ci) {
		try {
			Class.forName("earth.terrarium.common_storage_lib.resources.fluid.ingredient.FluidIngredientRegistry", true, CommonStorageLibInitMixin.class.getClassLoader());
		} catch (ClassNotFoundException ignored) {
			// (Not there: nothing to deadlock with.)
		}
	}
}
