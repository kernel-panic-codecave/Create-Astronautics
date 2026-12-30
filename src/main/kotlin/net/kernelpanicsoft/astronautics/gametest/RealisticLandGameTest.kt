package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass
import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.land.Land
import net.kernelpanicsoft.astronautics.space.LodTiles
import net.kernelpanicsoft.astronautics.space.SurfaceProbe
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.world.Craters
import net.kernelpanicsoft.astronautics.world.Geology
import net.kernelpanicsoft.astronautics.world.PlanetLand
import net.kernelpanicsoft.astronautics.world.PlanetStyles
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.kernelpanicsoft.astronautics.world.SpringBiomes
import net.kernelpanicsoft.astronautics.world.Strata
import net.kernelpanicsoft.astronautics.world.Wear
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.resources.ResourceLocation
import net.minecraft.tags.BiomeTags
import net.minecraft.tags.BlockTags
import net.minecraft.util.RandomSource
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.LevelHeightAccessor
import net.minecraft.world.level.NoiseColumn
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.status.ChunkStatus
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator
import net.minecraft.world.level.levelgen.structure.templatesystem.TagMatchTest
import java.util.Random
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.abs

/** The Realistic world type's ground (PlanetLand) as its chunks are made: its rivers full to their own heights, and its far terrain the same. */
class RealisticLandGameTest {
	private fun GameTestHelper.generator() = level.server.registryAccess().registryOrThrow(Registries.WORLD_PRESET).getOrThrow(PlanetLand.PRESET)
		.overworld().get().generator() as NoiseBasedChunkGenerator

	private fun GameTestHelper.body(name: String): PlayBody {
		val galaxy = GalaxyWorld.of(level.server)
		return SystemDimensions.play(galaxy.system(galaxy.home)).bodies.first { it.name == name }
	}

	/** Ice as chunks are made: glaciers and sheets on their ground, shelves and bergs with the sea under them; the far terrain the same. */
	@GameTest(template = SMALL, batch = "astronautics_realistic", timeoutTicks = 12000)
	fun GameTestHelper.realisticIceLies() {
		val server = level.server
		val plan = PlanetSurfaces.plan(server, GalaxyWorld.of(server).home.id, body("Earth").body!!)!!
		val own = "realistic_ice"
		PlanetSurfaces.remove(server, own)
		val planet = PlanetSurfaces.level(server, own, plan.shape, plan.style, 20L, generator())
		val land = PlanetSurfaces.land(planet.chunkSource.randomState())!!
		val sampler = LodTiles.ground(planet).sampler
		val random = Random(8)
		val kinds = mapOf<String, (PlanetLand.Column) -> Boolean>(
			"glacier" to { it.range > 0.6 && it.height - it.ground > 15 },
			"sheet" to { it.range < 0.2 && it.ice!!.from == it.ground && it.height - it.ground > 30 },
			"afloat" to { it.ice!!.from > it.ground + 4 })
		val found = kinds.mapValues { ArrayList<ChunkPos>() }
		var any = 0; var tries = 0; var x0 = 0; var z0 = 0
		while (tries < 12_000 && found.values.any { it.size < 4 }) {
			// (Toward a pole; and a good few looked at about each place, as ground near ground that's worked out costs far less.)
			if (tries++ % 40 == 0) { do { x0 = random.nextInt(4_000_000) - 2_000_000; z0 = random.nextInt(4_000_000) - 2_000_000 } while (land.warmth(x0, z0) > -0.45) }
			if (tries % 1000 == 0) CreateAstronautics.LOGGER.info("Realistic ice: {} of {} places so far; {}", any, tries, found.mapValues { it.value.size })
			val x = x0 + random.nextInt(6000) - 3000; val z = z0 + random.nextInt(6000) - 3000
			if (found.values.any { all -> all.any { it.x == x shr 4 && it.z == z shr 4 } }) continue
			val column = land.column(x, z)
			if (column.ice == null) continue
			any++
			for ((kind, fits) in kinds) if (found.getValue(kind).size < 4 && fits(column)) { found.getValue(kind) += ChunkPos(x shr 4, z shr 4); break }
		}
		CreateAstronautics.LOGGER.info("Realistic ice: {} of {} places; {}", any, tries, found.mapValues { it.value.size })
		assertTrue(found.values.all { it.size == 4 }) { "only ${found.mapValues { it.value.size }}" }
		val at = BlockPos.MutableBlockPos()
		var ice = 0; var other = 0; var sea = 0; var dry = 0; var differ = 0; var columns = 0
		val icy = setOf(Blocks.SNOW_BLOCK, Blocks.PACKED_ICE, Blocks.BLUE_ICE, Blocks.GRAVEL, Blocks.COBBLESTONE, Blocks.STONE)
		for (p in found.values.flatten()) {
			val chunk = planet.getChunk(p.x, p.z, ChunkStatus.SURFACE, true)!!
			val grid = sampler.sampleGrid(p.minBlockX.toLong(), p.minBlockZ.toLong(), 1, 16)!!
			for (z in 0 until 16) for (x in 0 until 16) {
				val column = land.column(p.minBlockX + x, p.minBlockZ + z)
				if (grid[z * 16 + x].top != column.top) differ++
				val sheet = column.ice ?: continue
				columns++
				for (y in ceil(sheet.from).toInt() + 1..column.top) if (chunk.getBlockState(at.set(p.minBlockX + x, y, p.minBlockZ + z)).block in icy) ice++ else other++
				if (sheet.from > sheet.ground + 3) for (y in ceil(sheet.ground).toInt() + 1..minOf(sheet.from.toInt() - 1, 62)) if (chunk.getBlockState(at.set(p.minBlockX + x, y, p.minBlockZ + z)).`is`(Blocks.WATER)) sea++ else dry++
			}
		}
		PlanetSurfaces.remove(server, own)
		CreateAstronautics.LOGGER.info("Realistic ice: {} columns: {} blocks of ice, {} not; {} of sea under it, {} not; {} other than far terrain's", columns, ice, other, sea, dry, differ)
		// (Caves open into it here and there.)
		assertTrue(ice > 10_000 && other < ice / 20) { "$other blocks of ice's something else, $ice ice" }
		assertTrue(sea > 500 && dry < sea / 50) { "$dry blocks not sea under ice afloat, $sea sea" }
		assertTrue(differ == 0) { "$differ columns other than the far terrain's" }
		succeed()
	}

