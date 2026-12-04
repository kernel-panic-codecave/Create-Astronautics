package net.kernelpanicsoft.astronautics.world

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.minecraft.core.Holder
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.tags.TagKey
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.levelgen.SurfaceRules
import net.neoforged.neoforge.common.Tags

/**
 * How each kind of planet's surface differs from the overworld's (the ground below it doesn't: PlanetBiomeSource): its
 * own biomes, each standing for the overworld biomes of a kind; the blocks its surface is made of; and what fills its
 * seas, if anything. Earth-like worlds (class M) have none: their surface is the overworld's.
 */
object PlanetStyles {
	/**
	 * A planet surface's style: its biomes ([biomes]) and which stands for each overworld biome ([surface]: the first
	 * of [rules] whose tag it has, else [default]); its surface rule ([rule], put ahead of the overworld's, near the
	 * surface only); and its seas' fluid ([fluid]: air for none, its basins dry).
	 */
	class Style(
		val id: String,
		val rules: List<Pair<List<TagKey<Biome>>, ResourceKey<Biome>>>,
		val default: ResourceKey<Biome>,
		val fluid: BlockState,
		surface: List<Pair<ResourceKey<Biome>, Layers>>,
	) {
		val biomes: List<ResourceKey<Biome>> = (rules.map { it.second } + default).distinct()

		fun surface(biome: Holder<Biome>): ResourceKey<Biome> {
			for ((tags, key) in rules) for (tag in tags) if (biome.`is`(tag)) return key
			return default
		}

		/**
		 * Each of its biomes' ground; and anywhere else near the surface, its [default]'s (where the overworld's biome
		 * reaches up to the ground: a valley deeper than the climate's surface, PlanetBiomeSource.UNDERGROUND), so no
		 * overworld surface shows (and its grass and flowers have nothing to grow on).
		 */
		val rule: SurfaceRules.RuleSource = SurfaceRules.ifTrue(
			SurfaceRules.abovePreliminarySurface(),
			SurfaceRules.sequence(
				*surface.map { (biome, layers) -> SurfaceRules.ifTrue(SurfaceRules.isBiome(biome), layers.rule()) }.toTypedArray(),
				surface.first { it.first == default }.second.rule(),
			),
		)
	}

	/**
	 * A biome's ground: its [top] block, the few [under] it, and the [deep]er layer under those (if not just stone);
	 * each a block, or [STRATA].
	 */
	class Layers(val top: Any, val under: Any, val deep: Any? = null) {
		fun rule(): SurfaceRules.RuleSource = SurfaceRules.sequence(
			*listOfNotNull(
				SurfaceRules.ifTrue(SurfaceRules.ON_FLOOR, of(top)),
				SurfaceRules.ifTrue(SurfaceRules.UNDER_FLOOR, of(under)),
				deep?.let { SurfaceRules.ifTrue(SurfaceRules.DEEP_UNDER_FLOOR, of(it)) },
			).toTypedArray(),
		)

		private fun of(layer: Any): SurfaceRules.RuleSource = when (layer) {
			STRATA -> SurfaceRules.bandlands()
			is Block -> SurfaceRules.state(layer.defaultBlockState())
			else -> error("Not a layer: $layer")
		}
	}

	/** A layer of strata: vanilla's bands of coloured terracotta, by height (as the badlands' are), sediments laid down. */
	val STRATA = Any()

	private fun biome(name: String): ResourceKey<Biome> = ResourceKey.create(Registries.BIOME, CreateAstronautics.id(name))

	// ---------------------------------------------------------------------------------------------------------------
	// Class K: cold and dry, thin air. Once like Earth, till its air and seas were stripped away by its star's wind and
	// its iron rusted: rusty dust and rock, ice at the poles; its seas' beds dry, layered with their sediments (salt
	// where the last of them dried up), its rivers' channels dry. So it's where clay, sand and gravel are to be had:
	// dry clay thick under the old seabeds' dust (where water lay on rock for ages), gravel down the old rivers, sand and
	// gravel under the plains.

	val RUST_PLAINS = biome("rust_plains")
	val RUST_SEABED = biome("rust_seabed")
	val RUST_SALT_FLATS = biome("rust_salt_flats")
	val RUST_CHANNEL = biome("rust_channel")
	val RUST_DUNES = biome("rust_dunes")
	val RUST_HIGHLANDS = biome("rust_highlands")
	val RUST_POLAR_CAP = biome("rust_polar_cap")

