package net.kernelpanicsoft.astronautics.world

import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Body
import net.minecraft.Util
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.ComponentUtils
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.tags.TagKey
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext
import net.minecraft.world.level.levelgen.feature.configurations.OreConfiguration
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.floor
import kotlin.jvm.optionals.getOrNull

/**
 * How rich each planet is in each ore ([Body.richness]: its class's, by its own luck): so many times as many veins of it as
 * the game, or a mod, would put there, wherever they'd be put as the game's are (an ore feature, whose blocks say which
 * ore it is). The world's own levels, the overworld and the nether, have theirs as they are.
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

	/** How much of [ore] [level] has over what's put there, 1 for all as it is. */
	fun richness(level: ServerLevel, ore: String): Double {
		val key = level.dimension()
		val of = riches.computeIfAbsent(key) {
			Optional.ofNullable(PlanetSurfaces.bodyOf(GalaxyWorld.of(level.server), key)?.takeIf { (_, body) -> !body.overworld && !body.nether }?.let { (star, body) -> Riches(star, body) })
		}.getOrNull() ?: return 1.0
		return of.byOre.computeIfAbsent(ore) { of.body.richness(of.star, it) }
	}

	/** An ore's vein put where [context] has it, by [place]: none, or more of them about its chunk, as its planet's rich in it. */
	@JvmStatic
	fun place(context: FeaturePlaceContext<OreConfiguration>, place: (FeaturePlaceContext<OreConfiguration>) -> Boolean): Boolean {
		val ore = context.config().targetStates.firstNotNullOfOrNull { ore(it.state.block) } ?: return place(context)
		val much = richness(context.level().level, ore)
		if (much == 1.0) return place(context)
		val random = context.random()
		val times = floor(much + random.nextDouble()).toInt()
		var placed = false
		for (n in 0 until times) {
			val at = context.origin()
			// (The rest in the same chunk, which is as far as there's sure to be ground made; about as deep.)
			val of = if (n == 0) context else FeaturePlaceContext(context.topFeature(), context.level(), context.chunkGenerator(), random,
				BlockPos((at.x shr 4 shl 4) + random.nextInt(16), at.y + random.nextInt(9) - 4, (at.z shr 4 shl 4) + random.nextInt(16)), context.config())
			if (place(of)) placed = true
		}
		return placed
	}

	/** Ancient debris: not a vein (ScatteredOreFeature), so as the game has it everywhere, and not spoken of. */
	private const val SCATTERED = "ores/netherite_scrap"

	/** What [body] of star [star] is rich in, short of and without, of all the ores there are; null if nothing's out of the usual. */
	fun about(star: Long, body: Body): Component? {
		if (body.build.giant || body.overworld || body.nether) return null
		val known = BuiltInRegistries.BLOCK.tagNames.map { it.location() }.filter { it.namespace == "c" && it.path.startsWith("ores/") && it.path != SCATTERED }.toList()
			.filter { id -> BuiltInRegistries.BLOCK.getTagOrEmpty(TagKey.create(Registries.BLOCK, id)).any() }
			.sortedBy { it.path }.associateWith { body.richness(star, it.toString()) }
		fun line(key: String, of: Map<ResourceLocation, Double>): Component? =
			if (of.isEmpty()) null else Component.translatable("planet_class.astronautics.ores.$key", ComponentUtils.formatList(of.keys) { name(it) })
		val lines = listOfNotNull(line("rich", known.filterValues { it >= 1.5 }), line("scarce", known.filterValues { it > 0.0 && it <= 0.6 }), line("none", known.filterValues { it == 0.0 }))
		return if (lines.isEmpty()) null else ComponentUtils.formatList(lines, Component.literal("\n"))
	}

	/** (As the language calls its tag; if it doesn't, by the tag's own name.) */
	private fun name(ore: ResourceLocation): Component =
		Component.translatableWithFallback(Util.makeDescriptionId("tag.block", ore), ore.path.removePrefix("ores/").replace('_', ' ').replaceFirstChar { it.uppercase() })

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> { riches.clear() }
	}
}
