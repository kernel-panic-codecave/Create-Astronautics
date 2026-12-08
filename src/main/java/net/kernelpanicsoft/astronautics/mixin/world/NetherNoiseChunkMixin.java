package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.kernelpanicsoft.astronautics.world.Vulkan;
import net.kernelpanicsoft.astronautics.world.VulkanAquifer;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.RandomState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Vulkan's chunks get [VulkanAquifer]: the vanilla Nether's (none) below the crust, the overworld's above it round the
 * lava sea. The Nether's settings keep aquifers off (as vanilla's), so nothing else sees a change.
 */
@Mixin(NoiseChunk.class)
public class NetherNoiseChunkMixin {
	@WrapOperation(method = "<init>", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/levelgen/Aquifer;createDisabled(Lnet/minecraft/world/level/levelgen/Aquifer$FluidPicker;)Lnet/minecraft/world/level/levelgen/Aquifer;"))
	private Aquifer create_astronautics$vulkanAquifer(Aquifer.FluidPicker picker, Operation<Aquifer> original,
			@Local(argsOnly = true) RandomState random, @Local(argsOnly = true, ordinal = 1) int firstNoiseX,
			@Local(argsOnly = true, ordinal = 2) int firstNoiseZ, @Local(argsOnly = true) NoiseSettings noise,
			@Local(argsOnly = true) NoiseGeneratorSettings settings, @Local(ordinal = 1) NoiseRouter wired) {
		Aquifer lower = original.call(picker);
		if (!Vulkan.is(settings)) return lower;
		ChunkPos pos = new ChunkPos(SectionPos.blockToSectionCoord(firstNoiseX), SectionPos.blockToSectionCoord(firstNoiseZ));
		Aquifer upper = Aquifer.create((NoiseChunk) (Object) this, pos, wired, random.aquiferRandom(), noise.minY(), noise.height(),
			VulkanAquifer.UPPER_FLUIDS);
		return new VulkanAquifer(lower, upper);
	}
}
