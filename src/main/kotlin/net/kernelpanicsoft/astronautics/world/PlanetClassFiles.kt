package net.kernelpanicsoft.astronautics.world

import com.mojang.datafixers.util.Either
import com.mojang.serialization.Codec
import com.mojang.serialization.DataResult
import com.mojang.serialization.codecs.RecordCodecBuilder
import dev.nyon.klf.MOD_BUS
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.physics.galaxy.Body
import net.kernelpanicsoft.astronautics.physics.galaxy.BodyBuild
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass.Band
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass.Found
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass.Hazard
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass.Usual
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass.Zone
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClasses
import net.kernelpanicsoft.astronautics.physics.land.Land.Volcanism
import net.minecraft.Util
import net.minecraft.core.Registry
import net.minecraft.core.RegistryAccess
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.ComponentUtils
import net.minecraft.network.chat.HoverEvent
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.registries.DataPackRegistryEvent
import java.util.Optional
import kotlin.jvm.optionals.getOrNull

/**
 * The planet classes as data: one JSON each under `data/<pack>/astronautics/planet_class/`, loaded with the world's
 * registries and synced to clients, so a galaxy's the same on both sides. A pack changes one of the game's (a file of
 * the same name) or adds its own.
 *
 * Its JSON: [letter][PlanetClass.letter], `pressure`, `gases` (each's id and share), `hazards` (a [Hazard]'s name each),
 * `ores` (each's tag, `c:ores/iron`, and how much of it there is over the usual, 0 to 4), `priority`, `weight`, `usual` (`cold`, `usual`, `hot`), `volcanoes` (Land.Volcanism's, each if not Earth's; none without it), and `found`, one or a list: each the `build` of its bodies, their
 * `temperature` (a [Zone]'s name, or `min` and `max` in kelvins), `mass` and `water` (`min`, `max`).
 * Its name and what it's like are the language's ([name]): `planet_class.<pack>.<file>` and that with `.description`.
 */
object PlanetClassFiles {
	/** Their registry: its folder's named for it. */
	val KEY: ResourceKey<Registry<PlanetClass>> = ResourceKey.createRegistryKey(CreateAstronautics.id("planet_class"))

	private val BAND: Codec<Band> = RecordCodecBuilder.create<Band> { instance ->
		instance.group(
			Codec.DOUBLE.optionalFieldOf("min").forGetter { b -> Optional.of(b.above).filter { it.isFinite() } },
			Codec.DOUBLE.optionalFieldOf("max").forGetter { b -> Optional.of(b.upTo).filter { it.isFinite() } },
		).apply(instance) { min, max -> Band(min.orElse(Double.NEGATIVE_INFINITY), max.orElse(Double.POSITIVE_INFINITY)) }
	}.validate { if (it.above < it.upTo) DataResult.success(it) else DataResult.error { "min ${it.above} isn't under max ${it.upTo}" } }

	private val ZONE: Codec<Zone> = Codec.STRING.comapFlatMap({ id ->
		Zone.entries.firstOrNull { it.id == id }?.let { DataResult.success(it) } ?: DataResult.error { "no zone $id: ${Zone.entries.joinToString { it.id }}" }
	}, { it.id })

	private val TEMPERATURE: Codec<Band> = Codec.either(ZONE, BAND).xmap({ e -> e.map({ it.band }, { it }) },
		{ band -> Zone.entries.firstOrNull { it.band == band }?.let { Either.left(it) } ?: Either.right(band) })

	private val BUILDS = listOf(BodyBuild.ROCKY, BodyBuild.DWARF, BodyBuild.GAS_GIANT, BodyBuild.ICE_GIANT).map { it.id }

	private val BUILD: Codec<String> = Codec.STRING.validate { if (it in BUILDS) DataResult.success(it) else DataResult.error { "no build $it: ${BUILDS.joinToString()}" } }

	private val FOUND: Codec<Found> = RecordCodecBuilder.create { instance ->
		instance.group(
			BUILD.listOf().optionalFieldOf("build", PlanetClass.SOLID).forGetter { it.builds },
			TEMPERATURE.optionalFieldOf("temperature", Band.ANY).forGetter { it.temperature },
			BAND.optionalFieldOf("mass", Band.ANY).forGetter { it.mass },
			BAND.optionalFieldOf("water", Band.ANY).forGetter { it.water },
		).apply(instance, ::Found)
	}

	/** Where bodies are found: one [Found], or a list. */
	val FOUNDS: Codec<List<Found>> = Codec.either(FOUND, FOUND.listOf()).xmap({ e -> e.map({ listOf(it) }, { it }) }, { if (it.size == 1) Either.left(it.single()) else Either.right(it) })

	private val USUAL: Codec<Usual> = RecordCodecBuilder.create<Usual> { instance ->
		instance.group(
			Codec.DOUBLE.fieldOf("cold").forGetter { it.cold },
			Codec.DOUBLE.fieldOf("usual").forGetter { it.usual },
			Codec.DOUBLE.fieldOf("hot").forGetter { it.hot },
		).apply(instance, ::Usual)
	}.validate { if (it.cold < it.usual && it.usual < it.hot) DataResult.success(it) else DataResult.error { "cold, usual and hot aren't in order: $it" } }

