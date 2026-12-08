package net.kernelpanicsoft.astronautics.world;

import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;

/**
 * Vulkan, the real Nether reworked (NetherChunkGeneratorMixin, ChunkMapPlanetMixin): vanilla's Nether caves below an
 * obsidian crust, the overworld's terrain above it round a lava sea.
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

	private Vulkan() {}

	/** Whether [settings] are Vulkan's (the Nether's, augmented: 256 tall from 0, its sea at [SEA_LEVEL]). */
	public static boolean is(NoiseGeneratorSettings settings) {
		return settings.noiseSettings().minY() == 0 && settings.noiseSettings().height() == 256 && settings.seaLevel() == SEA_LEVEL;
	}
}
