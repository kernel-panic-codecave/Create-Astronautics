package net.kernelpanicsoft.astronautics.world

import com.mojang.serialization.Codec
import com.mojang.serialization.MapCodec
import dev.nyon.klf.MOD_BUS
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.physics.land.Land
import net.minecraft.core.registries.Registries
import net.minecraft.data.worldgen.BootstrapContext
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.KeyDispatchDataCodec
import net.minecraft.util.StringRepresentable
import net.minecraft.world.level.biome.MultiNoiseBiomeSource
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists
import net.minecraft.world.level.biome.TheEndBiomeSource
import net.minecraft.world.level.dimension.BuiltinDimensionTypes
import net.minecraft.world.level.dimension.LevelStem
import net.minecraft.world.level.levelgen.DensityFunction
import net.minecraft.world.level.levelgen.DensityFunctions
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings
import net.minecraft.world.level.levelgen.NoiseRouter
import net.minecraft.world.level.levelgen.Noises
import net.minecraft.world.level.levelgen.SurfaceRules
import net.minecraft.world.level.levelgen.presets.WorldPreset
import net.minecraft.world.level.levelgen.synth.NormalNoise
import net.neoforged.neoforge.registries.DeferredRegister
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * A planet's ground in the Realistic world type (docs/space.md): [Land], a function of the place alone, for a planet of
 * [shape] and [seed], its seas where [continents] (its own, tagged) has them, what lakes have no way out where there's little [rain] (likewise), its rock by how [warm] it is and that, [craters] dug in it if it has any (then no
 * water ever wore it). Its columns are worked out whole ([column]), each thread keeping those it last asked for.
 */
class PlanetLand private constructor(private val shape: PlanetNoise.Shape, seed: Long, private val continents: DensityFunction, private val rain: DensityFunction, private val warm: DensityFunction, private val craters: Craters.Field?) {
	private val land = Land(seed, shape.side, Land.Settings(relief = shape.relief, worn = craters == null, beds = (shape.geology ?: Geology.EARTH).lie, volcanoes = shape.volcanoes, wet = !shape.dry), { x, z -> at(rain, x, z) < DRY },
		if (craters != null) null else Land.Cold { x, z, out -> PlanetNoise.cold(shape, at(warm, x, z), floor(x).toInt(), floor(z).toInt(), out) }) { x, z -> at(continents, x, z) }

	private fun at(function: DensityFunction, x: Double, z: Double): Double = function.compute(DensityFunction.SinglePointContext(floor(x).toInt(), 0, floor(z).toInt()))

	/**
	 * A column: solid below [height]; its river's water up to [water] (a block's height: the first over it; [Land.NONE] for
	 * none), or, by one, how high its bank keeps it in ([bank]); and what its biomes go by; what [Wear] does ([range], [table], [shore]: Land.Place); whether that water's a [lake]'s; what a volcano's made of it ([fire]); and how far [inland] it is, if that's not as its seas have it ([SAME]); and what [ice] is on it, or afloat over it; and how deep its dunes' [sand] is; and whether it's down a [hole] into a cavern; and the [stream] under the ground there, or by it.
	 */
	class Column(val height: Double, val water: Double, val bank: Double, val erosion: Double, val ridges: Double,
		val range: Double, val table: Double, val shore: Double, val lake: Boolean = false, val fire: Land.Fire? = null, val inland: Double = SAME, val ice: Land.Sheet? = null, val sand: Double = 0.0, val hole: Boolean = false, val stream: Land.Stream? = null) {
		/** Its highest solid block. */
		val top: Int get() = ceil(height).toInt() - 1

		/** How high its ground is, under any ice, and dunes. */
		val ground: Double get() = ice?.ground ?: (height - sand)
	}

	/** The columns a thread last asked for, seen every [cell] blocks. */
	private class Recent(var cell: Double = 0.0) {
		val keys = LongArray(KEPT * KEPT) { Long.MIN_VALUE }
		val columns = arrayOfNulls<Column>(KEPT * KEPT)
	}

