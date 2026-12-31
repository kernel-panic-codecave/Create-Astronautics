package net.kernelpanicsoft.astronautics.world;

import net.kernelpanicsoft.astronautics.CreateAstronautics;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.NoiseRouterData;

/**
 * Vulkan, the real Nether reworked (NetherChunkGeneratorMixin, ChunkMapPlanetMixin), and every other star's worlds made
 * as it is (class Y): vanilla's Nether caves below an obsidian crust, the overworld's terrain above it round a lava sea.
 */
public final class Vulkan {
	/** The crust's underside: the vanilla Nether's caves end here. */
	public static final int CRUST_BOTTOM = 120;
	/** The crust's top: the surface world starts here. */
	public static final int CRUST_TOP = 128;
	/** The lava sea's level (where the overworld's sea level lands). */
	public static final int SEA_LEVEL = 144;
	/** The vanilla Nether's own lava sea level, in its caves. */
	public static final int CAVE_SEA_LEVEL = 32;
	/** Overworld sea level (63). */
	private static final int OVERWORLD_SEA_LEVEL = 63;

	private Vulkan() {}

	/** Whether [settings] are Vulkan's (the Nether's, augmented: 256 tall from 0, its sea at [SEA_LEVEL]). */
	public static boolean is(NoiseGeneratorSettings settings) {
		return settings.noiseSettings().minY() == 0 && settings.noiseSettings().height() == 256 && settings.seaLevel() == SEA_LEVEL;
	}

	/** Whether [level] is Vulkan's ground, or another planet's made as it is (either side's). */
	public static boolean is(Level level) {
		if (level.dimension() == Level.NETHER) return true;
		var id = level.dimension().location();
		return id.getNamespace().equals(CreateAstronautics.MOD_ID) && id.getPath().startsWith("planet/")
			&& level.dimensionTypeRegistration().is(BuiltinDimensionTypes.NETHER);
	}

	/**
	 * [settings] with their surface, if they're Vulkan's ([is]); else as they are. Every noise state made of a planet's
	 * settings is made of these (its level's, and its globe's and far terrain's): the Nether's own density is solid from
	 * its roof up, so without them its ground is one flat bedrock ceiling at the top of the world.
	 *
	 * <p>Above [CRUST_TOP], density is the overworld's own {@code final_density} ([NoiseRouterData.overworld]) recentered
	 * ([RecenteredY]: overworld sea level maps to the lava sea's), keeping Nether biomes; below it stays vanilla Nether.
	 * Vanilla noise keys and everything else are untouched, so Nether worldgen packs keep working.
	 */
	public static NoiseGeneratorSettings surfaced(NoiseGeneratorSettings settings, HolderLookup.Provider registries) {
		if (!is(settings)) return settings;
		NoiseRouter vanilla = settings.noiseRouter();
		NoiseRouter overworld = NoiseRouterData.overworld(registries.lookupOrThrow(Registries.DENSITY_FUNCTION),
			registries.lookupOrThrow(Registries.NOISE), false, false);
		RecenteredY raise = new RecenteredY(SEA_LEVEL - OVERWORLD_SEA_LEVEL);
		DensityFunction upperGate = DensityFunctions.yClampedGradient(CRUST_TOP - 1, CRUST_TOP, 0.0, 1.0);
		DensityFunction finalDensity = DensityFunctions.rangeChoice(upperGate, 0.5, 1.5, overworld.finalDensity().mapAll(raise), vanilla.finalDensity());
		// (The surface's own estimate, for its aquifer (VulkanAquifer): the overworld's, raised as its terrain is.)
		DensityFunction initialDensity = DensityFunctions.rangeChoice(upperGate, 0.5, 1.5,
			overworld.initialDensityWithoutJaggedness().mapAll(raise), vanilla.initialDensityWithoutJaggedness());
		// (Aquifer noises: the overworld's, read only by the surface's aquifer; the Nether's caves have none.)
		NoiseRouter router = new NoiseRouter(overworld.barrierNoise(), overworld.fluidLevelFloodednessNoise(), overworld.fluidLevelSpreadNoise(),
			overworld.lavaNoise(), vanilla.temperature(), vanilla.vegetation(), vanilla.continents(), vanilla.erosion(), vanilla.depth(), vanilla.ridges(),
			initialDensity, finalDensity, vanilla.veinToggle(), vanilla.veinRidged(), vanilla.veinGap());
		return new NoiseGeneratorSettings(settings.noiseSettings(), settings.defaultBlock(), settings.defaultFluid(), router,
			settings.surfaceRule(), settings.spawnTarget(), settings.seaLevel(), settings.disableMobGeneration(),
			settings.aquifersEnabled(), settings.oreVeinsEnabled(), settings.useLegacyRandomSource());
	}
}