	/** Hot springs and sour lakes as chunks are made: full of water, held in all round, in their own biomes; the far terrain the same. */
	@GameTest(template = SMALL, batch = "astronautics_realistic", timeoutTicks = 12000)
	fun GameTestHelper.realisticSpringsHoldTheirWater() {
		val server = level.server
		val plan = PlanetSurfaces.plan(server, GalaxyWorld.of(server).home.id, body("Earth").body!!)!!
		val own = "realistic_springs"
		PlanetSurfaces.remove(server, own)
		val planet = PlanetSurfaces.level(server, own, plan.shape, plan.style, 20L, generator())
		val land = PlanetSurfaces.land(planet.chunkSource.randomState())!!
		val sampler = LodTiles.ground(planet).sampler
		val random = Random(12)
		val hot = ArrayList<ChunkPos>(); val sour = ArrayList<ChunkPos>(); val lakes = ArrayList<ChunkPos>()
		fun chunk(x: Double, z: Double) = ChunkPos(floor(x).toInt() shr 4, floor(z).toInt() shr 4)
		var tries = 0
		while (tries++ < 30_000 && (hot.size < 4 || sour.size < 3 || lakes.size < 3)) {
			val x = random.nextInt(4_000_000) - 2_000_000; val z = random.nextInt(2_000_000) - 1_000_000
			for (p in land.springs(x, z)) (if (p.sour) sour else hot).let { if (it.size < 4) it += chunk(p.x, p.z) }
			for (v in land.volcanoes(x, z)) if (v.sour && lakes.size < 3) lakes += chunk(v.x, v.z)
		}
		assertTrue(hot.size >= 4 && sour.size >= 3 && lakes.size >= 3) { "only ${hot.size}, ${sour.size}, ${lakes.size}" }
		val at = BlockPos.MutableBlockPos()
		var wet = 0; var dry = 0; var leaks = 0; var differ = 0; var elsewhere = 0
		for (p in hot + sour + lakes) {
			val chunk = planet.getChunk(p.x, p.z, ChunkStatus.SURFACE, true)!!
			val grid = sampler.sampleGrid(p.minBlockX.toLong(), p.minBlockZ.toLong(), 1, 16)!!
			for (z in 0 until 16) for (x in 0 until 16) {
				val bx = p.minBlockX + x; val bz = p.minBlockZ + z
				val column = land.column(bx, bz)
				if (grid[z * 16 + x].top != column.top) differ++
				if (column.water == Land.NONE || column.fire?.spring == null) continue
				for (y in column.top + 1 until column.water.toInt()) if (chunk.getBlockState(at.set(bx, y, bz)).let { it.`is`(Blocks.WATER) || it.`is`(Blocks.BUBBLE_COLUMN) }) wet++ else dry++
				for ((ax, az) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) land.column(bx + ax, bz + az).let { if (it.water != column.water && it.top < column.water.toInt() - 1) leaks++ }
				if (column.fire!!.spring!!.at < 0.4 && (!SpringBiomes.any(chunk.getNoiseBiome(bx shr 2, column.water.toInt() shr 2, bz shr 2)) || !grid[z * 16 + x].biome.startsWith("astronautics:"))) elsewhere++
			}
		}
		PlanetSurfaces.remove(server, own)
		CreateAstronautics.LOGGER.info("Realistic springs: in {} places; {} blocks of water, {} not; {} sides open; {} columns in another biome; {} other than far terrain's", tries, wet, dry, leaks, elsewhere, differ)
		assertTrue(wet > 500 && dry == 0) { "$dry blocks of springs not water, $wet water" }
		assertTrue(leaks == 0) { "$leaks sides of springs open" }
		assertTrue(elsewhere < 20) { "$elsewhere columns of springs in another biome" }
		assertTrue(differ == 0) { "$differ columns other than the far terrain's" }
		succeed()
	}

