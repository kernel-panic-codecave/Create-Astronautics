package net.kernelpanicsoft.astronautics.world

import com.mojang.serialization.Codec
import com.mojang.serialization.DataResult
import com.mojang.serialization.codecs.RecordCodecBuilder
import dev.nyon.klf.MOD_BUS
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass
import net.minecraft.core.Holder
import net.minecraft.core.Registry
import net.minecraft.core.RegistryAccess
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.tags.TagKey
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.levelgen.SurfaceRules
import net.neoforged.neoforge.registries.DataPackRegistryEvent
import java.util.Optional

/**
 * How each kind of planet's surface differs from the overworld's (the ground below it doesn't: PlanetBiomeSource): its
 * own biomes, each standing for the overworld biomes of a kind; the blocks its surface is made of; and what fills its
 * seas, if anything. Earth-like worlds (class M) have none: their surface is the overworld's.
 *
 * A style is data ([KEY]): one JSON each under `data/<pack>/create_astronautics/planet_style/`, so a pack adds a style,
 * or changes one, without code. They're loaded with the world's registries (a datapack registry, synced to clients),
 * and a planet's generator names its style by key ([PlanetBiomeSource]), so the style is the same on both sides.
 */
object PlanetStyles {
	/** The styles' registry: their JSONs' folder is named for it (data/<pack>/create_astronautics/planet_style/). */
	val KEY: ResourceKey<Registry<Style>> = ResourceKey.createRegistryKey(CreateAstronautics.id("planet_style"))

	/**
	 * A planet surface's style: its biomes ([biomes]) and which stands for each overworld biome ([surface]: the first
	 * of [rules] whose tag it has, else [default]); its surface rule ([rule], put ahead of the overworld's, near the
	 * surface only); and its seas' fluid ([fluid]: air for none, its basins dry).
	 *
	 * Its JSON: [classes] the planet classes it's for (their survey letters, `"K"`), [rules] each a list of biome tags
	 * and the style's biome for them, [default] for everywhere else, [fluid] the block that fills its seas, and
	 * [layers] each of its biomes' ground.
	 */
	class Style(
		val classes: List<PlanetClass>,
		val rules: List<Rule>,
		val default: ResourceKey<Biome>,
		val fluid: BlockState,
		val layers: Map<ResourceKey<Biome>, Layers>,
	) {
		val biomes: List<ResourceKey<Biome>> = (rules.map { it.biome } + default).distinct()

		fun surface(biome: Holder<Biome>): ResourceKey<Biome> {
			for (rule in rules) for (tag in rule.tags) if (biome.`is`(tag)) return rule.biome
			return default
		}

		/**
		 * Each of its biomes' ground; and anywhere else near the surface, its [default]'s (where the overworld's biome
		 * reaches up to the ground: a valley deeper than the climate's surface, PlanetBiomeSource.UNDERGROUND), so no
		 * overworld surface shows (and its grass and flowers have nothing to grow on).
		 */
		val rule: SurfaceRules.RuleSource by lazy {
			SurfaceRules.ifTrue(
				SurfaceRules.abovePreliminarySurface(),
				SurfaceRules.sequence(
					*layers.map { (biome, layers) -> SurfaceRules.ifTrue(SurfaceRules.isBiome(biome), layers.rule()) }.toTypedArray(),
					layers.getValue(default).rule(),
				),
			)
		}

		companion object {
			val CODEC: Codec<Style> = RecordCodecBuilder.create<Style> { instance ->
				instance.group(
					PLANET_CLASS.listOf().fieldOf("classes").forGetter { it.classes },
					Rule.CODEC.listOf().fieldOf("rules").forGetter { it.rules },
					ResourceKey.codec(Registries.BIOME).fieldOf("default").forGetter { it.default },
					FLUID.fieldOf("fluid").forGetter { it.fluid },
					Codec.unboundedMap(ResourceKey.codec(Registries.BIOME), Layers.CODEC).fieldOf("layers").forGetter { it.layers },
				).apply(instance, ::Style)
			}.flatXmap({ style ->
				val missing = (style.rules.map { it.biome } + style.default).filterNot { it in style.layers }
				if (missing.isEmpty()) DataResult.success(style)
				else DataResult.error { "no layers for ${missing.joinToString()}" }
			}, { DataResult.success(it) })
		}
	}

	/** A style rule: the overworld biomes with any of [tags] are [biome]'s on the planet's surface. */
	class Rule(val tags: List<TagKey<Biome>>, val biome: ResourceKey<Biome>) {
		companion object {
			val CODEC: Codec<Rule> = RecordCodecBuilder.create<Rule> { instance ->
				instance.group(
					TagKey.codec(Registries.BIOME).listOf().fieldOf("tags").forGetter { it.tags },
					ResourceKey.codec(Registries.BIOME).fieldOf("biome").forGetter { it.biome },
				).apply(instance, ::Rule)
			}
		}
	}

