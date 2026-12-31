package net.kernelpanicsoft.astronautics.world

import com.simibubi.create.infrastructure.worldgen.LayerPattern
import com.simibubi.create.infrastructure.worldgen.LayeredOreConfiguration
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Body
import net.minecraft.Util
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
import kotlin.math.min

/**
 * How rich each planet is in each ore ([Body.richness]: its class's, by its own luck): so many times as many veins of it as
 * the game, or a mod, would put there, wherever they'd be put as the game's are (an ore feature, whose blocks say which
 * ore it is; ancient debris too); Create's lumps in layers, by what's crushed out of their stone ([layered]); and the
 * game's large veins, with so much more or less ore in them ([veins]). The world's own levels, the overworld and the
 * nether, have theirs as they are (of aresite, none).
 */
object Ores {
	/** A planet's, by ore, as they're asked for. */
	private class Riches(val star: Long, val body: Body) {
		val byOre = ConcurrentHashMap<String, Double>()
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
		val of = riches.computeIfAbsent(key) {
			Optional.ofNullable(PlanetSurfaces.bodyOf(GalaxyWorld.of(server), key)?.takeIf { (_, body) -> !body.overworld && !body.nether }?.let { (star, body) -> Riches(star, body) })
		}.getOrNull() ?: return if (ore == Body.ARESITE) 0.0 else 1.0
		return of.byOre.computeIfAbsent(ore) { of.body.richness(of.star, it) }
	}

	/** An ore's vein put where [context] has it, by [place]: none, or more of them about its chunk, as its planet's rich in it. */
	@JvmStatic
	fun place(context: FeaturePlaceContext<OreConfiguration>, place: (FeaturePlaceContext<OreConfiguration>) -> Boolean): Boolean {
		val ore = context.config().targetStates.firstNotNullOfOrNull { ore(it.state.block) } ?: return place(context)
		val much = richness(context.level().level, ore)
		if (much == 1.0) return place(context)
		return several(context, much, { context.config() }, place)
	}

	/** [much] times (one more or not by chance) by [place], of what's [pick]ed each time: where [context] has it, the rest about its chunk. */
	private fun <C : FeatureConfiguration> several(context: FeaturePlaceContext<C>, much: Double, pick: () -> C, place: (FeaturePlaceContext<C>) -> Boolean): Boolean {
		val random = context.random()
		val times = floor(much + random.nextDouble()).toInt()
		var placed = false
		for (n in 0 until times) {
			val origin = context.origin()
			// (The rest in the same chunk, which is as far as there's sure to be ground made; about as deep.)
			val at = if (n == 0) origin else BlockPos((origin.x shr 4 shl 4) + random.nextInt(16), origin.y + random.nextInt(9) - 4, (origin.z shr 4 shl 4) + random.nextInt(16))
			if (place(FeaturePlaceContext(context.topFeature(), context.level(), context.chunkGenerator(), random, at, pick()))) placed = true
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
		if (much.all { it == 1.0 }) return place(context)
		val whole = much.sum()
		return several(context, whole / much.size, {
			var left = context.random().nextDouble() * whole
			val pattern = much.indices.firstOrNull { left -= much[it]; left < 0.0 } ?: much.indices.last { much[it] > 0.0 }
			LayeredOreConfiguration(listOf(config.layerPatterns[pattern]), config.size, config.discardChanceOnAirExposure)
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
		val lines = listOfNotNull(line("rich", known.filterValues { it >= 1.5 }), line("scarce", known.filterValues { it > 0.0 && it <= 0.6 }), line("none", known.filterValues { it == 0.0 }.filterKeys { it.toString() != Body.ARESITE }))
		return if (lines.isEmpty()) null else ComponentUtils.formatList(lines, Component.literal("\n"))
	}

	/** (As the language calls its tag; if it doesn't, by the tag's own name.) */
	private fun name(ore: ResourceLocation): Component =
		Component.translatableWithFallback(Util.makeDescriptionId("tag.block", ore), ore.path.removePrefix("ores/").replace('_', ' ').replaceFirstChar { it.uppercase() })

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> { riches.clear() }
	}
}