	val RUST = Style(
		"rust",
		listOf(
			listOf(Tags.Biomes.IS_ICY, Tags.Biomes.IS_SNOWY) to RUST_POLAR_CAP,
			listOf(Tags.Biomes.IS_DEEP_OCEAN) to RUST_SALT_FLATS,
			listOf(Tags.Biomes.IS_OCEAN, Tags.Biomes.IS_SWAMP) to RUST_SEABED,
			listOf(Tags.Biomes.IS_RIVER) to RUST_CHANNEL,
			listOf(Tags.Biomes.IS_MOUNTAIN, Tags.Biomes.IS_MOUNTAIN_PEAK, Tags.Biomes.IS_MOUNTAIN_SLOPE,
				Tags.Biomes.IS_HILL, Tags.Biomes.IS_WINDSWEPT, Tags.Biomes.IS_STONY_SHORES) to RUST_HIGHLANDS,
			listOf(Tags.Biomes.IS_DESERT, Tags.Biomes.IS_BADLANDS, Tags.Biomes.IS_SANDY, Tags.Biomes.IS_SAVANNA,
				Tags.Biomes.IS_BEACH) to RUST_DUNES,
		),
		RUST_PLAINS,
		Blocks.AIR.defaultBlockState(),
		listOf(
			RUST_POLAR_CAP to Layers(Blocks.SNOW_BLOCK, Blocks.PACKED_ICE),
			RUST_DUNES to Layers(Blocks.RED_SAND, Blocks.RED_SAND, Blocks.RED_SANDSTONE),
			RUST_SALT_FLATS to Layers(Blocks.CALCITE, AstronauticsBlocks.DRY_CLAY.get(), STRATA),
			RUST_SEABED to Layers(Blocks.RED_SAND, AstronauticsBlocks.DRY_CLAY.get(), STRATA),
			RUST_CHANNEL to Layers(Blocks.GRAVEL, Blocks.GRAVEL, Blocks.SAND),
			RUST_HIGHLANDS to Layers(Blocks.TERRACOTTA, Blocks.RED_TERRACOTTA),
			RUST_PLAINS to Layers(Blocks.RED_SAND, Blocks.RED_SAND, Blocks.GRAVEL),
		),
	)

	// ---------------------------------------------------------------------------------------------------------------
	// Class H: hot and dry, thin air. Sand, stone and basalt, a few oases' water (the generator's aquifers and
	// surface water remain), little more; dunes where dunes are, canyons' stone in the badlands.

	val HOT_PLAINS = biome("hot_plains")
	val HOT_OASIS = biome("hot_oasis")
	val HOT_DUNES = biome("hot_dunes")
	val HOT_MESA = biome("hot_mesa")
	val HOT_MOUNTAINS = biome("hot_mountains")
	val HOT_ICE = biome("hot_ice") // (shouldn't appear; if it does, it's still hot rock)

	val HOT = Style(
		"hot",
		listOf(
			listOf(Tags.Biomes.IS_ICY, Tags.Biomes.IS_SNOWY) to HOT_ICE,
			listOf(Tags.Biomes.IS_MOUNTAIN, Tags.Biomes.IS_MOUNTAIN_PEAK, Tags.Biomes.IS_MOUNTAIN_SLOPE,
				Tags.Biomes.IS_HILL, Tags.Biomes.IS_WINDSWEPT, Tags.Biomes.IS_STONY_SHORES) to HOT_MOUNTAINS,
			listOf(Tags.Biomes.IS_BADLANDS) to HOT_MESA,
			listOf(Tags.Biomes.IS_DESERT, Tags.Biomes.IS_SANDY, Tags.Biomes.IS_SAVANNA, Tags.Biomes.IS_BEACH) to HOT_DUNES,
			listOf(Tags.Biomes.IS_RIVER, Tags.Biomes.IS_SWAMP, Tags.Biomes.IS_OCEAN, Tags.Biomes.IS_JUNGLE, Tags.Biomes.IS_FOREST) to HOT_OASIS,
		),
		HOT_PLAINS,
		Blocks.WATER.defaultBlockState(),
		listOf(
			HOT_ICE to Layers(Blocks.GRANITE, Blocks.STONE),
			HOT_MOUNTAINS to Layers(Blocks.TERRACOTTA, Blocks.RED_TERRACOTTA, Blocks.STONE),
			HOT_MESA to Layers(Blocks.RED_SAND, Blocks.RED_SAND, Blocks.RED_SANDSTONE),
			HOT_DUNES to Layers(Blocks.SAND, Blocks.SAND, Blocks.SANDSTONE),
			HOT_OASIS to Layers(Blocks.GRASS_BLOCK, Blocks.DIRT),
			HOT_PLAINS to Layers(Blocks.SAND, Blocks.SANDSTONE),
		),
	)

	private val styles = listOf(RUST, HOT).associateBy { it.id }

	/** The style called [id]. */
	fun of(id: String): Style = styles[id] ?: error("No planet style $id")

	/** A planet class's style; null for Earth-like worlds (the overworld's own surface), and those without one yet. */
	fun of(planetClass: PlanetClass): Style? = when (planetClass) {
		PlanetClass.K -> RUST
		PlanetClass.H -> HOT
		else -> null
	}
}
