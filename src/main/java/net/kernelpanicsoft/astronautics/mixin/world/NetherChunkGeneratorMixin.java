package net.kernelpanicsoft.astronautics.mixin.world;

import net.kernelpanicsoft.astronautics.world.Vulkan;
import net.minecraft.core.Holder;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.SurfaceRules;
import net.minecraft.world.level.levelgen.VerticalAnchor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The real Nether gains a thin crust and a surfaced, lava-sea upper world while preserving Nether generator data:
 * everything is left as vanilla Nether (router, surface rules, biomes, random source, ore veins, sea fluid) except the
 * height (0..256 with a lava sea at {@link #SEA_LEVEL}), an obsidian crust at {@link #CRUST_BOTTOM}..{@link #CRUST_TOP}
 * ahead of vanilla's rules, and our fluid picker. The upper surface itself is recentered overworld terrain
 * (ChunkMapPlanetMixin). Nether worldgen packs keep working; no noise is reimplemented.
 */
@Mixin(NoiseBasedChunkGenerator.class)
public class NetherChunkGeneratorMixin {
	@Unique
    private static final int CRUST_BOTTOM = 120;
	@Unique
    private static final int CRUST_TOP = 128;
	@Unique
    private static final int SEA_LEVEL = 144;

	@ModifyVariable(method = "<init>", at = @At("HEAD"), argsOnly = true)
	private static Holder<NoiseGeneratorSettings> augmentNetherSettings(Holder<NoiseGeneratorSettings> settings) {
		if (settings.unwrapKey().orElse(null) != NoiseGeneratorSettings.NETHER) return settings;
		if (!settings.isBound()) return settings;
		NoiseGeneratorSettings vanilla = settings.value();
		NoiseSettings noise = vanilla.noiseSettings();
		if (noise.minY() == 0 && noise.height() == 256) return settings;

		// Noise router untouched: terrain above the crust and Nether caves below both read vanilla noise keys;
		// the upper terrain is composed onto it later, in ChunkMapPlanetMixin, once noises can be wired.
		NoiseRouter router = vanilla.noiseRouter();

		SurfaceRules.RuleSource crust = SurfaceRules.sequence(
			SurfaceRules.ifTrue(SurfaceRules.yBlockCheck(VerticalAnchor.absolute(CRUST_BOTTOM), 0),
				SurfaceRules.ifTrue(SurfaceRules.not(SurfaceRules.yBlockCheck(VerticalAnchor.absolute(CRUST_TOP), 0)),
					SurfaceRules.state(Blocks.OBSIDIAN.defaultBlockState()))));
		// Soul sand beaches round the lava sea, as sand round the overworld's (soul soil beneath, as its sandstone); the
		// band's top ragged by the surface depth noise.
		SurfaceRules.RuleSource beach = SurfaceRules.ifTrue(SurfaceRules.yBlockCheck(VerticalAnchor.absolute(SEA_LEVEL - 5), 0),
			SurfaceRules.ifTrue(SurfaceRules.not(SurfaceRules.yBlockCheck(VerticalAnchor.absolute(SEA_LEVEL + 2), 1)),
				SurfaceRules.sequence(
					SurfaceRules.ifTrue(SurfaceRules.ON_FLOOR, SurfaceRules.state(Blocks.SOUL_SAND.defaultBlockState())),
					SurfaceRules.ifTrue(SurfaceRules.UNDER_FLOOR, SurfaceRules.state(Blocks.SOUL_SOIL.defaultBlockState())))));

		// No roof: the vanilla rules' bedrock over the Nether would cap the peaks that reach the top of the world.
		SurfaceRules.RuleSource open = SurfaceRules.ifTrue(SurfaceRules.yBlockCheck(VerticalAnchor.belowTop(5), 0),
			SurfaceRules.state(vanilla.defaultBlock()));

		NoiseGeneratorSettings augmented = new NoiseGeneratorSettings(
			NoiseSettings.create(0, 256, noise.noiseSizeHorizontal(), noise.noiseSizeVertical()),
			vanilla.defaultBlock(), vanilla.defaultFluid(), router,
			SurfaceRules.sequence(crust, beach, open, vanilla.surfaceRule()), vanilla.spawnTarget(), SEA_LEVEL,
			vanilla.disableMobGeneration(), vanilla.aquifersEnabled(), vanilla.oreVeinsEnabled(), vanilla.useLegacyRandomSource());
		return Holder.direct(augmented);
	}

	@Inject(method = "createFluidPicker", at = @At("HEAD"), cancellable = true)
	private static void astronautics$netherFluidPicker(NoiseGeneratorSettings settings, CallbackInfoReturnable<Aquifer.FluidPicker> cir) {
		if (settings.noiseSettings().height() != 256 || settings.seaLevel() != SEA_LEVEL) return;
		// The vanilla Nether's own lava sea in its caves; the surface's lava sea above the crust (its aquifer: VulkanAquifer).
		Aquifer.FluidStatus caves = new Aquifer.FluidStatus(Vulkan.CAVE_SEA_LEVEL, Blocks.LAVA.defaultBlockState());
		Aquifer.FluidStatus surface = new Aquifer.FluidStatus(Vulkan.SEA_LEVEL, Blocks.LAVA.defaultBlockState());
		cir.setReturnValue((x, y, z) -> y < CRUST_BOTTOM ? caves : surface);
	}
}