	/**
	 * A biome's ground: its [top] block, the few [under] it, and the [deep]er layer under those (if not just stone);
	 * each a block ([Block]), or [STRATA].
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

		companion object {
			val CODEC: Codec<Layers> = RecordCodecBuilder.create<Layers> { instance ->
				instance.group(
					LAYER.fieldOf("top").forGetter { it.top },
					LAYER.fieldOf("under").forGetter { it.under },
					LAYER.optionalFieldOf("deep").forGetter { Optional.ofNullable(it.deep) },
				).apply(instance) { top, under, deep -> Layers(top, under, deep.orElse(null)) }
			}
		}
	}

	/** A layer of strata: vanilla's bands of coloured terracotta, by height (as the badlands' are), sediments laid down. */
	val STRATA = Any()

	/** The name [STRATA] goes by in a layer's JSON. */
	private const val STRATA_NAME = "strata"

	private val PLANET_CLASS: Codec<PlanetClass> = Codec.STRING.comapFlatMap({ letter ->
		PlanetClass.ALL.firstOrNull { it.letter.toString() == letter }?.let { DataResult.success(it) }
			?: DataResult.error { "no planet class $letter" }
	}, { it.letter.toString() })

	private val BLOCK: Codec<Block> = ResourceLocation.CODEC.comapFlatMap({ id ->
		BuiltInRegistries.BLOCK.getOptional(id).map { DataResult.success(it) }
			.orElseGet { DataResult.error { "no block $id" } }
	}, { BuiltInRegistries.BLOCK.getKey(it) })

	/** A sea's fluid: a block with a fluid (its default state's), or [Blocks.AIR] for none. */
	private val FLUID: Codec<BlockState> = BLOCK.comapFlatMap({ block ->
		if (block == Blocks.AIR || !block.defaultBlockState().fluidState.isEmpty) DataResult.success(block.defaultBlockState())
		else DataResult.error { "${BuiltInRegistries.BLOCK.getKey(block)} isn't a fluid" }
	}, { it.block })

	/** A layer: a block's id, or [STRATA_NAME]. */
	private val LAYER: Codec<Any> = Codec.STRING.comapFlatMap({ name ->
		if (name == STRATA_NAME) DataResult.success(STRATA)
		else ResourceLocation.tryParse(name)?.let { id ->
			BuiltInRegistries.BLOCK.getOptional(id).map { DataResult.success(it as Any) }
				.orElseGet { DataResult.error { "no block $id" } }
		} ?: DataResult.error { "not a block: $name" }
	}, { layer -> if (layer === STRATA) STRATA_NAME else BuiltInRegistries.BLOCK.getKey(layer as Block).toString() })

	/** The style [key] names. */
	fun of(registries: RegistryAccess, key: ResourceKey<Style>): Holder.Reference<Style> =
		registries.registryOrThrow(KEY).getHolderOrThrow(key)

	/** The style of [planetClass]'s worlds; null if none is (Earth-like worlds have the overworld's surface). */
	fun of(registries: RegistryAccess, planetClass: PlanetClass): Holder.Reference<Style>? {
		val registry = registries.registryOrThrow(KEY)
		val key = registry.entrySet().sortedBy { it.key.location() }.firstOrNull { planetClass in it.value.classes }?.key ?: return null
		return registry.getHolderOrThrow(key)
	}

	/** Registers the styles' registry: their JSONs loaded with the world's, and synced to clients. */
	fun init() {
		MOD_BUS.addListener<DataPackRegistryEvent.NewRegistry> {
			it.dataPackRegistry(KEY, Style.CODEC, Style.CODEC)
		}
	}

	/**
	 * Class K's biomes, the rust style's (`planet_style/rust.json`): cold and dry, thin air. Once like Earth, till its
	 * air and seas were stripped away by its star's wind and its iron rusted: rusty dust and rock, ice at the poles;
	 * its seas' beds dry, layered with their sediments (salt where the last of them dried up), its rivers' channels
	 * dry. So it's where clay, sand and gravel are to be had.
	 */
	object RustBiomes {
		val PLAINS = biome("rust_plains")
		val SEABED = biome("rust_seabed")
		val SALT_FLATS = biome("rust_salt_flats")
		val CHANNEL = biome("rust_channel")
		val DUNES = biome("rust_dunes")
		val HIGHLANDS = biome("rust_highlands")
		val POLAR_CAP = biome("rust_polar_cap")
	}

	/**
	 * Class H's biomes, the hot style's (`planet_style/hot.json`): hot and dry, thin air. Sand, stone and basalt, a
	 * few oases' water (the generator's aquifers and surface water remain), little more; dunes where dunes are,
	 * canyons' stone in the badlands.
	 */
	object HotBiomes {
		val PLAINS = biome("hot_plains")
		val OASIS = biome("hot_oasis")
		val DUNES = biome("hot_dunes")
		val MESA = biome("hot_mesa")
		val MOUNTAINS = biome("hot_mountains")
		val ICE = biome("hot_ice") // (shouldn't appear; if it does, it's still hot rock)
	}

	private fun biome(name: String): ResourceKey<Biome> = ResourceKey.create(Registries.BIOME, CreateAstronautics.id(name))
}
