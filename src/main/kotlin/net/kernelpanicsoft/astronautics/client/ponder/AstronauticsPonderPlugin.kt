package net.kernelpanicsoft.astronautics.client.ponder

import net.createmod.ponder.api.registration.PonderPlugin
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper
import net.createmod.ponder.api.registration.PonderTagRegistrationHelper
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.minecraft.resources.ResourceLocation

/**
 * The mod's Ponder scenes: black holes, in the Ponder index under their own tag (an index-only entry, its item
 * AstronauticsBlocks.BLACK_HOLE_ITEM). Registered on the client (AstronauticsClient) and in datagen (AstronauticsDatagen),
 * where the scenes' text is written into the language file.
 */
object AstronauticsPonderPlugin : PonderPlugin {
	/** The Ponder index's black hole tag. */
	val BLACK_HOLES: ResourceLocation = CreateAstronautics.id("black_holes")

	/** The scenes' world: a plain base plate (assets/create_astronautics/ponder/black_hole/plate.nbt). */
	private const val PLATE = "black_hole/plate"

	override fun getModId(): String = CreateAstronautics.MOD_ID

	override fun registerScenes(helper: PonderSceneRegistrationHelper<ResourceLocation>) {
		helper.forComponents(AstronauticsBlocks.BLACK_HOLE_ITEM.id)
			.addStoryBoard(PLATE, BlackHoleScenes::gravity, BLACK_HOLES)
			.addStoryBoard(PLATE, BlackHoleScenes::feeding, BLACK_HOLES)
			.addStoryBoard(PLATE, BlackHoleScenes::spin, BLACK_HOLES)
			.addStoryBoard(PLATE, BlackHoleScenes::timeAndTides, BLACK_HOLES)
	}

	override fun registerTags(helper: PonderTagRegistrationHelper<ResourceLocation>) {
		helper.registerTag(BLACK_HOLES)
			.addToIndex()
			.item(AstronauticsBlocks.BLACK_HOLE_ITEM.get())
			.title("Black Holes")
			.description("Where spacetime curves so far that nothing comes back out")
			.register()
		helper.addToTag(BLACK_HOLES).add(AstronauticsBlocks.BLACK_HOLE_ITEM.id)
	}
}
