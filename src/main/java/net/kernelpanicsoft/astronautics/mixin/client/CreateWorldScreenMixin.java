package net.kernelpanicsoft.astronautics.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.serialization.Lifecycle;
import net.kernelpanicsoft.astronautics.galaxy.GalaxyCreation;
import net.kernelpanicsoft.astronautics.world.PlanetLand;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.gui.screens.worldselection.WorldOpenFlows;
import net.minecraft.core.LayeredRegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.RegistryLayer;
import net.minecraft.server.ReloadableServerResources;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.PrimaryLevelData;
import net.minecraft.world.level.storage.WorldData;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The Realistic world type, already chosen for a new world; and the galaxy a new world gets (GalaxyCreation, chosen from the More tab: CreateWorldMoreTabMixin): the config's each
 * time Create World opens; written into the world's data as it's made.
 */
@Mixin(CreateWorldScreen.class)
public class CreateWorldScreenMixin {
	/** (As if it were picked there: the others are to be picked still, and a world made again from another keeps that one's.) */
	@Inject(method = "openFresh", at = @At("RETURN"))
	private static void astronautics$realisticByDefault(Minecraft minecraft, @Nullable Screen before, CallbackInfo ci) {
		if (!(minecraft.screen instanceof CreateWorldScreen screen)) return;
		WorldCreationUiState state = screen.getUiState();
		state.getSettings().worldgenLoadContext().lookupOrThrow(Registries.WORLD_PRESET).get(PlanetLand.Companion.getPRESET())
			.ifPresent(type -> state.setWorldType(new WorldCreationUiState.WorldTypeEntry(type)));
	}

	@Inject(method = "<init>", at = @At("RETURN"))
	private void relativity$resetGalaxy(CallbackInfo ci) {
		GalaxyCreation.reset();
	}

	@WrapOperation(method = "createNewWorld", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/gui/screens/worldselection/WorldOpenFlows;createLevelFromExistingSettings(Lnet/minecraft/world/level/storage/LevelStorageSource$LevelStorageAccess;Lnet/minecraft/server/ReloadableServerResources;Lnet/minecraft/core/LayeredRegistryAccess;Lnet/minecraft/world/level/storage/WorldData;)V"))
	private void relativity$writeGalaxy(WorldOpenFlows flows, LevelStorageSource.LevelStorageAccess access, ReloadableServerResources resources,
	                                    LayeredRegistryAccess<RegistryLayer> registries, WorldData data, Operation<Void> original) {
		GalaxyCreation.write(access, data.worldGenOptions().seed(), registries.compositeAccess());
		original.call(flows, access, resources, registries, data);
	}
}
