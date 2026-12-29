package net.kernelpanicsoft.astronautics.world

import com.mojang.serialization.MapCodec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.minecraft.core.Holder
import net.minecraft.core.HolderGetter
import net.minecraft.core.QuartPos
import net.minecraft.core.registries.Registries
import net.minecraft.resources.RegistryFixedCodec
import net.minecraft.resources.RegistryOps
import net.minecraft.tags.TagKey
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.biome.BiomeSource
import net.minecraft.world.level.biome.Climate
import net.minecraft.world.level.levelgen.DensityFunction
import net.minecraft.world.level.levelgen.DensityFunctions
import net.neoforged.neoforge.registries.DeferredRegister
import dev.nyon.klf.MOD_BUS
import java.util.concurrent.ConcurrentHashMap
import java.util.stream.Stream

/**
 * A planet's biomes: [inner]'s (the overworld's, as a pack has them) underground, its [style]'s on the surface. Where
 * the climate's depth says a place is more than [UNDERGROUND] below the surface, [inner]'s own biome; above, the
 * style's biome for it ([PlanetStyles.Style.surface]), so the planet's surface follows the overworld's climates and
 * shapes in its own biomes.
 *
 * So the ground below a planet's surface is the overworld's: its cave biomes, carvers and underground structures, and
 * its ores (any mod's too, added to the overworld's biomes): a feature's placed only where the biome at its own place
 * has it, so the overworld's ores take in the ground, its trees and flowers don't on the surface, and the style's own
 * surface features only there.
 *
 * But a dry world (one with no fluid in its seas) has none of the caves water makes: where [inner] has a biome of [WET]'s (its lush
 * caves, its dripstone's), the one it would have there in drier air, or nearer a coast.
 */
class PlanetBiomeSource(val inner: BiomeSource, val style: Holder<PlanetStyles.Style>, private val biomes: HolderGetter<Biome>) : BiomeSource() {
	/** The style's biome for each of [inner]'s (worked out once each). */
	private val surfaces = ConcurrentHashMap<Holder<Biome>, Holder<Biome>>()

	override fun codec(): MapCodec<out BiomeSource> = CODEC

	override fun collectPossibleBiomes(): Stream<Holder<Biome>> =
		Stream.concat(inner.possibleBiomes().stream(), style.value().biomes.stream().map { biomes.getOrThrow(it) }).distinct()

	override fun getNoiseBiome(x: Int, y: Int, z: Int, sampler: Climate.Sampler): Holder<Biome> {
		val biome = inner.getNoiseBiome(x, y, z, sampler)
		if (SpringBiomes.any(biome)) return biome
		val depth = sampler.depth().compute(DensityFunction.SinglePointContext(QuartPos.toBlock(x), QuartPos.toBlock(y), QuartPos.toBlock(z)))
		if (depth > UNDERGROUND) return if (style.value().fluid.isAir && biome.`is`(WET)) dry(x, y, z, sampler) ?: biome else biome
		// (Its basins' old lava, over whatever climate they're in.)
		style.value().lava?.let { lava ->
			if ((sampler.depth() as? Craters.Depth)?.field?.lava(QuartPos.toBlock(x) + 2, QuartPos.toBlock(z) + 2) == true) return biomes.getOrThrow(lava)
		}
		style.value().frozen?.let { if (PlanetNoise.capped(sampler, QuartPos.toBlock(x), QuartPos.toBlock(z))) return biomes.getOrThrow(it) }
		return surfaces.computeIfAbsent(biome) { biomes.getOrThrow(style.value().surface(it)) }
	}

	/** [inner]'s biome there were its air middling dry; or if that's wet too, not far inland besides (where dripstone is); or as dry as it comes; null if there's none but those. */
	private fun dry(x: Int, y: Int, z: Int, sampler: Climate.Sampler): Holder<Biome>? {
		for ((humidity, inland) in listOf(0.0 to null, 0.0 to 0.1, -1.0 to 0.1)) {
			val air = Climate.Sampler(sampler.temperature(), DensityFunctions.constant(humidity), inland?.let(DensityFunctions::constant) ?: sampler.continentalness(),
				sampler.erosion(), sampler.depth(), sampler.weirdness(), sampler.spawnTarget())
			inner.getNoiseBiome(x, y, z, air).let { if (!it.`is`(WET)) return it }
		}
		return null
	}

	companion object {
		/** Biomes underground that water makes (`astronautics:wet_caves`): none on a dry world. */
		val WET: TagKey<Biome> = TagKey.create(Registries.BIOME, CreateAstronautics.id("wet_caves"))

		/**
		 * How deep (in the climate's depth: 0 at the surface, about 1 every 128 blocks down) the overworld's biomes
		 * begin: where vanilla's cave biomes do, some 25 blocks down. (Any shallower and water lying in a dip below the
		 * climate's surface, a lake or the sea's edge, keeps the overworld's biome: a glacial world's seas left unfrozen
		 * there, an overworld forest's trees on a barren one.)
		 */
		const val UNDERGROUND = 0.2

		val CODEC: MapCodec<PlanetBiomeSource> = RecordCodecBuilder.mapCodec { instance ->
			instance.group(
				BiomeSource.CODEC.fieldOf("inner").forGetter { it.inner },
				RegistryFixedCodec.create(PlanetStyles.KEY).fieldOf("style").forGetter { it.style },
				RegistryOps.retrieveGetter(Registries.BIOME),
			).apply(instance) { inner, style, biomes -> PlanetBiomeSource(inner, style, biomes) }
		}

		private val REGISTER = DeferredRegister.create(Registries.BIOME_SOURCE, CreateAstronautics.MOD_ID)

		init {
			REGISTER.register("planet") { -> CODEC }
		}

		fun register() {
			REGISTER.register(MOD_BUS)
		}
	}
}