	private val recent = ThreadLocal.withInitial { Recent() }

	/** The column at block [x], [z] (as far apart as the thread's looking at the ground: [Craters.over]). */
	fun column(x: Int, z: Int): Column {
		val recent = recent.get()
		val cell = max(1.0, Craters.cell())
		if (recent.cell != cell) { recent.keys.fill(Long.MIN_VALUE); recent.cell = cell }
		val key = (x.toLong() shl 32) xor (z.toLong() and 0xFFFFFFFFL)
		// (By which of the places looked at it is: a far tile's, however far apart, each have room of their own.)
		val apart = cell.toInt()
		val slot = (z.floorDiv(apart) and KEPT - 1) * KEPT + (x.floorDiv(apart) and KEPT - 1)
		if (recent.keys[slot] == key) return recent.columns[slot]!!
		val place = land.at(x + 0.5, z + 0.5, cell)
		val raised = craters?.height(x, z) ?: 0.0
		return Column(place.height + raised, place.water, place.bank, place.erosion, place.ridges, place.range, place.table, place.shore, place.lake, place.fire, if (place.fire != null) place.inland else SAME, place.ice, place.sand, place.hole, place.stream).also { recent.keys[slot] = key; recent.columns[slot] = it }
	}

	/** The caverns a thread last asked for (null: none), with how it'd know them. */
	private class Under { val keys = LongArray(KEPT * KEPT) { Long.MIN_VALUE }; val caves = arrayOfNulls<Land.Cave>(KEPT * KEPT) }

	private val under = ThreadLocal.withInitial { Under() }

	/** The cavern, or lava tube, under block [x], [z] (Land.cave); null: none. */
	fun cave(x: Int, z: Int): Land.Cave? {
		val under = under.get()
		val key = (x.toLong() shl 32) xor (z.toLong() and 0xFFFFFFFFL)
		val slot = (z and KEPT - 1) * KEPT + (x and KEPT - 1)
		if (under.keys[slot] == key) return under.caves[slot]
		val column = column(x, z)
		return land.cave(x + 0.5, z + 0.5, column.ground, column.water != Land.NONE || column.bank != Land.NONE || column.shore < 30.0, column.hole, column.fire, column.stream).also { under.keys[slot] = key; under.caves[slot] = it }
	}

	/** How its rock's layers lie at block [x], [z] ([Land.lie]); how low they go there ([Land.cover]; plain stone from [Strata.LEAST] down, whatever's over it); and which they are. */
	fun lie(x: Int, z: Int): Double = land.lie(x + 0.5, z + 0.5, column(x, z).range)
	fun plain(x: Int, z: Int): Double = max(column(x, z).ground - land.cover(x + 0.5, z + 0.5), Strata.LEAST)
	/** Whether it has no seas. */
	val dry: Boolean get() = shape.dry

	val strata: Strata by lazy { Strata(land.seed, shape.geology ?: Geology.EARTH) }

	/** The volcanoes about block [x], [z] (Land.volcanoes). */
	fun volcanoes(x: Int, z: Int): List<Land.Volcano> = land.volcanoes(x + 0.5, z + 0.5)

	/** The hot springs of those (Land.springs). */
	fun springs(x: Int, z: Int): List<Land.Pool> = land.springs(x + 0.5, z + 0.5)

	/** The streams by block [x], [z] that go under the ground (Land.sunk). */
	fun sunk(x: Int, z: Int): List<Land.Sunk> = land.sunk(x + 0.5, z + 0.5)

	/** How rainy it is at block [x], [z] (the game's humidity). */
	fun humidity(x: Int, z: Int): Double = PlanetNoise.humidity(shape, at(rain, x.toDouble(), z.toDouble()), x, z)

