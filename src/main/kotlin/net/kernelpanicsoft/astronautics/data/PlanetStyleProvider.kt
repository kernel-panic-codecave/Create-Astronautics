package net.kernelpanicsoft.astronautics.data

import com.mojang.serialization.JsonOps
import dev.architectury.platform.Mod
import net.kernelpanicsoft.archie.Archie
import net.kernelpanicsoft.archie.data.IADataProvider
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass
import net.kernelpanicsoft.astronautics.world.PlanetStyles
import net.kernelpanicsoft.astronautics.world.PlanetStyles.Style
import net.minecraft.core.registries.Registries
import net.minecraft.data.CachedOutput
import net.minecraft.data.DataProvider
import net.minecraft.data.PackOutput
import net.minecraft.resources.ResourceKey
import net.minecraft.tags.TagKey
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import java.util.concurrent.CompletableFuture
import kotlin.system.exitProcess

/**
 * Datagen for planet styles (`data/<pack>/create_astronautics/planet_style/<id>.json`): each one declared in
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

	/** The DSL a style is declared in: its classes, rules, default biome, sea and layers. */
	class StyleScope {
		private val classes = mutableListOf<PlanetClass>()
		private val rules = mutableListOf<PlanetStyles.Rule>()
		private var defaultBiome: ResourceKey<Biome>? = null
		private var sea: BlockState = Blocks.AIR.defaultBlockState()
		private val grounds = LinkedHashMap<ResourceKey<Biome>, PlanetStyles.Layers>()

		/** The planet classes ([PlanetClass]) the style is for. */
		fun forClasses(vararg classes: PlanetClass) {
			this.classes += classes
		}

		/** The overworld biomes with any of [tags] are [biome]'s on the planet's surface. */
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

		/** The style as declared; every biome it names has layers. */
		fun build(): Style {
			val biome = defaultBiome ?: error("a style needs a default biome")
			val missing = (rules.map { it.biome } + biome).filterNot { it in grounds }
			require(missing.isEmpty()) { "no layers for $missing" }
			return Style(classes.toList(), rules.toList(), biome, sea, grounds.toMap())
		}
	}
}
