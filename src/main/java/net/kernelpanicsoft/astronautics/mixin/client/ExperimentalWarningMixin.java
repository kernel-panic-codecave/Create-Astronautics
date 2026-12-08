package net.kernelpanicsoft.astronautics.mixin.client;

import com.mojang.serialization.Lifecycle;
import net.kernelpanicsoft.archie.gametest.platform.AGameTestPlatform;
import net.minecraft.client.gui.screens.worldselection.WorldOpenFlows;
import net.minecraft.world.level.storage.PrimaryLevelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * In game tests, no "experimental settings" warning for a world because it has more dimensions than vanilla's three:
 * vanilla takes any dimension it doesn't know (WorldDimensions.checkStability), every planet's and space's here, for
 * an experimental one, and asks on making the world and again on opening it, which stops a client test's world from
 * loading. Players still see it (harmless: it's asked once). (A world of the old customized kind is still asked about.)
 */
@Mixin(WorldOpenFlows.class)
public abstract class ExperimentalWarningMixin {
	@ModifyVariable(method = "confirmWorldCreation", at = @At("HEAD"), argsOnly = true)
	private static boolean create_astronautics$noWarningOnCreation(boolean skipWarnings, @SuppressWarnings("unused") net.minecraft.client.Minecraft minecraft,
			@SuppressWarnings("unused") net.minecraft.client.gui.screens.worldselection.CreateWorldScreen screen, Lifecycle lifecycle) {
		return skipWarnings || (AGameTestPlatform.INSTANCE.isGameTest() && lifecycle == Lifecycle.experimental());
	}

	@Redirect(method = "openWorldCheckWorldStemCompatibility",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/storage/PrimaryLevelData;hasConfirmedExperimentalWarning()Z"))
	private boolean create_astronautics$noWarningOnOpening(PrimaryLevelData data) {
		return data.hasConfirmedExperimentalWarning() || (AGameTestPlatform.INSTANCE.isGameTest() && !data.worldGenOptions().isOldCustomizedWorld());
	}
}
