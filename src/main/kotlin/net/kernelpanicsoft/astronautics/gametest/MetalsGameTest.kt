package net.kernelpanicsoft.astronautics.gametest

import com.simibubi.create.AllRecipeTypes
import com.simibubi.create.content.processing.basin.BasinRecipe
import com.simibubi.create.content.processing.recipe.HeatCondition
import com.simibubi.create.content.processing.recipe.ProcessingRecipe
import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Body
import net.kernelpanicsoft.astronautics.world.Ores
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.resources.ResourceLocation
import net.minecraft.tags.BiomeTags
import net.minecraft.tags.TagKey
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.crafting.AbstractCookingRecipe
import net.minecraft.world.level.chunk.status.ChunkStatus

/** Inconel, and the nickel and chromium it's made of: every step from the ground to its sheet and casing. */
@Suppress("unused")
class MetalsGameTest {
	private fun item(id: String): Item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(id)).orElseThrow { IllegalStateException("no item $id") }

	@GameTest(template = SMALL, batch = "astronautics_metals", timeoutTicks = 200)
	fun GameTestHelper.inconelIsMade() {
		val recipes = level.server.recipeManager.recipes.map { it.value() }
		/** What [input] comes to by Create's recipes of [type]: each result's id to how many, by chance too. */
		fun by(type: AllRecipeTypes, input: String): List<Pair<String, Double>> = recipes.filterIsInstance<ProcessingRecipe<*, *>>()
			.filter { BuiltInRegistries.RECIPE_TYPE.getKey(it.type) == type.id && it.ingredients.firstOrNull()?.test(ItemStack(item(input))) == true }
			.flatMap { recipe -> recipe.rollableResults.map { BuiltInRegistries.ITEM.getKey(it.stack.item).toString() to it.stack.count * it.chance.toDouble() } }
		fun smelted(input: String) = recipes.filterIsInstance<AbstractCookingRecipe>().filter { it.ingredients[0].test(ItemStack(item(input))) }
			.map { BuiltInRegistries.ITEM.getKey(it.getResultItem(level.registryAccess()).item).toString() }

		val mixing = recipes.filterIsInstance<BasinRecipe>().filter { recipe -> recipe.rollableResults.any { it.stack.`is`(item("astronautics:inconel_ingot")) } }
		assertTrue(mixing.size == 1) { "${mixing.size} ways to mix inconel" }
		val mix = mixing.single()
		val parts = listOf("astronautics:nickel_ingot", "astronautics:chromium_ingot", "minecraft:iron_ingot").map { id -> mix.ingredients.count { it.test(ItemStack(item(id))) } }
		assertTrue(parts == listOf(3, 1, 1) && mix.requiredHeat == HeatCondition.SUPERHEATED && mix.rollableResults.single().stack.count == 5) { "$parts at ${mix.requiredHeat} to ${mix.rollableResults.single().stack}" }

		val crushed = "create:crushed_raw_nickel"
		for (from in listOf("astronautics:nickel_ore", "astronautics:deepslate_nickel_ore", "astronautics:raw_nickel", "astronautics:raw_nickel_block"))
			assertTrue(by(AllRecipeTypes.CRUSHING, from).any { it.first == crushed && it.second >= 1.0 }) { "$from crushes to ${by(AllRecipeTypes.CRUSHING, from)}" }
		assertTrue(by(AllRecipeTypes.CRUSHING, "create:scorchia").map { it.first } == listOf("astronautics:crushed_raw_chromium", "astronautics:chromium_nugget")) { "scorchia crushes to ${by(AllRecipeTypes.CRUSHING, "create:scorchia")}" }
		assertTrue(by(AllRecipeTypes.SPLASHING, crushed) == listOf("astronautics:nickel_nugget" to 9.0)) { "washed: ${by(AllRecipeTypes.SPLASHING, crushed)}" }
		assertTrue(by(AllRecipeTypes.SPLASHING, "astronautics:crushed_raw_chromium") == listOf("astronautics:chromium_nugget" to 9.0)) { "chromium isn't washed" }
		assertTrue(by(AllRecipeTypes.PRESSING, "astronautics:inconel_ingot") == listOf("astronautics:inconel_sheet" to 1.0)) { "inconel isn't pressed" }
		assertTrue(by(AllRecipeTypes.ITEM_APPLICATION, "create:industrial_iron_block") == listOf("astronautics:inconel_casing" to 1.0)) { "no casing" }
		for (from in listOf("astronautics:nickel_ore", "astronautics:deepslate_nickel_ore", "astronautics:raw_nickel", crushed))
			assertTrue(smelted(from) == List(2) { "astronautics:nickel_ingot" }) { "$from smelts to ${smelted(from)}" }
		assertTrue(smelted("astronautics:crushed_raw_chromium") == List(2) { "astronautics:chromium_ingot" }) { "chromium isn't smelted" }
		assertTrue(recipes.filterIsInstance<BasinRecipe>().single { r -> r.rollableResults.any { it.stack.`is`(item("astronautics:doped_aresite")) } }.ingredients.let { all -> listOf("astronautics:aresite", "create:zinc_nugget").all { id -> all.any { it.test(ItemStack(item(id))) } } }) { "aresite isn't doped with zinc" }
		for (metal in listOf("inconel", "nickel", "chromium")) for (form in listOf("ingots", "nuggets", "storage_blocks"))
			assertTrue(BuiltInRegistries.ITEM.getTagOrEmpty(TagKey.create(Registries.ITEM, ResourceLocation.parse("c:$form/$metal"))).any()) { "c:$form/$metal is empty" }
		succeed()
	}

	/** Nickel's in every overworld biome's ground, and in Mars's, for how rich it is about as much of it as of Create's zinc; scorchia's chromium's. */
	@GameTest(template = SMALL, batch = "astronautics_metals", timeoutTicks = 6000)
	fun GameTestHelper.nickelIsInTheGround() {
		val server = level.server
		assertTrue(listOf(AstronauticsBlocks.NICKEL_ORE, AstronauticsBlocks.DEEPSLATE_NICKEL_ORE).all { Ores.ore(it.get()) == NICKEL }) { "nickel's ore isn't $NICKEL" }
		assertTrue(Ores.bears(BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:scorchia"))) == "c:ores/chromium") { "scorchia bears nothing" }
		val vein = server.registryAccess().registryOrThrow(Registries.PLACED_FEATURE).get(CreateAstronautics.id("nickel_ore"))!!
		val without = server.registryAccess().registryOrThrow(Registries.BIOME).getTagOrEmpty(BiomeTags.IS_OVERWORLD).filter { !it.value().generationSettings.hasFeature(vein) }
		assertTrue(without.isEmpty()) { "no nickel in $without" }
		val galaxy = GalaxyWorld.of(server)
		val planet = PlanetSurfaces.surface(server, galaxy.home.id, galaxy.system(galaxy.home).bodies.single { it.name == "Mars" })!!
		val found = HashMap<String, Int>()
		val at = BlockPos.MutableBlockPos()
		for (cx in 0..3) for (cz in 0..3) {
			val chunk = planet.getChunk(6410 + cx, -1310 + cz, ChunkStatus.FEATURES, true)!!
			for (x in 0..15) for (z in 0..15) for (y in planet.minBuildHeight until 128)
				Ores.ore(chunk.getBlockState(at.set(chunk.pos.minBlockX + x, y, chunk.pos.minBlockZ + z)).block)?.let { found.merge(it, 1, Int::plus) }
		}
		fun much(ore: String) = (found[ore] ?: 0) / Ores.richness(planet, ore)
		CreateAstronautics.LOGGER.info("Metals: ores in sixteen of Mars's chunks {}; for how rich it is, nickel {} and zinc {}", found, much(NICKEL), much(ZINC))
		assertTrue(much(NICKEL) > 200 && much(NICKEL) / much(ZINC) in 0.4..2.5) { "nickel ${much(NICKEL)}, zinc ${much(ZINC)}" }
		// (Aresite's rare, but there; on Earth there's none.)
		assertTrue(Ores.ore(AstronauticsBlocks.ARESITE_ORE.get()) == Body.ARESITE && Ores.ore(AstronauticsBlocks.DEEPSLATE_ARESITE_ORE.get()) == Body.ARESITE) { "aresite's ore isn't ${Body.ARESITE}" }
		assertTrue((found[Body.ARESITE] ?: 0) in 40 until (found[NICKEL] ?: 0) / 2) { "aresite in sixteen of Mars's chunks: ${found[Body.ARESITE]}" }
		assertTrue(Ores.richness(server.overworld(), Body.ARESITE) == 0.0 && Ores.richness(server.overworld(), NICKEL) == 1.0) { "aresite on Earth: ${Ores.richness(server.overworld(), Body.ARESITE)}" }
		// (And so a survey has it.)
		val (mars, earth) = galaxy.system(galaxy.home).bodies.let { all -> all.single { it.name == "Mars" } to all.single { it.overworld } }.toList().map { Ores.common(server, galaxy.home.id, it) }
		assertTrue(mars.any { it.id == Body.ARESITE } && earth.none { it.id == Body.ARESITE } && earth.any { it.id == NICKEL }) { "surveyed, Mars has ${mars.map { it.id }}, Earth ${earth.map { it.id }}" }
		succeed()
	}

	private companion object {
		const val NICKEL = "c:ores/nickel"
		const val ZINC = "c:ores/zinc"
	}
}
