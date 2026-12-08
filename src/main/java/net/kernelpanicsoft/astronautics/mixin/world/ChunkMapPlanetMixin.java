package net.kernelpanicsoft.astronautics.mixin.world;

import androidx.annotation.NonNull;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces;
import net.kernelpanicsoft.astronautics.world.RecenteredY;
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
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A planet's level gets its noise made for a planet (PlanetSurfaces, PlanetNoise): seamless across its wrapping edges,
 * its climate scaled to its size; as the level's chunk map makes its noise state, whatever generator it has.
 *
 * <p>The Nether (Vulkan) takes its upper surface as vanilla <b>overworld</b> terrain, composed with its own Nether
 * caves below the crust (NetherChunkGeneratorMixin): above {@link #CRUST_TOP}, density is the overworld's own
 * {@code final_density} ([NoiseRouterData.overworld]) recentered onto the Nether ([RecenteredY]: overworld sea level maps
 * to the crust), keeping Nether biomes; below it stays vanilla Nether. Vanilla noise keys and everything else are
 * untouched, so Nether-worldgen packs keep working. The augmented settings are then passed back through
 * [RandomState.create], which runs its normal noise-wiring over the composed tree.
 */
@Mixin(ChunkMap.class)
public class ChunkMapPlanetMixin {
	@Unique
    private static final int CRUST_TOP = 128;
	/** Overworld sea level (63). */
	@Unique
    private static final int OVERWORLD_SEA_LEVEL = 63;
	/** The Nether lava sea level; overworld sea level is recentered to map onto it. */
	@Unique
    private static final int SEA_LEVEL = 144;
	/** Overworld sea level maps to the lava sea level; its Y gradients are raised by this much. */
	@Unique
    private static final int RECENTER_SHIFT = SEA_LEVEL - OVERWORLD_SEA_LEVEL;

	@WrapOperation(method = "<init>", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/levelgen/RandomState;create(Lnet/minecraft/world/level/levelgen/NoiseGeneratorSettings;Lnet/minecraft/core/HolderGetter;J)Lnet/minecraft/world/level/levelgen/RandomState;"))
	private RandomState create_astronautics$planet(NoiseGeneratorSettings settings,
												   HolderGetter<NormalNoise.NoiseParameters> noiseParametersGetter, long levelSeed, Operation<RandomState> original,
												   @Local(argsOnly = true) ServerLevel level) {
		NoiseGeneratorSettings effective = level.dimension() == Level.NETHER ? create_astronautics$overworldTerrainOnNetherSurface(settings, noiseParametersGetter, level) : settings;
		RandomState state = original.call(effective, noiseParametersGetter, PlanetSurfaces.seed(level.dimension(), levelSeed));
		return PlanetSurfaces.shape(state, level.dimension());
	}

	/** [settings] with recentered vanilla overworld terrain above the Nether crust, its Nether caves untouched below. */
	@Unique
    private static NoiseGeneratorSettings create_astronautics$overworldTerrainOnNetherSurface(
			NoiseGeneratorSettings settings, HolderGetter<NormalNoise.NoiseParameters> noises, ServerLevel level) {
		NoiseRouter vanilla = settings.noiseRouter();
		DensityFunction lower = vanilla.finalDensity();

		RegistryAccess registries = level.registryAccess();
		HolderGetter<DensityFunction> densityFunctions = registries.lookupOrThrow(Registries.DENSITY_FUNCTION);
		HolderGetter<NormalNoise.NoiseParameters> noiseParameters = noises;
		// Vanilla overworld terrain, untouched; only its input coordinate is recentered onto the Nether.
		NoiseRouter overworld = NoiseRouterData.overworld(densityFunctions, noiseParameters, false, false);
		NoiseRouter router = create_astronautics$getNoiseRouter(overworld, lower, vanilla);

		return new NoiseGeneratorSettings(settings.noiseSettings(), settings.defaultBlock(), settings.defaultFluid(), router,
			settings.surfaceRule(), settings.spawnTarget(), settings.seaLevel(), settings.disableMobGeneration(),
			settings.aquifersEnabled(), settings.oreVeinsEnabled(), settings.useLegacyRandomSource());
	}

	@Unique
    @NonNull
	private static NoiseRouter create_astronautics$getNoiseRouter(NoiseRouter overworld, DensityFunction lower, NoiseRouter vanilla) {
		RecenteredY raise = new RecenteredY(RECENTER_SHIFT);
		DensityFunction upperGate = DensityFunctions.yClampedGradient(CRUST_TOP - 1, CRUST_TOP, 0.0, 1.0);
		DensityFunction finalDensity = DensityFunctions.rangeChoice(upperGate, 0.5, 1.5, overworld.finalDensity().mapAll(raise), lower);
		// (The surface's own estimate, for its aquifer (VulkanAquifer): the overworld's, raised as its terrain is.)
		DensityFunction initialDensity = DensityFunctions.rangeChoice(upperGate, 0.5, 1.5,
			overworld.initialDensityWithoutJaggedness().mapAll(raise), vanilla.initialDensityWithoutJaggedness());

		// (Aquifer noises: the overworld's, read only by the surface's aquifer; the Nether's caves have none.)
		return new NoiseRouter(overworld.barrierNoise(), overworld.fluidLevelFloodednessNoise(), overworld.fluidLevelSpreadNoise(),
			overworld.lavaNoise(), vanilla.temperature(), vanilla.vegetation(), vanilla.continents(), vanilla.erosion(), vanilla.depth(), vanilla.ridges(),
			initialDensity, finalDensity, vanilla.veinToggle(), vanilla.veinRidged(), vanilla.veinGap());
	}
}
