package net.kernelpanicsoft.astronautics.data

import net.minecraft.core.Direction
import net.kernelpanicsoft.astronautics.content.flight.ThrusterBlock
import net.createmod.ponder.foundation.PonderIndex
import net.kernelpanicsoft.archie.data.ADataGenerator
import net.kernelpanicsoft.archie.data.ADatagenEventObject
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.data.AstronauticsLang.english
import net.kernelpanicsoft.astronautics.world.AstronauticsDimensions
import net.minecraft.core.RegistrySetBuilder
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.world.level.block.Block
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.neoforged.neoforge.common.data.DatapackBuiltinEntriesProvider

/**
 * Datagen (`./gradlew runDatagen`, Archie's), into src/main/generated: the language file, every entry from code (the
 * mod's own text, AstronauticsLang, and the Ponder scenes', as the scenes register them: AstronauticsPonderPlugin); the item
 * models; the datapack registries' entries (dimension types: AstronauticsDimensions).
 */
internal object AstronauticsDatagen : ADatagenEventObject(CreateAstronautics.MOD) {
	override fun ADataGenerator.handler() {
		common {
			addProvider(isServer) { output, registries ->
				DatapackBuiltinEntriesProvider(
					output, registries,
					RegistrySetBuilder()
						.add(Registries.DIMENSION_TYPE, AstronauticsDimensions::bootstrap),
					setOf(CreateAstronautics.MOD_ID),
				)
			}
		}
		client {
			// Thrusters' Flare effects, from their Blockbench models.
			addProvider(isClient) { output, _ -> FlareThrusterAssets(output) }
			// Flight parts: placeholder models (vanilla textures) until their Flare effects; a thruster's nozzle is its
			// model's top, turned to its facing.
			blockStates {
				// (Model frame: facing up, the nozzle on top; a box over the footprint: 1 x 2 x 1 small, 3 x 3 x 3 large.)
				fun thruster(block: Block, side: String, nozzle: String) {
					val name = BuiltInRegistries.BLOCK.getKey(block).path
					val (from, to) = (block as ThrusterBlock).kind.footprint.modelBox()
					fun box(model: String, from: FloatArray, to: FloatArray) = blockModels().getBuilder(model).parent(blockModels().getExistingFile(mcLoc("block/block")))
						.texture("side", mcLoc(side)).texture("nozzle", mcLoc(nozzle)).texture("back", mcLoc("block/smooth_stone")).texture("particle", mcLoc(side))
						.element().from(from[0], from[1], from[2]).to(to[0], to[1], to[2])
						.allFaces { dir, face -> face.uvs(0f, 0f, 16f, 16f).texture(if (dir == Direction.UP) "#nozzle" else if (dir == Direction.DOWN) "#back" else "#side") }.end()
					directionalBlock(block, box(name, from, to))
					// (In inventories: the same box scaled into one block and centred, so the usual block display fits it.)
					val scale = 16f / (0..2).maxOf { to[it] - from[it] }
					val itemFrom = FloatArray(3) { 8f - (to[it] - from[it]) * scale / 2 }
					val itemTo = FloatArray(3) { 8f + (to[it] - from[it]) * scale / 2 }
					simpleBlockItem(block, box("${name}_inventory", itemFrom, itemTo))
				}
				thruster(AstronauticsBlocks.ION_THRUSTER.get(), "block/iron_block", "block/sea_lantern")
				thruster(AstronauticsBlocks.HYDROGEN_THRUSTER.get(), "block/iron_block", "block/blast_furnace_front_on")
				thruster(AstronauticsBlocks.ATMOSPHERIC_THRUSTER.get(), "block/iron_block", "block/iron_trapdoor")
				thruster(AstronauticsBlocks.LARGE_ION_THRUSTER.get(), "block/iron_block", "block/sea_lantern")
				thruster(AstronauticsBlocks.LARGE_HYDROGEN_THRUSTER.get(), "block/iron_block", "block/blast_furnace_front_on")
				thruster(AstronauticsBlocks.LARGE_ATMOSPHERIC_THRUSTER.get(), "block/iron_block", "block/iron_trapdoor")
				thruster(AstronauticsBlocks.RCS_JET.get(), "block/cut_copper", "block/observer_front")
				val bounding = blockModels().getBuilder("bounding").texture("particle", mcLoc("block/iron_block"))
				simpleBlock(AstronauticsBlocks.BOUNDING.get(), bounding)
				val gyroscope = blockModels().cubeBottomTop("gyroscope", mcLoc("block/gold_block"), mcLoc("block/lodestone_side"), mcLoc("block/lodestone_top"))
				simpleBlock(AstronauticsBlocks.GYROSCOPE.get(), gyroscope)
				simpleBlockItem(AstronauticsBlocks.GYROSCOPE.get(), gyroscope)
				val cockpit = blockModels().slab("cockpit", mcLoc("block/polished_blackstone"), mcLoc("block/smooth_stone"), mcLoc("block/polished_blackstone"))
				horizontalBlock(AstronauticsBlocks.CONTROL_SEAT.get(), cockpit)
				simpleBlockItem(AstronauticsBlocks.CONTROL_SEAT.get(), cockpit)
				horizontalBlock(AstronauticsBlocks.COCKPIT.get(), cockpit)
				simpleBlockItem(AstronauticsBlocks.COCKPIT.get(), cockpit)
			}
			itemModels {
				// (The Ponder index's black hole: a flat item.)
				withExistingParent("black_hole", "item/generated").texture("layer0", modLoc("item/black_hole"))
			}
			languages {
				english()
				// (The Ponder text: every scene compiled once, its lines registered under their keys. The plugin's added on
				// the client (AstronauticsClient), which datagen runs as.)
				PonderIndex.getLangAccess().provideLang(CreateAstronautics.MOD_ID) { key, value -> add(key, value) }
			}
		}
	}
}
