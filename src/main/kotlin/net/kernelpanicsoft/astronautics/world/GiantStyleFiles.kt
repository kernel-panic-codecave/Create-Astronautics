package net.kernelpanicsoft.astronautics.world

import com.mojang.datafixers.util.Either
import com.mojang.serialization.Codec
import com.mojang.serialization.DataResult
import com.mojang.serialization.codecs.RecordCodecBuilder
import dev.nyon.klf.MOD_BUS
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.physics.galaxy.Giant
import net.kernelpanicsoft.astronautics.physics.galaxy.GiantStyle
import net.kernelpanicsoft.astronautics.physics.galaxy.GiantStyle.Bands
import net.kernelpanicsoft.astronautics.physics.galaxy.GiantStyle.Cools
import net.kernelpanicsoft.astronautics.physics.galaxy.GiantStyle.Deck
import net.kernelpanicsoft.astronautics.physics.galaxy.GiantStyle.Gas
import net.kernelpanicsoft.astronautics.physics.galaxy.GiantStyle.Layer
import net.kernelpanicsoft.astronautics.physics.galaxy.GiantStyle.Shade
import net.kernelpanicsoft.astronautics.physics.galaxy.GiantStyle.Span
import net.kernelpanicsoft.astronautics.physics.galaxy.GiantStyle.Stir
import net.kernelpanicsoft.astronautics.physics.galaxy.GiantStyle.Storms
import net.kernelpanicsoft.astronautics.physics.galaxy.GiantStyle.Tint
import net.kernelpanicsoft.astronautics.physics.galaxy.GiantStyle.Turbulence
import net.kernelpanicsoft.astronautics.physics.galaxy.GiantStyle.Vary
import net.kernelpanicsoft.astronautics.physics.galaxy.GiantStyle.Winds
import net.kernelpanicsoft.astronautics.physics.galaxy.GiantStyles
import net.minecraft.core.Registry
import net.minecraft.core.RegistryAccess
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.registries.DataPackRegistryEvent
import java.util.Optional
import kotlin.math.PI

/**
 * Gas and ice giants' styles as data ([GiantStyle]): one JSON each under `data/<pack>/astronautics/giant_style/`, loaded
 * with the world's registries and synced to clients. A pack changes one of the game's (a file of the same name) or adds
 * its own, sharing the giants it fits with the others by `weight`.
 *
 * Its JSON: `classes`; `found`, as a class's ([PlanetClassFiles]); `gases`, each one's `colour` (red, green and blue, 0 to
 * 1, or one for each of `high`, `belts`, `deep` and `haze`) and the `share` of its class's air it's told for; those four
 * layers, each of a `gas`, its `depth`, and others `stirred` in, so `much` of each; `clear`; and, each left out as the
 * game's usual: `cools`, `bands`, `winds`, `turbulence` and `storms`. An amount's a number, or `base` and what `cold` and
 * the giant's own `seed` add; a span's a number, or `min` and `max`.
 */
object GiantStyleFiles {
	/** Their registry: its folder's named for it. */
	val KEY: ResourceKey<Registry<GiantStyle>> = ResourceKey.createRegistryKey(CreateAstronautics.id("giant_style"))

	private val ID: Codec<String> = ResourceLocation.CODEC.xmap({ it.toString() }, ResourceLocation::parse)
	private val PART: Codec<Double> = Codec.doubleRange(0.0, 1.0)

	private val COLOUR: Codec<List<Double>> = PART.listOf(3, 3)

	private val LAYER: Codec<Layer> = Codec.STRING.comapFlatMap({ id ->
		Layer.entries.firstOrNull { it.id == id }?.let { DataResult.success(it) } ?: DataResult.error { "no layer $id: ${Layer.entries.joinToString { it.id }}" }
	}, { it.id })

	private val COLOURS: Codec<Map<Layer, List<Double>>> = Codec.either(COLOUR, Codec.unboundedMap(LAYER, COLOUR))
		.xmap({ e -> e.map({ one -> Layer.entries.associateWith { one } }, { it }) }, { Either.right(it) })

	private val GAS: Codec<Gas> = RecordCodecBuilder.create { instance ->
		instance.group(
			COLOURS.fieldOf("colour").forGetter { it.colours },
			Codec.doubleRange(1e-9, 1.0).optionalFieldOf("share").forGetter { Optional.ofNullable(it.share) },
		).apply(instance) { colours, share -> Gas(colours, share.orElse(null)) }
	}

