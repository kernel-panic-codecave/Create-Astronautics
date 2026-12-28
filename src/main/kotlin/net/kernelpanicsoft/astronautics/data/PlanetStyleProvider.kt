package net.kernelpanicsoft.astronautics.data

import com.mojang.serialization.JsonOps
import dev.architectury.platform.Mod
import net.kernelpanicsoft.archie.Archie
import net.kernelpanicsoft.archie.data.IADataProvider
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass
import net.kernelpanicsoft.astronautics.physics.galaxy.WeatherField
import net.kernelpanicsoft.astronautics.physics.land.Land
import net.kernelpanicsoft.astronautics.world.Craters
import net.kernelpanicsoft.astronautics.world.Geology
import net.kernelpanicsoft.astronautics.world.PlanetNoise
import net.kernelpanicsoft.astronautics.world.PlanetStyles
import net.kernelpanicsoft.astronautics.world.PlanetStyles.Style
import net.minecraft.core.registries.Registries
import net.minecraft.data.CachedOutput
import net.minecraft.data.DataProvider
import net.minecraft.data.PackOutput
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.levelgen.synth.NormalNoise
import net.minecraft.tags.TagKey
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.dimension.LevelStem
import java.util.concurrent.CompletableFuture
import kotlin.system.exitProcess

/**
 * Datagen for planet styles (`data/<pack>/astronautics/planet_style/<id>.json`): each one declared in
 * [generate]'s DSL ([style]), the file written from its [Style] ([Style.CODEC]), so what's generated is exactly what's
 * loaded.
 * Registered by AstronauticsDatagen (Archie's addProvider), and used only under runDatagen.
 */