	/** Caverns as chunks are made: hollow, their lakes full and level, held in; nothing of them under a river or the sea. */
	@GameTest(template = SMALL, batch = "astronautics_realistic", timeoutTicks = 12000)
	fun GameTestHelper.realisticCavernsHoldTheirLakes() {
		val server = level.server
		val plan = PlanetSurfaces.plan(server, GalaxyWorld.of(server).home.id, body("Earth").body!!)!!
		val own = "realistic_caverns"
		PlanetSurfaces.remove(server, own)
		val planet = PlanetSurfaces.level(server, own, plan.shape, plan.style, 20L, generator())
		val land = PlanetSurfaces.land(planet.chunkSource.randomState())!!
		val random = Random(14)
		val found = ArrayList<ChunkPos>()
		var tries = 0; var x0 = 0; var z0 = 0; var holes = 0
		while (tries < 300_000 && found.size < 10) {
			if (tries++ % 400 == 0) { x0 = random.nextInt(4_000_000) - 2_000_000; z0 = random.nextInt(2_000_000) - 1_000_000 }
			if (tries % 20_000 == 0) CreateAstronautics.LOGGER.info("Realistic caverns: {} in {} places so far", found.size, tries)
			val x = x0 + random.nextInt(2400); val z = z0 + random.nextInt(2400)
			val cave = land.cave(x, z) ?: continue
			val chunk = ChunkPos(x shr 4, z shr 4)
			if (land.column(x, z).fire != null || chunk in found || found.count { abs(it.x - chunk.x) < 150 && abs(it.z - chunk.z) < 150 } > 2) continue
			// (Lakes, mostly, and holes.)
			if (land.column(x, z).hole) { if (holes++ < 3) found += chunk } else if (cave.floor < cave.level - 1) found += chunk
		}
		assertTrue(found.size == 10) { "only ${found.size} in $tries places" }
		val at = BlockPos.MutableBlockPos()
		var air = 0; var solid = 0; var wet = 0; var dry = 0; var leaks = 0; var unsealed = 0; var tallest = 0
		for (p in found) {
			val chunk = planet.getChunk(p.x, p.z, ChunkStatus.SURFACE, true)!!
			for (z in 0 until 16) for (x in 0 until 16) {
				val bx = p.minBlockX + x; val bz = p.minBlockZ + z
				val column = land.column(bx, bz)
				val cave = land.cave(bx, bz) ?: continue
				val roof = minOf(cave.roof, column.ground)
				tallest = maxOf(tallest, (roof - cave.floor).toInt())
				if (!column.hole && column.water != Land.NONE && cave.roof > column.ground - 20) unsealed++
				for (y in ceil(cave.floor).toInt() until ceil(roof).toInt()) {
					val state = chunk.getBlockState(at.set(bx, y, bz))
					if (y < cave.level) { if (state.`is`(Blocks.WATER)) wet++ else dry++ } else if (state.isAir) air++ else solid++
					// (No water with nothing beside or under it.)
					if (state.`is`(Blocks.WATER) && x in 1..14 && z in 1..14)
						for ((ax, ay, az) in listOf(Triple(1, 0, 0), Triple(-1, 0, 0), Triple(0, 0, 1), Triple(0, 0, -1), Triple(0, -1, 0))) if (chunk.getBlockState(at.set(bx + ax, y + ay, bz + az)).isAir) leaks++
				}
			}
		}
		PlanetSurfaces.remove(server, own)
		CreateAstronautics.LOGGER.info("Realistic caverns: 10 chunks of them in {} places ({} holes); {} blocks open, {} not; {} of lake, {} not; {} leaks; {} columns too near water; {} at the tallest", tries, holes, air, solid, wet, dry, leaks, unsealed, tallest)
		assertTrue(air > 5000 && solid == 0) { "$solid blocks of caverns not open, $air open" }
		assertTrue(wet > 300 && dry == 0) { "$dry blocks of their lakes not water, $wet water" }
		assertTrue(leaks < wet / 100) { "$leaks leaks" }
		assertTrue(unsealed == 0) { "$unsealed columns too near water" }
		succeed()
	}

	/** Streams that go under the ground as chunks are made: their caves open, their water in them, none of it out. */
	@GameTest(template = SMALL, batch = "astronautics_realistic", timeoutTicks = 12000)
	fun GameTestHelper.realisticStreamsRunUnderground() {
		val server = level.server
		val plan = PlanetSurfaces.plan(server, GalaxyWorld.of(server).home.id, body("Earth").body!!)!!
		val own = "realistic_streams"
		PlanetSurfaces.remove(server, own)
		val planet = PlanetSurfaces.level(server, own, plan.shape, plan.style, 20L, generator())
		val land = PlanetSurfaces.land(planet.chunkSource.randomState())!!
		val random = Random(21)
		val found = generateSequence { land.sunk(random.nextInt(4_000_000) - 2_000_000, random.nextInt(2_000_000) - 1_000_000) }.take(20_000).flatten().distinctBy { it.x.toInt() to it.z.toInt() }.take(4).toList()
		assertTrue(found.size == 4) { "only ${found.size}" }
		val at = BlockPos.MutableBlockPos()
		var air = 0; var solid = 0; var wet = 0; var dry = 0; var leaks = 0
		for (s in found) for (n in 0..4) {
			val p = ChunkPos((s.x + (s.outX - s.x) * n / 4).toInt() shr 4, (s.z + (s.outZ - s.z) * n / 4).toInt() shr 4)
			val chunk = planet.getChunk(p.x, p.z, ChunkStatus.CARVERS, true)!!
			for (z in 0 until 16) for (x in 0 until 16) {
				val bx = p.minBlockX + x; val bz = p.minBlockZ + z
				val cave = land.cave(bx, bz)?.takeIf { it.stream } ?: continue
				for (y in ceil(cave.floor).toInt() until ceil(minOf(cave.roof, land.column(bx, bz).ground)).toInt()) {
					val state = chunk.getBlockState(at.set(bx, y, bz))
					if (y < cave.level) { if (state.`is`(Blocks.WATER)) wet++ else dry++ } else if (state.isAir) air++ else solid++
					// (No water with nothing beside or under it, but where it steps down.)
					if (state.`is`(Blocks.WATER) && x in 1..14 && z in 1..14)
						for ((ax, ay, az) in listOf(Triple(1, 0, 0), Triple(-1, 0, 0), Triple(0, 0, 1), Triple(0, 0, -1), Triple(0, -1, 0)))
							if (chunk.getBlockState(at.set(bx + ax, y + ay, bz + az)).isAir && land.cave(bx + ax, bz + az).let { it == null || !it.stream || it.floor >= it.level }) leaks++
				}
			}
		}
		PlanetSurfaces.remove(server, own)
		CreateAstronautics.LOGGER.info("Realistic streams: 4 under the ground, the first at {}, {}; {} blocks open, {} not; {} of water, {} not; {} leaks", found[0].x, found[0].z, air, solid, wet, dry, leaks)
		assertTrue(air > 2000 && solid == 0) { "$solid blocks of their caves not open, $air open" }
		assertTrue(wet > 300 && dry == 0) { "$dry blocks of them not water, $wet water" }
		assertTrue(leaks == 0) { "$leaks leaks" }
		succeed()
	}

