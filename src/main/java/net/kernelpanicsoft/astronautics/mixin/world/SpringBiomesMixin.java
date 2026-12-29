package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.kernelpanicsoft.astronautics.world.SpringBiomes;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The Realistic land's hot springs and sour lakes in biomes of their own. */
@Mixin(MultiNoiseBiomeSource.class)
public class SpringBiomesMixin {
	@ModifyReturnValue(method = "getNoiseBiome(IIILnet/minecraft/world/level/biome/Climate$Sampler;)Lnet/minecraft/core/Holder;", at = @At("RETURN"))
	private Holder<Biome> astronautics$springs(Holder<Biome> original, int x, int y, int z, Climate.Sampler sampler) {
		return SpringBiomes.at(original, x, y, z, sampler);
	}
}