	private val VARY: Codec<Vary> = Codec.either(Codec.DOUBLE, RecordCodecBuilder.create<Vary> { instance ->
		instance.group(
			Codec.DOUBLE.optionalFieldOf("base", 0.0).forGetter { it.base },
			Codec.DOUBLE.optionalFieldOf("cold", 0.0).forGetter { it.cold },
			Codec.DOUBLE.optionalFieldOf("seed", 0.0).forGetter { it.seed },
		).apply(instance, ::Vary)
	}).xmap({ e -> e.map({ Vary(it) }, { it }) }, { if (it.cold == 0.0 && it.seed == 0.0) Either.left(it.base) else Either.right(it) })

	/** Spans within [least] and [most]. */
	private fun span(least: Double, most: Double): Codec<Span> {
		val within = Codec.doubleRange(least, most)
		return Codec.either(within, RecordCodecBuilder.create<Span> { instance ->
			instance.group(within.fieldOf("min").forGetter { it.min }, within.fieldOf("max").forGetter { it.max }).apply(instance, ::Span)
		}).xmap({ e -> e.map({ Span(it) }, { it }) }, { if (it.min == it.max) Either.left(it.min) else Either.right(it) })
			.validate { if (it.min <= it.max) DataResult.success(it) else DataResult.error { "min ${it.min} is over max ${it.max}" } }
	}

	private val DECK: Codec<Deck> = RecordCodecBuilder.create { instance ->
		instance.group(
			ID.fieldOf("gas").forGetter { it.gas },
			VARY.fieldOf("depth").forGetter { it.depth },
			RecordCodecBuilder.create<Stir> { stir -> stir.group(ID.fieldOf("gas").forGetter { it.gas }, VARY.fieldOf("much").forGetter { it.much }).apply(stir, ::Stir) }
				.listOf().optionalFieldOf("stirred", emptyList()).forGetter { it.stirred },
		).apply(instance, ::Deck)
	}

	private val COOLS: Codec<Cools> = RecordCodecBuilder.create<Cools> { instance ->
		val usual = Cools()
		instance.group(
			Codec.DOUBLE.optionalFieldOf("from", usual.from).forGetter { it.from },
			Codec.DOUBLE.optionalFieldOf("to", usual.to).forGetter { it.to },
			Codec.DOUBLE.optionalFieldOf("seed", usual.seed).forGetter { it.seed },
		).apply(instance, ::Cools)
	}.validate { if (it.from > it.to) DataResult.success(it) else DataResult.error { "it cools from ${it.from} K, which isn't over ${it.to}" } }

	private val BANDS: Codec<Bands> = RecordCodecBuilder.create { instance ->
		val usual = Bands()
		instance.group(
			span(0.05, PI).optionalFieldOf("wide", usual.wide).forGetter { it.wide },
			Codec.doubleRange(0.001, 1.0).optionalFieldOf("blended", usual.blended).forGetter { it.blended },
			span(0.0, 1.0).optionalFieldOf("zones", usual.zones).forGetter { it.zones },
			span(0.0, 1.0).optionalFieldOf("belts", usual.belts).forGetter { it.belts },
			Codec.doubleRange(0.0, PI / 2).optionalFieldOf("poles", usual.poles).forGetter { it.poles },
			Codec.doubleRange(0.001, PI / 2).optionalFieldOf("fading", usual.fading).forGetter { it.fading },
		).apply(instance, ::Bands)
	}

	private val WINDS: Codec<Winds> = RecordCodecBuilder.create { instance ->
		val usual = Winds()
		instance.group(
			span(0.0, 10_000.0).optionalFieldOf("speed", usual.speed).forGetter { it.speed },
			Codec.doubleRange(-10_000.0, 10_000.0).optionalFieldOf("cold", usual.cold).forGetter { it.cold },
			PART.optionalFieldOf("back", usual.back).forGetter { it.back },
			Codec.doubleRange(0.01, 100.0).optionalFieldOf("middle", usual.middle).forGetter { it.middle },
			PART.optionalFieldOf("away", usual.away).forGetter { it.away },
		).apply(instance, ::Winds)
	}