	/** Dunes as chunks are made: sand down through them, the far terrain the same. */
	@GameTest(template = SMALL, batch = "astronautics_realistic", timeoutTicks = 6000)
	fun GameTestHelper.realisticDunesAreSand() {
		val server = level.server
		val plan = PlanetSurfaces.plan(server, GalaxyWorld.of(server).home.id, body("Earth").body!!)!!
		val own = "realistic_dunes"
		PlanetSurfaces.remove(server, own)
		val planet = PlanetSurfaces.level(server, own, plan.shape, plan.style, 20L, generator())
		val land = PlanetSurfaces.land(planet.chunkSource.randomState())!!
		val sampler = LodTiles.ground(planet).sampler
		val random = Random(9)
		val found = ArrayList<ChunkPos>()
		var tries = 0; var x0 = 0; var z0 = 0
		while (tries < 12_000 && found.size < 6) {
			// (Where it's hot; and no more than one about each place.)
			if (tries++ % 40 == 0) do { x0 = random.nextInt(4_000_000) - 2_000_000; z0 = random.nextInt(4_000_000) - 2_000_000 } while (land.warmth(x0, z0) < 0.6)
			if (tries % 1000 == 0) CreateAstronautics.LOGGER.info("Realistic dunes: {} in {} places so far", found.size, tries)
			val x = x0 + random.nextInt(6000) - 3000; val z = z0 + random.nextInt(6000) - 3000
			if (found.none { abs(it.minBlockX - x) < 20_000 && abs(it.minBlockZ - z) < 20_000 } && land.column(x, z).sand > 10) found += ChunkPos(x shr 4, z shr 4)
		}
		assertTrue(found.size == 6) { "only ${found.size} dunes in $tries places" }
		val at = BlockPos.MutableBlockPos()
		var sand = 0; var other = 0; var differ = 0
		for (p in found) {
			val chunk = planet.getChunk(p.x, p.z, ChunkStatus.SURFACE, true)!!
			val grid = sampler.sampleGrid(p.minBlockX.toLong(), p.minBlockZ.toLong(), 1, 16)!!
			for (z in 0 until 16) for (x in 0 until 16) {
				val column = land.column(p.minBlockX + x, p.minBlockZ + z)
				if (grid[z * 16 + x].top != column.top) differ++
				for (y in ceil(column.ground).toInt() + 1..column.top) if (chunk.getBlockState(at.set(p.minBlockX + x, y, p.minBlockZ + z)).let { it.`is`(Blocks.SAND) || it.`is`(Blocks.RED_SAND) }) sand++ else other++
			}
		}
		PlanetSurfaces.remove(server, own)
		CreateAstronautics.LOGGER.info("Realistic dunes: 6 in {} places; {} blocks of sand, {} not; {} columns other than far terrain's", tries, sand, other, differ)
		assertTrue(sand > 3000 && other < sand / 50) { "$other blocks of dunes not sand, $sand sand" }
		assertTrue(differ == 0) { "$differ columns other than the far terrain's" }
		succeed()
	}

	/** Volcanoes' craters as chunks are made: lava, or a lake, up to where it's held; their rock their own, their islands' biomes land's. */
	@GameTest(template = SMALL, batch = "astronautics_realistic", timeoutTicks = 12000)
	fun GameTestHelper.realisticVolcanoesHoldTheirLakes() {
		val server = level.server
		val plan = PlanetSurfaces.plan(server, GalaxyWorld.of(server).home.id, body("Earth").body!!)!!
		val own = "realistic_volcanoes"
		PlanetSurfaces.remove(server, own)
		val planet = PlanetSurfaces.level(server, own, plan.shape, plan.style, 20L, generator())
		val land = PlanetSurfaces.land(planet.chunkSource.randomState())!!
		val sampler = LodTiles.ground(planet).sampler
		val random = Random(6)
		val all = generateSequence { land.volcanoes(random.nextInt(3_000_000) - 1_500_000, random.nextInt(2_000_000) - 1_000_000) }.take(6000).flatten().distinctBy { it.x.toInt() to it.z.toInt() }.toList()
		CreateAstronautics.LOGGER.info("Realistic volcanoes: {}", all.groupingBy { it.kind + if (it.active) " active" else "" }.eachCount())
		val hot = all.filter { it.kind == "cone" && it.active }.take(4); val wet = all.filter { it.kind == "caldera" && it.lake != Land.NONE }.take(4)
		assertTrue(hot.size == 4 && wet.size == 4) { "only ${hot.size} active cones and ${wet.size} calderas with lakes" }
		val at = BlockPos.MutableBlockPos()
		var lava = 0; var water = 0; var wrong = 0; var leaks = 0; var differ = 0; var rock = 0; var other = 0; var sea = 0
		val rocks = TagMatchTest(Geology.tag("strata/volcanic"))
		// (Its middle, and where its lake meets its shore.)
		for (p in hot.map { ChunkPos(it.x.toInt() shr 4, it.z.toInt() shr 4) } + wet.map { v -> ChunkPos(generateSequence(v.x.toInt() + 40) { it + 2 }.first { !land.column(it, v.z.toInt()).lake } shr 4, v.z.toInt() shr 4) }) {
			val chunk = planet.getChunk(p.x, p.z, ChunkStatus.CARVERS, true)!!
			val grid = sampler.sampleGrid(p.minBlockX.toLong(), p.minBlockZ.toLong(), 1, 16)!!
			fun block(x: Int, y: Int, z: Int) = chunk.getBlockState(at.set(p.minBlockX + x, y, p.minBlockZ + z))
			for (z in 0 until 16) for (x in 0 until 16) {
				val column = land.column(p.minBlockX + x, p.minBlockZ + z)
				val far = grid[z * 16 + x]
				if (far.top != column.top) differ++
				val hold = column.fire?.lava?.takeIf { it != Land.NONE } ?: column.water
				if (column.top > 64 && planet.chunkSource.generator.biomeSource.getNoiseBiome((p.minBlockX + x) shr 2, column.top shr 2, (p.minBlockZ + z) shr 2, planet.chunkSource.randomState().sampler()).`is`(BiomeTags.IS_OCEAN)) sea++
				if (column.fire != null) for (y in column.top - 10..column.top - 5) if (y > column.fire!!.from + 1 && !block(x, y, z).isAir) { if (rocks.test(block(x, y, z), RandomSource.create(1L))) rock++ else other++ }
				if (hold == Land.NONE) continue
				val fluid = if (hold == column.water) Blocks.WATER else Blocks.LAVA
				val surface = hold.toInt() - 1
				if (block(x, surface, z).`is`(fluid) && block(x, surface + 1, z).isAir) { if (fluid === Blocks.LAVA) lava++ else water++ } else wrong++
				if (far.fluidTop != surface || far.fluid?.`is`(fluid) != true) differ++
				for (y in column.top - 3..surface) for ((dx, dz) in SIDES) if (x + dx in 0..15 && z + dz in 0..15 && block(x + dx, y, z + dz).isAir) leaks++
			}
		}
		PlanetSurfaces.remove(server, own)
		CreateAstronautics.LOGGER.info("Realistic volcanoes: {} columns of lava, {} of lake, {} wrong; {} leaks; {} blocks of their rock, {} not; {} other than far terrain's; {} of a sea's biome", lava, water, wrong, leaks, rock, other, differ, sea)
		assertTrue(lava > 50 && water > 50 && wrong == 0) { "$lava of lava, $water of lake, $wrong wrong" }
		assertTrue(leaks == 0) { "$leaks leaks" }
		assertTrue(differ == 0) { "$differ columns other than the far terrain's" }
		assertTrue(other < rock / 50) { "$other blocks not of their rock, $rock of it" }
		assertTrue(sea == 0) { "$sea columns of an island in a sea's biome" }
		succeed()
	}

