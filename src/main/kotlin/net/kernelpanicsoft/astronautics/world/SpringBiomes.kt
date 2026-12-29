package net.kernelpanicsoft.astronautics.world

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.minecraft.core.Holder
import net.minecraft.core.QuartPos
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.tags.TagKey
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.biome.Biomes
import net.minecraft.world.level.biome.Climate
import net.neoforged.neoforge.server.ServerLifecycleHooks

/**
 * The biomes of the Realistic land's hot springs and sour lakes (Land.Spring), for their water's colour and the steam over
 * them: where those are, over whatever climate they're in; the ground well under them its own. And of its caverns, by the rain over them.
 */
object SpringBiomes {
	val HOT_SPRINGS = biome("hot_springs")
	/** Sour pools on a volcano's side; and a sour lake in its crater. */
	val ACID_SPRINGS = biome("acid_springs")
	val SULFUR_LAKE = biome("sulfur_lake")

	/** Those with sulphur in the air over them (`astronautics:sulfurous`). */
	val SULFUROUS: TagKey<Biome> = TagKey.create(Registries.BIOME, CreateAstronautics.id("sulfurous"))

	/** How far (blocks) into the ground they go. */
	private const val UNDER = 12

	private class Of(val server: MinecraftServer) {
		private val all = server.registryAccess().registryOrThrow(Registries.BIOME)
		val hot = all.getHolderOrThrow(HOT_SPRINGS)
		val acid = all.getHolderOrThrow(ACID_SPRINGS)
		val lake = all.getHolderOrThrow(SULFUR_LAKE)
		val lush = all.getHolderOrThrow(Biomes.LUSH_CAVES)
		val dripstone = all.getHolderOrThrow(Biomes.DRIPSTONE_CAVES)
	}

	@Volatile
	private var of: Of? = null

	/** Whether [biome]'s one of them. */
	fun any(biome: Holder<Biome>): Boolean = biome.`is`(HOT_SPRINGS) || biome.`is`(SULFUROUS)

	/** The biome at [x], [y], [z] (quarts) where [biome] would be, [sampler] its climate's. */
	@JvmStatic
	fun at(biome: Holder<Biome>, x: Int, y: Int, z: Int, sampler: Climate.Sampler): Holder<Biome> {
		val land = (sampler.depth() as? PlanetLand.Function)?.land ?: return biome
		val column = land.column(QuartPos.toBlock(x) + 2, QuartPos.toBlock(z) + 2)
		if (QuartPos.toBlock(y) < column.height - UNDER) return inCavern(land, biome, x, y, z)
		val spring = column.fire?.spring ?: return biome
		val server = ServerLifecycleHooks.getCurrentServer() ?: return biome
		val of = of?.takeIf { it.server === server } ?: Of(server).also { of = it }
		return if (spring.lake) of.lake else if (spring.sour) of.acid else of.hot
	}

	/** Caverns' (Land.cave) biome: lush caves where it's rainy above, dripstone where it isn't so dry; elsewhere, and on a dry world, their own. */
	private fun inCavern(land: PlanetLand, biome: Holder<Biome>, x: Int, y: Int, z: Int): Holder<Biome> {
		if (land.dry) return biome
		val bx = QuartPos.toBlock(x) + 2; val bz = QuartPos.toBlock(z) + 2
		val cave = land.cave(bx, bz) ?: return biome
		val by = QuartPos.toBlock(y)
		if (land.column(bx, bz).fire != null || by < cave.floor - ABOUT || by > cave.roof + ABOUT) return biome
		val rain = land.humidity(bx, bz)
		if (rain < DRY) return biome
		val server = ServerLifecycleHooks.getCurrentServer() ?: return biome
		val of = of?.takeIf { it.server === server } ?: Of(server).also { of = it }
		return if (rain > RAINY) of.lush else of.dripstone
	}

	/** How far into the rock about a cavern its biome goes (blocks); and how rainy it's lush, how dry just bare (the game's humidity). */
	private const val ABOUT = 8
	private const val RAINY = 0.2
	private const val DRY = -0.45

	private fun biome(name: String): ResourceKey<Biome> = ResourceKey.create(Registries.BIOME, CreateAstronautics.id(name))
}