	private val HAZARD: Codec<Hazard> = Codec.STRING.comapFlatMap({ id ->
		Hazard.entries.firstOrNull { it.id == id }?.let { DataResult.success(it) } ?: DataResult.error { "no hazard $id: ${Hazard.entries.joinToString { it.id }}" }
	}, { it.id })

	private val GASES: Codec<Map<String, Double>> = Codec.unboundedMap(ResourceLocation.CODEC, Codec.doubleRange(0.0, 1.0))
		.xmap({ gases -> gases.mapKeys { it.key.toString() } }, { gases -> gases.mapKeys { ResourceLocation.parse(it.key) } })

	private val SHARE: Codec<Double> = Codec.doubleRange(0.0, 1.0)

	val VOLCANOES: Codec<Volcanism> = Volcanism().let { usual ->
		RecordCodecBuilder.create { instance ->
			instance.group(
				SHARE.optionalFieldOf("arcs", usual.arcs).forGetter { it.arcs },
				SHARE.optionalFieldOf("lone", usual.lone).forGetter { it.lone },
				SHARE.optionalFieldOf("chains", usual.chains).forGetter { it.chains },
				SHARE.optionalFieldOf("shields", usual.shields).forGetter { it.shields },
				Codec.doubleRange(0.25, 3.0).optionalFieldOf("size", usual.size).forGetter { it.size },
				SHARE.optionalFieldOf("active", usual.active).forGetter { it.active },
				Codec.BOOL.optionalFieldOf("lakes", usual.lakes).forGetter { it.lakes },
			).apply(instance, ::Volcanism)
		}
	}

	private val ORES: Codec<Map<String, Double>> = Codec.unboundedMap(ResourceLocation.CODEC, Codec.doubleRange(0.0, Body.RICHEST))
		.xmap({ ores -> ores.mapKeys { it.key.toString() } }, { ores -> ores.mapKeys { ResourceLocation.parse(it.key) } })

	/** (A class's id isn't in its file, but its file's name: [classes].) */
	val CODEC: Codec<PlanetClass> = RecordCodecBuilder.create { instance ->
		instance.group(
			Codec.STRING.fieldOf("letter").forGetter { it.letter },
			Codec.doubleRange(0.0, 1e4).optionalFieldOf("pressure", 0.0).forGetter { it.pressure },
			FOUNDS.optionalFieldOf("found", emptyList()).forGetter { it.found },
			Codec.INT.optionalFieldOf("priority", 0).forGetter { it.priority },
			Codec.doubleRange(1e-6, 1e6).optionalFieldOf("weight", 1.0).forGetter { it.weight },
			USUAL.optionalFieldOf("usual").forGetter { Optional.ofNullable(it.usual) },
			GASES.optionalFieldOf("gases", emptyMap()).forGetter { it.gases },
			HAZARD.listOf().optionalFieldOf("hazards", emptyList()).forGetter { it.hazards.toList() },
			VOLCANOES.optionalFieldOf("volcanoes", Volcanism.NONE).forGetter { it.volcanoes },
			ORES.optionalFieldOf("ores", emptyMap()).forGetter { it.ores },
		).apply(instance) { letter, pressure, found, priority, weight, usual, gases, hazards, volcanoes, ores ->
			PlanetClass("", letter, pressure, found, priority, weight, usual.getOrNull(), gases, hazards.toSet(), volcanoes, ores)
		}
	}

	/** What [planetClass] is called (its letter, if the language has no name for it); over it, what it's like, its air and its hazards, and [more], if there is any. */
	fun name(planetClass: PlanetClass, more: Component? = null): Component {
		val key = Util.makeDescriptionId("planet_class", ResourceLocation.parse(planetClass.id))
		val about = Component.translatableWithFallback("$key.description", planetClass.letter)
		if (planetClass.gases.isNotEmpty()) about.append("\n").append(ComponentUtils.formatList(planetClass.gases.entries.sortedByDescending { it.value }) { (gas, share) ->
			Component.translatable("planet_class.astronautics.gas", Component.translatable(Util.makeDescriptionId("gas", ResourceLocation.parse(gas))), "%.3g".format(share * 100.0))
		})
		if (planetClass.hazards.isNotEmpty()) about.append("\n").append(ComponentUtils.formatList(planetClass.hazards.sorted()) { Component.translatable("planet_class.astronautics.hazard.${it.id}") })
		if (more != null) about.append("\n").append(more)
		return Component.translatableWithFallback(key, planetClass.letter).withStyle { it.withHoverEvent(HoverEvent(HoverEvent.Action.SHOW_TEXT, about)) }
	}

	/** The classes [registries] has, each called by its file's name. */
	fun classes(registries: RegistryAccess): PlanetClasses =
		PlanetClasses(registries.registryOrThrow(KEY).entrySet().map { it.value.called(it.key.location().toString()) })

	fun init() {
		MOD_BUS.addListener<DataPackRegistryEvent.NewRegistry> { it.dataPackRegistry(KEY, CODEC, CODEC) }
	}
}
