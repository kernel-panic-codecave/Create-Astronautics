package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Surface-life forest biomes are filtered off Vulkan's surface; underground Nether biomes remain. */
@Mixin(MultiNoiseBiomeSource.class)
public class NetherSurfaceBiomeMixin {
	private static final int CRUST_TOP = 128;

	@ModifyReturnValue(method = "getNoiseBiome(IIILnet/minecraft/world/level/biome/Climate$Sampler;)Lnet/minecraft/core/Holder;", at = @At("RETURN"))
	private Holder<Biome> create_astronautics$filterNetherSurfaceForests(Holder<Biome> original, int x, int y, int z, Climate.Sampler sampler) {
		if (y * 4 < CRUST_TOP) return original; // underground Nether biomes remain
		if (!original.is(Biomes.CRIMSON_FOREST) && !original.is(Biomes.WARPED_FOREST)) return original;
		// On Vulkan nothing sustains life; strip fungus-forest biomes incl. beneath lava.
		MultiNoiseBiomeSource self = (MultiNoiseBiomeSource) (Object) this;
		return self.possibleBiomes().stream()
			.filter(h -> h.is(Biomes.NETHER_WASTES))
			.findFirst()
			.or(() -> self.possibleBiomes().stream()
				.filter(h -> !h.is(Biomes.CRIMSON_FOREST) && !h.is(Biomes.WARPED_FOREST))
				.findFirst())
			.orElse(original);
	}
}
