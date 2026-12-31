package net.kernelpanicsoft.astronautics.world

import com.mojang.datafixers.util.Either
import com.mojang.serialization.Codec
import com.mojang.serialization.DataResult
import com.mojang.serialization.MapCodec
import com.mojang.serialization.codecs.RecordCodecBuilder
import dev.nyon.klf.MOD_BUS
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass
import net.kernelpanicsoft.astronautics.physics.galaxy.WeatherField
import net.minecraft.core.Holder
import net.minecraft.core.Registry
import net.minecraft.core.RegistryAccess
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.tags.TagKey
import net.minecraft.util.KeyDispatchDataCodec
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.dimension.LevelStem
import net.minecraft.world.level.levelgen.SurfaceRules
import net.minecraft.world.level.levelgen.synth.NormalNoise
import net.neoforged.neoforge.registries.DataPackRegistryEvent
import java.util.Optional
import kotlin.math.PI
import kotlin.math.ln
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * How each kind of planet's surface is generated: which world's generator it takes (the overworld's, the nether's), and
 * how it differs from it (the ground below doesn't: PlanetBiomeSource): its own biomes, each standing for the
 * generator's biomes of a kind; the blocks its surface is made of; and what fills its seas, if anything. Earth-like
 * worlds (class M) take the overworld as it is; demon worlds (class Y) the nether.
 *
 * A style is data ([KEY]): one JSON each under `data/<pack>/astronautics/planet_style/`, so a pack adds a style,
 * or changes one, without code. They're loaded with the world's registries (a datapack registry, synced to clients),
 * and a planet's generator names its style by key ([PlanetBiomeSource]), so the style is the same on both sides.
 */
object PlanetStyles {
	/** The styles' registry: their JSONs' folder is named for it (data/<pack>/astronautics/planet_style/). */
	val KEY: ResourceKey<Registry<Style>> = ResourceKey.createRegistryKey(CreateAstronautics.id("planet_style"))

	/**
	 * A planet surface's style: the world it takes its generator from ([generator], a `LevelStem` key such as
	 * `minecraft:overworld` or `minecraft:the_nether`); and, if it restyles that generator ([restyles]), its own biomes
	 * ([biomes]), which stands for each of the generator's ([surface]: the first of [rules] whose tag it has, else
	 * [default]), its surface rule ([rule], put ahead of the generator's, near the surface only), and its seas' fluid
	 * ([fluid]: air for none, its basins dry). Either way, its [shifts]: how far each climate noise is moved, by the
	 * noise's key (`minecraft:continentalness` down sinks the land, an ocean world; `minecraft:temperature` up warms it),
	 * which its terrain, biomes and globe all follow (PlanetNoise); its [craters], if it has them (an airless world's), the biome of the old lava in
	 * their basins ([lava]) and the ground of the rubble round the fresh ([rubble]); its ice caps
	 * ([cap]: where they are, which its climate has as cold as can be) and, restyled, their biome ([frozen]); how hilly
	 * its land is ([relief]: 1 as its generator's, 0 one plain); and
	 * its [weather] (Weather): `rain` the share of the time it rains, `storms` the share of that it thunders, `cloud` how
	 * much of its sky's covered, none of them if it doesn't say.
	 *
	 * Its JSON: [classes] the planet classes it's for (their files, `"astronautics:k"`: PlanetClassFiles); [generator] the world whose
	 * generator it uses (the overworld's without one); then, to restyle it, [rules] each a list of biome tags and the
	 * style's biome for them, [default] for everywhere else, [fluid] the block that fills its seas, and [layers] each of
	 * its biomes' ground; and, for any, its [colour] from afar, how its [air] looks, and its rock in the Realistic world type ([strata]). A style with a [default] but no [generator] restyles the overworld, as class K's and H's do; one
	 * with a [generator] but no [default] is that world as it is (class M's and Y's).
	 */
	class Style(
		val classes: List<ResourceLocation>,
		val generator: ResourceKey<LevelStem>?,
		val rules: List<Rule>,
		val default: ResourceKey<Biome>?,
		val fluid: BlockState,
		val layers: Map<ResourceKey<Biome>, Layers>,
		val shifts: Map<ResourceLocation, Double> = emptyMap(),
		val craters: Craters? = null,
		val lava: ResourceKey<Biome>? = null,
		val rubble: Layers? = null,
		val weather: WeatherField.Climate = WeatherField.Climate.NONE,
		val cap: PlanetNoise.Cap? = null,
		val frozen: ResourceKey<Biome>? = null,
		val relief: Double = 1.0,
		val colour: Int = 0x84807B,
		val air: Air = Air(),
		val strata: Geology? = null,
	) {
		val biomes: List<ResourceKey<Biome>> = (rules.map { it.biome } + listOfNotNull(default, lava, frozen)).distinct()

		/** Whether it makes its own surface (biomes and layers) over its [generator], rather than taking that world as it is. */
		val restyles: Boolean get() = default != null

		fun surface(biome: Holder<Biome>): ResourceKey<Biome> {
			for (rule in rules) for (tag in rule.tags) if (biome.`is`(tag)) return rule.biome
			return default ?: error("a style that only names a generator has no surface biomes")
		}

		/**
		 * Each of its biomes' ground; and anywhere else near the surface, its [default]'s (where the generator's biome
		 * reaches up to the ground: a valley deeper than the climate's surface, PlanetBiomeSource.UNDERGROUND), so no
		 * overworld surface shows (and its grass and flowers have nothing to grow on).
		 */
		val rule: SurfaceRules.RuleSource by lazy {
			val fallback = default ?: error("a style that only names a generator has no surface rule")
			SurfaceRules.ifTrue(
				SurfaceRules.abovePreliminarySurface(),
				SurfaceRules.sequence(
					*listOfNotNull(rubble?.let { SurfaceRules.ifTrue(Craters.Fresh, it.rule()) }).toTypedArray(),
					*layers.map { (biome, layers) -> SurfaceRules.ifTrue(SurfaceRules.isBiome(biome), layers.rule()) }.toTypedArray(),
					layers.getValue(fallback).rule(),
				),
			)
		}

		companion object {
			val CODEC: Codec<Style> = RecordCodecBuilder.create<Style> { instance ->
				instance.group(
					ResourceLocation.CODEC.listOf().fieldOf("classes").forGetter { it.classes },
					ResourceKey.codec(Registries.LEVEL_STEM).optionalFieldOf("generator").forGetter { Optional.ofNullable(it.generator) },
					Rule.CODEC.listOf().optionalFieldOf("rules", emptyList()).forGetter { it.rules },
					ResourceKey.codec(Registries.BIOME).optionalFieldOf("default").forGetter { Optional.ofNullable(it.default) },
					FLUID.optionalFieldOf("fluid", Blocks.AIR.defaultBlockState()).forGetter { it.fluid },
					Codec.unboundedMap(ResourceKey.codec(Registries.BIOME), Layers.CODEC).optionalFieldOf("layers", emptyMap()).forGetter { it.layers },
					Codec.unboundedMap(ResourceLocation.CODEC, Codec.doubleRange(-2.0, 2.0)).optionalFieldOf("shifts", emptyMap()).forGetter { it.shifts },
					Craters.CODEC.optionalFieldOf("craters").forGetter { Optional.ofNullable(it.craters) },
					ResourceKey.codec(Registries.BIOME).optionalFieldOf("lava").forGetter { Optional.ofNullable(it.lava) },
					Layers.CODEC.optionalFieldOf("rubble").forGetter { Optional.ofNullable(it.rubble) },
					WEATHER.optionalFieldOf("weather", WeatherField.Climate.NONE).forGetter { it.weather },
					PlanetNoise.Cap.CODEC.optionalFieldOf("cap").forGetter { Optional.ofNullable(it.cap) },
					ResourceKey.codec(Registries.BIOME).optionalFieldOf("frozen").forGetter { Optional.ofNullable(it.frozen) },
					Codec.doubleRange(0.0, 1.0).optionalFieldOf("relief", 1.0).forGetter { it.relief },
					Look.CODEC.forGetter { Look(it.colour, it.air) },
					Geology.CODEC.optionalFieldOf("strata").forGetter { Optional.ofNullable(it.strata) },
				).apply(instance) { classes, generator, rules, default, fluid, layers, shifts, craters, lava, rubble, weather, cap, frozen, relief, look, strata ->
					Style(classes, generator.orElse(null), rules, default.orElse(null), fluid, layers, shifts, craters.orElse(null), lava.orElse(null), rubble.orElse(null), weather,
						cap.orElse(null), frozen.orElse(null), relief, look.colour, look.air, strata.orElse(null))
				}
			}.flatXmap({ style ->
				val missing = style.default?.let { (style.rules.map { it.biome } + listOfNotNull(it, style.lava, style.frozen)).filterNot { biome -> biome in style.layers } } ?: emptyList()
				when {
					style.default == null && style.generator == null -> DataResult.error { "a style needs a generator or a default biome" }
					style.default == null && (style.rules.isNotEmpty() || style.layers.isNotEmpty()) -> DataResult.error { "a style without a default biome can't restyle its generator" }
					missing.isNotEmpty() -> DataResult.error { "no layers for ${missing.joinToString()}" }
					else -> DataResult.success(style)
				}
			}, { DataResult.success(it) })
		}
	}

	/**
	 * How a style's air looks, over what its class's pressure makes of it: how much [haze] is in it (Earth's, 1; by its
	 * pressure if it doesn't say), what [colour] that is, and how much of it's [dust], coarse, its light spread wide.
	 */
	class Air(val haze: Double? = null, val colour: Int = 0xFFFFFF, val dust: Double = 0.0) {
		companion object {
			val CODEC: Codec<Air> = RecordCodecBuilder.create { instance ->
				instance.group(
					Codec.doubleRange(0.0, 100.0).optionalFieldOf("haze").forGetter { Optional.ofNullable(it.haze) },
					COLOUR.optionalFieldOf("colour", 0xFFFFFF).forGetter { it.colour },
					Codec.doubleRange(0.0, 1.0).optionalFieldOf("dust", 0.0).forGetter { it.dust },
				).apply(instance) { haze, colour, dust -> Air(haze.orElse(null), colour, dust) }
			}
		}
	}

	/** What a style's worlds look like from space: their one [colour] from afar, and their [air]. (Its own group: a codec takes sixteen fields at most.) */
	private class Look(val colour: Int, val air: Air) {
		companion object {
			val CODEC: MapCodec<Look> = RecordCodecBuilder.mapCodec { instance ->
				instance.group(
					COLOUR.optionalFieldOf("colour", 0x84807B).forGetter { it.colour },
					Air.CODEC.optionalFieldOf("air").forGetter { look -> Optional.of(look.air).filter { it.haze != null || it.colour != 0xFFFFFF || it.dust != 0.0 } },
				).apply(instance) { colour, air -> Look(colour, air.orElseGet { Air() }) }
			}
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
	 * each a block ([Block]), a few of them in patches ([Mix]), or [STRATA].
	 */
	class Layers(val top: Any, val under: Any, val deep: Any? = null) {
		fun rule(): SurfaceRules.RuleSource = SurfaceRules.sequence(
			*listOfNotNull(
				SurfaceRules.ifTrue(SurfaceRules.ON_FLOOR, of(top)),
				SurfaceRules.ifTrue(SurfaceRules.UNDER_FLOOR, of(under)),
				deep?.let { SurfaceRules.ifTrue(SurfaceRules.DEEP_UNDER_FLOOR, of(it)) },
			).toTypedArray(),
		)

		/** Every block it's made of (but [STRATA]'s). */
		val blocks: Set<Block> get() = listOfNotNull(top, under, deep).flatMap { if (it is Mix) it.blocks.map { b -> b.first } else listOfNotNull(it as? Block) }.toSet()

		private fun of(layer: Any): SurfaceRules.RuleSource = when (layer) {
			STRATA -> SurfaceRules.bandlands()
			is Block -> SurfaceRules.state(layer.defaultBlockState())
			is Mix -> layer.rule()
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

	/**
	 * A layer of a few [blocks], each with how much of the ground it is (of what they come to together): in patches, by
	 * one noise ([GROUND]) from its lowest to its highest, so each lies between the ones it's listed between. Listed by how
	 * light they are, then, they shade into one another; and a crater's pale rim has more of the last, its floor of the first ([Patch]).
	 */
	class Mix(val blocks: List<Pair<Block, Double>>) {
		fun rule(): SurfaceRules.RuleSource {
			val whole = blocks.sumOf { it.second }
			var below = 0.0
			return SurfaceRules.sequence(*blocks.mapIndexed { k, (block, share) ->
				val rule = SurfaceRules.state(block.defaultBlockState())
				below += share / whole
				// (The first of them whose highest it's under: the last, whatever it is.)
				if (k == blocks.lastIndex) rule else SurfaceRules.ifTrue(Patch(SPREAD * normal(below)), rule)
			}.toTypedArray())
		}

		companion object {
			/** How widely [GROUND]'s values are spread: their standard deviation. */
			const val SPREAD = 0.33

			val CODEC: Codec<Mix> = RecordCodecBuilder.create<Pair<Block, Double>> { instance ->
				instance.group(
					BLOCK.fieldOf("block").forGetter { it.first },
					Codec.doubleRange(0.0, 1e6).fieldOf("share").forGetter { it.second },
				).apply(instance) { block, share -> block to share }
			}.listOf(1, 16).xmap(::Mix) { it.blocks }

			/** What a normal distribution's values (of deviation 1) are under [share] of the time, by Winitzki's inverse of the error function. */
			internal fun normal(share: Double): Double {
				val x = 2.0 * share.coerceIn(1e-6, 1.0 - 1e-6) - 1.0
				val l = ln(1.0 - x * x)
				val a = 2.0 / (PI * 0.147) + l / 2.0
				return sign(x) * sqrt(2.0 * (sqrt(a * a - l / 0.147) - a))
			}
		}
	}

	/** Whether [GROUND] is under [below] at a column, moved by how pale the craters there make it (Craters.Field.tone), as a surface rule asks. */
	class Patch(val below: Double) : SurfaceRules.ConditionSource {
		override fun codec(): KeyDispatchDataCodec<out SurfaceRules.ConditionSource> = KeyDispatchDataCodec.of(CODEC)

		override fun apply(context: SurfaceRules.Context): SurfaceRules.Condition {
			val noise = context.randomState.getOrCreateNoise(GROUND)
			val craters = PlanetSurfaces.craters(context.randomState)
			// (Asked block after block down the same column: worked out once for each.)
			var x = Int.MIN_VALUE; var z = Int.MIN_VALUE; var under = false
			return SurfaceRules.Condition {
				if (context.blockX != x || context.blockZ != z) {
					x = context.blockX; z = context.blockZ
					val at = PlanetSurfaces.surfaceNoise(noise, x.toDouble(), 0.0, z.toDouble(), 1.0) { nx, nz -> noise.getValue(nx, 0.0, nz) }
					under = at + (craters?.tone(x, z) ?: 0.0) < below
				}
				under
			}
		}

		companion object {
			val CODEC: MapCodec<Patch> = Codec.DOUBLE.fieldOf("below").xmap(::Patch) { it.below }
		}
	}

	/** What a layer's blocks lie in patches by ([Mix]): patches of patches, from a few blocks across to tens of thousands (so what's seen from orbit, a block every few hundred, has patches too, not specks). */
	val GROUND: ResourceKey<NormalNoise.NoiseParameters> = ResourceKey.create(Registries.NOISE, CreateAstronautics.id("ground"))

	/** A layer of strata: vanilla's bands of coloured terracotta, by height (as the badlands' are), sediments laid down. */
	val STRATA = Any()

	/** The name [STRATA] goes by in a layer's JSON. */
	private const val STRATA_NAME = "strata"

	/** A colour, `"#RRGGBB"`. */
	private val COLOUR: Codec<Int> = Codec.STRING.comapFlatMap({ text ->
		text.takeIf { it.length == 7 && it[0] == '#' }?.drop(1)?.toIntOrNull(16)?.let { DataResult.success(it) } ?: DataResult.error { "not a colour: $text" }
	}, { "#%06X".format(it) })

	private val BLOCK: Codec<Block> = ResourceLocation.CODEC.comapFlatMap({ id ->
		BuiltInRegistries.BLOCK.getOptional(id).map { DataResult.success(it) }
			.orElseGet { DataResult.error { "no block $id" } }
	}, { BuiltInRegistries.BLOCK.getKey(it) })

	/** A sea's fluid: a block with a fluid (its default state's), or [Blocks.AIR] for none. */
	private val FLUID: Codec<BlockState> = BLOCK.comapFlatMap({ block ->
		if (block == Blocks.AIR || !block.defaultBlockState().fluidState.isEmpty) DataResult.success(block.defaultBlockState())
		else DataResult.error { "${BuiltInRegistries.BLOCK.getKey(block)} isn't a fluid" }
	}, { it.block })

	/** A layer: a block's id, [STRATA_NAME], or a [Mix]'s blocks. */
	private val LAYER: Codec<Any> by lazy { Codec.either(ONE, Mix.CODEC).xmap({ e -> e.map({ it }, { it }) }, { if (it is Mix) Either.right(it) else Either.left(it) }) }

	private val ONE: Codec<Any> = Codec.STRING.comapFlatMap({ name ->
		if (name == STRATA_NAME) DataResult.success(STRATA)
		else ResourceLocation.tryParse(name)?.let { id ->
			BuiltInRegistries.BLOCK.getOptional(id).map { DataResult.success(it as Any) }
				.orElseGet { DataResult.error { "no block $id" } }
		} ?: DataResult.error { "not a block: $name" }
	}, { layer -> if (layer === STRATA) STRATA_NAME else BuiltInRegistries.BLOCK.getKey(layer as Block).toString() })

	/** How wet a style's planets are. */
	private val WEATHER: Codec<WeatherField.Climate> = RecordCodecBuilder.create { instance ->
		instance.group(
			Codec.doubleRange(0.0, 0.9).optionalFieldOf("rain", 0.0).forGetter { it.rain },
			Codec.doubleRange(0.0, 1.0).optionalFieldOf("storms", 0.0).forGetter { it.storms },
			Codec.doubleRange(0.0, 1.0).optionalFieldOf("cloud", 0.0).forGetter { it.cloud },
		).apply(instance, WeatherField::Climate)
	}

	/** The style [key] names. */
	fun of(registries: RegistryAccess, key: ResourceKey<Style>): Holder.Reference<Style> =
		registries.registryOrThrow(KEY).getHolderOrThrow(key)

	/** The style of [planetClass]'s worlds; null if none is (then they have no surface yet). */
	fun of(registries: RegistryAccess, planetClass: PlanetClass): Holder.Reference<Style>? {
		val registry = registries.registryOrThrow(KEY)
		val key = registry.entrySet().sortedBy { it.key.location() }.firstOrNull { (_, style) -> style.classes.any { it.toString() == planetClass.id } }?.key ?: return null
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

	/**
	 * Class L's biomes, the marginal style's (`planet_style/marginal.json`): cool or dry, barely livable. The overworld's
	 * ground with its life thinned to what's hardy: sparse grass and dead bushes on steppe and scrub, tundra where it's
	 * cold, bare rock up high, a little mud in its wetlands, ice at its poles; no trees, no animals. Its seas are water, cold and grey.
	 */
	object MarginalBiomes {
		val STEPPE = biome("marginal_steppe")
		val TUNDRA = biome("marginal_tundra")
		val SCRUB = biome("marginal_scrub")
		val HIGHLANDS = biome("marginal_highlands")
		val SHORE = biome("marginal_shore")
		val WETLAND = biome("marginal_wetland")
		val SEA = biome("marginal_sea")
		val ICE_CAP = biome("marginal_ice_cap")
	}

	/**
	 * Class P's biomes, the glacial style's (`planet_style/glacial.json`): frozen over, ice to the horizon. Snow over
	 * packed ice on the land, its seas frozen into shelves with icebergs and blue ice, its rivers frozen, fields of ice
	 * spikes on its plains, ice on its peaks.
	 */
	object GlacialBiomes {
		val ICE_SHEET = biome("glacial_ice_sheet")
		val SHELF = biome("glacial_shelf")
		val PEAKS = biome("glacial_peaks")
		val SPIKES = biome("glacial_spikes")
		val RIVER = biome("glacial_river")
	}

	/**
	 * Class N's biomes, the greenhouse style's (`planet_style/greenhouse.json`): a crushing, scalding atmosphere under
	 * a yellow sky, as Venus. Basalt plains with lava lakes; tesserae, its folded highlands of tuff; dark lava flows where
	 * seas would be (its basins dry); ochre dust in its deserts. Nothing lives.
	 */
	object GreenhouseBiomes {
		val PLAINS = biome("greenhouse_plains")
		val TESSERAE = biome("greenhouse_tesserae")
		val LOWLANDS = biome("greenhouse_lowlands")
		val DUNES = biome("greenhouse_dunes")
	}

	/**
	 * Class E's biomes, the molten style's (`planet_style/molten.json`): what's left of a world its star's blast has melted
	 * (Supernovae). Seas of lava, black crust with it showing through between them, heaps of slag; no air, so the stars and what's left of its own over it.
	 */
	object MoltenBiomes {
		val CRUST = biome("molten_crust")
		val SEA = biome("molten_sea")
		val SLAG = biome("molten_slag")
	}

	/**
	 * Class D's biomes, the planetoid style's (`planet_style/planetoid.json`): airless rock under a black sky, as the
	 * Moon. Pale grey highlands, dark maria of old lava in its craters' biggest basins (Craters: not where an overworld's
	 * seas would be; there are none), bare grey mountains, a little ice and frost where it's cold.
	 */
	object PlanetoidBiomes {
		val HIGHLANDS = biome("planetoid_highlands")
		val MARIA = biome("planetoid_maria")
		val MOUNTAINS = biome("planetoid_mountains")
		val ICE = biome("planetoid_ice")
	}

	private fun biome(name: String): ResourceKey<Biome> = ResourceKey.create(Registries.BIOME, CreateAstronautics.id(name))
}
