package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.NoiseRouterData;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A planet's level gets its noise made for a planet (PlanetSurfaces, PlanetNoise): seamless across its wrapping edges,
 * its climate scaled to its size; as the level's chunk map makes its noise state, whatever generator it has.
 *
 * <p>The Nether (Vulkan) takes its upper surface as vanilla <b>overworld</b> terrain, composed with its own Nether
 * caves below the crust (NetherChunkGeneratorMixin): above {@link #CRUST_TOP}, the density is the overworld's own
 * {@code final_density} ([NoiseRouterData.overworld]); below it stays vanilla Nether. Nether biomes still ride on top;
 * vanilla noise keys and everything else are untouched, so Nether-worldgen packs keep working.
 */
@Mixin(ChunkMap.class)
public class ChunkMapPlanetMixin {
	private static final int CRUST_TOP = 128;

	@WrapOperation(method = "<init>", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/levelgen/RandomState;create(Lnet/minecraft/world/level/levelgen/NoiseGeneratorSettings;Lnet/minecraft/core/HolderGetter;J)Lnet/minecraft/world/level/levelgen/RandomState;"))
	private RandomState create_astronautics$planet(NoiseGeneratorSettings settings,
			HolderGetter<NormalNoise.NoiseParameters> noises, long seed, Operation<RandomState> original,
			@Local(argsOnly = true) ServerLevel level) {
		NoiseGeneratorSettings effective = level.dimension() == Level.NETHER ? overworldTerrainOnNetherSurface(settings, noises, level) : settings;
		RandomState state = original.call(effective, noises, seed);
		return PlanetSurfaces.shape(state, level.dimension());
	}

	/** [settings] with the overworld's own terrain density above the Nether crust, its Nether caves untouched below. */
	private static NoiseGeneratorSettings overworldTerrainOnNetherSurface(
			NoiseGeneratorSettings settings, HolderGetter<NormalNoise.NoiseParameters> noises, ServerLevel level) {
		NoiseRouter vanilla = settings.noiseRouter();
		DensityFunction lower = vanilla.finalDensity();

		RegistryAccess registries = level.registryAccess();
		HolderGetter<DensityFunction> densityFunctions = registries.lookupOrThrow(Registries.DENSITY_FUNCTION);
		// The Nether's own noise source, passed through; vanilla overworld keys (minecraft:overworld/*) it reads are pack-augmented too.
		HolderGetter<NormalNoise.NoiseParameters> noiseParameters = noises;
		DensityFunction overworldTerrain = NoiseRouterData.overworld(densityFunctions, noiseParameters, false, false).finalDensity();

		DensityFunction upperGate = DensityFunctions.yClampedGradient(CRUST_TOP - 1, CRUST_TOP, 0.0, 1.0);
		DensityFunction finalDensity = DensityFunctions.rangeChoice(upperGate, 0.5, 1.5, overworldTerrain, lower);

		NoiseRouter router = new NoiseRouter(vanilla.barrierNoise(), vanilla.fluidLevelFloodednessNoise(), vanilla.fluidLevelSpreadNoise(),
			vanilla.lavaNoise(), vanilla.temperature(), vanilla.vegetation(), vanilla.continents(), vanilla.erosion(), vanilla.depth(), vanilla.ridges(),
			vanilla.initialDensityWithoutJaggedness(), finalDensity, vanilla.veinToggle(), vanilla.veinRidged(), vanilla.veinGap());

		return new NoiseGeneratorSettings(settings.noiseSettings(), settings.defaultBlock(), settings.defaultFluid(), router,
			settings.surfaceRule(), settings.spawnTarget(), settings.seaLevel(), settings.disableMobGeneration(),
			settings.aquifersEnabled(), settings.oreVeinsEnabled(), settings.useLegacyRandomSource());
	}
}
