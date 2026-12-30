package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.kernelpanicsoft.astronautics.world.PlanetLand;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.dedicated.DedicatedServerProperties;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A dedicated server's new world is of the Realistic type unless its server.properties says another (level-type). */
@Mixin(DedicatedServerProperties.class)
public class DedicatedServerPropertiesMixin {
	@ModifyExpressionValue(method = "<init>", at = @At(value = "FIELD",
		target = "Lnet/minecraft/world/level/levelgen/presets/WorldPresets;NORMAL:Lnet/minecraft/resources/ResourceKey;"))
	private ResourceKey<WorldPreset> astronautics$realisticByDefault(ResourceKey<WorldPreset> normal) {
		return PlanetLand.Companion.getPRESET();
	}
}
