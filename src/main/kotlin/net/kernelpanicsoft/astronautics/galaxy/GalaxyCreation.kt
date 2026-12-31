package net.kernelpanicsoft.astronautics.galaxy

import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyParameters
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyPreset
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyPresets
import net.minecraft.core.HolderLookup
import net.minecraft.world.level.storage.LevelStorageSource
import java.nio.file.Files

/**
 * The galaxy a world being created will get (Create World, More, Galaxy Settings: GalaxySettingsScreen), as Immersive
 * Portals' dimension stack is chosen: reset to the config's each time the Create World screen opens, and written into
 * the new world's galaxy data as it's made ([write]), so it's that world's from then on. Worlds made otherwise
 * (a dedicated server's) take the config's (GalaxyWorld).
 */
object GalaxyCreation {
	var preset: GalaxyPreset = GalaxyPresets.MILKY_WAY
	var stars: Double = DEFAULT_STARS

	/** A new galaxy's stars unless set otherwise: a million, about 850 light years in radius (the config's default). */
	const val DEFAULT_STARS = 1e6

	/** Fewest stars a galaxy may have. */
	const val MIN_STARS = 1e3

	/**
	 * Back to the config's (a Create World screen opening). From the title screen no server config is loaded (it's
	 * a world's): its defaults then.
	 */
	@JvmStatic
	fun reset() {
		preset = runCatching { GalaxyPresets.byId(AstronauticsConfig.Server.Galaxy.preset) }.getOrNull() ?: GalaxyPresets.MILKY_WAY
		stars = runCatching { AstronauticsConfig.Server.Galaxy.stars }.getOrDefault(DEFAULT_STARS).coerceIn(MIN_STARS, GalaxyPresets.MILKY_WAY_STARS)
	}

	/** Writes the chosen galaxy into a new world's data ([access]'s; the world's [seed]), before it first loads. */
	@JvmStatic
	fun write(access: LevelStorageSource.LevelStorageAccess, seed: Long, registries: HolderLookup.Provider) {
		val file = GalaxyWorld.dataFile(access)
		Files.createDirectories(file.parent)
		// (Saved data writes itself only when dirty.)
		GalaxyWorld.Data.of(GalaxyParameters(seed, preset, stars, deathsEvery = runCatching { GalaxyWorld.deathsEvery() }.getOrDefault(GalaxyParameters.DEATHS_EVERY))).apply { setDirty() }.save(file.toFile(), registries)
	}
}
