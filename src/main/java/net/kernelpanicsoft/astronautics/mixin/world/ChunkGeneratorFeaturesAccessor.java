package net.kernelpanicsoft.astronautics.mixin.world;

import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;
import java.util.function.Supplier;

/** A generator's features in the order it places them, step by step (FarFeatures places them as it does). */
@Mixin(ChunkGenerator.class)
public interface ChunkGeneratorFeaturesAccessor {
	@Accessor("featuresPerStep")
	Supplier<List<FeatureSorter.StepFeatureData>> astronautics$featuresPerStep();
}
