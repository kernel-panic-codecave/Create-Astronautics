package net.kernelpanicsoft.astronautics.gametest

import com.simibubi.create.AllRecipeTypes
import com.simibubi.create.content.kinetics.crafter.MechanicalCraftingInput
import com.simibubi.create.content.kinetics.crafter.RecipeGridHandler
import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlModules
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.crafting.CraftingInput
import net.minecraft.world.item.crafting.CraftingRecipe
import net.minecraft.world.item.crafting.RecipeHolder
import net.minecraft.world.item.crafting.ShapedRecipe

/** The flight parts can be made: each one way, laid out as nothing else is, for the inconel it's meant to take. */
@Suppress("unused")
class FlightRecipesGameTest {
	private fun part(id: String): Item = BuiltInRegistries.ITEM.getOptional(CreateAstronautics.id(id)).orElseThrow { IllegalStateException("no item $id") }

	/** [laid], a row of [width] after another, as mechanical crafters hold it (their rows count up from the lowest). */
	private fun GameTestHelper.crafters(laid: List<ItemStack>, width: Int): RecipeGridHandler.GroupedItems {
		val cells = ListTag()
		laid.forEachIndexed { k, stack ->
			val cell = CompoundTag()
			cell.putInt("x", k % width)
			cell.putInt("y", -(k / width))
			cell.put("item", stack.saveOptional(level.registryAccess()))
			cells += cell
		}
		val items = RecipeGridHandler.GroupedItems.read(CompoundTag().apply { put("Grid", cells) }, level.registryAccess())
		items.calcStats()
		return items
	}

	@GameTest(template = SMALL, batch = "astronautics_flight_recipes", timeoutTicks = 200)
	fun GameTestHelper.flightPartsAreMade() {
		val registries = level.registryAccess()
		val recipes = level.server.recipeManager.recipes.filter { it.value() is CraftingRecipe }
		val alloy = setOf("inconel_ingot", "inconel_sheet", "inconel_casing").map(::part)
		val inconel = HashMap<Item, Int>()
		for ((id, takes) in INCONEL) {
			val item = part(id)
			val ways = recipes.filter { it.value().getResultItem(registries).`is`(item) }
			assertTrue(ways.size == 1) { "$id is made by ${ways.map { it.id() }}" }
			val recipe = ways.single().value() as CraftingRecipe
			val large = id.startsWith("large_")
			assertTrue((BuiltInRegistries.RECIPE_TYPE.getKey(recipe.type) == AllRecipeTypes.MECHANICAL_CRAFTING.id) == large) { "$id is made by ${recipe.type}" }
			val ingredients = recipe.ingredients
			assertTrue(ingredients.all { it.isEmpty || it.items.isNotEmpty() }) { "$id takes something there isn't" }

			val laid = ingredients.map { if (it.isEmpty) ItemStack.EMPTY else it.items[0].copyWithCount(1) }
			inconel[item] = laid.sumOf { stack -> if (alloy.any(stack::`is`)) 1 else inconel[stack.item] ?: 0 }
			assertTrue(inconel[item] == takes) { "$id takes ${inconel[item]} inconel" }

			val width = (recipe as? ShapedRecipe)?.width ?: laid.size
			val table = CraftingInput.of(width, laid.size / width, laid)
			val crafters = if (large) crafters(laid, width) else null
			val grid = crafters?.let(MechanicalCraftingInput::of) ?: table
			@Suppress("UNCHECKED_CAST")
			val made = recipes.filter { (it as RecipeHolder<CraftingRecipe>).value().matches(grid, level) }
			assertTrue(made == ways) { "$id's layout makes ${made.map { it.id() }}" }
			val out = crafters?.let { RecipeGridHandler.tryToApplyRecipe(level, it) } ?: recipe.assemble(grid, registries)
			assertTrue(out.`is`(item) && out.count == if (id == "rcs_jet") 2 else 1) { "$id's layout makes $out" }
		}
		val unmade = (ControlModules.items.map { it.get() } + AstronauticsBlocks.FLIGHT_PROGRAM.get()).filter { it !in inconel }
		assertTrue(unmade.isEmpty()) { "$unmade can't be made" }

		// (The recipe book has all of a crafting table's, once there's inconel.)
		val book = level.server.advancements.get(CreateAstronautics.id("recipes/flight_parts"))!!.value().rewards().recipes().toSet()
		assertTrue(book == INCONEL.keys.filter { !it.startsWith("large_") }.map(CreateAstronautics::id).toSet()) { "the book has $book" }
		succeed()
	}

	private companion object {
		/** Each part, small engines before the large ones made of them, and the inconel in what it's made of (RCS jets: in two). */
		val INCONEL = linkedMapOf(
			"atmospheric_thruster" to 5, "hydrogen_thruster" to 5, "ion_thruster" to 5, "rcs_jet" to 5, "gyroscope" to 5,
			"control_panel" to 2, "helm_seat" to 1, "module_yoke" to 3, "module_throttle" to 1, "module_switches" to 1, "module_cutoff" to 1,
			"module_gauge" to 1, "module_navball" to 1, "module_plan" to 2, "flight_computer" to 1, "flight_program" to 0, "survey_scanner" to 1, "gps_transmitter" to 1, "gravity_generator" to 6,
			"large_atmospheric_thruster" to 34, "large_hydrogen_thruster" to 34, "large_ion_thruster" to 34,
		)
	}
}
