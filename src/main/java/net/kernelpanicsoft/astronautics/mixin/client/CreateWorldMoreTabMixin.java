package net.kernelpanicsoft.astronautics.mixin.client;

import com.llamalad7.mixinextras.sugar.Local;
import net.kernelpanicsoft.astronautics.client.galaxy.GalaxySettingsScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.layouts.GridLayout;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Create World's More tab: a Galaxy Settings button under Data Packs (as Immersive Portals' Dimension Stack). */
@Mixin(targets = "net.minecraft.client.gui.screens.worldselection.CreateWorldScreen$MoreTab")
public class CreateWorldMoreTabMixin {
	@Inject(method = "<init>", at = @At("RETURN"))
	private void relativity$addGalaxyButton(CreateWorldScreen screen, CallbackInfo ci, @Local GridLayout.RowHelper rows) {
		rows.addChild(Button.builder(Component.translatable("createWorld.create_astronautics.galaxy"),
			button -> Minecraft.getInstance().setScreen(new GalaxySettingsScreen(screen))).width(210).build());
	}
}