	/** How warm it is at block [x], [z] (the game's temperature), told without working out its ground. */
	fun warmth(x: Int, z: Int): Double = PlanetNoise.temperature(shape, at(warm, x.toDouble(), z.toDouble()), x, z)

	/** The rock at block [x], [z]: how its layers lie, and which climate's they are. */
	fun bed(x: Int, z: Int): Strata.Bed {
		if (shape.geology?.climates == false) return Strata.Bed(lie(x, z))
		val warmth = warmth(x, z)
		val rain = PlanetNoise.humidity(shape, at(rain, x.toDouble(), z.toDouble()), x, z)
		return Strata.Bed.of(lie(x, z), warmth, rain)
	}

	/** How steeply the ground rises (blocks a block) east, and south, at block [x], [z]. */
	fun slopeX(x: Int, z: Int): Double = (column(x + 2, z).height - column(x - 2, z).height) / 4.0
	fun slopeZ(x: Int, z: Int): Double = (column(x, z + 2).height - column(x, z - 2).height) / 4.0

	/** One of the ground's functions, as noise settings have it: [part] of [land]'s, bound once there's a planet for it (level ground till then). */
	class Function(val part: Part, val land: PlanetLand? = null) : DensityFunction.SimpleFunction {
		enum class Part(private val id: String, val least: Double, val most: Double) : StringRepresentable {
			/** Solid above 0, block by block. */
			GROUND("ground", -1.0, 1.0),
			/** How deep in the ground a place is as its caves go by it (the game's sloped cheese), never air of itself. */
			CAVES("caves", 0.2, 64.0),
			/** Where there are dunes, and just under them. */
			SAND("sand", NOWHERE, 1.0),
			/** Hollow in its caverns, block by block. */
			CAVERNS("caverns", -1.0, 1.0),
			/** Roughly the ground, under it (the game's initial density). */
			ROUGH("rough", -8.0, 8.0),
			DEPTH("depth", -4.0, 4.0),
			EROSION("erosion", -1.5, 1.0),
			RIDGES("ridges", -1.0, 1.0),
			/** How far inland its volcanoes' islands are, which the seas' own continents don't know of; nothing anywhere else. */
			ISLES("isles", -10.0, 1.0);

			override fun getSerializedName(): String = id
		}

		override fun compute(context: DensityFunction.FunctionContext): Double {
			val column = land?.column(context.blockX(), context.blockZ()) ?: LEVEL
			val deep = column.height - context.blockY()
			return when (part) {
				// (Under ice afloat, the sea.)
				Part.GROUND -> if (column.ice.let { it != null && context.blockY() < it.from - 0.5 && context.blockY() >= it.ground }) -1.0 / 48.0 else (deep - 1e-6) / 48.0
				// (In ice, and dunes, near the top of it: only the game's cave mouths come up through that; and through no dunes, whose sand would hang over them.)
				Part.CAVES -> max(CAVE * (column.ground - context.blockY()), min(CAVE * deep, 1.5))
				Part.SAND -> if (column.sand > 0.0 && context.blockY() > column.ground - 8.0) 1.0 else NOWHERE
				Part.CAVERNS -> land?.cave(context.blockX(), context.blockZ()).let { if (it != null && context.blockY() >= it.floor && context.blockY() < it.roof) -1.0 / 48.0 else 1.0 }
				Part.ROUGH -> ROUGHLY + (deep - UNDER) / 48.0
				Part.DEPTH -> deep / 128.0
				Part.EROSION -> column.erosion
				Part.RIDGES -> column.ridges
				Part.ISLES -> column.inland
			}.coerceIn(part.least, part.most)
		}

		override fun minValue(): Double = part.least
		override fun maxValue(): Double = part.most
		override fun codec(): KeyDispatchDataCodec<out DensityFunction> = CODEC

