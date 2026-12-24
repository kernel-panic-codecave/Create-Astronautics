package net.kernelpanicsoft.astronautics.data

import net.minecraft.core.Direction
import net.kernelpanicsoft.astronautics.content.flight.ThrusterBlock
import net.createmod.ponder.foundation.PonderIndex
import net.kernelpanicsoft.archie.data.ADataGenerator
import net.kernelpanicsoft.archie.data.ADatagenEventObject
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.data.AstronauticsLang.english
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass
import net.kernelpanicsoft.astronautics.world.AstronauticsDimensions
import net.kernelpanicsoft.astronautics.world.PlanetStyles
import net.kernelpanicsoft.astronautics.world.PlanetStyles.GlacialBiomes
import net.kernelpanicsoft.astronautics.world.PlanetStyles.GreenhouseBiomes
import net.kernelpanicsoft.astronautics.world.PlanetStyles.HotBiomes
import net.kernelpanicsoft.astronautics.world.PlanetStyles.MarginalBiomes
import net.kernelpanicsoft.astronautics.world.PlanetStyles.PlanetoidBiomes
import net.kernelpanicsoft.astronautics.world.Craters
import net.minecraft.world.level.levelgen.Noises
import net.kernelpanicsoft.astronautics.world.PlanetStyles.RustBiomes
import net.minecraft.core.RegistrySetBuilder
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.dimension.LevelStem
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.neoforged.neoforge.common.Tags
import net.neoforged.neoforge.common.data.DatapackBuiltinEntriesProvider