	/** Chunks with a river in them, at a lake's shore, and others, made up to their caves and ravines: against [PlanetLand] and the far terrain. */
	@GameTest(template = SMALL, batch = "astronautics_realistic", timeoutTicks = 12000)
	fun GameTestHelper.realisticRiversRunInTheirBeds() {
		val server = level.server
		val plan = PlanetSurfaces.plan(server, GalaxyWorld.of(server).home.id, body("Earth").body!!)!!
		val own = "realistic_test"
		PlanetSurfaces.remove(server, own)
		val planet = PlanetSurfaces.level(server, own, plan.shape, plan.style, 20L, generator())
		val land = PlanetSurfaces.land(planet.chunkSource.randomState())
		assertTrue(land != null) { "no land for a realistic planet" }
		val sampler = LodTiles.ground(planet).sampler
		val random = Random(5)
		val rivers = ArrayList<ChunkPos>()
		val lakes = ArrayList<ChunkPos>()
		val others = ArrayList<ChunkPos>()
		val finding = System.nanoTime()
		for (tried in 0 until 40_000) {
			if (rivers.size == 14 && lakes.size == 6 && others.size == 6) break
			val x = random.nextInt(3_000_000) - 1_500_000; val z = random.nextInt(2_000_000) - 1_000_000
			val column = land!!.column(x, z)
			val water = column.water
			if (column.lake) {
				if (lakes.size < 6) lakes += ChunkPos(generateSequence(x) { it + 4 }.first { !land.column(it, z).lake } shr 4, z shr 4)
			} else if (water > 66.0 && rivers.size < 14) rivers += ChunkPos(x shr 4, z shr 4)
			else if (water == Land.NONE && others.size < 6) others += ChunkPos(x shr 4, z shr 4)
		}
		CreateAstronautics.LOGGER.info("Realistic land: {} river chunks and {} of lakes found in {} ms", rivers.size, lakes.size, (System.nanoTime() - finding) / 1_000_000)
		assertTrue(rivers.size == 14) { "only ${rivers.size} river chunks" }
		assertTrue(lakes.size == 6) { "only ${lakes.size} lakes" }
		val at = BlockPos.MutableBlockPos()
		var wet = 0; var dry = 0; var leaks = 0; var off = 0; var open = 0; var columns = 0; var asRiver = 0; var differ = 0; var ms = 0L
		for (p in rivers + lakes + others) {
			val start = System.nanoTime()
			val chunk = planet.getChunk(p.x, p.z, ChunkStatus.CARVERS, true)!!
			ms += (System.nanoTime() - start) / 1_000_000
			val grid = sampler.sampleGrid(p.minBlockX.toLong(), p.minBlockZ.toLong(), 1, 16)!!
			fun block(x: Int, y: Int, z: Int) = chunk.getBlockState(at.set(p.minBlockX + x, y, p.minBlockZ + z))
			for (z in 0 until 16) for (x in 0 until 16) {
				columns++
				val column = land!!.column(p.minBlockX + x, p.minBlockZ + z)
				val far = grid[z * 16 + x]
				if (far.top != column.top) differ++
				var top = planet.maxBuildHeight - 1
				while (top > planet.minBuildHeight && (block(x, top, z).isAir || !block(x, top, z).fluidState.isEmpty)) top--
				if (abs(top - column.top) > 1) off++
				if (column.water == Land.NONE) continue
				val surface = column.water.toInt() - 1
				if (block(x, surface, z).`is`(Blocks.WATER) && block(x, surface + 1, z).isAir) wet++ else dry++
				if (far.fluidTop != surface || far.fluid?.`is`(Blocks.WATER) != true) differ++
				if (planet.chunkSource.generator.biomeSource.getNoiseBiome((p.minBlockX + x) shr 2, surface shr 2, (p.minBlockZ + z) shr 2, planet.chunkSource.randomState().sampler()).`is`(BiomeTags.IS_RIVER)) asRiver++
				// (Nothing hollow against its water but another of its columns, a step down; nor under its bed.)
				for (y in column.top + 1..surface) for ((dx, dz) in SIDES) {
					if (x + dx !in 0..15 || z + dz !in 0..15) continue
					if (block(x + dx, y, z + dz).isAir && land.column(p.minBlockX + x + dx, p.minBlockZ + z + dz).water == Land.NONE) leaks++
				}
				for (y in column.top - 3..column.top) if (block(x, y, z).isAir) open++
			}
		}
		PlanetSurfaces.remove(server, own)
		CreateAstronautics.LOGGER.info("Realistic land: {} river columns full, {} not; {} leaks, {} open beds; {} in a river's biome; {} of {} columns over a block off, {} other than the far terrain's; {} ms a chunk",
			wet, dry, leaks, open, asRiver, off, columns, differ, ms / (rivers.size + lakes.size + others.size))
		assertTrue(wet > 200 && dry == 0) { "$dry river columns not full, $wet full" }
		assertTrue(leaks == 0 && open == 0) { "$leaks leaks, $open open beds" }
		assertTrue(differ == 0) { "$differ columns other than the far terrain's" }
		assertTrue(off < columns / 20) { "$off of $columns columns over a block off" }
		assertTrue(asRiver > wet / 2) { "$asRiver of $wet river columns in a river's biome" }
		succeed()
	}

