package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.astronautics.world.Ores
import net.minecraft.world.level.levelgen.feature.configurations.OreConfiguration
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext
import net.minecraft.world.level.levelgen.structure.templatesystem.TagMatchTest
import com.simibubi.create.infrastructure.worldgen.LayeredOreConfiguration
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.block.state.BlockState
import java.util.Optional
import com.google.gson.JsonParser
import com.mojang.serialization.JsonOps
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason
import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Giant
import net.kernelpanicsoft.astronautics.physics.galaxy.GiantStyle
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass
import net.kernelpanicsoft.astronautics.physics.toDegrees
import net.kernelpanicsoft.astronautics.space.GlobeMaps
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.world.MapMove
import net.kernelpanicsoft.astronautics.world.PlanetBiomeSource
import net.kernelpanicsoft.astronautics.world.GiantStyleFiles
import net.kernelpanicsoft.astronautics.world.PlanetClassFiles
import net.kernelpanicsoft.astronautics.world.PlanetNoise
import net.kernelpanicsoft.astronautics.world.PlanetSpawn
import net.kernelpanicsoft.astronautics.world.PlanetStyles
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.kernelpanicsoft.astronautics.world.PlanetWrapTickets
import net.minecraft.core.BlockPos
import net.minecraft.locale.Language
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.server.level.ServerLevel
import net.minecraft.tags.BlockTags
import net.minecraft.tags.FluidTags
import net.minecraft.util.RandomSource
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.ai.village.poi.PoiTypes
import net.minecraft.world.entity.projectile.Arrow
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.crafting.CraftingInput
import net.minecraft.world.item.crafting.RecipeType
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.BedBlock
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BedPart
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings
import net.minecraft.world.level.levelgen.NoiseRouter
import net.minecraft.world.level.levelgen.Noises
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.Tags
import net.minecraft.core.QuartPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.core.registries.Registries
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.chunk.status.ChunkStatus
import net.minecraft.world.level.dimension.LevelStem
import net.minecraft.world.level.levelgen.structure.BuiltinStructures
import net.minecraft.world.level.levelgen.Heightmap
import org.joml.Vector3d
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage
import java.util.Random
import net.kernelpanicsoft.astronautics.space.ColumnSampler
import net.kernelpanicsoft.astronautics.space.SurfaceProbe
import net.minecraft.world.level.levelgen.Aquifer
import net.minecraft.world.level.levelgen.DensityFunction
import net.minecraft.world.level.levelgen.DensityFunctions
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator
import net.minecraft.world.level.levelgen.NoiseChunk
import net.minecraft.world.level.levelgen.RandomState
import net.minecraft.world.level.levelgen.blending.Blender
import net.minecraft.world.level.levelgen.presets.WorldPresets
import java.util.TreeMap
import java.util.UUID
import java.util.concurrent.CompletableFuture
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/** Planets' surfaces (PlanetSurfaces, PlanetNoise): terrain and biomes that meet themselves across the wrapping edges. */
@Suppress("unused")
class PlanetSurfaceGameTest {
	/**
	 * A planet's ground goes on over its edges as it's really there: past its east edge as in from its west, and past its north
	 * and south ones as back in, turned half round. In real chunks, made either side: its ground and water, its biomes, what its
	 * surface is made of (and its terrain isn't flat: there's something to meet).
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 400)
	fun GameTestHelper.terrainMeetsItselfAcrossTheEdges() {
		val server = level.server
		val planet = PlanetSurfaces.level(server, NAME, small())
		// (Made to the noise stage: its shape and its heightmaps, none of its features: quick, and nothing queued for
		// the level's points of interest after it's gone. The solid ground's: not the water's, which aquifers place.)
		fun made(x: Int, z: Int): Int = planet.getChunk(x shr 4, z shr 4, ChunkStatus.NOISE).getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x and 15, z and 15) + 1
		fun wet(x: Int, z: Int): Int = planet.getChunk(x shr 4, z shr 4, ChunkStatus.NOISE).getHeight(Heightmap.Types.WORLD_SURFACE_WG, x and 15, z and 15) + 1
		fun top(x: Int, z: Int): String {
			val chunk = planet.getChunk(x shr 4, z shr 4, ChunkStatus.SURFACE)
			return chunk.getBlockState(BlockPos(x, chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x and 15, z and 15), z)).block.descriptionId
		}
		fun biome(x: Int, z: Int, y: Int = 64): String {
			val source = planet.chunkSource
			return source.generator.biomeSource.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z), source.randomState().sampler())
				.unwrapKey().map { it.location().toString() }.orElse("?")
		}
		// (Where its biome's one all round: where two meet, the game frays the border by where it is in the
		// world, so either side of an edge it's frayed another way, as it is from place to place anywhere.)
		fun settled(x: Int, z: Int): Boolean {
			val y = made(x, z)
			return (-1..1).flatMap { i -> (-1..1).flatMap { j -> (-1..1).map { k -> biome(x + 4 * i, z + 4 * k, y + 4 * j) } } }.distinct().size == 1
		}
		// (Each place past an edge, and where it really is. The ground's read at blocks' corners: turned half round, a
		// corner's on a corner, not a block on a block.)
		val edge = HALF / 2
		val points = (0 until 4).flatMap { over ->
			(-edge + 8 until edge - 8 step 32).map { z -> (HALF + over to z) to (-HALF + over to z) } +
				(-HALF + 8 until HALF - 8 step 32).flatMap { x ->
					val there = if (x > 0) HALF - x else -HALF - x
					listOf((x to edge + over) to (there to edge - over), (x to -edge - over) to (there to -edge + over))
				}
		}
		val gaps = points.map { (a, b) -> abs(made(a.first, a.second) - made(b.first, b.second)) }
		val heights = points.map { (a, _) -> made(a.first, a.second) }
		val waterGaps = points.map { (a, b) -> abs(wet(a.first, a.second) - wet(b.first, b.second)) }
		val differ = points.filter { (a, b) -> top(a.first, a.second) != top(b.first, b.second) }
		val tops = differ.count { (a, b) -> settled(a.first, a.second) && settled(b.first, b.second) }
		val biomesDiffer = points.count { (a, b) -> biome(a.first, a.second) != biome(b.first, b.second) }
		CreateAstronautics.LOGGER.info("Planet seam: the ground past the edges and where it really is differ by {} on average (most {}) at {} places, the water by {} (most {}); the surface's made of something else at {}, and at {} where biomes meet; ground from {} to {}; biomes differ at {}",
			"%.3f".format(gaps.average()), gaps.max(), points.size, "%.3f".format(waterGaps.average()), waterGaps.max(), tops, differ.size - tops, heights.min(), heights.max(), biomesDiffer)
		val failure = when {
			heights.max() - heights.min() <= 8 -> "the planet's flat (ground from ${heights.min()} to ${heights.max()}): nothing to test"
			gaps.average() >= 0.25 || gaps.max() > 2 -> "the ground past the edges isn't what's there: ${gaps.average()} off on average, ${gaps.max()} at most"
			biomesDiffer > points.size / 20 -> "biomes past the edges differ from what's there at $biomesDiffer of ${points.size}"
			waterGaps.average() >= 0.25 || waterGaps.max() > 2 -> "the water past the edges isn't what's there: ${waterGaps.average()} off on average, ${waterGaps.max()} at most"
			tops > points.size / 20 -> "the surface past the edges is made of something else at $tops of ${points.size}"
			else -> null
		}
		// (Removed a second on: anything the level queued for itself done first.)
		runAfterDelay(20) {
			PlanetSurfaces.remove(server, NAME)
			assertTrue(failure == null, failure ?: "")
			succeed()
		}
	}

	/**
	 * Structures on a planet stay whole inside its square (PlanetSurfaces.fits): a jungle temple (its biome allowed
	 * anywhere; the test world makes no structures of itself) started in the middle of a [HALF]-wide planet is kept; one
	 * started in the chunk against any of its edges, which would reach across (or within the margin), is turned away.
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 200)
	fun GameTestHelper.structuresStayWholeInside() {
		val server = level.server
		val planet = PlanetSurfaces.level(server, STRUCTURES, small())
		val source = planet.chunkSource
		val temple = planet.registryAccess().registryOrThrow(Registries.STRUCTURE).getOrThrow(BuiltinStructures.JUNGLE_TEMPLE)
		// (Where a temple would stand of itself (high enough ground: none below sea level), and whether the planet keeps it.)
		fun raw(cx: Int, cz: Int) = temple.generate(planet.registryAccess(), source.generator, source.generator.biomeSource, source.randomState(),
			server.structureManager, planet.seed, ChunkPos(cx, cz), 0, planet) { true }
		val edge = HALF shr 4; val edgeZ = edge / 2
		val middle = (-edge + 4 until edge - 4).flatMap { cx -> (-edgeZ + 4 until edgeZ - 4).map { cz -> cx to cz } }.firstNotNullOfOrNull { (cx, cz) -> raw(cx, cz).takeIf { it.isValid } }
		// (Along each edge's last chunks, and the corner: every temple that would stand there.)
		val lines = (-edgeZ + 2 until edgeZ - 2).flatMap { u -> listOf(edge - 1 to u, -edge to u) } + (-edge + 2 until edge - 2).flatMap { u -> listOf(u to edgeZ - 1, u to -edgeZ) } + listOf(edge - 1 to edgeZ - 1)
		val atEdges = lines.mapNotNull { (cx, cz) -> raw(cx, cz).takeIf { it.isValid }?.let { Triple(cx, cz, it) } }
		val kept = atEdges.filter { PlanetSurfaces.fits(it.third, source.randomState()).isValid }.map { it.first to it.second }
		val middleKept = middle?.let { PlanetSurfaces.fits(it, source.randomState()).isValid }
		CreateAstronautics.LOGGER.info("Planet structures: a temple near the middle at {}, kept {}; {} would stand against the edges, kept at {}",
			middle?.boundingBox, middleKept, atEdges.size, kept)
		runAfterDelay(20) {
			PlanetSurfaces.remove(server, STRUCTURES)
			assertTrue(middle != null && atEdges.isNotEmpty()) { "no ground high enough for a temple to test with" }
			assertTrue(middleKept == true) { "a temple near the middle of the planet was turned away" }
			assertTrue(kept.isEmpty()) { "temples against the edges were kept at $kept" }
			succeed()
		}
	}

	/**
	 * A planet in a style (class K's, PlanetStyles' rust.json) is the overworld underground and its own on the surface
	 * (PlanetBiomeSource): a few chunks made to their features, near its middle. Its surface is the style's (its tops
	 * the style's blocks, no grass, no water lying: its seas' fluid is air); its biomes are the style's at the surface
	 * and the overworld's below it; and the overworld's ores are in its ground.
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 600)
	fun GameTestHelper.styledPlanetKeepsTheOverworldUnderground() {
		val server = level.server
		val style = PlanetStyles.of(server.registryAccess(), PlanetClass.K)!!
		val planet = PlanetSurfaces.level(server, STYLED, small(), style)
		val source = planet.chunkSource
		val styleBlocks = style.value().layers.values.flatMap { it.blocks }.toSet() +
			BuiltInRegistries.BLOCK.filter { BuiltInRegistries.BLOCK.getKey(it).path.endsWith("terracotta") && "glazed" !in BuiltInRegistries.BLOCK.getKey(it).path }
		val tops = HashMap<String, Int>()
		val dug = HashMap<String, Int>()
		var styled = 0; var grass = 0; var water = 0; var columns = 0; var ores = 0
		var surfaceStyled = 0; var deepStyled = 0; var deeperStyled = 0; var biomes = 0
		val styleBiomes = style.value().biomes.map { it.location().toString() }.toSet()
		for (cx in -2..1) for (cz in -2..1) {
			val chunk = planet.getChunk(cx, cz, ChunkStatus.FEATURES)
			for (x in 0 until 16) for (z in 0 until 16) {
				val y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z)
				val top = chunk.getBlockState(BlockPos(cx * 16 + x, y, cz * 16 + z))
				columns++
				tops.merge(top.block.descriptionId.substringAfterLast('.'), 1, Int::plus)
				if (top.block in styleBlocks) styled++
				if (top.`is`(Blocks.GRASS_BLOCK)) grass++
				if (!top.fluidState.isEmpty) water++
				// (What's to be dug in its top ten blocks.)
				for (oy in y - 10..y) {
					val b = chunk.getBlockState(BlockPos(cx * 16 + x, oy, cz * 16 + z)).block
					if (b == AstronauticsBlocks.DRY_CLAY.get() || b == Blocks.GRAVEL || b == Blocks.SAND || b == Blocks.RED_SAND) dug.merge(b.descriptionId.substringAfterLast('.'), 1, Int::plus)
				}
				for (oy in planet.minBuildHeight until y - 16) if (chunk.getBlockState(BlockPos(cx * 16 + x, oy, cz * 16 + z)).`is`(Tags.Blocks.ORES)) ores++
				// (The biome at the surface, and thirty blocks under it, and forty-eight.)
				if (x % 4 == 0 && z % 4 == 0) {
					fun biome(at: Int) = source.generator.biomeSource.getNoiseBiome(QuartPos.fromBlock(cx * 16 + x), QuartPos.fromBlock(at), QuartPos.fromBlock(cz * 16 + z),
						source.randomState().sampler()).unwrapKey().map { it.location().toString() }.orElse("?")
					biomes++
					if (biome(y) in styleBiomes) surfaceStyled++
					if (biome(y - 30) in styleBiomes) deepStyled++
					if (biome(y - 48) in styleBiomes) deeperStyled++
				}
			}
		}
		CreateAstronautics.LOGGER.info("Styled planet: {} of {} tops the style's, {} grass, {} under fluid; surface biomes the style's at {} of {}, 30 down at {}, 48 at {}; {} ores; tops {}; in the top ten blocks {}",
			styled, columns, grass, water, surfaceStyled, biomes, deepStyled, deeperStyled, ores, tops.entries.sortedByDescending { it.value }.take(8), dug)
		runAfterDelay(20) {
			PlanetSurfaces.remove(server, STYLED)
			assertTrue(styled > columns * 0.8) { "only $styled of $columns tops are the style's: ${tops}" }
			assertTrue(grass == 0 && water == 0) { "grass at $grass and fluid at $water of the tops" }
			assertTrue(surfaceStyled > biomes * 0.9) { "the surface's biomes are the style's at only $surfaceStyled of $biomes" }
			// (Well down: the ground's higher over its climate's surface where a pack's is steeper.)
			assertTrue(deeperStyled < biomes * 0.1) { "forty-eight blocks down, the biomes are the style's at $deeperStyled of $biomes" }
			assertTrue(ores > 100) { "only $ores ore blocks in the ground" }
			succeed()
		}
	}

	/**
	 * No lush or dripstone caves on worlds with no water (PlanetBiomeSource.WET): the Moon's kind, Mars's and Venus's; where the overworld's
	 * ground would have them, another of its own, so its ores are there still.
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 600)
	fun GameTestHelper.dryWorldsHaveNoWetCaves() {
		val server = level.server
		val found = listOf(PlanetClass.D, PlanetClass.K, PlanetClass.N).map { kind ->
			val style = PlanetStyles.of(server.registryAccess(), kind)!!
			val name = "dry_caves_${kind.letter.lowercase()}"
			val planet = PlanetSurfaces.level(server, name, PlanetSurfaces.shaped(PlanetNoise.Shape(4096), style), style, 7L)
			val source = planet.chunkSource.generator.biomeSource as PlanetBiomeSource
			val sampler = planet.chunkSource.randomState().sampler()
			val instead = HashMap<String, Int>()
			val there = HashMap<String, Int>()
			var found = 0; var still = 0
			for (x in -960..960 step 24) for (z in -960..960 step 24) for (y in -10..10 step 5) {
				val was = source.inner.getNoiseBiome(x, y, z, sampler)
				if (!was.`is`(PlanetBiomeSource.WET)) continue
				there.merge(was.unwrapKey().map { it.location().toString() }.orElse("?"), 1, Int::plus)
				val biome = source.getNoiseBiome(x, y, z, sampler)
				found++
				if (biome.`is`(PlanetBiomeSource.WET)) still++
				instead.merge(biome.unwrapKey().map { it.location().toString() }.orElse("?"), 1, Int::plus)
			}
			PlanetSurfaces.remove(server, name)
			CreateAstronautics.LOGGER.info("Dry caves: class {}: the overworld's wet at {} places ({}), {} still; instead {}", kind.id, found, there, still, instead.entries.sortedByDescending { it.value }.take(6))
			Triple(kind.id, there, still)
		}
		for ((kind, there, still) in found) assertTrue(still == 0) { "wet caves still at $still places of $there in a class $kind world" }
		// (Both kinds among what was looked at, or it shows nothing.)
		for (cave in listOf("minecraft:lush_caves", "minecraft:dripstone_caves")) assertTrue(found.any { cave in it.second }) { "no $cave in the overworld's ground to look for" }
		succeed()
	}

	/**
	 * Planet classes are data (PlanetClassFiles' registry): the game's own as they're written in code, each with its name in
	 * the language; every one with ground has a style; and one of a pack's is read, its places and all.
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 100)
	fun GameTestHelper.planetClassesAreData() {
		fun json(planetClass: PlanetClass) = PlanetClassFiles.CODEC.encodeStart(JsonOps.INSTANCE, planetClass).orThrow
		val classes = PlanetClassFiles.classes(level.server.registryAccess())
		val registered = level.server.registryAccess().registryOrThrow(PlanetClassFiles.KEY).keySet().map { it.toString() }
		val absent = PlanetClass.ALL.filterNot { it.id in registered }
		val changed = PlanetClass.ALL.filterNot { json(it) == json(classes.own(it)) }
		val nameless = PlanetClass.ALL.filterNot { Language.getInstance().has("planet_class.${it.id.replace(':', '.')}") && Language.getInstance().has("planet_class.${it.id.replace(':', '.')}.description") }
		val bare = PlanetClass.ALL.filter { it != PlanetClass.J && it != PlanetClass.T && PlanetStyles.of(level.server.registryAccess(), it) == null }
		val read = PlanetClassFiles.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("""{"letter": "X", "found": {"temperature": "habitable", "mass": {"min": 0.5}}}""")).orThrow
		val wrong = PlanetClassFiles.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("""{"letter": "X", "found": {"temperature": "balmy"}}"""))
		CreateAstronautics.LOGGER.info("Planet classes: {} registered; M is {}", registered.size, PlanetClassFiles.name(classes.own(PlanetClass.M)).string)
		assertTrue(absent.isEmpty() && changed.isEmpty()) { "not registered: $absent; not as in code: $changed" }
		assertTrue(nameless.isEmpty()) { "no name or description in the language: $nameless" }
		assertTrue(bare.isEmpty()) { "no style: $bare" }
		assertTrue(read.found == listOf(PlanetClass.Found(temperature = PlanetClass.Zone.HABITABLE.band, mass = PlanetClass.Band(above = 0.5)))) { "read as ${read.found}" }
		assertTrue(wrong.isError) { "a zone there isn't was read" }
		succeed()
	}

	/** Mars's ore: by [Ores], no coal, and iron as much as it's rich in it; the overworld's as the game has it. */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 6000)
	fun GameTestHelper.oresByPlanet() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val mars = galaxy.system(galaxy.home).bodies.single { it.name == "Mars" }
		val planet = PlanetSurfaces.surface(server, galaxy.home.id, mars)!!
		val much = Ores.richness(planet, "c:ores/iron")
		assertTrue(much == mars.richness(galaxy.home.id, "c:ores/iron") && Ores.richness(planet, "c:ores/coal") == 0.0 && Ores.richness(server.overworld(), "c:ores/coal") == 1.0) { "Mars's iron $much" }
		assertTrue(Ores.ore(Blocks.DEEPSLATE_IRON_ORE) == "c:ores/iron" && Ores.ore(Blocks.GRANITE) == null) { "iron ore is ${Ores.ore(Blocks.DEEPSLATE_IRON_ORE)}, granite ${Ores.ore(Blocks.GRANITE)}" }
		// (How often a vein's put, told by counting; then the ground itself.)
		val config = OreConfiguration(TagMatchTest(BlockTags.STONE_ORE_REPLACEABLES), Blocks.IRON_ORE.defaultBlockState(), 8)
		val random = RandomSource.create(5)
		var veins = 0
		repeat(4000) { Ores.place(FeaturePlaceContext(Optional.empty(), planet, planet.chunkSource.generator, random, BlockPos(100, 20, 100), config)) { veins++; it.origin().x shr 4 == 6 && it.origin().z shr 4 == 6 } }
		val found = HashMap<String, Int>()
		val at = BlockPos.MutableBlockPos()
		var shallow = 0
		val heights = HashMap<String, Long>()
		val rock = TreeMap<Int, HashMap<String, Int>>()
		for (cx in 0..2) for (cz in 0..2) {
			val chunk = planet.getChunk(7301 + cx, -2207 + cz, ChunkStatus.FEATURES, true)!!
			for (x in 0..15) for (z in 0..15) for (y in planet.minBuildHeight until 128) {
				val state = chunk.getBlockState(at.set(chunk.pos.minBlockX + x, y, chunk.pos.minBlockZ + z))
				rock.getOrPut(y.floorDiv(16)) { HashMap() }.merge(if (Ores.ore(state.block) != null) "ore" else state.block.descriptionId.substringAfterLast('.'), 1, Int::plus)
				if (!state.isAir) Ores.ore(state.block)?.let { found.merge(it, 1, Int::plus); heights.merge(it, y.toLong(), Long::plus); if (y > chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z) - 20) shallow++ }
			}
		}
		CreateAstronautics.LOGGER.info("Ores: Mars's iron {} times the usual, {} veins for 4000; in nine chunks {}, {} within 20 blocks of the ground; about it: {}", much, veins, found, shallow, Ores.about(server.registryAccess(), galaxy.home.id, mars)?.string)
		for ((n, what) in rock) CreateAstronautics.LOGGER.info("Ores: Mars's ground from {}: {}", n * 16, what.entries.sortedByDescending { it.value }.take(9).joinToString { "${it.key} ${"%.1f".format(100.0 * it.value / what.values.sum())}" })
		// (As a survey satellite reckons them: how many, and how high. Copper and iron have large veins besides, zinc its lumps.)
		val reckoned = Ores.common(server, galaxy.home.id, mars)
		fun mean(of: Ores.Amount) = of.levels.indices.sumOf { of.at(it) * (of.bottom + Ores.BAND * (it + 0.5)) } / of.levels.indices.sumOf { of.at(it) }
		for (each in reckoned) CreateAstronautics.LOGGER.info("Ores: Mars's {} reckoned {} blocks a chunk about Y {}, most at {}, lifted {}; found {} about {}", each.id, "%.1f".format(each.blocks), mean(each).toInt(), each.best,
			Ores.lift(planet, each.id), "%.1f".format((found[each.id] ?: 0) / 9.0), (heights[each.id] ?: 0L) / (found[each.id] ?: 1))
		val redstone = reckoned.single { it.id == "c:ores/redstone" }
		// (It's reckoned in solid ground: here there's a cavern, so by how much of each height's rock.)
		fun solid(y: Int) = rock[y.floorDiv(16)]?.let { of -> of.filterKeys { it in setOf("ore", "stone", "deepslate", "tuff", "granite", "diorite", "andesite") }.values.sum() / of.values.sum().toDouble() } ?: 0.0
		val times = (found["c:ores/redstone"] ?: 0) / 9.0 / redstone.levels.indices.sumOf { Ores.BAND * redstone.at(it) * solid(redstone.bottom + Ores.BAND * it) }
		val off = (heights["c:ores/redstone"] ?: 0L).toDouble() / (found["c:ores/redstone"] ?: 1) - mean(redstone)
		assertTrue(times in 0.6..1.6 && abs(off) < 16) { "Mars's redstone's $times times what's reckoned, $off blocks higher" }
		assertTrue(reckoned.none { it.id == "c:ores/coal" } && Ores.lift(server.overworld(), "c:ores/iron") == 0) { "coal on Mars, or Earth's iron moved" }
		assertTrue(Ores.lifted(40, 50, -64, 70) == 50 && Ores.lifted(-40, -50, -64, 70) == -38 && Ores.lifted(90, 20, -64, 70) == 90) { "heights moved wrong" }
		CreateAstronautics.LOGGER.info("Ores: Mars's redstone's {} times what's reckoned, in what rock there is, {} blocks higher", times, off)
		assertTrue(abs(veins / 4000.0 - much) < 0.05) { "$veins veins for 4000, at $much" }
		assertTrue(shallow > 20) { "$shallow blocks of ore within 20 of the ground" }
		assertTrue("c:ores/coal" !in found && (found["c:ores/iron"] ?: 0) > 100) { "found $found" }
		succeed()
	}

	/** Create's lumps in layers on Mars: as many of each as it's rich in what's crushed out of it, the overworld's as Create has them; and the game's large veins, with as much ore in them, none of what there's none of. */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 6000)
	fun GameTestHelper.layeredOresAndVeinsByPlanet() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val mars = galaxy.system(galaxy.home).bodies.single { it.name == "Mars" }
		val planet = PlanetSurfaces.surface(server, galaxy.home.id, mars)!!
		val config = server.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).get(ResourceLocation.parse("create:striated_ores_overworld"))!!.config() as LayeredOreConfiguration
		val borne = config.layerPatterns.map { Ores.ore(it) }
		assertTrue(borne == listOf(null, "c:ores/iron", "c:ores/zinc", "c:ores/copper", null, "c:ores/gold")) { "Create's lumps bear $borne" }
		val tries = 20_000
		val put = IntArray(borne.size)
		val random = RandomSource.create(5)
		var away = 0
		repeat(tries) { Ores.layered(FeaturePlaceContext(Optional.empty(), planet, planet.chunkSource.generator, random, BlockPos(100, 20, 100), config)) { put[config.layerPatterns.indexOf(it.config().layerPatterns.single())]++; if (it.origin().x shr 4 != 6 || it.origin().z shr 4 != 6) away++; true } }
		val much = borne.map { ore -> ore?.let { Ores.richness(planet, it) } ?: 1.0 }
		var whole = 0
		Ores.layered(FeaturePlaceContext(Optional.empty(), server.overworld(), server.overworld().chunkSource.generator, random, BlockPos(100, 20, 100), config)) { if (it.config() === config) whole++; true }
		CreateAstronautics.LOGGER.info("Ores: Mars's lumps in layers, of {} for {}: {}, at {}", borne, tries, put.toList(), much)
		assertTrue(whole == 1 && away == 0) { "the overworld's $whole, $away of Mars's in another chunk" }
		for (n in borne.indices) assertTrue(abs(put[n] * borne.size / tries.toDouble() - much[n]) < 0.1) { "${put[n]} lumps of ${borne[n]} for $tries, at ${much[n]}" }

		val router = planet.chunkSource.randomState().router()
		val randoms = planet.chunkSource.randomState().oreRandom()
		// (The game's own, not to be called from outside it.)
		val own = Class.forName("net.minecraft.world.level.levelgen.OreVeinifier").declaredMethods.single { it.returnType == NoiseChunk.BlockStateFiller::class.java }.apply { isAccessible = true }
			.invoke(null, router.veinToggle(), router.veinRidged(), router.veinGap(), randoms) as NoiseChunk.BlockStateFiller
		val same = Ores.veins(1.0, 1.0, router.veinToggle(), router.veinRidged(), router.veinGap(), randoms)
		val rich = Ores.veins(0.0, 2.0, router.veinToggle(), router.veinRidged(), router.veinGap(), randoms)
		val game = HashMap<String, Int>(); val ours = HashMap<String, Int>()
		var unlike = 0
		val places = Random(9)
		var found = 0
		for (tried in 0 until 40_000) {
			if (found >= 60) break
			val x = places.nextInt(8000) - 4000; val z = places.nextInt(8000) - 4000; val y = if (tried % 2 == 0) -34 else 25
			if (own.calculate(DensityFunction.SinglePointContext(x, y, z)) == null) continue
			found++
			for (dx in -8..8) for (dz in -8..8) for (dy in -8..8) {
				val at = DensityFunction.SinglePointContext(x + dx, y + dy, z + dz)
				val block = own.calculate(at)
				if (block != same.calculate(at)) unlike++
				fun name(state: BlockState) = BuiltInRegistries.BLOCK.getKey(state.block).path
				block?.let { game.merge(name(it), 1, Int::plus) }
				rich.calculate(at)?.let { ours.merge(name(it), 1, Int::plus) }
			}
		}
		val ratio = (ours["deepslate_iron_ore"] ?: 0).toDouble() / (game["deepslate_iron_ore"] ?: 1)
		CreateAstronautics.LOGGER.info("Ores: {} places in large veins: the game's {}; twice the iron and no copper {}; {} not as the game's at once the usual", found, game, ours, unlike)
		assertTrue(unlike == 0 && found >= 20) { "$unlike blocks of large veins not as the game's, in $found places" }
		assertTrue((game["copper_ore"] ?: 0) > 100 && (game["deepslate_iron_ore"] ?: 0) > 100) { "the game's veins: $game" }
		assertTrue(abs(ratio - 2.0) < 0.15 && "copper_ore" !in ours && "granite" !in ours) { "twice the iron and no copper: $ratio times, $ours" }
		// (And what Mars's chunks are made with.)
		val state = planet.chunkSource.randomState()
		assertTrue(Ores.veins(state, router.veinToggle(), router.veinRidged(), router.veinGap(), randoms) != null) { "Mars's veins are the game's" }
		assertTrue(server.overworld().chunkSource.randomState().let { Ores.veins(it, it.router().veinToggle(), it.router().veinRidged(), it.router().veinGap(), it.oreRandom()) } == null) { "the overworld's veins aren't the game's" }
		succeed()
	}

	/** Ancient debris on worlds made as the nether is: by how rich each is in it, and spoken of there alone. */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 12000)
	fun GameTestHelper.debrisByPlanet() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val registries = server.registryAccess()
		val debris = "c:ores/netherite_scrap"
		// (One rich in it, near home.)
		val (star, body) = galaxy.position(galaxy.home, 0.0).let { (x, y, z) -> galaxy.near(x, y, z, 80.0) }.asSequence().flatMap { star -> galaxy.system(star).bodies.filter { it.planetClass == PlanetClass.Y && !it.nether }.map { star.id to it } }.first { (star, body) -> body.richness(star, debris) > 1.8 }
		val planet = PlanetSurfaces.surface(server, star, body)!!
		val much = Ores.richness(planet, debris)
		val at = BlockPos.MutableBlockPos()
		fun count(level: ServerLevel): Int {
			var found = 0
			for (cx in 0..5) for (cz in 0..5) {
				val chunk = level.getChunk(301 + cx, -207 + cz, ChunkStatus.FEATURES, true)!!
				for (x in 0..15) for (z in 0..15) for (y in level.minBuildHeight until 128) if (chunk.getBlockState(at.set(chunk.pos.minBlockX + x, y, chunk.pos.minBlockZ + z)).`is`(Blocks.ANCIENT_DEBRIS)) found++
			}
			return found
		}
		val there = count(planet); val usual = count(server.getLevel(Level.NETHER)!!)
		val about = Ores.about(registries, star, body)?.string
		CreateAstronautics.LOGGER.info("Ores: {} has {} times the usual ancient debris, {} higher: {} in 36 chunks, the nether {}; about it: {}", body.name, much, Ores.lift(planet, debris), there, usual, about)
		// (Not twice as many: none's put by open air, and the ground isn't the nether's own.)
		assertTrue(there > 1.1 * usual && usual > 10) { "$there blocks of ancient debris at $much times, the nether's $usual" }
		assertTrue("etherite" in about.orEmpty()) { "not spoken of: $about" }
		assertTrue("etherite" !in galaxy.system(galaxy.home).bodies.filter { it.planetClass != PlanetClass.Y }.joinToString { Ores.about(registries, galaxy.home.id, it)?.string.orEmpty() }) { "spoken of where there's none" }
		succeed()
	}

	/** Gas and ice giants' styles are data (GiantStyleFiles' registry): the game's own as they're written in code; one of a pack's is read, what it leaves out as usual; one that mixes in a gas with no colour isn't. */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 100)
	fun GameTestHelper.giantStylesAreData() {
		fun json(style: GiantStyle) = GiantStyleFiles.CODEC.encodeStart(JsonOps.INSTANCE, style).orThrow
		val styles = GiantStyleFiles.styles(level.server.registryAccess()).all.associateBy { it.id }
		val changed = GiantStyle.ALL.filterNot { own -> styles[own.id]?.let { json(it) == json(own) } == true }
		fun read(stirred: String) = GiantStyleFiles.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("""{"classes": ["astronautics:j"], "found": {"build": ["gas_giant"]},
			"gases": {"pack:green": {"colour": [0.2, 0.8, 0.3]}, "pack:red": {"colour": {"high": [0.8, 0.1, 0.1]}, "share": 0.01}},
			"high": {"gas": "pack:green", "depth": 4, "stirred": [{"gas": "$stirred", "much": {"base": 0.1, "seed": 0.5}}]}, "belts": {"gas": "pack:green", "depth": 6},
			"deep": {"gas": "pack:green", "depth": 20}, "haze": {"gas": "pack:green", "depth": 0.2}, "clear": [0.1, 0.1, 0.1], "bands": {"wide": 0.4, "blended": 0.6}, "turbulence": {"curl": 0.4}}"""))
		val style = read("pack:red").orThrow
		val giant = Giant(5, style, 120.0)
		CreateAstronautics.LOGGER.info("Giant styles: {}; a pack's clouds {}", styles.keys, giant.zone.toList())
		assertTrue(changed.isEmpty()) { "not as in code: $changed" }
		assertTrue(style.bands.wide == GiantStyle.Span(0.4) && style.storms == GiantStyle.Storms() && giant.zone.toList() == listOf(0.2, 0.8, 0.3)) { "read as ${style.bands}, ${style.storms}, ${giant.zone.toList()}" }
		assertTrue(read("pack:blue").isError) { "a gas with no colour was read" }
		succeed()
	}

	/**
	 * Planet styles are data (PlanetStyles' registry): class M's (gaia) and class Y's (hell) are the overworld and the
	 * nether as they are; class K's (rust) and class H's (hot) restyle the overworld; their biomes are registered.
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 100)
	fun GameTestHelper.planetStylesAreData() {
		val biomes = level.server.registryAccess().registryOrThrow(Registries.BIOME)
		val k = PlanetStyles.of(level.server.registryAccess(), PlanetClass.K)
		val h = PlanetStyles.of(level.server.registryAccess(), PlanetClass.H)
		val m = PlanetStyles.of(level.server.registryAccess(), PlanetClass.M)
		val y = PlanetStyles.of(level.server.registryAccess(), PlanetClass.Y)
		val missing = listOfNotNull(k, h).flatMap { it.value().biomes }.filterNot { it in biomes.registryKeySet() }
		CreateAstronautics.LOGGER.info("Planet styles: class K {}, class H {}, class M {}, class Y {}; missing biomes {}",
			k?.value()?.rules?.size, h?.value()?.rules?.size, m?.value()?.generator, y?.value()?.generator, missing)
		assertTrue(k != null && h != null && m != null && y != null) { "class K's style is $k, class H's $h, class M's $m and class Y's $y" }
		val kValue = k!!.value()
		val hValue = h!!.value()
		val mValue = m!!.value()
		val yValue = y!!.value()
		assertTrue(kValue.generator == LevelStem.OVERWORLD && hValue.generator == LevelStem.OVERWORLD) { "class K's and H's styles don't restyle the overworld" }
		assertTrue(mValue.generator == LevelStem.OVERWORLD && !mValue.restyles) { "class M's style isn't the overworld as it is: ${mValue.generator}" }
		assertTrue(yValue.generator == LevelStem.NETHER && !yValue.restyles) { "class Y's style isn't the nether as it is: ${yValue.generator}" }
		assertTrue(missing.isEmpty()) { "the styles' biomes aren't registered: $missing" }
		val more = listOf(PlanetClass.L, PlanetClass.N, PlanetClass.P, PlanetClass.D).associateWith { PlanetStyles.of(level.server.registryAccess(), it) }
		assertTrue(more.values.all { it != null && it.value().generator == LevelStem.OVERWORLD && it.value().restyles }) { "classes L, N, P and D don't restyle the overworld: $more" }
		val o = PlanetStyles.of(level.server.registryAccess(), PlanetClass.O)?.value()
		assertTrue(o != null && !o.restyles && (o.shifts[Noises.CONTINENTALNESS.location()] ?: 0.0) < 0.0) { "class O's style isn't the overworld sunk: ${o?.shifts}" }
		val moreMissing = more.values.flatMap { it!!.value().biomes }.filterNot { it in biomes.registryKeySet() }
		assertTrue(moreMissing.isEmpty()) { "classes L, N and P's biomes aren't registered: $moreMissing" }
		succeed()
	}

	/**
	 * Classes L (marginal), P (glacial), N (greenhouse) and D (planetoid) each make their own surface over the
	 * overworld's ground: a few chunks of each made to their features, their tops the style's ground (or what its
	 * features leave on it: sparse plants, snow, ice, lava lakes). And each as it should be: nothing woody on any of
	 * them, next to no open water on a glacial one (its seas frozen), no water at all on a greenhouse one or a
	 * planetoid. Class O's (ocean) is the overworld sunk (its style's climate shift): most of it is sea.
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 900)
	fun GameTestHelper.newStylesMakeTheirSurfaces() {
		val server = level.server
		val left = HashMap<PlanetClass, String>()
		val features = setOf(Blocks.SHORT_GRASS, Blocks.DEAD_BUSH, Blocks.SNOW, Blocks.ICE, Blocks.PACKED_ICE, Blocks.BLUE_ICE, Blocks.LAVA, Blocks.WATER)
		for ((planetClass, name) in listOf(PlanetClass.L to "marginal_test", PlanetClass.P to "glacial_test", PlanetClass.N to "greenhouse_test",
				PlanetClass.D to "planetoid_test", PlanetClass.O to "ocean_test")) {
			val style = PlanetStyles.of(server.registryAccess(), planetClass)!!
			val planet = PlanetSurfaces.level(server, name, small(), style)
			val ground = (style.value().layers.values + listOfNotNull(style.value().rubble)).flatMap { it.blocks }.toSet()
			var columns = 0; var styled = 0; var woody = 0; var openWater = 0
			val tops = HashMap<String, Int>()
			// (An ocean world's all over it: any one place may be an island.)
			val apart = if (planetClass == PlanetClass.O) 14 else 1
			for (cx in (-2..1).map { it * apart }) for (cz in (-2..1).map { it * apart }) {
				val chunk = planet.getChunk(cx, cz, ChunkStatus.FEATURES)
				for (x in 0 until 16) for (z in 0 until 16) {
					val y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z)
					val top = chunk.getBlockState(BlockPos(cx * 16 + x, y, cz * 16 + z))
					columns++
					tops.merge(top.block.descriptionId.substringAfterLast('.'), 1, Int::plus)
					if (top.block in ground || top.block in features) styled++
					if (top.`is`(BlockTags.LOGS) || top.`is`(BlockTags.LEAVES)) woody++
					if (top.fluidState.`is`(FluidTags.WATER)) openWater++
				}
			}
			CreateAstronautics.LOGGER.info("Class {} planet: {} of {} tops its style's, {} woody, {} open water; tops {}",
				planetClass.letter, styled, columns, woody, openWater, tops.entries.sortedByDescending { it.value }.take(8))
			PlanetSurfaces.remove(server, name)
			// (An ocean world is the overworld's own surface, sunk: what's to see is how much is sea.)
			if (planetClass == PlanetClass.O) {
				// (A few places of a small planet, so roughly: how much of a whole one's land is oceanWorldHasIslands'.)
				val sea = openWater + (tops["ice"] ?: 0) + (tops["packed_ice"] ?: 0)
				if (sea < columns * 0.4) left[planetClass] = "only $sea of $columns tops are sea: $tops"
			}
			else if (styled <= columns * 0.8) left[planetClass] = "only $styled of $columns tops are its style's: $tops"
			else if (woody > 0) left[planetClass] = "$woody tops are trees"
			else if ((planetClass == PlanetClass.N || planetClass == PlanetClass.D) && openWater > 0) left[planetClass] = "$openWater tops are water"
			// (A glacial world's seas frozen; a little water left at the foot of a ravine open to the sky, deeper than its
			// climate's surface, where the overworld's own biome is.)
			else if (planetClass == PlanetClass.P && openWater > columns / 200) left[planetClass] = "$openWater tops are open water"
		}
		assertTrue(left.isEmpty()) { left.entries.joinToString("; ") { "class ${it.key.letter}: ${it.value}" } }
		succeed()
	}

	/**
	 * `/astronautics planet` (and `/astro`) makes planets (PlanetCommands): one of its own of a class, and a home system
	 * body's (Europa, class P); both listed, each its own level with its own seed; their shapes and seeds saved
	 * (PlanetSurfaces.Data) and read back as they were; then removed.
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 200)
	fun GameTestHelper.planetCommandsMakeAndKeepPlanets() {
		val server = level.server
		val source = server.createCommandSourceStack().withSuppressedOutput()
		server.commands.performPrefixedCommand(source, "astronautics planet create cmd_test k 2048")
		server.commands.performPrefixedCommand(source, "astro planet visit 5.2")
		val planets = PlanetSurfaces.list(server)
		val made = planets["cmd_test"]
		val europa = planets["home_5.2"]
		val seeds = listOf("cmd_test", "home_5.2").map { PlanetSurfaces.seed(PlanetSurfaces.key(it), 0L) }
		// (Saved and read back.)
		val data = PlanetSurfaces.Data().apply { planets.forEach { (name, shape) -> this.planets[name] = shape to PlanetSurfaces.seed(PlanetSurfaces.key(name), 0L) } }
		val back = PlanetSurfaces.Data.load(data.save(CompoundTag(), server.registryAccess()), server.registryAccess())
		CreateAstronautics.LOGGER.info("Planet commands: made {}, Europa {}, seeds {}; saved and read back the same: {}", made, europa, seeds, back.planets == data.planets)
		server.commands.performPrefixedCommand(source, "astro planet remove cmd_test")
		server.commands.performPrefixedCommand(source, "astronautics planet remove home_5.2")
		runAfterDelay(5) {
			assertTrue(made != null && made.side == 2048) { "create made $made" }
			assertTrue(europa != null && europa.side > 100_000) { "visit didn't make Europa's planet at its size: $europa" }
			assertTrue(seeds.distinct().size == 2 && server.overworld().seed !in seeds) { "the planets' seeds aren't their own: $seeds" }
			assertTrue(back.planets == data.planets) { "saved and read back, the planets differ: ${back.planets} vs ${data.planets}" }
			assertTrue(PlanetSurfaces.list(server).keys.none { it == "cmd_test" || it == "home_5.2" }) { "remove left ${PlanetSurfaces.list(server).keys}" }
			succeed()
		}
	}

	/**
	 * An Earth-sized planet has seas between its continents (PlanetNoise.Sampled.continents), in its ground as in its
	 * climate (land where its biomes have it, sea floor where they're ocean), and its noise router the pack's own functions
	 * still: of the classes they were.
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 200)
	fun GameTestHelper.continentsHaveSeasBetween() {
		val access = level.server.registryAccess()
		val settings = access.registryOrThrow(Registries.NOISE_SETTINGS)
			.getOrThrow(NoiseGeneratorSettings.OVERWORLD)
		val side = 8_000_000
		val shape = PlanetNoise.Shape(side / 2)
		fun classes(router: NoiseRouter): Map<String, Int> {
			val found = TreeMap<String, Int>()
			router.mapAll { f -> found.merge(f.javaClass.name, 1, Int::plus); f }
			return found
		}
		val wide = 192
		val high = 96
		val oceans = ArrayList<Double>()
		val largest = ArrayList<Double>()
		var same = true
		var asClimate = 0
		var looked = 0
		for (seed in 1L..6L) {
			val state = RandomState.create(settings, access.lookupOrThrow(Registries.NOISE), seed)
			// (Mapped once first: a pack's own functions may make vanilla's of themselves as they're mapped, whoever asks.)
			val before = classes(state.router().mapAll { it })
			PlanetSurfaces.shape(state, shape, seed)
			val after = classes(state.router())
			if (!before.keys.containsAll(after.keys) && same) CreateAstronautics.LOGGER.info("Planet continents: functions differ: {}", (before.keys + after.keys).filter { it !in before })
			// (None but the pack's own kinds. Not how many: a pack's may fold and unfold as they're mapped.)
			same = same && before.keys.containsAll(after.keys)
			val continents = state.router().continents()
			val land = BooleanArray(wide * high) {
				val x = -side / 2 + ((it % wide + 0.5) / wide * side).toInt()
				val z = -side / 4 + ((it / wide + 0.5) / high * side / 2).toInt()
				continents.compute(DensityFunction.SinglePointContext(x, 0, z)) > -0.15
			}
			// (The ground: solid, or not, at sea level, a cell's height above it for land; where the climate's well either side of a coast.)
			val density = state.router().finalDensity()
			val climate = state.sampler().continentalness()
			for (i in land.indices step 23) {
				val x = -side / 2 + ((i % wide + 0.5) / wide * side).toInt()
				val z = -side / 4 + ((i / wide + 0.5) / high * side / 2).toInt()
				val c = climate.compute(DensityFunction.SinglePointContext(x, 0, z))
				if (c in -0.3..0.1) continue
				looked++
				val solid = density.compute(DensityFunction.SinglePointContext(x, 60, z)) > 0.0
				if (solid == c > 0.0) asClimate++
			}
			val total = land.count { it }
			var most = 0
			for (from in land.indices) {
				if (!land[from]) continue
				val stack = ArrayDeque(listOf(from))
				land[from] = false
				var size = 0
				while (stack.isNotEmpty()) {
					val at = stack.removeLast()
					size++
					val u = at % wide
					val v = at / wide
					for ((a, b) in listOf(u + 1 to v, u - 1 to v, u to v + 1, u to v - 1)) {
						val next = b * wide + a.mod(wide)
						if (b in 0 until high && land[next]) { land[next] = false; stack += next }
					}
				}
				most = maxOf(most, size)
			}
			oceans += 1.0 - total / land.size.toDouble()
			largest += most / total.toDouble()
		}
		CreateAstronautics.LOGGER.info("Planet continents: ocean {}, the largest's share of the land {}, functions as they were {}; the ground as the climate has it at {} of {}",
			oceans.map { "%.2f".format(it) }, largest.map { "%.2f".format(it) }, same, asClimate, looked)
		assertTrue(same) { "the router's functions were replaced" }
		// (Not all: rivers and valleys inland, caves.)
		assertTrue(asClimate > 0.85 * looked) { "the ground is as the climate has it at only $asClimate of $looked" }
		assertTrue(oceans.average() in 0.45..0.85) { "ocean $oceans" }
		assertTrue(largest.average() < 0.7) { "one landmass: $largest" }
		succeed()
	}

	/** A planet warm for its kind has less snow than the usual, one cold for it more, but some mild land left ([PlanetNoise.Shape.warmth]). */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 1200)
	fun GameTestHelper.warmPlanetsHaveLessSnow() {
		val access = level.server.registryAccess()
		val generator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL)
			.overworld().get().generator() as NoiseBasedChunkGenerator
		val side = 8_000_000
		val snowy = listOf(-1.0, 0.0, 1.0).map { warmth ->
			val state = PlanetSurfaces.shape(RandomState.create(generator.generatorSettings().value(), access.lookupOrThrow(Registries.NOISE), 5L),
				PlanetNoise.Shape(side / 2, warmth = warmth), 5L)
			// (Asked for high up: lower's caves', under high land.)
			var snow = 0
			var all = 0
			for (z in -side / 4 until side / 4 step side / 200) for (x in -side / 2 until side / 2 step side / 100) {
				val biome = generator.biomeSource.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(200), QuartPos.fromBlock(z), state.sampler())
				if (biome.`is`(Tags.Biomes.IS_OCEAN)) continue
				all++
				if (biome.value().coldEnoughToSnow(BlockPos(x, 64, z))) snow++
			}
			snow.toDouble() / all
		}
		CreateAstronautics.LOGGER.info("Planet warmth: snowy {} of the land (cold, usual, warm)", snowy)
		assertTrue(snowy[0] > 1.3 * snowy[1] && snowy[1] > 2.0 * snowy[2]) { "snowy: $snowy" }
		assertTrue(snowy[0] < 0.75) { "all snow: $snowy" }
		succeed()
	}

	/** A planet's ground (GuyouMap) meets itself turned half round over its north and south edges, and across its east and west: all the generator asks of its noises, on one Earth's size and a small one. */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 2400)
	fun GameTestHelper.foldedGroundMeetsItself() {
		val access = level.server.registryAccess()
		val generator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL)
			.overworld().get().generator() as NoiseBasedChunkGenerator
		val random = Random(4)
		fun meets(shape: PlanetNoise.Shape) {
			val side = shape.side; val half = shape.half
			val state = PlanetSurfaces.shape(RandomState.create(generator.generatorSettings().value(), access.lookupOrThrow(Registries.NOISE), 5L), shape, 5L)
			val router = state.router()
			val functions = listOf("continents" to router.continents(), "erosion" to router.erosion(), "ridges" to router.ridges(), "temperature" to router.temperature(),
				"vegetation" to router.vegetation(), "depth" to router.depth(), "initial density" to router.initialDensityWithoutJaggedness(), "final density" to router.finalDensity(),
				"floodedness" to router.fluidLevelFloodednessNoise(), "spread" to router.fluidLevelSpreadNoise(), "veins" to router.veinToggle(), "vein ridges" to router.veinRidged())
			val worst = LinkedHashMap<String, Double>()
			val usual = LinkedHashMap<String, Double>()
			repeat(300) {
				val x = random.nextInt(side) - half
				val over = random.nextInt(minOf(4000, side / 8))
				val z = random.nextInt(half) - half / 2
				val y = -40 + random.nextInt(140)
				fun at(function: DensityFunction, x: Int, z: Int) = function.compute(DensityFunction.SinglePointContext(x, y, z))
				for ((name, function) in functions) {
					val off = maxOf(
						abs(at(function, x, -half / 2 - over) - at(function, half - x, -half / 2 + over)),
						abs(at(function, x, half / 2 + over) - at(function, half - x, half / 2 - over)),
						abs(at(function, half + over, z) - at(function, over - half, z)))
					worst.merge(name, off, ::maxOf)
					usual.merge(name, abs(at(function, x, z) - at(function, -x, z)), ::maxOf)
				}
			}
			CreateAstronautics.LOGGER.info("Folded ground {} round: most its edges differ by {}, places by {}", side, worst, usual)
			for ((name, off) in worst) assertTrue(off < 1e-3 * usual.getValue(name)) { "$name differs by $off over an edge (places by ${usual[name]})" }
		}
		meets(PlanetNoise.Shape(4096))
		val side = 8_000_000
		val half = side / 2
		val shape = PlanetNoise.Shape(half)
		meets(shape)
		// (Craters on it, and what's random block by block, too.)
		val craters = PlanetSurfaces.shaped(shape, PlanetStyles.of(level.server.registryAccess(), PlanetClass.D)!!).let { it.craters!!.field(it, 7L) }
		val each = shape.wrapped(RandomSource.create(9L).forkPositional(), 1)
		var pits = 0
		repeat(20_000) {
			val x = random.nextInt(side) - half
			val over = random.nextInt(2000)
			val h = craters.height(x, -half / 2 - over)
			if (abs(h) > 1.0) pits++
			assertTrue(abs(h - craters.height(half - x, -half / 2 + over)) < 1e-6) { "a crater's cut at $x" }
			assertTrue(each.at(x, 5, half / 2 + over).nextLong() == each.at(half - 1 - x, 5, half / 2 - 1 - over).nextLong()) { "ore doesn't meet at $x" }
		}
		assertTrue(pits > 100) { "only $pits places by the edge in craters" }
		// (Wherever a place is past the edges, however far, taken to the one on the map that's the same.)
		var turns = 0
		repeat(2000) {
			val x = random.nextInt(5 * side) - 5L * half; val z = random.nextInt(5 * side) - 5L * half
			val move = shape.onto(x, z)
			val bx = move.blockX(x); val bz = move.blockZ(z)
			if (move.turned) turns++
			assertTrue(shape.within(bx, bz, 1)) { "$x $z taken off the map, to $bx $bz" }
			assertTrue(each.at(x.toInt(), 5, z.toInt()).nextLong() == each.at(bx.toInt(), 5, bz.toInt()).nextLong()) { "$x $z taken to $bx $bz, not the same" }
			val near = shape.near(bx.toDouble(), bz.toDouble(), x.toDouble(), z.toDouble())
			assertTrue(abs(near.x(bx.toDouble()) - x) <= 1.0 && abs(near.z(bz.toDouble()) - z) <= 1.0) { "$bx $bz taken by $near, not to $x $z" }
			assertTrue(move.then(move.back) == MapMove.NONE) { "$move not undone by ${move.back}" }
		}
		assertTrue(turns in 500..1500) { "$turns of 2000 turned" }
		succeed()
	}

	/**
	 * A planet's chunks have the biomes its generator answers with (its globe's and far terrain's), from pole to pole
	 * and across its edges: made from the noise router, those from the climate sampler, its latitudes in both.
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 400)
	fun GameTestHelper.chunksHaveTheirLatitudesBiomes() {
		val server = level.server
		val planet = PlanetSurfaces.level(server, LATITUDES, small())
		val source = planet.chunkSource
		var asked = 0
		val found = HashSet<String>()
		val differ = ArrayList<String>()
		for (x in listOf(-HALF, 0, HALF - 16)) for (z in -HALF / 2 until HALF / 2 step HALF / 16) {
			val chunk = planet.getChunk(x shr 4, z shr 4, ChunkStatus.BIOMES)
			for (y in listOf(-40, 64, 120)) {
				val at = Triple(QuartPos.fromBlock(x + 8), QuartPos.fromBlock(y), QuartPos.fromBlock(z + 8))
				val made = chunk.getNoiseBiome(at.first, at.second, at.third).registeredName
				val answered = source.generator.biomeSource.getNoiseBiome(at.first, at.second, at.third, source.randomState().sampler()).registeredName
				asked++
				found += made
				if (made != answered) differ += "$x $y $z: $made, not $answered"
			}
		}
		PlanetSurfaces.remove(server, LATITUDES)
		CreateAstronautics.LOGGER.info("Planet latitudes: {} of {} places differ; biomes {}", differ.size, asked, found)
		assertTrue(found.size > 1) { "one biome everywhere: $found" }
		assertTrue(differ.isEmpty()) { "${differ.size} of $asked places' biomes aren't the generator's: ${differ.take(5)}" }
		succeed()
	}

	/**
	 * A planet goes round (PlanetSurfaces.edges): its edges are teleporting portals (each half of its north and south ones its own), and an arrow flying
	 * out over the east edge comes in at the west one, still flying east, the same height and as far north.
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 300)
	fun GameTestHelper.planetWrapsRound() {
		val server = level.server
		val planet = PlanetSurfaces.level(server, WRAP, small())
		val portals = GlobalPortalStorage.get(planet).data.filter { it.portalTag == PlanetSurfaces.EDGE_TAG }
		// (Both edges' chunks kept loaded, the arrow thrown once their entities are (they load after the chunk): so it
		// ticks either side. What Immersive Portals carries into a chunk whose entities aren't loaded is lost from the
		// level; a player near an edge has the far side loaded through it.)
		val edges = listOf((HALF - 8) shr 4, (-HALF) shr 4).map { ChunkPos(it, 0) }
		for (c in edges) planet.setChunkForced(c.x, c.z, true)
		var thrown: UUID? = null
		var at = 0L
		onEachTick {
			if (thrown == null) {
				if (!edges.all { planet.areEntitiesLoaded(it.toLong()) }) return@onEachTick
				val arrow = Arrow(EntityType.ARROW, planet)
				arrow.setNoGravity(true)
				arrow.moveTo(HALF - 6.0, 300.0, 5.5)
				arrow.deltaMovement = Vec3(1.0, 0.0, 0.0)
				planet.addFreshEntity(arrow)
				thrown = arrow.uuid
				at = planet.gameTime
				return@onEachTick
			}
			if (planet.gameTime - at < 40) return@onEachTick
			val after = planet.getEntity(thrown!!)
			CreateAstronautics.LOGGER.info("Planet wrap: {} edge portals (teleporting {}); the arrow at {}, moving {}",
				portals.size, portals.all { it.isTeleportable }, after?.position(), after?.deltaMovement)
			for (c in edges) planet.setChunkForced(c.x, c.z, false)
			PlanetSurfaces.remove(server, WRAP)
			assertTrue(portals.size == 6 && portals.all { it.isTeleportable }) { "the planet's edges are ${portals.size} portals" }
			assertTrue(portals.all { it.scale == 1.0 && !it.isTeleportChangesScale }) { "the planet's edges would resize what goes through" }
			assertTrue(after != null) { "the arrow's gone" }
			val where = after!!.position()
			assertTrue(where.x < -HALF + 40 && where.x > -HALF && abs(where.z - 5.5) < 0.5 && abs(where.y - 300.0) < 1.0) { "the arrow's at $where, not just in from the west edge" }
			assertTrue(after.deltaMovement.x > 0.5) { "the arrow's moving ${after.deltaMovement}, not on east" }
			succeed()
		}
	}

	/**
	 * Over the north edge of a ground that folds (StitchedSquare GLOBE) is the same edge, half the ground's half less as far
	 * east, turned half round: an arrow and a ship going north over it come in there going south, with their own ground's
	 * ticking area carried round.
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 4000)
	fun GameTestHelper.foldedEdgeTurnsWhatCrosses() {
		val server = level.server
		val shape = small()
		val planet = PlanetSurfaces.level(server, "fold_test", shape)
		val edge = -HALF / 2
		val ghosts = PlanetWrapTickets.ghosts(shape, Vec3(100.0, 64.0, edge + 8.0), 48.0)
		assertTrue(ghosts == listOf(Vec3(HALF - 100.0, 64.0, edge - 8.0))) { "ghosts $ghosts" }
		val portals = GlobalPortalStorage.get(planet).data.filter { it.portalTag == PlanetSurfaces.EDGE_TAG }
		assertTrue(portals.size == 6) { "${portals.size} portals" }
		val chunks = listOf(100, HALF - 100).flatMap { x -> (-1..1).flatMap { d -> (0..1).map { ChunkPos((x shr 4) + d, (edge shr 4) + it) } } }
		for (c in chunks) planet.setChunkForced(c.x, c.z, true)
		fun ships() = SubLevelContainer.getContainer(planet)?.allSubLevels?.filter { !it.isRemoved }.orEmpty()
		var launched = -1L
		var arrow: UUID? = null
		val track = ArrayList<String>()
		onEachTick {
			if (launched < 0) {
				if (!chunks.all { planet.areEntitiesLoaded(it.toLong()) }) return@onEachTick
				val thrown = Arrow(EntityType.ARROW, planet)
				thrown.setNoGravity(true)
				thrown.moveTo(110.5, 280.0, edge + 6.0)
				thrown.deltaMovement = Vec3(0.0, 0.0, -0.5)
				planet.addFreshEntity(thrown)
				arrow = thrown.uuid
				// (Three blocks north to south, the northmost gold: which way round it is after.)
				val blocks = (0 until 3).map { BlockPos(100, 300, edge + 10 + it) }
				blocks.forEach { planet.setBlockAndUpdate(it, (if (it == blocks[0]) Blocks.GOLD_BLOCK else Blocks.STONE).defaultBlockState()) }
				val ship = SubLevelAssemblyHelper.assembleBlocks(planet, blocks[1], blocks,
					BoundingBox3i(blocks.first(), blocks.last()))
				requireNotNull(RigidBodyHandle.of(ship)) { "the ship has no body" }
					.addLinearAndAngularVelocity(Vector3d(0.0, 0.0, -20.0), Vector3d())
				launched = planet.gameTime
				return@onEachTick
			}
			val t = planet.gameTime - launched
			if (t % 5 == 0L) track += "t=$t " + ships().joinToString { "%.1f,%.1f,%.1f".format(it.logicalPose().position().x, it.logicalPose().position().y, it.logicalPose().position().z) }
			val arrived = ships().firstOrNull { it.logicalPose().position().x > HALF / 2 }
			if ((arrived == null || t < 45) && t < 200) return@onEachTick
			val after = planet.getEntity(arrow!!)
			val velocity = arrived?.let { RigidBodyHandle.of(it)?.getLinearVelocity(Vector3d()) }
			// (What was its north, now.)
			val bow = arrived?.logicalPose()?.orientation()?.transform(Vector3d(0.0, 0.0, -1.0))
			val place = arrived?.logicalPose()?.position()?.let { Vector3d(it) }
			CreateAstronautics.LOGGER.info("Over the fold: ship {}, moving {}, its bow {}; the arrow at {} moving {}; {}", place, velocity, bow, after?.position(), after?.deltaMovement, track.joinToString(" | "))
			val all = ships()
			for (ship in all) SubLevelContainer.getContainer(planet)?.removeSubLevel(ship, SubLevelRemovalReason.REMOVED)
			for (c in chunks) planet.setChunkForced(c.x, c.z, false)
			PlanetSurfaces.remove(server, "fold_test")
			assertTrue(after != null && abs(after.x - (HALF - 110.5)) < 0.5 && after.z > edge && after.deltaMovement.z > 0.2) { "the arrow's at ${after?.position()} moving ${after?.deltaMovement}" }
			assertTrue(place != null && abs(place.x - (HALF - 100.5)) < 1.5 && place.z > edge) { "the ship's at $place" }
			assertTrue(all.size == 1) { "${all.size} ships after the crossing" }
			assertTrue(velocity!!.z > 5.0 && bow!!.z > 0.9) { "the ship's moving $velocity, its bow $bow: not turned round" }
			succeed()
		}
	}

	/**
	 * An ocean world (class O, its continents sunk by its style's shift) is nearly all sea but not all: across a whole
	 * planet of 8192 blocks, its ground (from the noise, a 64 by 64 grid) is above the sea at a few places in a hundred
	 * to a quarter of them: islands, not continents, nor none.
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 600)
	fun GameTestHelper.oceanWorldHasIslands() {
		val server = level.server
		val style = PlanetStyles.of(server.registryAccess(), PlanetClass.O)!!
		val side = 8192
		val planet = PlanetSurfaces.level(server, "ocean_islands_test", PlanetNoise.Shape(side / 2), style, 12345L)
		val source = planet.chunkSource
		var land = 0
		var points = 0
		for (i in 0 until 64) for (j in 0 until 64) {
			val x = -side / 2 + i * side / 64 + 32
			val z = -side / 4 + j * side / 128 + 32
			points++
			if (source.generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, planet, source.randomState()) > source.generator.seaLevel) land++
		}
		CreateAstronautics.LOGGER.info("Ocean world: {} of {} points land", land, points)
		PlanetSurfaces.remove(server, "ocean_islands_test")
		assertTrue(land > points / 100 && land < points / 4) { "$land of $points points are land" }
		succeed()
	}

	/**
	 * A ship goes round a planet too: a Sable ship launched east over the east edge comes in at the west one (Immersive
	 * Portals' ships through portals, PlanetSurfaces.edges' being teleporting ones), still heading east.
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 400)
	fun GameTestHelper.shipWrapsRound() {
		val server = level.server
		val planet = PlanetSurfaces.level(server, SHIP_WRAP, small())
		val edges = listOf((HALF - 16) shr 4, (HALF - 1) shr 4, (-HALF) shr 4, (-HALF + 16) shr 4).distinct().map { ChunkPos(it, 0) }
		for (c in edges) planet.setChunkForced(c.x, c.z, true)
		fun ships() = SubLevelContainer.getContainer(planet)?.allSubLevels?.filter { !it.isRemoved }.orEmpty()
		var launched = -1L
		val track = ArrayList<String>()
		onEachTick {
			if (launched < 0) {
				if (!edges.all { planet.areEntitiesLoaded(it.toLong()) }) return@onEachTick
				val blocks = (0 until 3).map { BlockPos(HALF - 14 + it, 300, 5) }
				blocks.forEach { planet.setBlockAndUpdate(it, Blocks.STONE.defaultBlockState()) }
				val ship = SubLevelAssemblyHelper.assembleBlocks(planet, blocks[1], blocks,
					BoundingBox3i(blocks.first(), blocks.last()))
				requireNotNull(RigidBodyHandle.of(ship)) { "the ship has no body" }
					.addLinearAndAngularVelocity(Vector3d(20.0, 0.0, 0.0), Vector3d())
				launched = planet.gameTime
				return@onEachTick
			}
			val t = planet.gameTime - launched
			if (t % 5 == 0L) track += "t=$t " + ships().joinToString { "%.1f,%.1f,%.1f".format(it.logicalPose().position().x, it.logicalPose().position().y, it.logicalPose().position().z) }
			val arrived = ships().firstOrNull { val p = it.logicalPose().position(); p.x < -HALF + 60 && p.x > -HALF }
			if (arrived == null && t < 200) return@onEachTick
			CreateAstronautics.LOGGER.info("Ship wrap: {}", track.joinToString(" | "))
			val velocity = arrived?.let { RigidBodyHandle.of(it)?.getLinearVelocity(Vector3d()) }
			val all = ships()
			for (ship in all) SubLevelContainer.getContainer(planet)?.removeSubLevel(ship, SubLevelRemovalReason.REMOVED)
			for (c in edges) planet.setChunkForced(c.x, c.z, false)
			PlanetSurfaces.remove(server, SHIP_WRAP)
			assertTrue(arrived != null) { "no ship came in at the west edge: ${track.lastOrNull()}" }
			assertTrue(all.size == 1) { "${all.size} ships after the crossing" }
			assertTrue(velocity != null && velocity.x > 5.0) { "the ship's moving $velocity, not on east" }
			succeed()
		}
	}

	/**
	 * A planetoid's craters (its style's, Craters) are in its ground as they're meant to be: against the same planet
	 * without them (the same seed and shape, no style: its style only changes what its ground's made of), its ground
	 * (from the noise, a grid over a 2048-block square) is lower or higher by the craters' field there, to within a few
	 * blocks; and there are craters to see, deep ones among them.
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 600)
	fun GameTestHelper.planetoidHasCraters() {
		val server = level.server
		val style = PlanetStyles.of(server.registryAccess(), PlanetClass.D)!!
		val seed = 424242L
		val shape = PlanetSurfaces.shaped(PlanetNoise.Shape(4096), style)
		val cratered = PlanetSurfaces.level(server, "crater_test", shape, style, seed)
		val bare = PlanetSurfaces.level(server, "crater_base_test", shape.copy(craters = null), null, seed)
		val field = shape.craters!!.field(shape, seed)
		fun ground(planet: ServerLevel, x: Int, z: Int) =
			planet.chunkSource.generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, planet, planet.chunkSource.randomState())
		val misses = ArrayList<Double>()
		var deep = 0
		var points = 0
		for (i in 0 until 64) for (j in 0 until 64) {
			val x = -1024 + i * 32 + 7
			val z = -1024 + j * 32 + 11
			val h = field.height(x, z)
			points++
			if (h < -12.0) deep++
			if (abs(h) > 6.0) misses += abs(ground(cratered, x, z) - ground(bare, x, z) - h)
		}
		misses.sort()
		val median = misses.getOrNull(misses.size / 2) ?: Double.NaN
		CreateAstronautics.LOGGER.info("Planetoid craters: {} of {} points in a crater 12+ blocks deep; where the field's 6+ blocks ({} points), the ground's off it by a median {}, 90th percentile {}",
			deep, points, misses.size, median, misses.getOrNull(misses.size * 9 / 10))
		PlanetSurfaces.remove(server, "crater_test")
		PlanetSurfaces.remove(server, "crater_base_test")
		assertTrue(deep > points / 50) { "only $deep of $points points in a deep crater" }
		assertTrue(misses.size > 100 && median < 3.0) { "the ground's off the craters' field by a median $median at ${misses.size} points" }
		succeed()
	}

	/**
	 * Ice caps (PlanetNoise.Cap): on Mars, its poles are its cap's biome and nowhere below 60° is, nor on the Moon; on Earth, warm
	 * for its kind or cold, its poles are snowy, and the farther its caps come the colder it is.
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 1200)
	fun GameTestHelper.icecapsAreAtThePoles() {
		val access = level.server.registryAccess()
		val overworld = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL)
			.overworld().get().generator() as NoiseBasedChunkGenerator
		val side = 4_000_000
		/** How much of the ground, by tens of degrees from the equator, is icy. */
		fun icy(planetClass: PlanetClass, warmth: Double): List<Double> {
			val style = PlanetStyles.of(access, planetClass)!!
			val shape = PlanetSurfaces.shaped(PlanetNoise.Shape(side / 2, warmth = warmth), style)
			assertTrue(shape.cap != null) { "class ${planetClass.letter} has no caps" }
			val state = PlanetSurfaces.shape(RandomState.create(overworld.generatorSettings().value(), access.lookupOrThrow(Registries.NOISE), 5L), shape, 5L)
			val biomes = if (style.value().restyles) PlanetBiomeSource(overworld.biomeSource, style, access.lookupOrThrow(Registries.BIOME)) else overworld.biomeSource
			val ice = IntArray(9); val all = IntArray(9)
			val bare = HashMap<String, Int>()
			for (z in -side / 4 until side / 4 step side / 200) for (x in -side / 2 until side / 2 step side / 200) {
				val band = (toDegrees(abs(PlanetNoise.latitude(shape, x.toDouble(), z.toDouble()))) / 10.0).toInt().coerceAtMost(8)
				val biome = biomes.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(200), QuartPos.fromBlock(z), state.sampler())
				all[band]++
				if (style.value().frozen?.let { biome.`is`(it) } ?: (biome.`is`(Tags.Biomes.IS_ICY) || biome.`is`(Tags.Biomes.IS_SNOWY) || "frozen" in biome.registeredName)) ice[band]++
				else if (band == 8) bare.merge(biome.registeredName, 1, Int::plus)
			}
			CreateAstronautics.LOGGER.info("Ice caps: class {} ({}), past 80° not icy: {}", planetClass.letter, warmth, bare)
			return List(9) { ice[it] / all[it].toDouble() }
		}
		val mars = icy(PlanetClass.K, 0.0); val moon = icy(PlanetClass.D, 0.0); val marginal = icy(PlanetClass.L, 0.0)
		val earth = icy(PlanetClass.M, 0.0); val cold = icy(PlanetClass.M, -1.0); val warm = icy(PlanetClass.M, 1.0)
		CreateAstronautics.LOGGER.info("Ice caps, by tens of degrees: Mars {}, Moon {}, marginal {}, Earth {}, cold {}, warm {}",
			*listOf(mars, moon, marginal, earth, cold, warm).map { l -> l.map { "%.2f".format(it) } }.toTypedArray())
		assertTrue(mars[8] > 0.9 && mars.take(6).all { it == 0.0 }) { "Mars: $mars" }
		assertTrue(moon.take(7).all { it == 0.0 }) { "the Moon: $moon" }
		assertTrue(marginal[8] > 0.9 && marginal.take(5).all { it == 0.0 }) { "marginal: $marginal" }
		assertTrue(earth[8] > 0.8) { "Earth: $earth" }
		assertTrue(cold[6] > earth[6] && earth[7] > warm[7]) { "cold $cold, usual $earth, warm $warm" }
		succeed()
	}

	/** The Moon's land (without its craters) rolls gently, and Mars's is between it and the overworld's hills, on a ground of the same size ([PlanetNoise.Shape.relief]). */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 1200)
	fun GameTestHelper.moonsLandIsGentle() {
		val access = level.server.registryAccess()
		val overworld = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL)
			.overworld().get().generator() as NoiseBasedChunkGenerator
		val side = 2_180_096
		val moon = PlanetSurfaces.shaped(PlanetNoise.Shape(side / 2), PlanetStyles.of(access, PlanetClass.D)).copy(craters = null)
		/** How much the ground rises, of a block a block, over 16 blocks: usually, and at the steepest twentieth of places. */
		fun steepness(shape: PlanetNoise.Shape): Pair<Double, Double> {
			val state = PlanetSurfaces.shape(RandomState.create(overworld.generatorSettings().value(), access.lookupOrThrow(Registries.NOISE), 5L), shape, 5L)
			val random = Random(7)
			val rises = List(400) {
				val x = random.nextInt(side) - side / 2; val z = random.nextInt(side / 2) - side / 4
				fun at(x: Int) = overworld.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, state)
				abs(at(x + 16) - at(x)) / 16.0
			}.sorted()
			return rises.average() to rises[rises.size * 19 / 20]
		}
		val gentle = steepness(moon); val hilly = steepness(moon.copy(relief = 1.0))
		val open = steepness(moon.copy(shifts = moon.shifts - Noises.CAVE_ENTRANCE.location()))
		CreateAstronautics.LOGGER.info("Moon's land, its caves open: rises {} ({})", open.first, open.second)
		val mars = steepness(moon.copy(relief = PlanetStyles.of(access, PlanetClass.K)!!.value().relief))
		CreateAstronautics.LOGGER.info("Moon's land: rises {} (its steepest twentieth over {}); Mars's {} ({}); as hilly as the overworld, {} ({})", gentle.first, gentle.second, mars.first, mars.second, hilly.first, hilly.second)
		assertTrue(gentle.first < 0.6 * hilly.first && gentle.second < 0.35) { "rises $gentle, the overworld's $hilly" }
		assertTrue(mars.first < 0.8 * hilly.first) { "Mars rises $mars, the overworld's $hilly" }
		succeed()
	}

	/**
	 * Ground read a column at a time keeping what's the same all the way up it (ColumnNoise) is the generator's own, on a world with
	 * craters and one without, a big one and a small: as solid at every height, the same climate, as high roughly, and the same
	 * blocks put on it, whether its columns are taken to be apart or not. How long each way takes, logged.
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 6000)
	fun GameTestHelper.columnsKeptAreTheGenerators() {
		val access = level.server.registryAccess()
		val biomes = access.registryOrThrow(Registries.BIOME)
		val overworld = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL)
			.overworld().get().generator() as NoiseBasedChunkGenerator
		val settings = overworld.generatorSettings().value()
		val side = 2_180_096
		val planet = PlanetNoise.Shape(side / 2)
		val kinds = mapOf("a moon" to PlanetSurfaces.shaped(planet, PlanetStyles.of(access, PlanetClass.D)), "a planet" to planet, "a small one" to PlanetNoise.Shape(2048))
		for ((kind, shape) in kinds) {
			val state = PlanetSurfaces.shape(RandomState.create(settings, access.lookupOrThrow(Registries.NOISE), 5L), shape, 5L)
			val sampler = ColumnSampler(overworld, state)
			val kept = sampler.noise!!
			val probe = SurfaceProbe.of(sampler, biomes)!!
			val apart = SurfaceProbe.of(sampler, biomes, apart = true)!!
			val chunk = NoiseChunk.forChunk(level.getChunk(0, 0), state, DensityFunctions.BeardifierMarker.INSTANCE, settings,
				{ _, _, _ -> Aquifer.FluidStatus(overworld.seaLevel, settings.defaultFluid()) }, Blender.empty())
			val random = Random(11)
			val density = state.router().finalDensity()
			var own = 0L; var ours = 0L
			repeat(300) {
				// (On chunks' corners, as far tiles' are; far enough from chunk 0, 0 that its caches have no part.)
				val x = (random.nextInt(shape.side / 16) - shape.side / 32) * 16; val z = (random.nextInt(shape.sideZ / 16) - shape.sideZ / 32) * 16
				val at = (-56..248 step 16).map { DensityFunction.SinglePointContext(x, it, z) }
				val a = System.nanoTime()
				val solid = at.map { density.compute(it) }
				val climate = state.sampler().sample(x shr 2, 16, z shr 2)
				val b = System.nanoTime()
				val solidKept = at.map { kept.density.compute(it) }
				val climateKept = kept.climate.sample(x shr 2, 16, z shr 2)
				own += b - a; ours += System.nanoTime() - b
				assertTrue(solid == solidKept) { "$kind at $x, $z: solid $solid, kept $solidKept" }
				assertTrue(climate == climateKept) { "$kind at $x, $z: climate $climate, kept $climateKept" }
				if (abs(x) > 64 || abs(z) > 64) assertTrue(chunk.preliminarySurfaceLevel(x, z) == probe.rough(x, z)) { "$kind at $x, $z: roughly ${chunk.preliminarySurfaceLevel(x, z)}, kept ${probe.rough(x, z)}" }
				val column = sampler.sample(x, z, intArrayOf(96))
				fun blocks(p: SurfaceProbe) = p.layers(x, z, column.top, column.fluid != null, column.fluidTop, 0.0, 0.0).let { listOf(it.top, it.under, it.deep) }
				assertTrue(blocks(probe) == blocks(apart)) { "$kind at $x, $z: ${blocks(probe)}, apart ${blocks(apart)}" }
			}
			CreateAstronautics.LOGGER.info("Columns kept: {}: {} us a column at twenty heights and its climate, {} without", kind, ours / 300_000, own / 300_000)
		}
		succeed()
	}

	/** Regolith's recipes are there and come out as they should: four of any make gravel, and each can be washed. */
	@GameTest(template = SMALL, batch = "astronautics_planet")
	fun GameTestHelper.regolithIsGoodForGravel() {
		val recipes = level.recipeManager
		val stacks = AstronauticsBlocks.REGOLITH_ITEMS.map { ItemStack(it.get()) }
		val made = recipes.getRecipeFor(RecipeType.CRAFTING, CraftingInput.of(2, 2, stacks), level)
		assertTrue(made.isPresent && made.get().value().getResultItem(level.registryAccess()).`is`(Blocks.GRAVEL.asItem())) { "four regolith make $made" }
		for (stack in stacks) {
			val id = CreateAstronautics.id("splashing/" + BuiltInRegistries.ITEM.getKey(stack.item).path)
			val wash = recipes.byKey(id).orElse(null)?.value()
			assertTrue(wash != null && wash.ingredients.any { it.test(stack) }) { "$id is $wash" }
		}
		succeed()
	}

	/**
	 * The Moon's craters over all of it (Craters' field, places picked evenly over its globe): lava in some of it, as much as
	 * is to be, and fresh rubble in a little; the same either side of a fold, lava and rubble too; and nowhere cut: a block on,
	 * the ground's never more than a few higher or lower, by the corners its ground turns about least of all. And what its ground's
	 * patches are by (PlanetStyles.GROUND) is spread as its mixes take it to be, so its blocks are in the shares they're given.
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 600)
	fun GameTestHelper.moonsCratersAreWhole() {
		val server = level.server
		val style = PlanetStyles.of(server.registryAccess(), PlanetClass.D)!!
		val side = 2_180_096
		val shape = PlanetSurfaces.shaped(PlanetNoise.Shape(side / 2), style)
		val field = shape.craters!!.field(shape, 77L)
		val random = Random(3)
		var lava = 0; var fresh = 0; var low = 0.0; var high = 0.0; var step = 0.0; var where = ""
		val places = 60_000
		val at = DoubleArray(2)
		fun walk(x: Int, z: Int) {
			val off = maxOf(abs(field.height(x + 1, z) - field.height(x, z)), abs(field.height(x, z + 1) - field.height(x, z)))
			if (off > step) { step = off; where = "$x, $z" }
		}
		val started = System.nanoTime()
		repeat(places) {
			val up = 2.0 * random.nextDouble() - 1.0
			val turn = 2.0 * PI * random.nextDouble()
			val across = sqrt(1.0 - up * up)
			shape.globe.toGround(across * cos(turn), across * sin(turn), up, at)
			val x = floor(at[0]).toInt(); val z = floor(at[1]).toInt()
			val h = field.height(x, z)
			low = minOf(low, h); high = maxOf(high, h)
			if (field.lava(x, z)) lava++
			if (field.fresh(x, z) > 0.5) fresh++
			walk(x, z)
		}
		val each = (System.nanoTime() - started) / 3 / places
		// (Along lines through a corner, a block at a time and a stride between: where craters on the globe and the ground's meet.)
		repeat(60_000) {
			val out = random.nextDouble() * 0.36 * side / 4
			val turn = 2.0 * PI * random.nextDouble()
			walk((side / 4 + out * cos(turn)).toInt(), (side / 8 + out * sin(turn)).toInt())
		}
		var apart = 0.0
		repeat(20_000) {
			val x = random.nextInt(side) - side / 2
			val over = random.nextInt(30_000)
			val there = side / 2 - 1 - x; val edge = -side / 4
			apart = maxOf(apart, abs(field.height(x, edge - 1 - over) - field.height(there + 1, edge + 1 + over)), abs(field.fresh(x, edge - 1 - over) - field.fresh(there + 1, edge + 1 + over)))
		}
		val state = RandomState.create(NoiseGeneratorSettings.dummy(),
			server.registryAccess().lookupOrThrow(Registries.NOISE), 5L)
		val noise = state.getOrCreateNoise(PlanetStyles.GROUND)
		val values = DoubleArray(40_000) { noise.getValue(random.nextInt(4_000_000).toDouble(), 0.0, random.nextInt(4_000_000).toDouble()) }
		val spread = sqrt(values.sumOf { it * it } / values.size)
		CreateAstronautics.LOGGER.info("Moon's craters: {} of it lava, {} fresh rubble, from {} to {} blocks; at most {} a block (at {}); {} apart over a fold; {} ns a column; its patches' noise spread {}",
			lava / places.toDouble(), fresh / places.toDouble(), low, high, step, where, apart, each, spread)
		assertTrue(lava in places / 20..places * 3 / 10) { "$lava of $places are lava" }
		assertTrue(fresh in places / 200..places / 8) { "$fresh of $places are rubble" }
		assertTrue(step < 6.0) { "the ground's $step up or down in a block at $where" }
		assertTrue(apart < 1e-6) { "it's $apart apart over a fold" }
		assertTrue(abs(spread - PlanetStyles.Mix.SPREAD) < 0.04) { "the patches' noise is spread by $spread" }
		succeed()
	}

	/**
	 * A moon that keeps one side to its planet has its seas of lava there (Craters): whatever its seed, about its ground's
	 * middle as a whole, and hardly any on its far side. Of the home system's, the Moon's one and Mercury and Vulkan aren't;
	 * and a world that isn't has them anywhere, as many in one half as the other over a few seeds.
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 600)
	fun GameTestHelper.lockedMoonsSeasFaceTheirPlanet() {
		val galaxy = GalaxyWorld.of(level.server)
		val bodies = SystemDimensions.play(galaxy.system(galaxy.home)).bodies
		val facing = bodies.filter { it.body != null && !it.body!!.build.giant && GlobeMaps.shapeOf(it).faces }.map { it.name }
		assertTrue("Moon" in facing && listOf("Mercury", "Venus", "Earth", "Mars", "Vulkan").none { it in facing }) { "seas gathered on $facing" }
		val moon = PlanetSurfaces.shaped(GlobeMaps.shapeOf(bodies.single { it.name == "Moon" }), PlanetStyles.of(level.server.registryAccess(), PlanetClass.D)!!)
		val at = DoubleArray(2)
		// (How much of the half round the middle's lava, how much of the other, and how far off the middle it is as a whole, in degrees.)
		fun seas(shape: PlanetNoise.Shape, seed: Long): Triple<Double, Double, Double> {
			val field = shape.craters!!.field(shape, seed)
			val random = Random(seed)
			val places = 6_000
			var near = 0; var far = 0; var x = 0.0; var y = 0.0; var z = 0.0
			repeat(places) {
				val up = 2.0 * random.nextDouble() - 1.0
				val turn = 2.0 * PI * random.nextDouble()
				val across = sqrt(1.0 - up * up)
				shape.globe.toGround(across * cos(turn), across * sin(turn), up, at)
				if (!field.lava(floor(at[0]).toInt(), floor(at[1]).toInt())) return@repeat
				if (across * cos(turn) > 0.0) near++ else far++
				x += across * cos(turn); y += across * sin(turn); z += up
			}
			return Triple(near * 2.0 / places, far * 2.0 / places, toDegrees(acos(x / sqrt(x * x + y * y + z * z))))
		}
		val gathered = (1L..12L).map { seas(moon, it * 7919L) }
		val anywhere = (1L..12L).map { seas(moon.copy(faces = false), it * 7919L) }
		CreateAstronautics.LOGGER.info("Seas: a locked moon's (near side, far side, degrees off): {}; another world's: {}",
			gathered.joinToString { "%.2f %.2f %.0f".format(it.first, it.second, it.third) }, anywhere.joinToString { "%.2f %.2f %.0f".format(it.first, it.second, it.third) })
		assertTrue(gathered.all { it.first > 0.1 && it.second < 0.04 && it.third < 15.0 }) { "a locked moon's seas: $gathered" }
		assertTrue(anywhere.sumOf { it.first } / anywhere.sumOf { it.second } in 0.5..2.0) { "another world's seas: $anywhere" }
		succeed()
	}

	/**
	 * A player's ticking area goes round a planet (PlanetWrapTickets): its ghosts are over the
	 * edges it's near and none in the middle; held near the east edge (its own chunks loaded there, as a player's are),
	 * the ground just in from the west edge ticks, with nothing else loading it; and an arrow thrown over the east edge
	 * comes in there and flies on.
	 */
	// (Time enough for its edges' chunks to be made, late in a full run on a busy machine: it waits on them, and a server
	// that's fallen behind runs hundreds of ticks at once.)
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 4000)
	fun GameTestHelper.tickingAreaGoesRound() {
		val server = level.server
		val shape = small()
		val reach = (server.playerList.simulationDistance + 2) * 16.0
		val middle = PlanetWrapTickets.ghosts(shape, Vec3(0.0, 64.0, 0.0), reach)
		val corner = PlanetWrapTickets.ghosts(shape, Vec3(HALF - 8.0, 64.0, HALF / 2 - 8.0), reach)
		assertTrue(middle.isEmpty() && Vec3(-HALF - 8.0, 64.0, HALF / 2 - 8.0) in corner && Vec3(8.0, 64.0, HALF / 2 + 8.0) in corner) { "ghosts in the middle $middle, at the corner $corner" }
		val planet = PlanetSurfaces.level(server, TICKING, shape)
		val east = ChunkPos((HALF - 8) shr 4, 0)
		val west = BlockPos(-HALF + 6, 300, 5)
		val before = planet.isPositionEntityTicking(west)
		planet.setChunkForced(east.x, east.z, true)
		val holder = UUID.randomUUID()
		// (A small area, so the test isn't waiting on a player's whole area's chunks being made: its ghost's at the
		// chunk 2 out past the west edge, ticking 2 chunks round, the edge's chunk among them.)
		PlanetWrapTickets.hold(planet, Vec3(HALF - 20.0, 300.0, 5.0), holder, distance = 4)
		var thrown: UUID? = null
		var at = 0L
		var ticking = false
		onEachTick {
			if (thrown == null) {
				ticking = planet.isPositionEntityTicking(west)
				if (!ticking || !planet.areEntitiesLoaded(east.toLong())) return@onEachTick
				val arrow = Arrow(EntityType.ARROW, planet)
				arrow.setNoGravity(true)
				arrow.moveTo(HALF - 6.0, 300.0, 5.5)
				arrow.deltaMovement = Vec3(1.0, 0.0, 0.0)
				planet.addFreshEntity(arrow)
				thrown = arrow.uuid
				at = planet.gameTime
				return@onEachTick
			}
			if (planet.gameTime - at < 40) return@onEachTick
			val after = planet.getEntity(thrown!!)
			CreateAstronautics.LOGGER.info("Ticking area round: west edge ticking before {}, held {}; the arrow at {}", before, ticking, after?.position())
			PlanetWrapTickets.release(server, holder)
			planet.setChunkForced(east.x, east.z, false)
			PlanetSurfaces.remove(server, TICKING)
			assertTrue(!before) { "the west edge ticked before anything held it" }
			assertTrue(after != null && after.position().x > -HALF + 5 && after.position().x < -HALF + 60) { "the arrow's at ${after?.position()}" }
			succeed()
		}
	}

	/**
	 * A planet has a world border of its own (PlanetSurfaces.border): round its square, two chunks past its edges (so
	 * nothing wanders off past them, should its portals not carry it), and not the overworld's: the overworld's
	 * changing doesn't move it.
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 100)
	fun GameTestHelper.planetHasItsOwnBorder() {
		val server = level.server
		val planet = PlanetSurfaces.level(server, BORDER, small())
		val border = planet.worldBorder
		val overworld = server.overworld().worldBorder
		val was = overworld.size
		overworld.size = 5000.0
		val after = border.size
		overworld.size = was
		CreateAstronautics.LOGGER.info("Planet border: centre {}, {}; size {} (the overworld's set to 5000: {})", border.centerX, border.centerZ, border.size, after)
		PlanetSurfaces.remove(server, BORDER)
		assertTrue(border.centerX == 0.0 && border.centerZ == 0.0 && border.size == 2.0 * HALF + 2 * PlanetSurfaces.BORDER_MARGIN) { "the border's at ${border.centerX}, ${border.centerZ}, ${border.size} across" }
		assertTrue(border.isWithinBounds(BlockPos(HALF + 20, 64, 0)) && !border.isWithinBounds(BlockPos(HALF + 40, 64, 0))) { "the border doesn't stand two chunks past the edge" }
		assertTrue(after == 2.0 * HALF + 2 * PlanetSurfaces.BORDER_MARGIN) { "the planet's border followed the overworld's to $after" }
		succeed()
	}

	/**
	 * Vulkan's surface (the nether) is an eighth of Earth's (the overworld's) across, the nether's coordinate scale, so
	 * nether portals near one's seam lead near the other's and the two squares wrap together; both on the 16-block grid
	 * whole (GlobeMaps.shapeOf).
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 20)
	fun GameTestHelper.vulkanIsAnEighthOfEarth() {
		val galaxy = GalaxyWorld.of(level.server)
		val bodies = SystemDimensions.play(galaxy.system(galaxy.home)).bodies
		val earth = GlobeMaps.shapeOf(bodies.single { it.body?.overworld == true })
		val vulkan = GlobeMaps.shapeOf(bodies.single { it.body?.nether == true })
		CreateAstronautics.LOGGER.info("Earth's surface {} across, Vulkan's {}", earth.side, vulkan.side)
		assertTrue(vulkan.side * 8 == earth.side && earth.side % 256 == 0) { "Earth's ${earth.side} across, Vulkan's ${vulkan.side}" }
		succeed()
	}

	/**
	 * A body's surface comes from the galaxy (PlanetSurfaces.surface, plan): Earth's is the overworld, Vulkan's the
	 * nether, a giant's none; Mars's its own level, made of its plan (the shape and seed its globe's map is sampled
	 * with: what you land on is what the globe shows), and the same level again when asked again.
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 100)
	fun GameTestHelper.surfacesComeFromTheGalaxy() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val home = galaxy.home.id
		val bodies = galaxy.system(galaxy.home).planets
		fun named(name: String) = bodies.single { it.name == name }
		val earth = PlanetSurfaces.surface(server, home, named("Earth"))
		val vulkan = PlanetSurfaces.surface(server, home, named("Vulkan"))
		val jupiter = PlanetSurfaces.surface(server, home, named("Jupiter"))
		val marsPlan = PlanetSurfaces.plan(server, home, named("Mars"))!!
		val mars = PlanetSurfaces.surface(server, home, named("Mars"))
		val again = PlanetSurfaces.surface(server, home, named("Mars"))
		val saved = PlanetSurfaces.list(server)[marsPlan.name]
		val seed = PlanetSurfaces.seed(PlanetSurfaces.key(marsPlan.name), 0L)
		CreateAstronautics.LOGGER.info("Surfaces from the galaxy: Earth {}, Vulkan {}, Jupiter {}, Mars {} ({} across, seed {})",
			earth?.dimension()?.location(), vulkan?.dimension()?.location(), jupiter, mars?.dimension()?.location(), saved?.side, seed)
		PlanetSurfaces.remove(server, marsPlan.name)
		assertTrue(earth == server.overworld() && vulkan == server.getLevel(Level.NETHER) && jupiter == null) { "Earth $earth, Vulkan $vulkan, Jupiter $jupiter" }
		assertTrue(mars != null && mars === again && mars.dimension() == PlanetSurfaces.key(marsPlan.name)) { "Mars's surface is $mars, then $again" }
		assertTrue(saved == marsPlan.shape && seed == marsPlan.seed) { "Mars's level is $saved, seed $seed; its plan ${marsPlan.shape}, seed ${marsPlan.seed}" }
		succeed()
	}

	private companion object {
		const val STYLED = "styled_test"
		const val STRUCTURES = "structure_test"
		const val NAME = "seam_test"
		const val WRAP = "wrap_test"
		const val LATITUDES = "latitudes_test"
		const val SHIP_WRAP = "ship_wrap_test"
		const val TICKING = "ticking_wrap_test"
		const val BORDER = "border_test"
		const val HALF = 512
		const val REMOVED = "gametest_removed"

		/** A planet [HALF] blocks either way from its middle, half that north and south. */
		fun small() = PlanetNoise.Shape(HALF, climateScale = 4.0, biomeScale = 4.0)
	}

	/**
	 * A point of interest a chunk left for a planet's level, come to once the level's removed, is passed over: it isn't
	 * waited for from storage that's closed (on a thread of its own here, as the server's would never come back).
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 4000)
	fun GameTestHelper.removedPlanetTakesNoMore() {
		val server = level.server
		val planet = PlanetSurfaces.level(server, REMOVED, small())
		val key = planet.dimension()
		PlanetSurfaces.remove(server, REMOVED)
		var late: CompletableFuture<Void>? = null
		var since = 0L
		onEachTick {
			if (server.getLevel(key) != null) return@onEachTick
			val adding = late ?: CompletableFuture<Void>().also { done ->
				late = done
				since = System.nanoTime()
				val bed = PoiTypes.forState(Blocks.RED_BED.defaultBlockState()
					.setValue(BedBlock.PART, BedPart.HEAD)).get()
				Thread { planet.poiManager.add(BlockPos(5, 70, 5), bed); done.complete(null) }.apply { isDaemon = true }.start()
			}
			if (adding.isDone) succeed()
			else assertTrue(System.nanoTime() - since < 10_000_000_000L) { "a removed level's still waiting to add a bed after 10 s" }
		}
	}

	/**
	 * A new world's players start on land, whatever its seed (PlanetSpawn), with whichever packs are in: the overworld as
	 * a new world has it, made for Earth's shape, from the place the game finds near the map's middle.
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 1200)
	fun GameTestHelper.spawnsOnLand() {
		val access = level.server.registryAccess()
		val generator = access.registryOrThrow(Registries.WORLD_PRESET)
			.getOrThrow(WorldPresets.NORMAL).overworld().get().generator() as NoiseBasedChunkGenerator
		val side = 8_000_000
		val shape = PlanetNoise.Shape(side / 2)
		val sea = generator.seaLevel
		val wet = ArrayList<String>()
		var moved = 0
		for (seed in (1L..20L) + 4034789863617334394L) {
			val state = PlanetSurfaces.shape(RandomState.create(generator.generatorSettings().value(),
				access.lookupOrThrow(Registries.NOISE), seed), shape, seed)
			val found = state.sampler().findSpawnPosition()
			val start = System.nanoTime()
			val land = PlanetSpawn.onLand(generator, state, level, shape, found)
			val millis = (System.nanoTime() - start) / 1_000_000
			val ground = generator.getBaseHeight(land.x, land.z, Heightmap.Types.OCEAN_FLOOR_WG, level, state)
			if (land != found) moved++
			CreateAstronautics.LOGGER.info("Spawn, seed {}: the game's {}, ours {} ({} blocks off), ground {} (sea {}), {} ms", seed, found.toShortString(),
				land.toShortString(), sqrt(land.distSqr(found)).toInt(), ground, sea, millis)
			if (ground <= sea) wet += "$seed at ${land.toShortString()} (ground $ground)"
		}
		CreateAstronautics.LOGGER.info("Spawn: {} of 21 seeds' moved to land", moved)
		assertTrue(wet.isEmpty()) { "spawns in the sea: $wet" }
		succeed()
	}
}
