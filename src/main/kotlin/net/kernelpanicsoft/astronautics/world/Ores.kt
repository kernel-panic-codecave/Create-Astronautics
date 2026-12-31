package net.kernelpanicsoft.astronautics.world

import com.simibubi.create.infrastructure.worldgen.LayerPattern
import com.simibubi.create.infrastructure.worldgen.LayeredOreConfiguration
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Body
import net.minecraft.Util
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.mojang.serialization.JsonOps
import kotlinx.serialization.Serializable
import net.minecraft.resources.RegistryOps
import net.minecraft.util.RandomSource
import net.minecraft.util.valueproviders.IntProvider
import net.minecraft.world.level.LevelHeightAccessor
import net.minecraft.world.level.levelgen.Heightmap
import net.kernelpanicsoft.astronautics.space.GlobeMaps
import net.minecraft.world.level.chunk.ChunkGenerator
import net.minecraft.world.level.levelgen.WorldGenerationContext
import net.minecraft.world.level.levelgen.heightproviders.HeightProvider
import net.minecraft.world.level.levelgen.placement.CountPlacement
import net.minecraft.world.level.levelgen.placement.HeightRangePlacement
import net.minecraft.world.level.levelgen.placement.PlacedFeature
import net.minecraft.world.level.levelgen.placement.PlacementModifier
import net.minecraft.world.level.levelgen.placement.RarityFilter
import net.minecraft.core.BlockPos
import net.minecraft.core.QuartPos
import net.minecraft.core.RegistryAccess
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.ComponentUtils
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.tags.TagKey
import net.minecraft.util.Mth
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.dimension.LevelStem
import net.minecraft.world.level.levelgen.DensityFunction
import net.minecraft.world.level.levelgen.NoiseChunk
import net.minecraft.world.level.levelgen.PositionalRandomFactory
import net.minecraft.world.level.levelgen.RandomState
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration
import net.minecraft.world.level.levelgen.feature.configurations.OreConfiguration
import net.minecraft.world.level.levelgen.placement.PlacementContext
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import net.neoforged.neoforge.server.ServerLifecycleHooks
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import kotlin.jvm.optionals.getOrNull
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * How rich each planet is in each ore ([Body.richness]: its class's, by its own luck): so many times as many veins of it as
 * the game, or a mod, would put there, wherever they'd be put as the game's are (an ore feature, whose blocks say which
 * ore it is; ancient debris too); Create's lumps in layers, by what's crushed out of their stone ([layered]); and the
 * game's large veins, with so much more or less ore in them ([veins]). And how deep it lies there ([Body.lift], [lifted]; not the large veins). The world's own levels, the overworld and the
 * nether, have theirs as they are.
 */
object Ores {
	/** A planet's, by ore, as they're asked for. */
	private class Riches(val star: Long, val body: Body) {
		val byOre = ConcurrentHashMap<String, Double>()
		val lifts = ConcurrentHashMap<String, Double>()
	}

	private val riches = ConcurrentHashMap<ResourceKey<Level>, Optional<Riches>>()

	/** Which ore [block] is: its tag's (`c:ores/iron`), or its own id if it's only called one; null if it's none. */
	fun ore(block: Block): String? {
		val holder = block.builtInRegistryHolder()
		holder.tags().map { it.location() }.filter { it.namespace == "c" && it.path.startsWith("ores/") }.map { it.toString() }.sorted().findFirst().getOrNull()?.let { return it }
		return holder.key().location().takeIf { it.path.endsWith("_ore") }?.toString()
	}

	/** Which ore [block], a stone, is crushed for (`astronautics:bears/zinc`), if any. */
	fun bears(block: Block): String? =
		block.builtInRegistryHolder().tags().map { it.location() }.filter { it.namespace == CreateAstronautics.MOD_ID && it.path.startsWith(BEARS) }.map { it.path.removePrefix(BEARS) }
			.sorted().findFirst().getOrNull()?.let { "c:ores/$it" }

	private const val BEARS = "bears/"

	/**
	 * Whether what [context] puts at [pos] is ore that the ground under there has: a restyled planet's own biomes, its top 25
	 * blocks' ([PlanetBiomeSource]), have no features of the game's, and its cliffs would be bare of it.
	 */
	@JvmStatic
	fun shallow(context: PlacementContext, pos: BlockPos): Boolean {
		val source = context.generator().biomeSource as? PlanetBiomeSource ?: return false
		val feature = context.topFeature().getOrNull() ?: return false
		when (val config = feature.feature().value().config()) {
			is OreConfiguration -> if (config.targetStates.none { ore(it.state.block) != null }) return false
			is LayeredOreConfiguration -> {}
			else -> return false
		}
		val sampler = context.level.level.chunkSource.randomState().sampler()
		return context.generator().getBiomeGenerationSettings(source.inner.getNoiseBiome(QuartPos.fromBlock(pos.x), QuartPos.fromBlock(pos.y), QuartPos.fromBlock(pos.z), sampler)).hasFeature(feature)
	}

	/** How much of [ore] [level] has over what's put there, 1 for all as it is. */
	fun richness(level: ServerLevel, ore: String): Double = richness(level.server, level.dimension(), ore)

	private fun richness(server: MinecraftServer, key: ResourceKey<Level>, ore: String): Double {
		val of = of(server, key) ?: return 1.0
		return of.byOre.computeIfAbsent(ore) { of.body.richness(of.star, it) }
	}

	/** How many blocks higher than the game's, or a mod's, [ore] lies in [level] (below 0, deeper). */
	fun lift(level: ServerLevel, ore: String): Int {
		val of = of(level.server, level.dimension()) ?: return 0
		return lift(level.chunkSource.generator, of.lifts.computeIfAbsent(ore) { of.body.lift(of.star, it) })
	}

	/** [lift] of all there is ([Body.lift]) in blocks: at most half as many as the ground's deep, from the sea to the bottom. */
	private fun lift(generator: ChunkGenerator, lift: Double): Int = (lift * 0.5 * maxOf(0, generator.seaLevel - generator.minY)).roundToInt()

	/** Height [y] moved up [by], in ground from [bottom] to [ground]: what'd go out of the top or the bottom goes back in, so there's as much of it; over the ground as it was. */
	fun lifted(y: Int, by: Int, bottom: Int, ground: Int): Int {
		if (by == 0 || y !in bottom..ground) return y
		var to = y + by
		if (to > ground) to = 2 * ground - to
		if (to < bottom) to = 2 * bottom - to
		return to.coerceIn(bottom, ground)
	}

	/** The world [key]'s planet's, if it's one with ores of its own. */
	private fun of(server: MinecraftServer, key: ResourceKey<Level>): Riches? =
		riches.computeIfAbsent(key) {
			Optional.ofNullable(PlanetSurfaces.bodyOf(GalaxyWorld.of(server), key)?.takeIf { (_, body) -> !body.overworld && !body.nether }?.let { (star, body) -> Riches(star, body) })
		}.getOrNull()

	/** An ore's vein put where [context] has it, by [place]: none, or more of them about its chunk, as its planet's rich in it; as much higher or deeper as it lies there. */
	@JvmStatic
	fun place(context: FeaturePlaceContext<OreConfiguration>, place: (FeaturePlaceContext<OreConfiguration>) -> Boolean): Boolean {
		val ore = context.config().targetStates.firstNotNullOfOrNull { ore(it.state.block) } ?: return place(context)
		val much = richness(context.level().level, ore)
		val lift = lift(context.level().level, ore)
		if (much == 1.0 && lift == 0) return place(context)
		return several(context, much, { context.config() to lift }, place)
	}

	/** [much] times (one more or not by chance) by [place], of what's [pick]ed each time, and lifted: where [context] has it, the rest about its chunk. */
	private fun <C : FeatureConfiguration> several(context: FeaturePlaceContext<C>, much: Double, pick: () -> Pair<C, Int>, place: (FeaturePlaceContext<C>) -> Boolean): Boolean {
		val random = context.random()
		val times = floor(much + random.nextDouble()).toInt()
		var placed = false
		for (n in 0 until times) {
			val origin = context.origin()
			// (The rest in the same chunk, which is as far as there's sure to be ground made; about as deep.)
			val at = if (n == 0) origin else BlockPos((origin.x shr 4 shl 4) + random.nextInt(16), origin.y + random.nextInt(9) - 4, (origin.z shr 4 shl 4) + random.nextInt(16))
			val (config, lift) = pick()
			val high = if (lift == 0) at else at.atY(lifted(at.y, lift, context.chunkGenerator().minY, context.level().getHeight(Heightmap.Types.OCEAN_FLOOR, at.x, at.z) - 1))
			if (place(FeaturePlaceContext(context.topFeature(), context.level(), context.chunkGenerator(), random, high, config))) placed = true
		}
		return placed
	}

	/** Which ore a lump of [pattern]'s layers is there for: its stones' most of it, or an ore's own; null if none's. */
	fun ore(pattern: LayerPattern): String? = pattern.layers.sortedByDescending { it.weight }
		.firstNotNullOfOrNull { layer -> layer.targets.firstNotNullOfOrNull { either -> either.firstNotNullOfOrNull { bears(it.state.block) ?: ore(it.state.block) } } }

	/** One of Create's lumps in layers put where [context] has it, by [place]: of each of its patterns as much as its planet's rich in what it bears, so more lumps or fewer in all. */
	@JvmStatic
	fun layered(context: FeaturePlaceContext<LayeredOreConfiguration>, place: (FeaturePlaceContext<LayeredOreConfiguration>) -> Boolean): Boolean {
		val config = context.config()
		val level = context.level().level
		val much = config.layerPatterns.map { pattern -> ore(pattern)?.let { richness(level, it) } ?: 1.0 }
		val lifts = config.layerPatterns.map { pattern -> ore(pattern)?.let { lift(level, it) } ?: 0 }
		if (much.all { it == 1.0 } && lifts.all { it == 0 }) return place(context)
		val whole = much.sum()
		return several(context, whole / much.size, {
			var left = context.random().nextDouble() * whole
			val n = much.indices.firstOrNull { left -= much[it]; left < 0.0 } ?: much.indices.last { much[it] > 0.0 }
			LayeredOreConfiguration(listOf(config.layerPatterns[n]), config.size, config.discardChanceOnAirExposure) to lifts[n]
		}, place)
	}

	/** The large veins of the ground [state]'s for, [toggle], [ridged], [gap] and [randoms] as the game has them: with as much ore in them as its planet's rich in it, none of an ore it's without; null if that's as the game does. */
	@JvmStatic
	fun veins(state: RandomState, toggle: DensityFunction, ridged: DensityFunction, gap: DensityFunction, randoms: PositionalRandomFactory): NoiseChunk.BlockStateFiller? {
		val key = PlanetSurfaces.keyOf(state) ?: return null
		val server = ServerLifecycleHooks.getCurrentServer() ?: return null
		val copper = richness(server, key, COPPER); val iron = richness(server, key, IRON)
		return if (copper == 1.0 && iron == 1.0) null else veins(copper, iron, toggle, ridged, gap, randoms)
	}

	/** The game's large veins (OreVeinifier), with [copper] and [iron] times as much ore in their stone. */
	fun veins(copper: Double, iron: Double, toggle: DensityFunction, ridged: DensityFunction, gap: DensityFunction, randoms: PositionalRandomFactory): NoiseChunk.BlockStateFiller =
		NoiseChunk.BlockStateFiller { at ->
			val which = toggle.compute(at)
			val vein = if (which > 0.0) Vein.COPPER else Vein.IRON
			val much = if (which > 0.0) copper else iron
			val y = at.blockY()
			val inside = min(vein.top - y, y - vein.bottom)
			if (much <= 0.0 || inside < 0) return@BlockStateFiller null
			val strong = abs(which)
			if (strong + Mth.clampedMap(inside.toDouble(), 0.0, 20.0, -0.2, 0.0) < 0.4F) return@BlockStateFiller null
			val random = randoms.at(at.blockX(), y, at.blockZ())
			if (random.nextFloat() > 0.7F || ridged.compute(at) >= 0.0) return@BlockStateFiller null
			val ore = Mth.clampedMap(strong, 0.4F.toDouble(), 0.6F.toDouble(), 0.1F.toDouble(), 0.3F.toDouble()) * much
			if (random.nextFloat() < ore && gap.compute(at) > -0.3F) (if (random.nextFloat() < 0.02F) vein.raw else vein.ore) else vein.stone
		}

	/** The game's two: what each is of, and how high. */
	private enum class Vein(ore: Block, raw: Block, stone: Block, val bottom: Int, val top: Int) {
		COPPER(Blocks.COPPER_ORE, Blocks.RAW_COPPER_BLOCK, Blocks.GRANITE, 0, 50),
		IRON(Blocks.DEEPSLATE_IRON_ORE, Blocks.RAW_IRON_BLOCK, Blocks.TUFF, -60, -8);

		val ore: BlockState = ore.defaultBlockState()
		val raw: BlockState = raw.defaultBlockState()
		val stone: BlockState = stone.defaultBlockState()
	}

	private const val COPPER = "c:ores/copper"
	private const val IRON = "c:ores/iron"

	/** Ancient debris: spoken of only where there's any, on worlds made as the nether is. */
	private const val SCATTERED = "ores/netherite_scrap"

	/** What [body] of star [star] is rich in, short of and without, of all the ores there are; null if nothing's out of the usual. */
	fun about(registries: RegistryAccess, star: Long, body: Body): Component? {
		if (body.build.giant || body.overworld || body.nether) return null
		val scattered = PlanetStyles.of(registries, body.planetClass)?.value()?.generator == LevelStem.NETHER
		val known = BuiltInRegistries.BLOCK.tagNames.map { it.location() }.filter { it.namespace == "c" && it.path.startsWith("ores/") && (scattered || it.path != SCATTERED) }.toList()
			.filter { id -> BuiltInRegistries.BLOCK.getTagOrEmpty(TagKey.create(Registries.BLOCK, id)).any() }
			.sortedBy { it.path }.associateWith { body.richness(star, it.toString()) }
		fun line(key: String, of: Map<ResourceLocation, Double>): Component? =
			if (of.isEmpty()) null else Component.translatable("planet_class.astronautics.ores.$key", ComponentUtils.formatList(of.keys) { name(it) })
		val lines = listOfNotNull(line("rich", known.filterValues { it >= 1.5 }), line("scarce", known.filterValues { it > 0.0 && it <= 0.6 }), line("none", known.filterValues { it == 0.0 }))
		return if (lines.isEmpty()) null else ComponentUtils.formatList(lines, Component.literal("\n"))
	}

	// --- How common each is ---

	/**
	 * An ore ([id], as [ore] has it), about how many [blocks] of it a chunk of a world has, and at what heights: [levels] of [BAND] blocks each, from [bottom]
	 * up, each how much of it for the most there is in any ([most], blocks a layer of a chunk), in 255ths.
	 */
	@Serializable
	class Amount(val id: String, val blocks: Double, val bottom: Int, val most: Double, val levels: ByteArray) {
		/** How many blocks of it a layer of a chunk has in band [n]. */
		fun at(n: Int): Double = if (n in levels.indices) most * (levels[n].toInt() and 0xFF) / 255.0 else 0.0
		/** The height there's most of it at: that band's middle. */
		val best: Int get() = bottom + BAND * (levels.indices.maxByOrNull { levels[it].toInt() and 0xFF } ?: 0) + BAND / 2
	}

	/** A band of heights' blocks ([Amount]). */
	const val BAND = 4

	private val amounts = ConcurrentHashMap<Pair<Long, String>, List<Amount>>()

	/**
	 * How common each ore is on [body] of star [star] and at what heights, the commonest first: reckoned from its generator's own ore features (how many a
	 * chunk, how high, how big a vein), over all its biomes alike, in ground as high as its globe's map has it here and there, by its [richness] and [lift].
	 * The game's large veins and Create's lumps aren't in it. None of a world with no ground.
	 */
	fun common(server: MinecraftServer, star: Long, body: Body): List<Amount> {
		amounts[star to body.path]?.let { return it }
		if (body.build.giant) return emptyList()
		val generator = PlanetSurfaces.surfaceGenerator(server, body) ?: return emptyList()
		val map = GlobeMaps.map(server, star, body.path)?.takeIf { it.isDone && !it.isCompletedExceptionally }?.join()
		val grounds = grounds(server, body, generator, map)
		val source = generator.biomeSource.let { (it as? PlanetBiomeSource)?.inner ?: it }
		val biomes = source.possibleBiomes()
		val ops = RegistryOps.create(JsonOps.INSTANCE, server.registryAccess())
		val each = HashMap<PlacedFeature, Pair<String, DoubleArray>?>()
		val all = HashMap<String, DoubleArray>()
		for (biome in biomes) for (feature in generator.getBiomeGenerationSettings(biome).features().flatMap { step -> step.map { it.value() } }.distinct()) {
			val (ore, blocks) = each.getOrPut(feature) {
				val config = feature.feature().value().config() as? OreConfiguration ?: return@getOrPut null
				val ore = config.targetStates.firstNotNullOfOrNull { ore(it.state.block) } ?: return@getOrPut null
				val much = vein(config.size) * (if (body.overworld || body.nether) 1.0 else body.richness(star, ore))
				ore to heights(feature, much, ops, generator, grounds, lift(generator, body.lift(star, ore)))
			} ?: continue
			val sum = all.getOrPut(ore) { DoubleArray(blocks.size) }
			for (n in blocks.indices) sum[n] += blocks[n] / biomes.size
		}
		return all.filter { it.value.sum() > 0.0 }.map { (ore, blocks) ->
			val most = blocks.max()
			val first = blocks.indexOfFirst { it > 0.0 }
			Amount(ore, blocks.sum(), generator.minY + first * BAND, most / BAND, ByteArray(blocks.indexOfLast { it > 0.0 } - first + 1) { (255.0 * blocks[first + it] / most).roundToInt().toByte() })
		}.sortedByDescending { it.blocks }.also { if (map != null) amounts[star to body.path] = it }
	}

	/** How high the ground is in [TRIES] places all over [body]: by its globe's [map]; a world with a roof's all ground, one whose map isn't made yet a little over its sea. */
	private fun grounds(server: MinecraftServer, body: Body, generator: ChunkGenerator, map: GlobeMaps.Map?): IntArray {
		val random = RandomSource.create(7L)
		if (body.nether || PlanetStyles.of(server.registryAccess(), body.planetClass)?.value()?.generator == LevelStem.NETHER) return IntArray(TRIES) { generator.minY + generator.genDepth - 1 }
		if (map == null) return IntArray(TRIES) { generator.seaLevel + random.nextInt(2 * GROUND) }
		val texels = map.texels()
		return IntArray(TRIES) { map.y(texels[random.nextInt(map.width * map.height) * GlobeMaps.TEXEL + 1]) }
	}

	/** About how many blocks an ore feature of [size] puts in solid ground (counted, its balls strung on a line made many times over). */
	private fun vein(size: Int): Double {
		val n = VEINS.indexOfLast { it.first <= size }.coerceIn(0, VEINS.size - 2)
		val (a, b) = VEINS[n]; val (c, d) = VEINS[n + 1]
		return b * (size.toDouble() / a).pow(ln(d / b) / ln(c.toDouble() / a))
	}
	private val VEINS = listOf(3 to 1.5, 4 to 2.04, 8 to 5.36, 12 to 11.35, 20 to 32.8, 33 to 112.3, 64 to 684.0)

	/**
	 * How many blocks [feature] puts in each band of heights of a chunk, [much] a vein, moved up [lift], in ground as high as [grounds]: by how many times
	 * it's placed (a count, a chance) and how high. Read as they're written in data: their fields are their own.
	 */
	private fun heights(feature: PlacedFeature, much: Double, ops: RegistryOps<JsonElement>, generator: ChunkGenerator, grounds: IntArray, lift: Int): DoubleArray {
		val random = RandomSource.create(7L)
		var times = much
		var height: HeightProvider? = null
		for (by in feature.placement()) {
			val written = PlacementModifier.CODEC.encodeStart(ops, by).result().getOrNull() as? JsonObject ?: continue
			when (by) {
				is CountPlacement -> IntProvider.CODEC.parse(ops, written["count"]).result().getOrNull()?.let { count -> times *= grounds.indices.sumOf { count.sample(random) } / grounds.size.toDouble() }
				is RarityFilter -> times /= maxOf(1, written["chance"].asInt)
				is HeightRangePlacement -> height = HeightProvider.CODEC.parse(ops, written["height"]).result().getOrNull()
			}
		}
		val bottom = generator.minY
		val out = DoubleArray(generator.genDepth / BAND)
		val within = WorldGenerationContext(generator, LevelHeightAccessor.create(bottom, generator.genDepth))
		for (ground in grounds) {
			val y = height?.sample(random, within) ?: (bottom + random.nextInt(maxOf(1, ground - bottom)))
			if (y !in bottom..ground) continue
			// (A vein's some blocks high itself.)
			val n = (lifted(y, lift, bottom, ground) + random.nextInt(2 * SPREAD + 1) - SPREAD).coerceIn(bottom, ground)
			out[((n - bottom) / BAND).coerceAtMost(out.lastIndex)] += times / grounds.size
		}
		return out
	}

	/** How many tries an average's of; how high over its sea a world's ground is reckoned to be, its map not made yet; and how far up and down a vein goes. */
	private const val TRIES = 8192
	private const val GROUND = 10
	private const val SPREAD = 3

	/** What [ore] ([Amount.id]) is called. */
	fun called(ore: String): Component = ResourceLocation.parse(ore).let { if (it.path.startsWith("ores/")) name(it) else BuiltInRegistries.BLOCK.get(it).name }

	/** (As the language calls its tag; if it doesn't, by the tag's own name.) */
	private fun name(ore: ResourceLocation): Component =
		Component.translatableWithFallback(Util.makeDescriptionId("tag.block", ore), ore.path.removePrefix("ores/").replace('_', ' ').replaceFirstChar { it.uppercase() })

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> { riches.clear(); amounts.clear() }
	}
}