	/** Over an edge of its map it's the same ground, turned half round, block by block, its rivers too; and dry worlds have none. */
	@GameTest(template = SMALL, batch = "astronautics_realistic", timeoutTicks = 6000)
	fun GameTestHelper.realisticLandMeetsItself() {
		val server = level.server
		val home = GalaxyWorld.of(server).home.id
		val own = "realistic_edges"
		PlanetSurfaces.remove(server, own)
		val plan = PlanetSurfaces.plan(server, home, body("Mars").body!!)!!
		val planet = PlanetSurfaces.level(server, own, plan.shape, plan.style, 21L, generator())
		val state = planet.chunkSource.randomState()
		val generator = planet.chunkSource.generator
		val heights = LevelHeightAccessor.create(planet.minBuildHeight, planet.height)
		val half = plan.shape.half; val halfZ = plan.shape.halfZ
		val random = Random(9)
		var water = 0; var rounded = 0
		val seen = HashSet<Int>()
		repeat(60) {
			val x = random.nextInt(half) - half / 2; val over = random.nextInt(600)
			for ((a, b) in listOf((x to halfZ + over) to (-1 - x + half to halfZ - 1 - over), (half + over to x / 2) to (over - half to x / 2))) {
				val one = generator.getBaseColumn(a.first, a.second, heights, state)
				val other = generator.getBaseColumn(b.first, b.second, heights, state)
				// (The ground: its caves are the game's noises, whose own folding's tested with the rest.)
				fun top(of: NoiseColumn) = (planet.maxBuildHeight - 1 downTo planet.minBuildHeight).first { !of.getBlock(it).isAir }
				val here = top(one)
				seen += here
				// (How far inland is told at blocks' corners, not their middles: where that rounds the other way, a block.)
				assertTrue(abs(here - top(other)) <= 1) { "$a is $here, $b ${top(other)}" }
				if (here != top(other)) rounded++
				if (!one.getBlock(here).fluidState.isEmpty) water++
			}
		}
		PlanetSurfaces.remove(server, own)
		CreateAstronautics.LOGGER.info("Realistic land: its edges meet, at {} heights; {} places wet on a dry world", seen.size, water)
		assertTrue(rounded < 12) { "$rounded of 120 a block off" }
		assertTrue(seen.size > 10) { "flat: $seen" }
		assertTrue(water == 0) { "$water places wet on a dry world" }
		succeed()
	}

	/** Steep ground bare, near as in its far terrain; and from far off as much of it bare as there is. */
	@GameTest(template = SMALL, batch = "astronautics_realistic", timeoutTicks = 12000)
	fun GameTestHelper.realisticSlopesAreBare() {
		val server = level.server
		val plan = PlanetSurfaces.plan(server, GalaxyWorld.of(server).home.id, body("Earth").body!!)!!
		val own = "realistic_slopes"
		PlanetSurfaces.remove(server, own)
		val planet = PlanetSurfaces.level(server, own, plan.shape, plan.style, 20L, generator())
		val state = planet.chunkSource.randomState()
		val land = PlanetSurfaces.land(state)!!
		val noise = state.getOrCreateNoise(PlanetStyles.GROUND)
		val sampler = LodTiles.ground(planet).sampler
		val probe = SurfaceProbe.of(sampler, server.registryAccess().registryOrThrow(Registries.BIOME))!!
		val random = Random(11)
		val places = generateSequence { random.nextInt(3_000_000) - 1_500_000 to random.nextInt(2_000_000) - 1_000_000 }
			.filter { (x, z) -> land.column(x, z).range > 0.6 }.take(600).toList()
		// (From one height to another as far apart as it's seen.)
		val shares = listOf(1, 8, 32, 128, 512).map { cell ->
			val left = Craters.over(cell.toDouble()) { places.map { (x, z) ->
				fun high(dx: Int, dz: Int) = land.column(x + dx * cell, z + dz * cell).height
				val told = if (cell == 1) null else object : Wear.Sloped {
					override val slopeX = (high(1, 0) - high(-1, 0)) / (2.0 * cell)
					override val slopeZ = (high(0, 1) - high(0, -1)) / (2.0 * cell)
					override val span = cell.toDouble()
				}
				Wear.of(land, noise, x, z, told)
			} }
			cell to Wear.Left.entries.associateWith { kind -> left.count { it == kind } / places.size.toDouble() }
		}
		CreateAstronautics.LOGGER.info("Realistic slopes: of mountains, seen every so many blocks: {}", shares)
		val at = BlockPos.MutableBlockPos()
		var bare = 0; var soil = 0; var same = 0; var other = 0; var silt = 0
		for ((px, pz) in places.take(8) + riversOf(land, random, 6)) {
			val p = ChunkPos(px shr 4, pz shr 4)
			val chunk = planet.getChunk(p.x, p.z, ChunkStatus.SURFACE, true)!!
			for (z in 1 until 15) for (x in 1 until 15) {
				val bx = p.minBlockX + x; val bz = p.minBlockZ + z
				val column = land.column(bx, bz)
				val block = chunk.getBlockState(at.set(bx, column.top, bz))
				if (block.isAir || column.water != Land.NONE) continue
				val left = Wear.of(land, noise, bx, bz, null)
				if (left == Wear.Left.SILT) silt++
				if (left == Wear.Left.ROCK) { if (block.`is`(Blocks.GRASS_BLOCK) || block.`is`(Blocks.DIRT)) soil++ else bare++ }
				val far = probe.layers(bx, bz, column.top, false, 0, land.slopeX(bx, bz), land.slopeZ(bx, bz)).top
				if (far.block == block.block) same++ else other++
			}
		}
		PlanetSurfaces.remove(server, own)
		CreateAstronautics.LOGGER.info("Realistic slopes: {} steep columns bare, {} with soil; {} silt; far terrain's top the same at {}, other at {}", bare, soil, silt, same, other)
		assertTrue(bare > 100 && soil == 0) { "$soil steep columns with soil, $bare bare" }
		assertTrue(silt > 0) { "no silt by a river" }
		assertTrue(other < (same + other) / 10) { "$other of ${same + other} tops other than far terrain's" }
		val near = shares.first().second.getValue(Wear.Left.ROCK)
		for ((cell, share) in shares) assertTrue(abs(share.getValue(Wear.Left.ROCK) - near) < 0.1) { "bare near $near, seen every $cell blocks $share" }
		succeed()
	}