		companion object {
			val CODEC: KeyDispatchDataCodec<Function> = KeyDispatchDataCodec.of(
				(StringRepresentable.fromEnum(Part::values) as Codec<Part>).fieldOf("part").xmap(::Function, Function::part) as MapCodec<Function>)
			private val LEVEL = Column(64.0, Land.NONE, Land.NONE, 0.3, 0.2, 0.0, 0.0, Land.FAR)
		}
	}

	companion object {
		/** A thread keeps this many columns each way: a chunk's, and those round it, or a far tile's. */
		private const val KEPT = 64

		/** As far inland as its seas have it. */
		const val SAME = -10.0

		/** Less humid than this is dry: the game's driest climates, deserts and savannas and the cold ones like them. */
		private const val DRY = -0.35

		/** How fast the caves' measure rises going down (the game's, on the whole). */
		private const val CAVE = 0.156
		private const val NOWHERE = -1000000.0

		/** What the game's rough density is at its rough surface, and how far under the ground that's put (its slopes are steeper than the 16 blocks it's read every). */
		private const val ROUGHLY = 0.390625
		private const val UNDER = 6.0

		/** Those made, while their server runs: a level's, its globe's and its far ground's are one. */
		private val made = ConcurrentHashMap<Pair<PlanetNoise.Shape, Long>, PlanetLand>()

		/** The land of a planet of [shape] and [seed], if [router]'s made for one; else null. */
		fun of(router: NoiseRouter, shape: PlanetNoise.Shape, seed: Long, craters: Craters.Field?): PlanetLand? {
			var ours = false
			router.finalDensity().mapAll { if (it is Function) ours = true; it }
			if (!ours) return null
			return made.computeIfAbsent(shape to seed) { PlanetLand(shape, seed, PlanetNoise.continents(router, shape), PlanetNoise.rain(router, shape), PlanetNoise.warmth(router, shape), craters) }
		}

		/** Lets go of them (their server's stopped). */
		fun forget() = made.clear()

		val SETTINGS: ResourceKey<NoiseGeneratorSettings> = ResourceKey.create(Registries.NOISE_SETTINGS, CreateAstronautics.id("realistic"))
		val PRESET: ResourceKey<WorldPreset> = ResourceKey.create(Registries.WORLD_PRESET, CreateAstronautics.id("realistic"))

		private val REGISTER = DeferredRegister.create(Registries.DENSITY_FUNCTION_TYPE, CreateAstronautics.MOD_ID)

		init {
			REGISTER.register("land") { -> Function.CODEC.codec() }
		}

		fun register() {
			REGISTER.register(MOD_BUS)
		}

		/**
		 * The overworld's noise settings, its ground [Land]'s: exactly, block by block, not between the lattice's corners;
		 * its top as [Wear] has it, then the game's own, its rock [Strata]; its caves the game's own, under it, as are its ores, its aquifers and its climate.
		 */
		fun settings(context: BootstrapContext<NoiseGeneratorSettings>) {
			val own = NoiseGeneratorSettings.overworld(context, false, false)
			val r = own.noiseRouter()
			val functions = context.lookup(Registries.DENSITY_FUNCTION)
			val noises = context.lookup(Registries.NOISE)
			fun caves(name: String): DensityFunction = DensityFunctions.HolderHolder(functions.getOrThrow(ResourceKey.create(Registries.DENSITY_FUNCTION, ResourceLocation.withDefaultNamespace("overworld/caves/$name"))))
			fun noise(key: ResourceKey<NormalNoise.NoiseParameters>, y: Double) = DensityFunctions.noise(noises.getOrThrow(key), y)
			fun number(value: Double) = DensityFunctions.constant(value)
			fun part(part: Function.Part) = Function(part)
			val deep = part(Function.Part.CAVES)
			val entrances = caves("entrances")
			// (The game's own underground, NoiseRouterData.underground's.)
			val cheese = DensityFunctions.add(
				DensityFunctions.add(number(0.27), noise(Noises.CAVE_CHEESE, 2.0 / 3.0)).clamp(-1.0, 1.0),
				DensityFunctions.add(number(1.5), DensityFunctions.mul(number(-0.64), deep)).clamp(0.0, 0.5))
			val open = DensityFunctions.min(
				DensityFunctions.min(DensityFunctions.add(DensityFunctions.mul(number(4.0), noise(Noises.CAVE_LAYER, 8.0).square()), cheese), entrances),
				DensityFunctions.add(caves("spaghetti_2d"), caves("spaghetti_roughness_function")))
			val pillars = caves("pillars")
			val underground = DensityFunctions.max(open, DensityFunctions.rangeChoice(pillars, -1000000.0, 0.03, number(-1000000.0), pillars))
			val inside = DensityFunctions.rangeChoice(deep, -1000000.0, 1.5625, DensityFunctions.min(deep, DensityFunctions.max(DensityFunctions.mul(number(5.0), entrances), part(Function.Part.SAND))), underground)
			// (Solid at the bottom of the world, as the game's.)
			val slid = DensityFunctions.add(number(0.1171875), DensityFunctions.mul(DensityFunctions.yClampedGradient(-64, -40, 0.0, 1.0), DensityFunctions.add(number(-0.1171875), inside)))
			val hollow = DensityFunctions.min(DensityFunctions.mul(number(0.64), DensityFunctions.interpolated(slid)).squeeze(), caves("noodle"))
			val router = NoiseRouter(r.barrierNoise(), r.fluidLevelFloodednessNoise(), r.fluidLevelSpreadNoise(), r.lavaNoise(), r.temperature(), r.vegetation(),
				DensityFunctions.max(r.continents(), part(Function.Part.ISLES)), part(Function.Part.EROSION), part(Function.Part.DEPTH), part(Function.Part.RIDGES), part(Function.Part.ROUGH),
				DensityFunctions.min(DensityFunctions.min(part(Function.Part.GROUND), part(Function.Part.CAVERNS)), hollow), r.veinToggle(), r.veinRidged(), r.veinGap())
			context.register(SETTINGS, NoiseGeneratorSettings(own.noiseSettings(), own.defaultBlock(), own.defaultFluid(), router, Strata.Rule(SurfaceRules.sequence(Wear.rule(), own.surfaceRule())), own.spawnTarget(),
				own.seaLevel(), own.disableMobGeneration(), own.aquifersEnabled(), own.oreVeinsEnabled(), own.useLegacyRandomSource()))
		}

		/** The Realistic world type: the game's own worlds, the overworld's (and so every planet's made like it) of [SETTINGS]. */
		fun preset(context: BootstrapContext<WorldPreset>) {
			val types = context.lookup(Registries.DIMENSION_TYPE)
			val settings = context.lookup(Registries.NOISE_SETTINGS)
			val biomes = context.lookup(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
			context.register(PRESET, WorldPreset(mapOf(
				LevelStem.OVERWORLD to LevelStem(types.getOrThrow(BuiltinDimensionTypes.OVERWORLD),
					NoiseBasedChunkGenerator(MultiNoiseBiomeSource.createFromPreset(biomes.getOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD)), settings.getOrThrow(SETTINGS))),
				LevelStem.NETHER to LevelStem(types.getOrThrow(BuiltinDimensionTypes.NETHER),
					NoiseBasedChunkGenerator(MultiNoiseBiomeSource.createFromPreset(biomes.getOrThrow(MultiNoiseBiomeSourceParameterLists.NETHER)), settings.getOrThrow(NoiseGeneratorSettings.NETHER))),
				LevelStem.END to LevelStem(types.getOrThrow(BuiltinDimensionTypes.END),
					NoiseBasedChunkGenerator(TheEndBiomeSource.create(context.lookup(Registries.BIOME)), settings.getOrThrow(NoiseGeneratorSettings.END))),
			)))
		}
	}
}
