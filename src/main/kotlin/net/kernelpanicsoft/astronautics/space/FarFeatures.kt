package net.kernelpanicsoft.astronautics.space

import it.unimi.dsi.fastutil.ints.IntArrayList
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.mixin.world.ChunkGeneratorFeaturesAccessor
import net.minecraft.core.BlockPos
import net.minecraft.core.Holder
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.GenerationChunkHolder
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.WorldGenRegion
import net.minecraft.util.StaticCache2D
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.LevelHeightAccessor
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.biome.FeatureSorter
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LeavesBlock
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.ChunkAccess
import net.minecraft.world.level.chunk.ProtoChunk
import net.minecraft.world.level.chunk.UpgradeData
import net.minecraft.world.level.chunk.status.ChunkPyramid
import net.minecraft.world.level.chunk.status.ChunkStatus
import net.minecraft.world.level.levelgen.GenerationStep
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.level.levelgen.WorldgenRandom
import net.minecraft.world.level.levelgen.XoroshiroRandomSource
import net.minecraft.world.level.material.FluidState
import net.minecraft.world.level.material.Fluids
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * What stands on a planet's far terrain (LodTiles): the trees, boulders, icebergs and the like its generator's own
 * features put there, any pack's, without making a chunk. Near ([decoration]), each chunk's features placed as the game
 * places them, by their own code, in their order, from its seeds, so a tree far off is the one that's there when its
 * chunk's made; but over a stand-in of the ground (ColumnSampler's heights, SurfaceProbe's blocks: no caves in it), and
 * a chunk at a time, none seeing another's. Farther ([canopy]), where a cell's as wide as a tree or wider, a column
 * drawn at random from those a few of its biome's chunks came to: as much of it wooded, as high, of the same trees.
 *
 * Nothing's done to the real level: the stand-in ([Region]) keeps what's placed to itself (no blocks, block entities,
 * entities or points of interest). Structures are not among them. Used from the far terrain's own threads.
 */
