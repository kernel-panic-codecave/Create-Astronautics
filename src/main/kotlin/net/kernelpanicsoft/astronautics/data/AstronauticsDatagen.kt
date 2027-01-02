package net.kernelpanicsoft.astronautics.data

import net.minecraft.core.Direction
import com.simibubi.create.content.decoration.palettes.AllPaletteStoneTypes
import net.kernelpanicsoft.astronautics.content.flight.ThrusterBlock
import net.createmod.ponder.foundation.PonderIndex
import net.kernelpanicsoft.archie.data.ADataGenerator
import net.kernelpanicsoft.archie.data.ADatagenEventObject
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.data.AstronauticsLang.english
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass
import net.kernelpanicsoft.astronautics.world.AstronauticsDimensions
import net.kernelpanicsoft.astronautics.world.PlanetLand
import net.kernelpanicsoft.astronautics.world.PlanetStyles
import net.kernelpanicsoft.astronautics.world.PlanetStyles.GlacialBiomes
import net.kernelpanicsoft.astronautics.world.PlanetStyles.GreenhouseBiomes
import net.kernelpanicsoft.astronautics.world.PlanetStyles.HotBiomes
import net.kernelpanicsoft.astronautics.world.PlanetStyles.MarginalBiomes
import net.kernelpanicsoft.astronautics.world.PlanetStyles.MoltenBiomes
import net.kernelpanicsoft.astronautics.world.PlanetStyles.PlanetoidBiomes
import net.kernelpanicsoft.astronautics.world.Craters
import net.minecraft.world.level.levelgen.Noises
import net.kernelpanicsoft.astronautics.world.PlanetStyles.RustBiomes
import net.minecraft.core.RegistrySetBuilder
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlModules
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputerBlock
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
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
						.add(Registries.DIMENSION_TYPE, AstronauticsDimensions::bootstrap)
						.add(Registries.NOISE_SETTINGS, PlanetLand::settings)
						.add(Registries.WORLD_PRESET, PlanetLand::preset),
					setOf(CreateAstronautics.MOD_ID),
				)
			}
			// The planet classes (PlanetClassFiles' data).
			addProvider(isServer) { output, _ -> PlanetClassProvider(output, CreateAstronautics.MOD, true) }
			// Gas and ice giants' styles (GiantStyleFiles' data).
			addProvider(isServer) { output, _ -> GiantStyleProvider(output, CreateAstronautics.MOD, true) }
			// Planet styles (PlanetStyles' data): class M's (gaia) worlds as the overworld is, class Y's demon
			// (hell) ones as the nether is; class K's rust worlds, class H's hot ones, class L's marginal ones, class P's
			// glacial ones, class N's greenhouse ones and class D's planetoids over the overworld's ground; class O's ocean
			// worlds the overworld sunk under its sea.
			addProvider(isServer) { output, _ ->
				object : PlanetStyleProvider(output, CreateAstronautics.MOD, true) {
					override fun generate() {
						// (Create's stones, as freely as the game's own.)
						val scoria = AllPaletteStoneTypes.SCORIA.baseBlock.get()
						val scorchia = AllPaletteStoneTypes.SCORCHIA.baseBlock.get()
						val crimsite = AllPaletteStoneTypes.CRIMSITE.baseBlock.get()
						val regolith = AstronauticsBlocks.REGOLITH.get()
						val darkRegolith = AstronauticsBlocks.DARK_REGOLITH.get()
						val paleRegolith = AstronauticsBlocks.PALE_REGOLITH.get()
						val redRegolith = AstronauticsBlocks.RED_REGOLITH.get()
						val ochrum = AllPaletteStoneTypes.OCHRUM.baseBlock.get()
						style("gaia") {
							forClasses(PlanetClass.M)
							colour(0x2C5C90)
							weather(rain = 0.16, storms = 0.1, cloud = 0.55)
							caps(72.0)
							generator(LevelStem.OVERWORLD)
						}
						style("hell") {
							forClasses(PlanetClass.Y)
							colour(0x7A2616)
							generator(LevelStem.NETHER)
						}
						style("rust") {
							forClasses(PlanetClass.K)
							// (No plates to fold them: laid down by its old water and wind, on its lava.)
							strata("rust", seams = true, base = true, thick = 1.5, tilt = 0.15, fold = 0.1, clear = true)
							colour(0xB4724B)
							// (Iron's dust: rusty, and coarse.)
							air(haze = 6.0, colour = 0xFFAD61, dust = 1.0)
							weather(rain = 0.0, storms = 0.0, cloud = 0.08)
							generator(LevelStem.OVERWORLD)
							caps(76.0, RustBiomes.POLAR_CAP, only = true)
							// (Dry for ages: worn plains, some highlands and a few of its old rivers' canyons left.)
							relief(0.4)
							// (Salt where the last of its water dried: only in what little would be swamp.)
							rule(RustBiomes.SALT_FLATS, Tags.Biomes.IS_SWAMP)
							rule(RustBiomes.SEABED, Tags.Biomes.IS_OCEAN, Tags.Biomes.IS_DEEP_OCEAN)
							rule(RustBiomes.CHANNEL, Tags.Biomes.IS_RIVER)
							rule(RustBiomes.HIGHLANDS, Tags.Biomes.IS_MOUNTAIN, Tags.Biomes.IS_MOUNTAIN_PEAK, Tags.Biomes.IS_MOUNTAIN_SLOPE,
								Tags.Biomes.IS_HILL, Tags.Biomes.IS_WINDSWEPT, Tags.Biomes.IS_STONY_SHORES)
							rule(RustBiomes.DUNES, Tags.Biomes.IS_DESERT, Tags.Biomes.IS_BADLANDS, Tags.Biomes.IS_SANDY,
								Tags.Biomes.IS_SAVANNA, Tags.Biomes.IS_BEACH)
							default(RustBiomes.PLAINS)
							fluid(Blocks.AIR)
							layers(RustBiomes.POLAR_CAP, mix(Blocks.RED_SAND to 0.12, Blocks.PACKED_ICE to 0.13, Blocks.SNOW_BLOCK to 0.75), Blocks.PACKED_ICE)
							layers(RustBiomes.DUNES, mix(Blocks.RED_SAND to 0.85, Blocks.ORANGE_TERRACOTTA to 0.15), Blocks.RED_SAND, Blocks.RED_SANDSTONE)
							layers(RustBiomes.SALT_FLATS, mix(AstronauticsBlocks.DRY_CLAY.get() to 0.2, Blocks.CALCITE to 0.8), AstronauticsBlocks.DRY_CLAY.get(), PlanetStyles.STRATA)
							layers(RustBiomes.SEABED, mix(Blocks.BROWN_TERRACOTTA to 0.02, Blocks.TERRACOTTA to 0.3, redRegolith to 0.48, Blocks.RED_SAND to 0.2), AstronauticsBlocks.DRY_CLAY.get(), PlanetStyles.STRATA)
							layers(RustBiomes.CHANNEL, mix(Blocks.COARSE_DIRT to 0.08, Blocks.TERRACOTTA to 0.22, redRegolith to 0.4, Blocks.RED_SAND to 0.3), Blocks.GRAVEL, Blocks.RED_SANDSTONE)
							layers(RustBiomes.HIGHLANDS, mix(crimsite to 0.25, Blocks.TERRACOTTA to 0.2, Blocks.GRANITE to 0.2, Blocks.RED_SANDSTONE to 0.35), Blocks.RED_SANDSTONE, Blocks.GRANITE)
							layers(RustBiomes.PLAINS, mix(Blocks.BROWN_TERRACOTTA to 0.02, Blocks.TERRACOTTA to 0.1, redRegolith to 0.56, Blocks.RED_SAND to 0.32), redRegolith, Blocks.RED_SANDSTONE)
						}
						style("hot") {
							forClasses(PlanetClass.H)
							strata("hot", seams = true, thick = 2.0, fold = 0.15, clear = true)
							colour(0xC09860)
							// (Iron's dust: rusty, and coarse.)
							air(haze = 6.0, colour = 0xFFAD61, dust = 1.0)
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
							layers(HotBiomes.ICE, mix(Blocks.BROWN_TERRACOTTA to 0.4, Blocks.GRANITE to 0.6), Blocks.STONE)
							layers(HotBiomes.MOUNTAINS, mix(Blocks.BASALT to 0.2, scoria to 0.3, Blocks.BROWN_TERRACOTTA to 0.3, Blocks.TERRACOTTA to 0.2), Blocks.TERRACOTTA, Blocks.STONE)
							layers(HotBiomes.MESA, mix(Blocks.ORANGE_TERRACOTTA to 0.3, Blocks.RED_SAND to 0.7), PlanetStyles.STRATA, PlanetStyles.STRATA)
							layers(HotBiomes.DUNES, Blocks.SAND, Blocks.SAND, Blocks.SANDSTONE)
							layers(HotBiomes.OASIS, mix(Blocks.GRASS_BLOCK to 0.75, Blocks.SAND to 0.17, Blocks.CALCITE to 0.08), Blocks.DIRT)
							layers(HotBiomes.PLAINS, mix(Blocks.GRAVEL to 0.15, Blocks.SMOOTH_SANDSTONE to 0.2, Blocks.SAND to 0.65), Blocks.SANDSTONE)
						}
						style("marginal") {
							forClasses(PlanetClass.L)
							// (Old ranges, long worn.)
							strata("marginal", seams = true, thick = 1.2, tilt = 0.8, fold = 0.5)
							colour(0x7C7A42)
							weather(rain = 0.06, storms = 0.05, cloud = 0.35)
							caps(68.0, MarginalBiomes.ICE_CAP)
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
							layers(MarginalBiomes.STEPPE, mix(Blocks.ROOTED_DIRT to 0.08, Blocks.COARSE_DIRT to 0.2, Blocks.GRASS_BLOCK to 0.65, Blocks.GRAVEL to 0.07), Blocks.DIRT)
							layers(MarginalBiomes.TUNDRA, mix(Blocks.COARSE_DIRT to 0.2, Blocks.GRASS_BLOCK to 0.6, Blocks.GRAVEL to 0.2), Blocks.DIRT)
							layers(MarginalBiomes.SCRUB, mix(Blocks.ROOTED_DIRT to 0.15, Blocks.COARSE_DIRT to 0.6, Blocks.GRAVEL to 0.25), Blocks.DIRT)
							layers(MarginalBiomes.HIGHLANDS, mix(Blocks.TUFF to 0.25, Blocks.STONE to 0.45, Blocks.ANDESITE to 0.3), Blocks.STONE)
							layers(MarginalBiomes.SHORE, mix(Blocks.PACKED_MUD to 0.2, Blocks.GRAVEL to 0.8), Blocks.GRAVEL)
							layers(MarginalBiomes.WETLAND, mix(Blocks.MUD to 0.12, Blocks.COARSE_DIRT to 0.28, Blocks.GRASS_BLOCK to 0.3, Blocks.PACKED_MUD to 0.3), Blocks.CLAY)
							layers(MarginalBiomes.ICE_CAP, mix(Blocks.PACKED_ICE to 0.1, Blocks.SNOW_BLOCK to 0.9), Blocks.PACKED_ICE)
							layers(MarginalBiomes.SEA, Blocks.GRAVEL, Blocks.GRAVEL)
						}
						style("glacial") {
							forClasses(PlanetClass.P)
							// (Old, hard rock, what lay on it scraped off by its ice.)
							strata("glacial", thick = 1.5, tilt = 0.8, fold = 0.6)
							colour(0xD3E3F0)
							weather(rain = 0.15, storms = 0.0, cloud = 0.5)
							generator(LevelStem.OVERWORLD)
							rule(GlacialBiomes.SHELF, Tags.Biomes.IS_OCEAN, Tags.Biomes.IS_DEEP_OCEAN, Tags.Biomes.IS_BEACH)
							rule(GlacialBiomes.RIVER, Tags.Biomes.IS_RIVER, Tags.Biomes.IS_SWAMP)
							rule(GlacialBiomes.PEAKS, Tags.Biomes.IS_MOUNTAIN, Tags.Biomes.IS_MOUNTAIN_PEAK, Tags.Biomes.IS_MOUNTAIN_SLOPE,
								Tags.Biomes.IS_HILL, Tags.Biomes.IS_WINDSWEPT, Tags.Biomes.IS_STONY_SHORES)
							rule(GlacialBiomes.SPIKES, Tags.Biomes.IS_PLAINS, Tags.Biomes.IS_DESERT)
							default(GlacialBiomes.ICE_SHEET)
							fluid(Blocks.WATER)
							layers(GlacialBiomes.ICE_SHEET, mix(Blocks.BLUE_ICE to 0.03, Blocks.PACKED_ICE to 0.12, Blocks.SNOW_BLOCK to 0.85), Blocks.PACKED_ICE, Blocks.PACKED_ICE)
							layers(GlacialBiomes.SHELF, Blocks.GRAVEL, Blocks.GRAVEL)
							layers(GlacialBiomes.PEAKS, mix(Blocks.DEEPSLATE to 0.15, Blocks.STONE to 0.2, Blocks.PACKED_ICE to 0.3, Blocks.SNOW_BLOCK to 0.35), Blocks.PACKED_ICE, Blocks.STONE)
							layers(GlacialBiomes.SPIKES, mix(Blocks.PACKED_ICE to 0.2, Blocks.SNOW_BLOCK to 0.8), Blocks.PACKED_ICE)
							layers(GlacialBiomes.RIVER, Blocks.GRAVEL, Blocks.GRAVEL)
						}
						style("ocean") {
							forClasses(PlanetClass.O)
							// (Limestone, of all that lived in its seas, over their basalt floors.)
							strata("ocean", base = true, tilt = 0.5, fold = 0.4)
							colour(0x2C5C90)
							weather(rain = 0.25, storms = 0.15, cloud = 0.7)
							generator(LevelStem.OVERWORLD)
							// (The overworld as it is, its continents sunk nearly all under the sea, and warmer: reefs and islands.)
							shift(Noises.CONTINENTALNESS, -0.45)
							shift(Noises.TEMPERATURE, 0.35)
						}
						style("planetoid") {
							forClasses(PlanetClass.D)
							// (Broken up by all that's fallen on it, over old lava.)
							strata("planetoid", base = true, tilt = 0.1, fold = 0.0, broken = 1.0)
							generator(LevelStem.OVERWORLD)
							shift(Noises.CONTINENTALNESS, 0.3)
							// (No rain or rivers cut it: rolling ground, its craters what there is of it.)
							relief(0.2)
							// (Nor has water opened its caves to the sky.)
							shift(Noises.CAVE_ENTRANCE, 1.0)
							craters(Craters(), PlanetoidBiomes.MARIA, mix(Blocks.ANDESITE to 0.1, paleRegolith to 0.75, Blocks.DIORITE to 0.15), paleRegolith)
							rule(PlanetoidBiomes.MOUNTAINS, Tags.Biomes.IS_MOUNTAIN, Tags.Biomes.IS_MOUNTAIN_PEAK, Tags.Biomes.IS_MOUNTAIN_SLOPE,
								Tags.Biomes.IS_HILL, Tags.Biomes.IS_WINDSWEPT, Tags.Biomes.IS_STONY_SHORES)
							// (No air to bring frost anywhere: only what's lain in its poles' craters, out of the sunlight.)
							caps(86.0, PlanetoidBiomes.ICE, only = true)
							default(PlanetoidBiomes.HIGHLANDS)
							fluid(Blocks.AIR)
							layers(PlanetoidBiomes.HIGHLANDS, mix(darkRegolith to 0.04, Blocks.STONE to 0.1, Blocks.GRAVEL to 0.1, Blocks.ANDESITE to 0.08, regolith to 0.58, paleRegolith to 0.1), regolith, mix(Blocks.STONE to 0.5, Blocks.ANDESITE to 0.5))
							layers(PlanetoidBiomes.MARIA, mix(Blocks.SMOOTH_BASALT to 0.15, darkRegolith to 0.7, Blocks.TUFF to 0.08, regolith to 0.07), darkRegolith, Blocks.BASALT)
							layers(PlanetoidBiomes.MOUNTAINS, mix(Blocks.STONE to 0.35, Blocks.ANDESITE to 0.25, regolith to 0.3, paleRegolith to 0.1), Blocks.STONE)
							layers(PlanetoidBiomes.ICE, mix(Blocks.STONE to 0.1, regolith to 0.65, Blocks.PACKED_ICE to 0.07, Blocks.SNOW_BLOCK to 0.18), mix(regolith to 0.6, Blocks.PACKED_ICE to 0.4))
						}
						style("molten") {
							forClasses(PlanetClass.E)
							strata("greenhouse", thick = 1.5, tilt = 0.1, fold = 0.0, crumple = 1.5)
							colour(0x9A3A12)
							generator(LevelStem.OVERWORLD)
							// (Lava over half of it, and nothing high left standing.)
							shift(Noises.CONTINENTALNESS, 0.02)
							relief(0.35)
							rule(MoltenBiomes.SEA, Tags.Biomes.IS_OCEAN, Tags.Biomes.IS_DEEP_OCEAN, Tags.Biomes.IS_RIVER, Tags.Biomes.IS_BEACH)
							rule(MoltenBiomes.SLAG, Tags.Biomes.IS_MOUNTAIN, Tags.Biomes.IS_MOUNTAIN_PEAK, Tags.Biomes.IS_MOUNTAIN_SLOPE,
								Tags.Biomes.IS_HILL, Tags.Biomes.IS_WINDSWEPT, Tags.Biomes.IS_STONY_SHORES)
							default(MoltenBiomes.CRUST)
							fluid(Blocks.LAVA)
							layers(MoltenBiomes.CRUST, mix(Blocks.MAGMA_BLOCK to 0.12, Blocks.BLACKSTONE to 0.33, Blocks.BASALT to 0.25, Blocks.SMOOTH_BASALT to 0.3), Blocks.BLACKSTONE, Blocks.BASALT)
							layers(MoltenBiomes.SEA, mix(Blocks.MAGMA_BLOCK to 0.35, Blocks.BLACKSTONE to 0.65), Blocks.MAGMA_BLOCK, Blocks.BASALT)
							layers(MoltenBiomes.SLAG, mix(Blocks.MAGMA_BLOCK to 0.04, Blocks.BLACKSTONE to 0.4, Blocks.TUFF to 0.2, Blocks.BASALT to 0.36), Blocks.BASALT)
						}
						style("greenhouse") {
							forClasses(PlanetClass.N)
							// (Flow on flow of lava, crumpled where its crust was pushed together.)
							strata("greenhouse", thick = 1.3, tilt = 0.2, fold = 0.05, crumple = 1.5)
							colour(0xD8C588)
							weather(rain = 0.0, storms = 0.0, cloud = 1.0)
							generator(LevelStem.OVERWORLD)
							rule(GreenhouseBiomes.LOWLANDS, Tags.Biomes.IS_OCEAN, Tags.Biomes.IS_DEEP_OCEAN, Tags.Biomes.IS_RIVER,
								Tags.Biomes.IS_SWAMP, Tags.Biomes.IS_BEACH)
							rule(GreenhouseBiomes.TESSERAE, Tags.Biomes.IS_MOUNTAIN, Tags.Biomes.IS_MOUNTAIN_PEAK, Tags.Biomes.IS_MOUNTAIN_SLOPE,
								Tags.Biomes.IS_HILL, Tags.Biomes.IS_WINDSWEPT, Tags.Biomes.IS_STONY_SHORES, Tags.Biomes.IS_ICY, Tags.Biomes.IS_SNOWY)
							rule(GreenhouseBiomes.DUNES, Tags.Biomes.IS_DESERT, Tags.Biomes.IS_BADLANDS, Tags.Biomes.IS_SANDY, Tags.Biomes.IS_SAVANNA)
							default(GreenhouseBiomes.PLAINS)
							fluid(Blocks.AIR)
							layers(GreenhouseBiomes.PLAINS, mix(Blocks.BLACKSTONE to 0.2, scorchia to 0.25, Blocks.SMOOTH_BASALT to 0.55), Blocks.BASALT)
							layers(GreenhouseBiomes.TESSERAE, mix(Blocks.BASALT to 0.25, Blocks.TUFF to 0.75), Blocks.TUFF)
							layers(GreenhouseBiomes.LOWLANDS, mix(Blocks.BLACKSTONE to 0.7, scorchia to 0.3), Blocks.BASALT)
							layers(GreenhouseBiomes.DUNES, mix(ochrum to 0.6, Blocks.YELLOW_TERRACOTTA to 0.4), Blocks.TERRACOTTA)
						}
					}
				}
			}
		}
		client {
			// Thrusters' Flare effects, from their Blockbench models.
			addProvider(isClient) { output, _ -> FlareThrusterAssets(output) }
			// Flight parts. Near by, thrusters are drawn by their look (ThrusterLook), their items by models made with its
			// meshes (src/main/models/flare/thruster_obj.py); far off (ships' LODs) they're these, a box over their
			// footprint, turned to their facing.
			blockStates {
				// (Model frame: facing up, the nozzle on top; 1 x 2 x 1 small, 3 x 3 x 3 large.)
				fun thruster(block: ThrusterBlock, side: ResourceLocation, nozzle: ResourceLocation) {
					val name = BuiltInRegistries.BLOCK.getKey(block).path
					val casing = modLoc("block/inconel_casing")
					val (from, to) = block.kind.footprint.modelBox()
					if (block.kind.rcs) to[1] = 12f
					directionalBlock(block, blockModels().getBuilder(name).parent(blockModels().getExistingFile(mcLoc("block/block")))
						.texture("side", side).texture("nozzle", nozzle).texture("back", casing).texture("particle", casing)
						.element().from(from[0], from[1], from[2]).to(to[0], to[1], to[2])
						.allFaces { dir, face -> face.uvs(0f, 0f, 16f, 16f).texture(if (dir == Direction.UP) "#nozzle" else if (dir == Direction.DOWN) "#back" else "#side") }.end())
					simpleBlockItem(block, blockModels().getExistingFile(modLoc("block/thruster/$name")))
				}
				fun create(texture: String) = ResourceLocation.fromNamespaceAndPath("create", "block/$texture")
				val dark = create("dark_metal_block")
				val iron = create("industrial_iron_block")
				val copper = create("copper/copper_roof_top")
				for (block in listOf(AstronauticsBlocks.HYDROGEN_THRUSTER, AstronauticsBlocks.LARGE_HYDROGEN_THRUSTER,
					AstronauticsBlocks.ATMOSPHERIC_THRUSTER, AstronauticsBlocks.LARGE_ATMOSPHERIC_THRUSTER)) thruster(block.get(), iron, dark)
				for (block in listOf(AstronauticsBlocks.ION_THRUSTER, AstronauticsBlocks.LARGE_ION_THRUSTER)) thruster(block.get(), copper, dark)
				thruster(AstronauticsBlocks.RCS_JET.get(), modLoc("block/inconel_casing"), dark)
				thruster(AstronauticsBlocks.IMPULSE_ENGINE.get(), modLoc("block/inconel_casing"), dark)
				// (Drawn whole by their renderer, WarpLook; made with its meshes, src/main/models/flare/drive_obj.py, for their items and broken bits.)
				for (block in listOf(AstronauticsBlocks.WARP_CORE.get(), AstronauticsBlocks.COMPACT_WARP_DRIVE.get(), AstronauticsBlocks.SYNCHROTRON_CHAMBER.get(), AstronauticsBlocks.ACCELERATOR_CHAMBER.get())) {
					val model = blockModels().getExistingFile(modLoc("block/thruster/${BuiltInRegistries.BLOCK.getKey(block).path}"))
					simpleBlock(block, model)
					simpleBlockItem(block, model)
				}
				simpleBlock(AstronauticsBlocks.SYNCHROTRON_CAVITY.get(), blockModels().getExistingFile(modLoc("block/thruster/synchrotron_cavity")))
				simpleBlock(AstronauticsBlocks.SYNCHROTRON_RING.get(), blockModels().getBuilder("synchrotron_ring").texture("particle", modLoc("block/aresite_coil")))
				simpleBlock(AstronauticsBlocks.ACCELERATOR_RING.get(), blockModels().getBuilder("accelerator_ring").texture("particle", modLoc("block/aresite_coil")))
				simpleBlockWithItem(AstronauticsBlocks.WARP_COIL.get(), cubeAll(AstronauticsBlocks.WARP_COIL.get()))
				val bounding = blockModels().getBuilder("bounding").texture("particle", mcLoc("block/iron_block"))
				simpleBlock(AstronauticsBlocks.BOUNDING.get(), bounding)
				// (Made with its meshes, src/main/models/flare/reaction_wheel_obj.py: whole, its wheels still, for its item and
				// its broken bits; in the world it's GyroscopeLook that's drawn.)
				val gyroscope = blockModels().getExistingFile(modLoc("block/reaction_wheel"))
				simpleBlock(AstronauticsBlocks.GYROSCOPE.get(), gyroscope)
				simpleBlockItem(AstronauticsBlocks.GYROSCOPE.get(), gyroscope)
				// (Drawn whole by their renderer, AntigravityLook; made with its meshes, src/main/models/flare/antigrav_obj.py, for their items and broken bits.)
				val antigravity = blockModels().getExistingFile(modLoc("block/thruster/antigravity_drive"))
				directionalBlock(AstronauticsBlocks.ANTIGRAVITY_DRIVE.get(), antigravity)
				simpleBlockItem(AstronauticsBlocks.ANTIGRAVITY_DRIVE.get(), antigravity)
				val small = blockModels().getExistingFile(modLoc("block/thruster/compact_antigravity_drive"))
				simpleBlock(AstronauticsBlocks.COMPACT_ANTIGRAVITY_DRIVE.get(), small)
				simpleBlockItem(AstronauticsBlocks.COMPACT_ANTIGRAVITY_DRIVE.get(), small)
				// (The same: GravityLook, src/main/models/flare/gravity_obj.py.)
				val gravity = blockModels().getExistingFile(modLoc("block/thruster/gravity_generator"))
				directionalBlock(AstronauticsBlocks.GRAVITY_GENERATOR.get(), gravity)
				simpleBlockItem(AstronauticsBlocks.GRAVITY_GENERATOR.get(), gravity)
				// (Made by hand's scripts: panel_parts_obj.py. The panel's is its item's, and its crumbs': it draws itself, PanelLook.)
				for (block in listOf(AstronauticsBlocks.CONTROL_PANEL.get(), AstronauticsBlocks.HELM_SEAT.get())) {
					val model = blockModels().getExistingFile(modLoc("block/${BuiltInRegistries.BLOCK.getKey(block).path}"))
					horizontalBlock(block, model)
					simpleBlockItem(block, model)
				}
				val computer = blockModels().getExistingFile(modLoc("block/flight_computer"))
				val flying = blockModels().getExistingFile(modLoc("block/flight_computer_program"))
				horizontalBlock(AstronauticsBlocks.FLIGHT_COMPUTER.get(), { state -> if (state.getValue(FlightComputerBlock.PROGRAM) > 0) flying else computer })
				simpleBlockItem(AstronauticsBlocks.FLIGHT_COMPUTER.get(), computer)
				// (A dish on a foot, looking out of the face it's put on.)
				val scanner = blockModels().getBuilder("survey_scanner").parent(blockModels().getExistingFile(mcLoc("block/block")))
					.texture("body", mcLoc("block/iron_block")).texture("dark", mcLoc("block/polished_blackstone")).texture("lens", mcLoc("block/amethyst_block")).texture("gold", mcLoc("block/gold_block")).texture("particle", mcLoc("block/iron_block"))
				var satellite = scanner
				fun part(x: Float, y: Float, z: Float, toX: Float, toY: Float, toZ: Float, texture: String) {
					satellite.element().from(x, y, z).to(toX, toY, toZ).allFaces { side, face ->
						when (side) {
							Direction.DOWN -> face.uvs(x, 16 - toZ, toX, 16 - z)
							Direction.UP -> face.uvs(x, z, toX, toZ)
							Direction.NORTH -> face.uvs(16 - toX, 16 - toY, 16 - x, 16 - y)
							Direction.SOUTH -> face.uvs(x, 16 - toY, toX, 16 - y)
							Direction.WEST -> face.uvs(z, 16 - toY, toZ, 16 - y)
							Direction.EAST -> face.uvs(16 - toZ, 16 - toY, 16 - z, 16 - y)
						}
						face.texture(texture)
					}.end()
				}
				part(3f, 0f, 3f, 13f, 3f, 13f, "#dark")
				part(5f, 3f, 5f, 11f, 6f, 11f, "#gold")
				part(3f, 6f, 3f, 13f, 9f, 13f, "#body")
				part(1f, 9f, 1f, 15f, 12f, 3f, "#body"); part(1f, 9f, 13f, 15f, 12f, 15f, "#body")
				part(1f, 9f, 3f, 3f, 12f, 13f, "#body"); part(13f, 9f, 3f, 15f, 12f, 13f, "#body")
				part(3f, 9f, 3f, 13f, 10f, 13f, "#dark")
				part(6.5f, 10f, 6.5f, 9.5f, 14f, 9.5f, "#lens")
				directionalBlock(AstronauticsBlocks.SURVEY_SCANNER.get(), scanner)
				simpleBlockItem(AstronauticsBlocks.SURVEY_SCANNER.get(), scanner)
				// (A plate with four rods standing on it round a taller one, on the same foot.)
				satellite = blockModels().getBuilder("gps_transmitter").parent(blockModels().getExistingFile(mcLoc("block/block")))
					.texture("body", mcLoc("block/iron_block")).texture("dark", mcLoc("block/polished_blackstone")).texture("tip", mcLoc("block/lapis_block")).texture("gold", mcLoc("block/gold_block")).texture("particle", mcLoc("block/iron_block"))
				part(3f, 0f, 3f, 13f, 3f, 13f, "#dark")
				part(5f, 3f, 5f, 11f, 5f, 11f, "#gold")
				part(1f, 5f, 1f, 15f, 7f, 15f, "#body")
				part(2f, 7f, 2f, 14f, 8f, 14f, "#dark")
				for (rx in listOf(3f, 11f)) for (rz in listOf(3f, 11f)) { part(rx, 8f, rz, rx + 2f, 11f, rz + 2f, "#gold"); part(rx, 11f, rz, rx + 2f, 12f, rz + 2f, "#tip") }
				part(7f, 8f, 7f, 9f, 13f, 9f, "#gold"); part(6.5f, 13f, 6.5f, 9.5f, 14f, 9.5f, "#tip")
				directionalBlock(AstronauticsBlocks.GPS_TRANSMITTER.get(), satellite)
				simpleBlockItem(AstronauticsBlocks.GPS_TRANSMITTER.get(), satellite)
			}
			itemModels {
				// (The Ponder index's black hole: a flat item.)
				withExistingParent("black_hole", "item/generated").texture("layer0", modLoc("item/black_hole"))
				for (program in listOf("flight_program", "orbit_program", "transfer_program", "arrival_program")) withExistingParent(program, "item/generated").texture("layer0", modLoc("item/$program"))
				for (item in ControlModules.items) withExistingParent(item.id.path, "item/generated").texture("layer0", modLoc("item/${item.id.path}"))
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