	/** How long far terrain takes to read of it, tile by tile, seen every few blocks and every few hundred (logged). */
	@GameTest(template = SMALL, batch = "astronautics_realistic", timeoutTicks = 12000)
	fun GameTestHelper.realisticFarTerrainTimed() {
		val server = level.server
		val plan = PlanetSurfaces.plan(server, GalaxyWorld.of(server).home.id, body("Earth").body!!)!!
		val own = "realistic_timed"
		PlanetSurfaces.remove(server, own)
		val planet = PlanetSurfaces.level(server, own, plan.shape, plan.style, 20L, generator())
		val sampler = LodTiles.ground(planet).sampler
		val biomes = server.registryAccess().registryOrThrow(Registries.BIOME)
		val land = PlanetSurfaces.land(planet.chunkSource.randomState())!!
		val random = Random(17)
		val corners = generateSequence { random.nextInt(1000) * 1024 - 512_000 to random.nextInt(800) * 1024 - 409_600 }.filter { (x, z) -> land.column(x, z).height > 70 }.take(13).toList()
		val n = 33
		val times = listOf(2, 16, 64, 256).associateWith { cell ->
			var read = 0L; var ruled = 0L
			// (The first of them warms it up.)
			for ((t, corner) in corners.withIndex()) Craters.over(cell.toDouble()) {
				val (x0, z0) = corner
				val start = System.nanoTime()
				val guess = intArrayOf(95)
				val grid = if (cell <= 4) sampler.sampleGrid(x0.toLong(), z0.toLong(), cell, n)!!
					else Array(n * n) { sampler.sample(x0 + it % n * cell, z0 + it / n * cell, guess) }
				val between = System.nanoTime()
				val probe = SurfaceProbe.of(sampler, biomes, cell >= 16)!!
				for (j in 0 until n) for (i in 0 until n) {
					val here = grid[j * n + i]
					val east = grid[j * n + minOf(i + 1, n - 1)].top - grid[j * n + maxOf(i - 1, 0)].top
					val south = grid[minOf(j + 1, n - 1) * n + i].top - grid[maxOf(j - 1, 0) * n + i].top
					probe.layers(x0 + i * cell, z0 + j * cell, here.top, here.fluid != null, here.fluidTop, east / (2.0 * cell), south / (2.0 * cell), cell.toDouble())
				}
				if (t > 0) { read += between - start; ruled += System.nanoTime() - between }
			}
			"%.1f ms read, %.1f ruled".format(read / 1e6 / (corners.size - 1), ruled / 1e6 / (corners.size - 1))
		}
		PlanetSurfaces.remove(server, own)
		CreateAstronautics.LOGGER.info("Realistic land: a far tile, by its cells: {}", times)
		succeed()
	}