class FarFeatures private constructor(private val level: ServerLevel, private val sampler: ColumnSampler, private val steps: List<FeatureSorter.StepFeatureData>,
		private val shape: net.kernelpanicsoft.astronautics.world.PlanetNoise.Shape?) {
	private val generator = sampler.generator
	private val biomes = level.registryAccess().registryOrThrow(Registries.BIOME)
	private val holders = ConcurrentHashMap<String, Holder<Biome>>()
	private val heights = LevelHeightAccessor.create(sampler.minY, generator.genDepth)

	/** A chunk's ground, by column (z, then x): its top, the fluid over it (null for none) and its top, its biome; its surface blocks as they're asked for. */
	private class Ground(val top: IntArray, val fluid: Array<BlockState?>, val fluidTop: IntArray, val biome: Array<Holder<Biome>>) {
		val layers = arrayOfNulls<SurfaceProbe.Layers>(256)
		fun surface(k: Int): Int = if (fluid[k] != null) fluidTop[k] else top[k]
	}

	/**
	 * What a chunk's features put down, over it and up to a chunk past it either way: blocks standing on the ground (or
	 * in a fluid's surface: ice), and its surface's own changed. Each a place ([pack]) and a block state's id.
	 */
	class Decoration(val at: IntArray, val state: IntArray, val surfaceAt: IntArray, val surfaceState: IntArray)

	/** What stands on a column: so high over its surface, topped by [state]. */
	class Canopy(val height: Int, val state: BlockState)

	private val grounds = kept<Ground>(6000)
	private val decorations = kept<Decoration>(3000)

	/** A biome's columns, of its chunks tried so far: what stood on each (null, nothing). */
	private class Pool { val chunks = HashSet<Long>(); @Volatile var columns: Array<Canopy?> = emptyArray() }
	private val pools = ConcurrentHashMap<String, Pool>()

	fun holder(name: String): Holder<Biome> = holders.computeIfAbsent(name) { biomes.getHolderOrThrow(ResourceKey.create(Registries.BIOME, ResourceLocation.parse(it))) }

	// (A ground that folds goes on past its edges of itself: no shape, for it.)
	/** Chunk coordinate [c] round the planet, where its map ([side] blocks from [origin]) is whole chunks. */
	private fun wrap(c: Int, origin: Int, side: Int): Int =
		if (side % 16 != 0 || origin % 16 != 0) c else Math.floorMod(c - (origin shr 4), side shr 4) + (origin shr 4)
	private fun wrapX(cx: Int) = shape?.let { wrap(cx, it.centreX - it.half, it.side) } ?: cx
	private fun wrapZ(cz: Int) = shape?.let { wrap(cz, it.centreZ - it.halfZ, it.sideZ) } ?: cz

	private fun ground(cx: Int, cz: Int): Ground = grounds.get(ChunkPos.asLong(cx, cz)) {
		val columns = sampler.sampleGrid(cx * 16L, cz * 16L, 1, 16, { wrapBlockX(it) }, { wrapBlockZ(it) })!!
		Ground(IntArray(256) { columns[it].top }, Array(256) { columns[it].fluid }, IntArray(256) { columns[it].fluidTop }, Array(256) { holder(columns[it].biome) })
	}
	private fun wrapBlockX(x: Long): Int = shape?.let { (Math.floorMod(x - (it.centreX - it.half), it.side.toLong()) + (it.centreX - it.half)).toInt() } ?: x.toInt()
	private fun wrapBlockZ(z: Long): Int = shape?.let { (Math.floorMod(z - (it.centreZ - it.halfZ), it.sideZ.toLong()) + (it.centreZ - it.halfZ)).toInt() } ?: z.toInt()

	/** What chunk ([cx], [cz])'s features put down ([probe] the asking thread's own). */
	fun decoration(cx: Int, cz: Int, probe: SurfaceProbe): Decoration {
		val x = wrapX(cx); val z = wrapZ(cz)
		return decorations.get(ChunkPos.asLong(x, z)) {
			val start = System.nanoTime()
			decorate(x, z, probe).also {
				val n = made.incrementAndGet(); val total = took.addAndGet(System.nanoTime() - start)
				if (n % 1000 == 0L) CreateAstronautics.LOGGER.info("Far terrain: {} chunks' features placed, {} us each", n, total / n / 1000)
			}
		}
	}

	private fun decorate(cx: Int, cz: Int, probe: SurfaceProbe): Decoration {
		val stands = HashMap<Long, Stand>()
		fun stand(x: Int, z: Int) = stands.getOrPut(ChunkPos.asLong(x, z)) { Stand(ChunkPos(x, z), ground(wrapX(x), wrapZ(z)), probe) }
		val centre = stand(cx, cz)
		val region = Region(level, centre, ::stand)
		val here = centre.ground.biome.toSet()
		val random = WorldgenRandom(XoroshiroRandomSource(0L))
		val origin = BlockPos(cx * 16, sampler.minY, cz * 16)
		val seed = random.setDecorationSeed(level.seed, origin.x, origin.z)
		for (step in STEPS) {
			val data = steps.getOrNull(step) ?: continue
			val indices = sortedSetOf<Int>()
			for (biome in here) generator.getBiomeGenerationSettings(biome).features().getOrNull(step)?.forEach { indices += data.indexMapping().applyAsInt(it.value()) }
			for (i in indices) {
				val feature = data.features()[i]
				random.setFeatureSeed(seed, i, step)
				// (One that can't be placed on a stand-in left out, the rest placed: each has its own seed.)
				try { feature.placeWithBiomeCheck(region, generator, random, origin) } catch (e: Exception) {
					if (failed.add(feature)) CreateAstronautics.LOGGER.debug("Far terrain: {} not placed", feature.feature().unwrapKey().map { it.location().toString() }.orElse("a feature"), e)
				}
			}
		}
		val at = IntArrayList(); val state = IntArrayList(); val surfaceAt = IntArrayList(); val surfaceState = IntArrayList()
		for (s in stands.values) {
			val dx = (s.pos.x - cx) * 16; val dz = (s.pos.z - cz) * 16
			if (dx !in -16..16 || dz !in -16..16) continue
			val g = s.ground
			for (e in s.changes.long2ObjectEntrySet()) {
				val x = BlockPos.getX(e.longKey) and 15; val y = BlockPos.getY(e.longKey); val z = BlockPos.getZ(e.longKey) and 15
				val k = z * 16 + x
				val wet = g.fluid[k] != null
				val was = e.value
				// (Snow lying on the ground is the ground's top white; on anything else, let be.)
				val snow = was.`is`(Blocks.SNOW) && y == g.top[k] + 1 && !wet
				if (y < g.top[k] || !(snow || was.blocksMotion())) continue
				if (was.`is`(Blocks.SNOW) && !snow) continue
				if (snow || y == g.top[k]) {
					// (Snow over a surface changed besides: the snow's what's seen, whichever comes first.)
					val place = pack(dx + x, 0, dz + z)
					val had = surfaceAt.indexOf(place)
					val id = Block.getId(if (snow) Blocks.SNOW_BLOCK.defaultBlockState() else was)
					if (had < 0) { surfaceAt.add(place); surfaceState.add(id) } else if (snow) surfaceState.set(had, id)
					continue
				}
				at.add(pack(dx + x, y, dz + z))
				// (Leaves all one: how far they are from their log doesn't show.)
				state.add(Block.getId(if (was.block is LeavesBlock) was.block.defaultBlockState() else was))
			}
		}
		return Decoration(at.toIntArray(), state.toIntArray(), surfaceAt.toIntArray(), surfaceState.toIntArray())
	}

	/**
	 * [biome]'s columns made ready for [canopy], from chunks it's in ([places]: blocks x, z, round the planet already): a few
	 * of them tried, till [POOL] have been.
	 */
	fun prepare(biome: String, places: List<Pair<Int, Int>>, probe: SurfaceProbe) {
		val pool = pools.computeIfAbsent(biome) { Pool() }
		if (pool.chunks.size >= POOL) return
		synchronized(pool) {
			val holder = holder(biome)
			val step = maxOf(1, places.size / POOL)
			for (i in places.indices step step) {
				if (pool.chunks.size >= POOL) return
				val cx = places[i].first shr 4; val cz = places[i].second shr 4
				if (!pool.chunks.add(ChunkPos.asLong(cx, cz))) continue
				val g = ground(cx, cz)
				val d = decoration(cx, cz, probe)
				val top = arrayOfNulls<Canopy>(256)
				for (n in d.at.indices) {
					val x = xOf(d.at[n]); val z = zOf(d.at[n])
					if (x !in 0..15 || z !in 0..15) continue
					val k = z * 16 + x
					val h = yOf(d.at[n]) - g.surface(k)
					if (h > 0 && h > (top[k]?.height ?: 0)) top[k] = Canopy(minOf(h, 255), Block.stateById(d.state[n]))
				}
				pool.columns = pool.columns + top.filterIndexed { k, _ -> g.biome[k] == holder }
			}
		}
	}

	/** What stands on a cell of [biome] at ([x], [z]): one of its columns ([prepare]), by the place; null for nothing. */
	fun canopy(biome: String, x: Int, z: Int): Canopy? {
		val columns = pools[biome]?.columns ?: return null
		if (columns.isEmpty()) return null
		val h = net.minecraft.util.Mth.getSeed(x, 0, z)
		return columns[Math.floorMod((h xor (h ushr 21)) * -7046029254386353131L ushr 24, columns.size.toLong()).toInt()]
	}

	/** Whether [biome]'s cold enough at ([x], [y], [z]) for snow to lie, or its water to freeze over (where its features have the game's freezing). */
	fun frozen(biome: String, x: Int, y: Int, z: Int): Boolean {
		val b = holder(biome)
		return b.value().coldEnoughToSnow(BlockPos(x, y, z)) && b.value().hasPrecipitation() &&
			(generator.getBiomeGenerationSettings(b).features().getOrNull(GenerationStep.Decoration.TOP_LAYER_MODIFICATION.ordinal)?.size() ?: 0) > 0
	}

	/** A chunk as features see it: its ground's columns, and what they've changed of them ([changes]). */
	private inner class Stand(private val at: ChunkPos, val ground: Ground, private val probe: SurfaceProbe) : ProtoChunk(at, UpgradeData.EMPTY, heights, biomes, null) {
		val changes = Long2ObjectOpenHashMap<BlockState>()
		/** The highest change in each column. */
		private val highest = IntArray(256) { Int.MIN_VALUE }

		init { setPersistedStatus(ChunkStatus.CARVERS) }

		private fun base(k: Int, y: Int): BlockState {
			val top = ground.top[k]
			if (y > top) return ground.fluid[k]?.takeIf { y <= ground.fluidTop[k] } ?: AIR
			val l = ground.layers[k] ?: run {
				val x = k and 15; val z = k shr 4
				val east = (ground.top[z * 16 + minOf(x + 1, 15)] - ground.top[z * 16 + maxOf(x - 1, 0)]) / 2.0
				val south = (ground.top[minOf(z + 1, 15) * 16 + x] - ground.top[maxOf(z - 1, 0) * 16 + x]) / 2.0
				probe.layers(wrapX(at.x) * 16 + x, wrapZ(at.z) * 16 + z, top, ground.fluid[k] != null, ground.fluidTop[k], east, south).also { ground.layers[k] = it }
			}
			return when (top - y) { 0 -> l.top; in 1..3 -> l.under; else -> l.deep }
		}

		override fun getBlockState(pos: BlockPos): BlockState {
			if (isOutsideBuildHeight(pos.y)) return Blocks.VOID_AIR.defaultBlockState()
			return (if (changes.isEmpty()) null else changes.get(pos.asLong())) ?: base((pos.z and 15) * 16 + (pos.x and 15), pos.y)
		}

		override fun getFluidState(pos: BlockPos): FluidState = if (isOutsideBuildHeight(pos.y)) Fluids.EMPTY.defaultFluidState() else getBlockState(pos).fluidState

		override fun setBlockState(pos: BlockPos, state: BlockState, isMoving: Boolean): BlockState? {
			if (isOutsideBuildHeight(pos.y)) return Blocks.VOID_AIR.defaultBlockState()
			val was = getBlockState(pos)
			changes.put(pos.asLong(), state)
			val k = (pos.z and 15) * 16 + (pos.x and 15)
			highest[k] = maxOf(highest[k], pos.y)
			return was
		}

		override fun getHeight(type: Heightmap.Types, x: Int, z: Int): Int {
			val k = (z and 15) * 16 + (x and 15)
			val floor = type == Heightmap.Types.OCEAN_FLOOR || type == Heightmap.Types.OCEAN_FLOOR_WG
			val base = if (floor) ground.top[k] else ground.surface(k)
			// (As worldgen's are: those of the ground alone don't follow what's put on it.)
			if (highest[k] == Int.MIN_VALUE || type == Heightmap.Types.OCEAN_FLOOR_WG || type == Heightmap.Types.WORLD_SURFACE_WG) return base
			val p = BlockPos.MutableBlockPos(at.minBlockX + (x and 15), maxOf(highest[k], base), at.minBlockZ + (z and 15))
			while (p.y > minBuildHeight && !type.isOpaque.test(getBlockState(p))) p.move(0, -1, 0)
			return p.y
		}

		override fun getNoiseBiome(x: Int, y: Int, z: Int): Holder<Biome> = ground.biome[(z and 3) * 64 + (x and 3) * 4]
	}

	/** The world as a chunk's features see it, round [centre]: stand-ins ([at]), and nothing done past them. */
	private class Region(level: ServerLevel, private val centre: Stand, private val at: (Int, Int) -> Stand) : WorldGenRegion(level,
		StaticCache2D.create<GenerationChunkHolder>(centre.pos.x, centre.pos.z, 0) { _, _ -> null },
		ChunkPyramid.GENERATION_PYRAMID.getStepTo(ChunkStatus.FEATURES), centre) {
		private fun near(x: Int, z: Int) = centre.pos.getChessboardDistance(x, z) <= 1

		override fun getChunk(x: Int, z: Int, status: ChunkStatus, require: Boolean): ChunkAccess? = if (near(x, z)) at(x, z) else if (require) error("chunk $x, $z past the stand-in") else null
		override fun hasChunk(x: Int, z: Int): Boolean = near(x, z)
		// (The planet's own, whichever level it's worked out by: [of].)
		override fun getMinBuildHeight(): Int = centre.minBuildHeight
		override fun getHeight(): Int = centre.height
		override fun ensureCanWrite(pos: BlockPos): Boolean = near(pos.x shr 4, pos.z shr 4)
		override fun setBlock(pos: BlockPos, state: BlockState, flags: Int, recursionLeft: Int): Boolean {
			if (!ensureCanWrite(pos)) return false
			at(pos.x shr 4, pos.z shr 4).setBlockState(pos, state, false)
			return true
		}
		override fun getBlockEntity(pos: BlockPos): BlockEntity? = null
		override fun addFreshEntity(entity: Entity): Boolean = false
	}

	/** The [most] lately used of what's made, by chunk (any thread; two may make the same at once, to the same end). */
	private class Kept<T : Any>(private val most: Int) {
		private val map = object : LinkedHashMap<Long, T>(256, 0.75f, true) {
			override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, T>?) = size > most
		}
		inline fun get(key: Long, make: () -> T): T = synchronized(map) { map[key] } ?: make().also { synchronized(map) { map[key] = it } }
	}
	private fun <T : Any> kept(most: Int) = Kept<T>(most)

	private val made = AtomicLong()
	private val took = AtomicLong()
	private val failed: MutableSet<Any> = ConcurrentHashMap.newKeySet()

	companion object {
		private val AIR = Blocks.AIR.defaultBlockState()

		/** How many of a biome's chunks its columns are drawn from, far off. */
		private const val POOL = 6

		/** The steps whose features are seen from outside: not lakes (dug in the ground), nor what's under it. */
		private val STEPS = listOf(GenerationStep.Decoration.LOCAL_MODIFICATIONS, GenerationStep.Decoration.SURFACE_STRUCTURES,
			GenerationStep.Decoration.VEGETAL_DECORATION, GenerationStep.Decoration.TOP_LAYER_MODIFICATION).map { it.ordinal }

		/** A place from a chunk's corner: x and z from -16 to 47, y from -2048 to 2047. */
		private fun pack(x: Int, y: Int, z: Int): Int = ((x + 16) shl 18) or ((z + 16) shl 12) or (y + 2048)
		fun xOf(at: Int): Int = (at ushr 18) - 16
		fun zOf(at: Int): Int = ((at ushr 12) and 63) - 16
		fun yOf(at: Int): Int = (at and 0xFFF) - 2048

		/**
		 * [sampler]'s generator's, if its ground can be read by the block (its density), its surface level [level] (or, while
		 * that isn't made, any of the world's: of the same seed and registries, all that's asked of it); on the server's thread.
		 */
		fun of(level: ServerLevel, sampler: ColumnSampler, shape: net.kernelpanicsoft.astronautics.world.PlanetNoise.Shape?): FarFeatures? {
			if (sampler.generator !is net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator) return null
			return runCatching { FarFeatures(level, sampler, (sampler.generator as ChunkGeneratorFeaturesAccessor).`astronautics$featuresPerStep`().get(), shape?.takeIf { !it.folded }) }
				.onFailure { CreateAstronautics.LOGGER.warn("Far terrain: no features for {}", level.dimension().location(), it) }.getOrNull()
		}
	}
}