abstract class PlanetStyleProvider(
	override val output: PackOutput,
	override val mod: Mod,
	override val exitOnError: Boolean,
) : IADataProvider {
	/** The styles declared, by id. */
	private val styles = LinkedHashMap<String, Style>()

	/** Called once during [run]: declare each style with [style]. */
	protected abstract fun generate()

	/** A style called [id], as [block] describes it. */
	fun style(id: String, block: StyleScope.() -> Unit) {
		styles[id] = StyleScope().apply(block).build()
	}

	override fun run(cache: CachedOutput): CompletableFuture<*> {
		runCatching { generate() }.onFailure {
			Archie.LOGGER.error("Data Provider $name failed with exception: ${it.message}\nStacktrace: ${it.stackTraceToString()}")
			if (exitOnError) exitProcess(-1)
		}
		val folder = output.getOutputFolder(PackOutput.Target.DATA_PACK).resolve(mod.modId)
			.resolve(PlanetStyles.KEY.location().namespace).resolve(PlanetStyles.KEY.location().path)
		return CompletableFuture.allOf(*styles.map { (id, style) ->
			val json = Style.CODEC.encodeStart(JsonOps.INSTANCE, style).result()
				.orElseThrow { IllegalStateException("Style $id doesn't encode: ${style.rules}") }
			DataProvider.saveStable(cache, json, folder.resolve("$id.json"))
		}.toTypedArray())
	}

	override fun getName(): String = format("Planet Styles")

	/** The DSL a style is declared in: its classes, the world it takes its generator from, rules, default biome, sea and layers. */
	class StyleScope {
		private val classes = mutableListOf<ResourceLocation>()
		private var world: ResourceKey<LevelStem>? = null
		private val rules = mutableListOf<PlanetStyles.Rule>()
		private var defaultBiome: ResourceKey<Biome>? = null
		private var sea: BlockState = Blocks.AIR.defaultBlockState()
		private val grounds = LinkedHashMap<ResourceKey<Biome>, PlanetStyles.Layers>()
		private val shifts = LinkedHashMap<ResourceLocation, Double>()
		private var crater: Craters? = null
		private var flooded: ResourceKey<Biome>? = null
		private var rubble: PlanetStyles.Layers? = null
		private var cap: PlanetNoise.Cap? = null
		private var frozen: ResourceKey<Biome>? = null
		private var hilly = 1.0
		private var afar = 0x84807B
		private var air = PlanetStyles.Air()
		private var rock: Geology? = null
		private var climate = WeatherField.Climate.NONE

		/** The planet classes ([PlanetClass]) the style is for. */
		fun forClasses(vararg classes: PlanetClass) {
			this.classes += classes.map { ResourceLocation.parse(it.id) }
		}

		/**
		 * Takes its generator (and dimension type) from the world [world] ([LevelStem.OVERWORLD] or [LevelStem.NETHER]);
		 * with no rules, default or layers, that world as it is.
		 */
		fun generator(world: ResourceKey<LevelStem>) {
			this.world = world
		}

		/** The generator's biomes with any of [tags] are [biome]'s on the planet's surface. */
		fun rule(biome: ResourceKey<Biome>, vararg tags: TagKey<Biome>) {
			rules += PlanetStyles.Rule(tags.toList(), biome)
		}

		/** Everywhere else on the surface, [biome]. */
		fun default(biome: ResourceKey<Biome>) {
			defaultBiome = biome
		}

		/** What fills its seas: [block]'s fluid, or [Blocks.AIR] for none. */
		fun fluid(block: Block) {
			sea = block.defaultBlockState()
		}

		/** [biome]'s ground: its [top] block, the few [under] it, and the [deep]er layer under those (if not just stone). */
		fun layers(biome: ResourceKey<Biome>, top: Any, under: Any, deep: Any? = null) {
			grounds[biome] = PlanetStyles.Layers(top, under, deep)
		}

		/** The climate noise [noise] moved [by] on its planets (its terrain, biomes and globe following). */
		fun shift(noise: ResourceKey<NormalNoise.NoiseParameters>, by: Double) {
			shifts[noise.location()] = by
		}

		/** A layer of a few blocks in patches, each with its share of the ground: from the darkest to the lightest. */
		fun mix(vararg blocks: Pair<Block, Double>) = PlanetStyles.Mix(blocks.toList())

		/** Its planets' ground pocked with [craters], old [lava]'s biome in their basins, rubble of [top] and [under] round the fresh. */
		fun craters(craters: Craters, lava: ResourceKey<Biome>, top: Any, under: Any) {
			crater = craters
			flooded = lava
			rubble = PlanetStyles.Layers(top, under)
		}

		/** How hilly its planets' land is: 1 as its generator's, 0 one plain. */
		fun relief(much: Double) {
			hilly = much
		}

		/**
		 * Its planets' rock in the Realistic world type ([Geology]), of the tags `astronautics:strata/<name>`, that with `_seams`
		 * if it has [seams] and with `_base` if it has another [base]; its layers [thick], [clear] and lying as they're told.
		 */
		fun strata(name: String, seams: Boolean = false, base: Boolean = false, thick: Double = 1.0, tilt: Double = 1.0, fold: Double = 1.0, crumple: Double = fold, broken: Double = 0.0, clear: Boolean = false) {
			rock = Geology(Geology.tag("strata/$name"), if (seams) Geology.tag("strata/${name}_seams") else null, if (base) Geology.tag("strata/${name}_base") else null,
				thick, Land.Beds(tilt, fold, crumple, broken), clear)
		}

		/** Its planets' one colour from afar. */
		fun colour(rgb: Int) {
			afar = rgb
		}

		/** How its planets' air looks ([PlanetStyles.Air]). */
		fun air(haze: Double? = null, colour: Int = 0xFFFFFF, dust: Double = 0.0) {
			air = PlanetStyles.Air(haze, colour, dust)
		}

		/** Its planets' ice caps: from [latitude] (degrees) to the poles, near enough, [biome]'s if it's restyled; [only]: there's no ice or snow anywhere else. */
		fun caps(latitude: Double, biome: ResourceKey<Biome>? = null, only: Boolean = false) {
			cap = PlanetNoise.Cap(latitude, only)
			frozen = biome
		}

		/** Its planets' weather: it rains [rain] of the time and thunders [storms] of that, and [cloud] of the sky's covered. */
		fun weather(rain: Double, storms: Double, cloud: Double) {
			climate = WeatherField.Climate(rain, storms, cloud)
		}

		/** The style as declared; every biome it names has layers, and it either names a world's generator or restyles one. */
		fun build(): Style {
			val biome = defaultBiome
			require(biome != null || world != null) { "a style needs a generator or a default biome" }
			require(biome != null || (rules.isEmpty() && grounds.isEmpty())) { "a style without a default biome can't restyle its generator" }
			val missing = biome?.let { (rules.map { it.biome } + listOfNotNull(it, flooded, frozen)).filterNot { biome -> biome in grounds } }.orEmpty()
			require(missing.isEmpty()) { "no layers for $missing" }
			return Style(classes.toList(), world, rules.toList(), biome, sea, grounds.toMap(), shifts.toMap(), crater, flooded, rubble, climate, cap, frozen, hilly, afar, air, rock)
		}
	}
}