	private val TURBULENCE: Codec<Turbulence> = RecordCodecBuilder.create { instance ->
		val usual = Turbulence()
		instance.group(
			PART.optionalFieldOf("curl", usual.curl).forGetter { it.curl },
			PART.optionalFieldOf("shear", usual.shear).forGetter { it.shear },
			PART.optionalFieldOf("rough", usual.rough).forGetter { it.rough },
			Codec.doubleRange(0.05, 4.0).optionalFieldOf("fine", usual.fine).forGetter { it.fine },
		).apply(instance, ::Turbulence)
	}

	private val SHADE: Codec<Shade> = Codec.either(LAYER, COLOUR).xmap({ e -> e.map({ Shade(layer = it) }, { Shade(given = it) }) },
		{ shade -> shade.layer?.let { Either.left(it) } ?: Either.right(shade.given!!) })

	private val TINT: Codec<Tint> = RecordCodecBuilder.create { instance ->
		instance.group(
			SHADE.fieldOf("from").forGetter { it.from },
			SHADE.fieldOf("into").forGetter { it.into },
			span(0.0, 1.0).fieldOf("much").forGetter { it.much },
		).apply(instance, ::Tint)
	}

	private val STORMS: Codec<Storms> = RecordCodecBuilder.create<Storms> { instance ->
		val usual = Storms()
		instance.group(
			Codec.intRange(0, Giant.STORMS).optionalFieldOf("least", usual.least).forGetter { it.least },
			Codec.intRange(0, Giant.STORMS).optionalFieldOf("most", usual.most).forGetter { it.most },
			span(0.01, 0.6).optionalFieldOf("wide", usual.wide).forGetter { it.wide },
			span(0.01, 1.0).optionalFieldOf("lesser", usual.lesser).forGetter { it.lesser },
			span(0.1, 1.0).optionalFieldOf("tall", usual.tall).forGetter { it.tall },
			span(0.0, 1.4).optionalFieldOf("latitude", usual.latitude).forGetter { it.latitude },
			span(0.0, 20.0).optionalFieldOf("winding", usual.winding).forGetter { it.winding },
			TINT.optionalFieldOf("great", usual.great).forGetter { it.great },
			TINT.optionalFieldOf("others", usual.others).forGetter { it.others },
		).apply(instance, ::Storms)
	}.validate { if (it.least <= it.most) DataResult.success(it) else DataResult.error { "at least ${it.least} storms, but at most ${it.most}" } }

	/** (A style's id isn't in its file, but its file's name: [styles].) */
	val CODEC: Codec<GiantStyle> = RecordCodecBuilder.create<GiantStyle> { instance ->
		instance.group(
			ID.listOf().fieldOf("classes").forGetter { it.classes },
			PlanetClassFiles.FOUNDS.fieldOf("found").forGetter { it.found },
			Codec.unboundedMap(ID, GAS).fieldOf("gases").forGetter { it.gases },
			DECK.fieldOf("high").forGetter { it.high },
			DECK.fieldOf("belts").forGetter { it.belts },
			DECK.fieldOf("deep").forGetter { it.deep },
			DECK.fieldOf("haze").forGetter { it.haze },
			Codec.doubleRange(0.0, 100.0).listOf(3, 3).fieldOf("clear").forGetter { it.clear },
			COOLS.optionalFieldOf("cools", Cools()).forGetter { it.cools },
			BANDS.optionalFieldOf("bands", Bands()).forGetter { it.bands },
			WINDS.optionalFieldOf("winds", Winds()).forGetter { it.winds },
			TURBULENCE.optionalFieldOf("turbulence", Turbulence()).forGetter { it.turbulence },
			STORMS.optionalFieldOf("storms", Storms()).forGetter { it.storms },
			Codec.doubleRange(1e-6, 1e6).optionalFieldOf("weight", 1.0).forGetter { it.weight },
		).apply(instance) { classes, found, gases, high, belts, deep, haze, clear, cools, bands, winds, turbulence, storms, weight ->
			GiantStyle("", classes, found, gases, high, belts, deep, haze, clear, cools, bands, winds, turbulence, storms, weight)
		}
	}.validate { style -> style.wrong()?.let { DataResult.error { it } } ?: DataResult.success(style) }

	/** The styles [registries] has, each called by its file's name. */
	fun styles(registries: RegistryAccess): GiantStyles =
		GiantStyles(registries.registryOrThrow(KEY).entrySet().map { it.value.called(it.key.location().toString()) })

	fun init() {
		MOD_BUS.addListener<DataPackRegistryEvent.NewRegistry> { it.dataPackRegistry(KEY, CODEC, CODEC) }
	}
}