/**
 * Datagen (`./gradlew runDatagen`, Archie's), into src/main/generated: the language file, every entry from code (the
 * mod's own text, AstronauticsLang, and the Ponder scenes', as the scenes register them: AstronauticsPonderPlugin); the item
 * models; the datapack registries' entries (dimension types: AstronauticsDimensions); and the planet styles
 * (PlanetStyles, from PlanetStyleProvider's DSL).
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
			// Planet styles (PlanetStyles' data): class M's Earth-like (gaia) worlds as the overworld is, class Y's demon
			// (hell) ones as the nether is; class K's rust worlds, class H's hot ones, class L's marginal ones, class P's
			// glacial ones, class N's greenhouse ones and class D's planetoids over the overworld's ground; class O's ocean
			// worlds the overworld sunk under its sea.
			addProvider(isServer) { output, _ ->
				object : PlanetStyleProvider(output, CreateAstronautics.MOD, true) {
					override fun generate() {
						style("gaia") {
							forClasses(PlanetClass.M)
							weather(rain = 0.16, storms = 0.1, cloud = 0.55)
							generator(LevelStem.OVERWORLD)
						}
						style("hell") {
							forClasses(PlanetClass.Y)
							generator(LevelStem.NETHER)
						}
						style("rust") {
							forClasses(PlanetClass.K)
							weather(rain = 0.0, storms = 0.0, cloud = 0.08)
							generator(LevelStem.OVERWORLD)
							rule(RustBiomes.POLAR_CAP, Tags.Biomes.IS_ICY, Tags.Biomes.IS_SNOWY)
							rule(RustBiomes.SALT_FLATS, Tags.Biomes.IS_DEEP_OCEAN)
							rule(RustBiomes.SEABED, Tags.Biomes.IS_OCEAN, Tags.Biomes.IS_SWAMP)
							rule(RustBiomes.CHANNEL, Tags.Biomes.IS_RIVER)
							rule(RustBiomes.HIGHLANDS, Tags.Biomes.IS_MOUNTAIN, Tags.Biomes.IS_MOUNTAIN_PEAK, Tags.Biomes.IS_MOUNTAIN_SLOPE,
								Tags.Biomes.IS_HILL, Tags.Biomes.IS_WINDSWEPT, Tags.Biomes.IS_STONY_SHORES)
							rule(RustBiomes.DUNES, Tags.Biomes.IS_DESERT, Tags.Biomes.IS_BADLANDS, Tags.Biomes.IS_SANDY,
								Tags.Biomes.IS_SAVANNA, Tags.Biomes.IS_BEACH)
							default(RustBiomes.PLAINS)
							fluid(Blocks.AIR)
							layers(RustBiomes.POLAR_CAP, Blocks.SNOW_BLOCK, Blocks.PACKED_ICE)
							layers(RustBiomes.DUNES, Blocks.RED_SAND, Blocks.RED_SAND, Blocks.RED_SANDSTONE)
							layers(RustBiomes.SALT_FLATS, Blocks.CALCITE, AstronauticsBlocks.DRY_CLAY.get(), PlanetStyles.STRATA)
							layers(RustBiomes.SEABED, Blocks.RED_SAND, AstronauticsBlocks.DRY_CLAY.get(), PlanetStyles.STRATA)
							layers(RustBiomes.CHANNEL, Blocks.GRAVEL, Blocks.GRAVEL, Blocks.SAND)
							layers(RustBiomes.HIGHLANDS, Blocks.TERRACOTTA, Blocks.RED_TERRACOTTA)
							layers(RustBiomes.PLAINS, Blocks.RED_SAND, Blocks.RED_SAND, Blocks.GRAVEL)
						}
						style("hot") {
							forClasses(PlanetClass.H)
							weather(rain = 0.0, storms = 0.0, cloud = 0.05)
							generator(LevelStem.OVERWORLD)
							rule(HotBiomes.ICE, Tags.Biomes.IS_ICY, Tags.Biomes.IS_SNOWY)
							rule(HotBiomes.MOUNTAINS, Tags.Biomes.IS_MOUNTAIN, Tags.Biomes.IS_MOUNTAIN_PEAK, Tags.Biomes.IS_MOUNTAIN_SLOPE,
								Tags.Biomes.IS_HILL, Tags.Biomes.IS_WINDSWEPT, Tags.Biomes.IS_STONY_SHORES)
							rule(HotBiomes.MESA, Tags.Biomes.IS_BADLANDS)
							rule(HotBiomes.DUNES, Tags.Biomes.IS_DESERT, Tags.Biomes.IS_SANDY, Tags.Biomes.IS_SAVANNA, Tags.Biomes.IS_BEACH)
							rule(HotBiomes.OASIS, Tags.Biomes.IS_RIVER, Tags.Biomes.IS_SWAMP, Tags.Biomes.IS_OCEAN,
								Tags.Biomes.IS_JUNGLE, Tags.Biomes.IS_FOREST)
							default(HotBiomes.PLAINS)
							fluid(Blocks.WATER)
							layers(HotBiomes.ICE, Blocks.GRANITE, Blocks.STONE)
							layers(HotBiomes.MOUNTAINS, Blocks.TERRACOTTA, Blocks.RED_TERRACOTTA, Blocks.STONE)
							layers(HotBiomes.MESA, Blocks.RED_SAND, Blocks.RED_SAND, Blocks.RED_SANDSTONE)
							layers(HotBiomes.DUNES, Blocks.SAND, Blocks.SAND, Blocks.SANDSTONE)
							layers(HotBiomes.OASIS, Blocks.GRASS_BLOCK, Blocks.DIRT)
							layers(HotBiomes.PLAINS, Blocks.SAND, Blocks.SANDSTONE)
						}
						style("marginal") {
							forClasses(PlanetClass.L)
							weather(rain = 0.06, storms = 0.05, cloud = 0.35)
							generator(LevelStem.OVERWORLD)
							rule(MarginalBiomes.TUNDRA, Tags.Biomes.IS_ICY, Tags.Biomes.IS_SNOWY, Tags.Biomes.IS_COLD_OVERWORLD)
							rule(MarginalBiomes.SEA, Tags.Biomes.IS_OCEAN, Tags.Biomes.IS_DEEP_OCEAN)
							rule(MarginalBiomes.WETLAND, Tags.Biomes.IS_RIVER, Tags.Biomes.IS_SWAMP)
							rule(MarginalBiomes.SHORE, Tags.Biomes.IS_BEACH)
							rule(MarginalBiomes.HIGHLANDS, Tags.Biomes.IS_MOUNTAIN, Tags.Biomes.IS_MOUNTAIN_PEAK, Tags.Biomes.IS_MOUNTAIN_SLOPE,
								Tags.Biomes.IS_WINDSWEPT, Tags.Biomes.IS_STONY_SHORES)
							rule(MarginalBiomes.SCRUB, Tags.Biomes.IS_DESERT, Tags.Biomes.IS_BADLANDS, Tags.Biomes.IS_SANDY, Tags.Biomes.IS_SAVANNA)
							default(MarginalBiomes.STEPPE)
							fluid(Blocks.WATER)
							layers(MarginalBiomes.STEPPE, Blocks.GRASS_BLOCK, Blocks.DIRT)
							layers(MarginalBiomes.TUNDRA, Blocks.GRASS_BLOCK, Blocks.DIRT)
							layers(MarginalBiomes.SCRUB, Blocks.COARSE_DIRT, Blocks.DIRT)
							layers(MarginalBiomes.HIGHLANDS, Blocks.STONE, Blocks.STONE)
							layers(MarginalBiomes.SHORE, Blocks.GRAVEL, Blocks.GRAVEL)
							layers(MarginalBiomes.WETLAND, Blocks.MUD, Blocks.CLAY)
							layers(MarginalBiomes.SEA, Blocks.GRAVEL, Blocks.GRAVEL)
						}
						style("glacial") {
							forClasses(PlanetClass.P)
							weather(rain = 0.15, storms = 0.0, cloud = 0.5)
							generator(LevelStem.OVERWORLD)
							rule(GlacialBiomes.SHELF, Tags.Biomes.IS_OCEAN, Tags.Biomes.IS_DEEP_OCEAN, Tags.Biomes.IS_BEACH)
							rule(GlacialBiomes.RIVER, Tags.Biomes.IS_RIVER, Tags.Biomes.IS_SWAMP)
							rule(GlacialBiomes.PEAKS, Tags.Biomes.IS_MOUNTAIN, Tags.Biomes.IS_MOUNTAIN_PEAK, Tags.Biomes.IS_MOUNTAIN_SLOPE,
								Tags.Biomes.IS_HILL, Tags.Biomes.IS_WINDSWEPT, Tags.Biomes.IS_STONY_SHORES)
							rule(GlacialBiomes.SPIKES, Tags.Biomes.IS_PLAINS, Tags.Biomes.IS_DESERT)
							default(GlacialBiomes.ICE_SHEET)
							fluid(Blocks.WATER)
							layers(GlacialBiomes.ICE_SHEET, Blocks.SNOW_BLOCK, Blocks.PACKED_ICE, Blocks.PACKED_ICE)
							layers(GlacialBiomes.SHELF, Blocks.GRAVEL, Blocks.GRAVEL)
							layers(GlacialBiomes.PEAKS, Blocks.PACKED_ICE, Blocks.PACKED_ICE, Blocks.BLUE_ICE)
							layers(GlacialBiomes.SPIKES, Blocks.SNOW_BLOCK, Blocks.PACKED_ICE)
							layers(GlacialBiomes.RIVER, Blocks.GRAVEL, Blocks.GRAVEL)
						}
						style("ocean") {
							forClasses(PlanetClass.O)
							weather(rain = 0.25, storms = 0.15, cloud = 0.7)
							generator(LevelStem.OVERWORLD)
							// (The overworld as it is, its continents sunk nearly all under the sea, and warmer: reefs and islands.)
							shift(Noises.CONTINENTALNESS, -0.45)
							shift(Noises.TEMPERATURE, 0.35)
						}
						style("planetoid") {
							forClasses(PlanetClass.D)
							generator(LevelStem.OVERWORLD)
							shift(Noises.CONTINENTALNESS, 0.3)
							// (Big ones 144 blocks across, their cells 192 apart; a third and a ninth as big, nine and 81 times as many.)
							craters(Craters(spacing = 192, radius = 72.0))
							rule(PlanetoidBiomes.ICE, Tags.Biomes.IS_ICY, Tags.Biomes.IS_SNOWY)
							rule(PlanetoidBiomes.MARIA, Tags.Biomes.IS_OCEAN, Tags.Biomes.IS_DEEP_OCEAN, Tags.Biomes.IS_RIVER,
								Tags.Biomes.IS_SWAMP, Tags.Biomes.IS_BEACH)
							rule(PlanetoidBiomes.MOUNTAINS, Tags.Biomes.IS_MOUNTAIN, Tags.Biomes.IS_MOUNTAIN_PEAK, Tags.Biomes.IS_MOUNTAIN_SLOPE,
								Tags.Biomes.IS_HILL, Tags.Biomes.IS_WINDSWEPT, Tags.Biomes.IS_STONY_SHORES)
							default(PlanetoidBiomes.HIGHLANDS)
							fluid(Blocks.AIR)
							layers(PlanetoidBiomes.HIGHLANDS, Blocks.CALCITE, Blocks.DIORITE)
							layers(PlanetoidBiomes.MARIA, Blocks.SMOOTH_BASALT, Blocks.BASALT)
							layers(PlanetoidBiomes.MOUNTAINS, Blocks.ANDESITE, Blocks.STONE)
							layers(PlanetoidBiomes.ICE, Blocks.PACKED_ICE, Blocks.PACKED_ICE)
						}
						style("greenhouse") {
							forClasses(PlanetClass.N)
							weather(rain = 0.0, storms = 0.0, cloud = 1.0)
							generator(LevelStem.OVERWORLD)
							rule(GreenhouseBiomes.LOWLANDS, Tags.Biomes.IS_OCEAN, Tags.Biomes.IS_DEEP_OCEAN, Tags.Biomes.IS_RIVER,
								Tags.Biomes.IS_SWAMP, Tags.Biomes.IS_BEACH)
							rule(GreenhouseBiomes.TESSERAE, Tags.Biomes.IS_MOUNTAIN, Tags.Biomes.IS_MOUNTAIN_PEAK, Tags.Biomes.IS_MOUNTAIN_SLOPE,
								Tags.Biomes.IS_HILL, Tags.Biomes.IS_WINDSWEPT, Tags.Biomes.IS_STONY_SHORES, Tags.Biomes.IS_ICY, Tags.Biomes.IS_SNOWY)
							rule(GreenhouseBiomes.DUNES, Tags.Biomes.IS_DESERT, Tags.Biomes.IS_BADLANDS, Tags.Biomes.IS_SANDY, Tags.Biomes.IS_SAVANNA)
							default(GreenhouseBiomes.PLAINS)
							fluid(Blocks.AIR)
							layers(GreenhouseBiomes.PLAINS, Blocks.SMOOTH_BASALT, Blocks.BASALT)
							layers(GreenhouseBiomes.TESSERAE, Blocks.TUFF, Blocks.TUFF)
							layers(GreenhouseBiomes.LOWLANDS, Blocks.BLACKSTONE, Blocks.BASALT)
							layers(GreenhouseBiomes.DUNES, Blocks.YELLOW_TERRACOTTA, Blocks.TERRACOTTA)
						}
					}
				}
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