	/** Its rock in layers under all of its surface, plain stone under them; ore in them as in stone, though in no other world. */
	@GameTest(template = SMALL, batch = "astronautics_realistic", timeoutTicks = 12000)
	fun GameTestHelper.realisticRockLiesInLayers() {
		val server = level.server
		val plan = PlanetSurfaces.plan(server, GalaxyWorld.of(server).home.id, body("Earth").body!!)!!
		val own = "realistic_strata"
		PlanetSurfaces.remove(server, own)
		val planet = PlanetSurfaces.level(server, own, plan.shape, plan.style, 20L, generator())
		val land = PlanetSurfaces.land(planet.chunkSource.randomState())!!
		val random = Random(23)
		val places = generateSequence { random.nextInt(2_000_000) - 1_000_000 to random.nextInt(1_600_000) - 800_000 }.filter { (x, z) -> land.column(x, z).height > 70 }.take(8).toList()
		val at = BlockPos.MutableBlockPos()
		var layered = 0; var other = 0; var under = 0; var stray = 0; var without = 0
		val rocks = HashMap<String, Int>(); val soils = HashMap<String, Int>()
		fun name(state: BlockState) = BuiltInRegistries.BLOCK.getKey(state.block).path
		/** Whether [state] is what the game has under its own deserts and badlands, too. */
		fun deserts(state: BlockState) = name(state).let { "sandstone" in it || "terracotta" in it }
		for ((px, pz) in places) {
			val p = ChunkPos(px shr 4, pz shr 4)
			val chunk = planet.getChunk(p.x, p.z, ChunkStatus.SURFACE, true)!!
			for (z in 0 until 16 step 3) for (x in 0 until 16 step 3) {
				val bx = p.minBlockX + x; val bz = p.minBlockZ + z
				val column = land.column(bx, bz)
				val bed = land.bed(bx, bz); val least = land.plain(bx, bz)
				var seen = 0
				for (y in column.top downTo -20) {
					val block = chunk.getBlockState(at.set(bx, y, bz))
					if (block.isAir || !block.fluidState.isEmpty) continue
					// (Under its soil, or its sand.)
					if (y > column.top - 12) continue
					if (y >= least) {
						if (block == land.strata.at(bx, y, bz, bed)) { layered++; seen++; rocks.merge(name(block), 1, Int::plus) }
						// (Soil and sand on a cave's floor near the surface, or down a desert, are the game's own; rock's never but the land's.)
						else if (block in land.strata && !deserts(block)) other++ else soils.merge(name(block), 1, Int::plus)
					} else if (block.`is`(Blocks.STONE) || block.`is`(Blocks.DEEPSLATE)) under++ else stray++
				}
				if (seen == 0) without++
			}
		}
		// (Ore in what the game has none in, all the way up: a chunk with its features.)
		val limestone = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:limestone")).defaultBlockState()
		val test = TagMatchTest(BlockTags.STONE_ORE_REPLACEABLES)
		val source = RandomSource.create(1L)
		val here = Strata.ores(planet) { test.test(limestone, source) }
		val elsewhere = Strata.ores(server.overworld()) { test.test(limestone, source) }
		val before = test.test(limestone, source)
		// (Create's lumps in layers too, in the ground itself.)
		val lump = server.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).get(ResourceLocation.parse("create:striated_ores_overworld"))!!
		val lumps = places.take(4).sumOf { (px, pz) ->
			val c = ChunkPos(px shr 4, pz shr 4)
			for (dx in -1..1) for (dz in -1..1) planet.getChunk(c.x + dx, c.z + dz)
			val from = BlockPos(c.minBlockX + 8, 54, c.minBlockZ + 8)
			val around = BlockPos.betweenClosed(from.offset(-15, -15, -15), from.offset(15, 15, 15)).map { it.immutable() }
			val was = around.map { planet.getBlockState(it) }
			lump.place(planet, planet.chunkSource.generator, source, from)
			around.zip(was).count { (pos, before) -> before in land.strata && planet.getBlockState(pos) != before }
		}
		val cut = Strata.carved(planet.chunkSource.randomState(), limestone); val uncut = Strata.carved(server.overworld().chunkSource.randomState(), limestone)
		PlanetSurfaces.remove(server, own)
		CreateAstronautics.LOGGER.info("Realistic land: rock in layers {}, not {}; {} plain under them, {} not; {} columns without; {}; soil among them {}", layered, other, under, stray, without, rocks, soils)
		assertTrue(layered > 2000 && other == 0) { "$other of ${layered + other} blocks of rock not in the land's layers" }
		assertTrue(soils.values.sum() < layered / 10) { "soil in the layers: $soils" }
		assertTrue(under > 500 && stray == 0) { "$stray of ${under + stray} blocks under the layers not plain" }
		assertTrue(without == 0) { "$without columns without layers" }
		assertTrue(rocks.size >= 5) { "only $rocks" }
		assertTrue(here && !elsewhere && !before) { "ore in limestone: here $here, in another world $elsewhere, not being put in $before" }
		CreateAstronautics.LOGGER.info("Realistic land: four lumps in layers put in the ground: {} blocks of its rock changed", lumps)
		assertTrue(lumps > 400) { "four of Create's lumps in layers changed $lumps blocks of the land's" }
		assertTrue(cut && !uncut) { "limestone cut by caves: here $cut, in another world $uncut" }
		succeed()
	}

	/** Every kind of planet's rock is its own style's: in layers of its own tags' stones under its own ground, none of them missing. */
	@GameTest(template = SMALL, batch = "astronautics_realistic", timeoutTicks = 12000)
	fun GameTestHelper.realisticRockIsEachStylesOwn() {
		val server = level.server
		val plan = PlanetSurfaces.plan(server, GalaxyWorld.of(server).home.id, body("Earth").body!!)!!
		val wrong = ArrayList<String>()
		for (kind in listOf(PlanetClass.O, PlanetClass.L, PlanetClass.H, PlanetClass.P, PlanetClass.K, PlanetClass.N, PlanetClass.D)) {
			val style = PlanetStyles.of(server.registryAccess(), kind)!!
			val rock = style.value().strata
			if (rock == null) { wrong += "${kind.letter} has no rock of its own"; continue }
			for (tag in listOfNotNull(rock.rocks, rock.seams, rock.base)) if (BuiltInRegistries.BLOCK.getTagOrEmpty(tag).none()) wrong += "${kind.letter}: nothing in ${tag.location()}"
			val own = "realistic_rock_${kind.letter.lowercase()}"
			PlanetSurfaces.remove(server, own)
			val planet = PlanetSurfaces.level(server, own, plan.shape, style, 20L, generator())
			val land = PlanetSurfaces.land(planet.chunkSource.randomState())!!
			val random = Random(29)
			val at = BlockPos.MutableBlockPos()
			var layered = 0; var other = 0
			val rocks = HashMap<String, Int>(); val soils = HashMap<String, Int>()
			for ((px, pz) in generateSequence { random.nextInt(2_000_000) - 1_000_000 to random.nextInt(1_600_000) - 800_000 }.filter { (x, z) -> land.column(x, z).let { it.height > 66 && it.fire == null } }.take(3)) {
				// (A volcano's is its own: realisticVolcanoesHoldTheirLakes.)
				val p = ChunkPos(px shr 4, pz shr 4)
				val chunk = planet.getChunk(p.x, p.z, ChunkStatus.SURFACE, true)!!
				for (z in 0 until 16 step 4) for (x in 0 until 16 step 4) {
					val bx = p.minBlockX + x; val bz = p.minBlockZ + z
					if (land.column(bx, bz).fire != null) continue
					val bed = land.bed(bx, bz)
					for (y in land.column(bx, bz).top - 12 downTo ceil(land.plain(bx, bz)).toInt()) {
						val block = chunk.getBlockState(at.set(bx, y, bz))
						if (block.isAir || !block.fluidState.isEmpty) continue
						if (block == land.strata.at(bx, y, bz, bed)) { layered++; rocks.merge(BuiltInRegistries.BLOCK.getKey(block.block).path, 1, Int::plus) }
						// (Soil and sand on a cave's floor near the surface, or down a desert, are its style's or the game's own.)
						else if (block in land.strata || block.`is`(Blocks.STONE)) other++ else soils.merge(BuiltInRegistries.BLOCK.getKey(block.block).path, 1, Int::plus)
					}
				}
			}
			PlanetSurfaces.remove(server, own)
			CreateAstronautics.LOGGER.info("Realistic rock: class {}: {} in layers, {} not: {}; soil among them {}", kind.letter, layered, other, rocks, soils)
			if (layered < 500 || other > layered / 50 || soils.values.sum() > layered / 4 || rocks.size < 2) wrong += "${kind.letter}: $layered in layers, $other not, $rocks, soil $soils"
		}
		assertTrue(wrong.isEmpty()) { wrong.joinToString("; ") }
		succeed()
	}

	private fun riversOf(land: PlanetLand, random: Random, many: Int) =
		generateSequence { random.nextInt(3_000_000) - 1_500_000 to random.nextInt(2_000_000) - 1_000_000 }.filter { (x, z) -> land.column(x, z).water > 66.0 }.take(many).toList()

	private companion object {
		val SIDES = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
	}
}
