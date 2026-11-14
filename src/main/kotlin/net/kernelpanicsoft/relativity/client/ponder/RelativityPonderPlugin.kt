package net.kernelpanicsoft.relativity.client.ponder

import net.createmod.ponder.api.registration.PonderPlugin
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper
import net.createmod.ponder.api.registration.PonderTagRegistrationHelper
import net.kernelpanicsoft.relativity.CreateRelativity
import net.kernelpanicsoft.relativity.content.RelativityBlocks
import net.minecraft.resources.ResourceLocation

/**
 * The mod's Ponder scenes: black holes, in the Ponder index under their own tag (an index-only entry, its item
 * RelativityBlocks.BLACK_HOLE_ITEM). Registered on the client (RelativityClient) and in datagen (RelativityDatagen),
 * where the scenes' text is written into the language file.
 */
object RelativityPonderPlugin : PonderPlugin {
	/** The Ponder index's black hole tag. */
	val BLACK_HOLES: ResourceLocation = CreateRelativity.id("black_holes")

	/** The scenes' world: a plain base plate (assets/create_relativity/ponder/black_hole/plate.nbt). */
	private const val PLATE = "black_hole/plate"

	override fun getModId(): String = CreateRelativity.MOD_ID

	override fun registerScenes(helper: PonderSceneRegistrationHelper<ResourceLocation>) {
		helper.forComponents(RelativityBlocks.BLACK_HOLE_ITEM.id)
			.addStoryBoard(PLATE, BlackHoleScenes::gravity, BLACK_HOLES)
			.addStoryBoard(PLATE, BlackHoleScenes::feeding, BLACK_HOLES)
			.addStoryBoard(PLATE, BlackHoleScenes::spin, BLACK_HOLES)
			.addStoryBoard(PLATE, BlackHoleScenes::timeAndTides, BLACK_HOLES)
	}

	override fun registerTags(helper: PonderTagRegistrationHelper<ResourceLocation>) {
		helper.registerTag(BLACK_HOLES)
			.addToIndex()
			.item(RelativityBlocks.BLACK_HOLE_ITEM.get())
			.title("Black Holes")
			.description("Where spacetime curves so far that nothing comes back out")
			.register()
		helper.addToTag(BLACK_HOLES).add(RelativityBlocks.BLACK_HOLE_ITEM.id)
	}
}
