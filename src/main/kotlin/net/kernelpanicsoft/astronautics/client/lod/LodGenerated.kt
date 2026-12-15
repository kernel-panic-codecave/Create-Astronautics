package net.kernelpanicsoft.astronautics.client.lod

import net.kernelpanicsoft.astronautics.lod.VoxyFormat
import net.kernelpanicsoft.astronautics.lod.VoxyFormat.SIZE
import net.kernelpanicsoft.astronautics.lod.VoxyMapper
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.space.LodTiles
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * The voxel LOD where nothing's been seen, made from the planet's own generator (docs/space.md: voxels all the way out):
 * a section at any level from the far-terrain tile of the same place and level (LodTiles: its 33 × 33 samples, a cell
 * a voxel), each voxel column the highest ground of its cell's corners (as Voxy's mip keeps the most solid), the blocks
 * the dimension's surface rules put there (its top, filler, below; stone where they weren't asked), the fluid over it,
 * lit by the sky (less with water's depth). Tiles are asked for from the server (a few at a time) and kept (the least
 * lately used let go past [KEPT]).
 */
class LodGenerated(private val dimension: String) {
	private data class TileKey(val level: Int, val tx: Int, val tz: Int)

	/** A tile as it's drawn from: its samples, and per voxel column (32 × 32) what's there, in [mapper]'s ids. */
	private class Gen(val samples: LodTiles.Samples, val tile: LodTiles.Tile) {
		@Volatile var columns: Columns? = null
		@Volatile var used = 0L
	}

	/** A tile's voxel columns: ground top, fluid top (wet or not), the fluid's block, biome, top/filler/below blocks; least ground round each. */
	private class Columns(val top: IntArray, val fluidTop: IntArray, val fluid: IntArray, val biome: IntArray, val blocks: Array<IntArray>, val lowest: IntArray)

	private val tiles = ConcurrentHashMap<TileKey, Gen>()
	/** Tiles wanted, not yet asked for: asked for the biggest on screen first (see [tick]), not as they came. */
	private val wanted = ConcurrentHashMap.newKeySet<TileKey>()
	private val asked = ConcurrentHashMap.newKeySet<TileKey>()
	private val inFlight = AtomicInteger()
	@Volatile private var clock = 0L
	private var lastHere: Pair<Long, Long>? = null
	/** Where the camera was at the last [tick] (blocks), what's wanted's ranked from. */
	private var camX = 0.0
	private var camZ = 0.0

	/** How many tiles are here, and wanted or on their way (for tests). */
	val count: Int get() = tiles.size
	val pending: Int get() = wanted.size + inFlight.get()

	/** A tile come from the server. */
	fun arrived(tile: LodTiles.Tile) {
		val key = TileKey(tile.level, tile.tx.toInt(), tile.tz.toInt())
		if (asked.remove(key)) inFlight.decrementAndGet()
		tiles[key] = Gen(tile.samples(), tile)
	}

	/**
	 * Tiles wanted asked for (render thread), a few at a time, the nearest for their size first (from the camera at
	 * [cx], [cz]: what's biggest on screen, so the ground by the player isn't left behind those far off asked for
	 * before); the least lately used let go past [KEPT]. Those under the camera at every level up to [top] (and round
	 * it, up to level 4) wanted at once, before the tree
	 * comes down to them: its walk down is a tile a level, and this way they're there as it comes.
	 */
	fun tick(cx: Double, cz: Double, top: Int) {
		clock++
		camX = cx; camZ = cz
		val here = Math.floorDiv(cx.toLong(), SIZE.toLong()) to Math.floorDiv(cz.toLong(), SIZE.toLong())
		if (here != lastHere) {
			lastHere = here
			for (level in top downTo 0) {
				val span = SIZE.toLong() shl level
				val tx = Math.floorDiv(cx.toLong(), span).toInt(); val tz = Math.floorDiv(cz.toLong(), span).toInt()
				val r = if (level <= 4) 1 else 0
				for (dx in -r..r) for (dz in -r..r) {
					val k = TileKey(level, tx + dx, tz + dz)
					if (!tiles.containsKey(k) && k !in asked) wanted += k
				}
			}
		}
		val room = IN_FLIGHT - inFlight.get()
		if (room > 0 && wanted.isNotEmpty()) {
			for (key in wanted.sortedBy(::rank).take(room)) {
				wanted -= key
				if (tiles.containsKey(key) || !asked.add(key)) continue
				inFlight.incrementAndGet()
				AstronauticsNetwork.toServer(LodTiles.Ask(dimension, key.level, key.tx.toLong(), key.tz.toLong()))
			}
		}
		if (tiles.size > KEPT) {
			// (When each was last used, as it stands now: they're used on other threads while this sorts.)
			val used = tiles.entries.map { it.key to it.value.used }
			used.sortedBy { it.second }.take(tiles.size - KEPT).forEach { tiles.remove(it.first) }
		}
	}

	/** Where [key]'s tile is (for tests): here, asked for, wanted (how many wanted are asked for before it, of how many), or none of these. */
	fun state(key: LodKey): String {
		val tk = TileKey(key.level, key.x, key.z)
		return when {
			tiles.containsKey(tk) -> "here"
			tk in asked -> "asked (${inFlight.get()} out)"
			tk in wanted -> "wanted, ${wanted.count { rank(it) < rank(tk) }} before it of ${wanted.size}"
			else -> "not asked"
		}
	}

	/** How far [key]'s tile is from the camera for its size (across the ground, to its nearest edge, in its own spans): least first. */
	private fun rank(key: TileKey): Double {
		val span = (SIZE.toLong() shl key.level).toDouble()
		val dx = maxOf(0.0, key.tx * span - camX, camX - (key.tx + 1) * span)
		val dz = maxOf(0.0, key.tz * span - camZ, camZ - (key.tz + 1) * span)
		return Math.sqrt(dx * dx + dz * dz) / span
	}

	/** Whether [key]'s tile's here (asked for if it isn't). */
	fun ready(key: LodKey): Boolean = gen(key, true) != null

	private fun gen(key: LodKey, ask: Boolean): Gen? {
		val tk = TileKey(key.level, key.x, key.z)
		val g = tiles[tk]
		if (g == null) { if (ask && tk !in asked) wanted += tk; return null }
		g.used = clock
		return g
	}

	/** [key]'s generated voxels and child mask, in [mapper]'s ids; null if its tile isn't here yet (asked for, if [ask]). */
	fun section(key: LodKey, mapper: VoxyMapper, ask: Boolean = true): Pair<LongArray, Int>? {
		val g = gen(key, ask) ?: return null
		val c = columns(g, mapper, key.level)
		val v = 1 shl key.level
		val y0 = key.y.toLong() * SIZE * v
		val voxels = LongArray(VoxyFormat.VOLUME)
		for (j in 0 until SIZE) for (i in 0 until SIZE) {
			val n = j * SIZE + i
			for (k in 0 until SIZE) voxels[VoxyFormat.index(i, k, j)] = voxel(c, n, y0 + k.toLong() * v, v)
		}
		return voxels to mask(c, key.level, y0, v)
	}

	/**
	 * Column [n]'s voxel from [yb], [v] blocks tall: ground or fluid, whichever fills more of it (so a coarse voxel
	 * holding the sea's floor and the deep water over it is the water, as it's seen from above), else air. Coarse (4
	 * blocks or more), something only if they fill half of it: the surface at the voxel boundary nearest it, not the one
	 * over it (else the coarser, the higher the land and sea stand).
	 */
	private fun voxel(c: Columns, n: Int, yb: Long, v: Int): Long {
		val top = c.top[n]
		val yt = yb + v - 1
		val ground = (minOf(top.toLong(), yt) - yb + 1).coerceAtLeast(0)
		val wet = if (c.fluid[n] == 0) 0L else (minOf(c.fluidTop[n].toLong(), yt) - maxOf(top + 1L, yb) + 1).coerceAtLeast(0)
		if (v >= 4 && (ground + wet) * 2 < v) return VoxyFormat.OPEN_AIR
		return when {
			ground > 0 && ground >= wet -> {
				// (Its column's surface block if it's the column's top voxel (none solid over it, by the same rule), its
				// filler just under, rock further down: the surface's colour at every level, wherever its voxel's top is.)
				val over = top - yt
				val surface = if (v >= 4) (over * 2 < v) else (over <= 0)
				val block = when {
					surface -> c.blocks[0][n]
					over < (if (v >= 4) v / 2 else 0) + 3 -> c.blocks[1][n]
					else -> c.blocks[2][n]
				}
				VoxyFormat.voxel(block, c.biome[n], 0, 0)
			}
			wet > 0 -> VoxyFormat.voxel(c.fluid[n], c.biome[n], maxOf(0, 15 - (c.fluidTop[n] - yt).toInt()), 0)
			else -> VoxyFormat.OPEN_AIR
		}
	}

	/**
	 * Which of a level-[level] section's children (from [y0], voxels [v] blocks) can be seen, at their size or any finer
	 * (under the half-filled rule a column's surface voxel's top isn't at one height at every level, but at any voxel
	 * size up to a child's within half the child's voxel of the true surface): those whose height comes within that of
	 * the span from some column's surface down to the lowest of its and its neighbours' (a cliff's face, or just its top).
	 * None wholly buried or empty.
	 */
	private fun mask(c: Columns, level: Int, y0: Long, v: Int): Int {
		if (level == 0) return 0
		val half = v / 2
		val tops = LongArray(SIZE * SIZE) { n -> maxOf(c.top[n], if (c.fluid[n] != 0) c.fluidTop[n] else Int.MIN_VALUE).toLong() }
		var mask = 0
		for (slot in 0 until 8) {
			val dx = slot and 1; val dz = (slot shr 1) and 1; val dy = (slot shr 2) and 1
			val bottom = y0 + dy * 16L * v
			val top = bottom + 16L * v - 1
			search@ for (j in dz * 16 until dz * 16 + 16) for (i in dx * 16 until dx * 16 + 16) {
				val n = j * SIZE + i
				var low = tops[n]
				if (i > 0) low = minOf(low, tops[n - 1]); if (i < SIZE - 1) low = minOf(low, tops[n + 1])
				if (j > 0) low = minOf(low, tops[n - SIZE]); if (j < SIZE - 1) low = minOf(low, tops[n + SIZE])
				if (tops[n] + half >= bottom && low - half <= top) { mask = mask or (1 shl slot); break@search }
			}
		}
		return mask
	}

	/**
	 * [g]'s voxel columns in [mapper]'s ids (made once): each the highest ground of its cell's corners at levels 0 and 1
	 * (cells of a block or two: as Voxy's mip keeps the most solid), their mean further up (so coasts stay where they
	 * are, the land not spreading over the sea level by level).
	 */
	private fun columns(g: Gen, mapper: VoxyMapper, level: Int): Columns {
		g.columns?.let { return it }
		val s = g.samples
		val t = g.tile
		val n = LodTiles.SAMPLES
		val top = IntArray(SIZE * SIZE); val fluidTop = IntArray(SIZE * SIZE); val fluid = IntArray(SIZE * SIZE)
		val biome = IntArray(SIZE * SIZE); val blocks = Array(3) { IntArray(SIZE * SIZE) }
		val fluids = t.fluids.map { mapper.block(BuiltInRegistries.BLOCK.get(ResourceLocation.parse(it)).defaultBlockState()) }
		val states = t.blocks.map { Block.stateById(it) }
		val ids = HashMap<BlockState, Int>()
		fun id(s: BlockState) = ids.getOrPut(s) { mapper.block(s) }
		val biomes = t.palette.map { mapper.biome(it) }
		for (j in 0 until SIZE) for (i in 0 until SIZE) {
			val k = j * SIZE + i
			val corners = intArrayOf(j * n + i, j * n + i + 1, (j + 1) * n + i, (j + 1) * n + i + 1)
			top[k] = if (level <= 1) corners.maxOf { s.heights[it].toInt() } else Math.round(corners.sumOf { s.heights[it].toInt() } / 4.0).toInt()
			val wet = corners.firstOrNull { s.fluids[it] != 0.toByte() }
			if (wet != null) { fluid[k] = fluids[(s.fluids[wet].toInt() and 0xFF) - 1]; fluidTop[k] = corners.maxOf { s.fluidTops[it].toInt() } }
			val here = corners[0]
			biome[k] = biomes.getOrElse(s.biomes[here].toInt() and 0xFF) { 0 }
			for (l in 0 until 3) {
				val at = s.surface[l][here].toInt() and 0xFF
				blocks[l][k] = id(if (at != 0) states[at - 1] else fallback(l, wet != null))
			}
		}
		val lowest = IntArray(SIZE * SIZE) { k ->
			val i = k % SIZE; val j = k / SIZE
			var m = top[k]
			if (i > 0) m = minOf(m, top[k - 1]); if (i < SIZE - 1) m = minOf(m, top[k + 1])
			if (j > 0) m = minOf(m, top[k - SIZE]); if (j < SIZE - 1) m = minOf(m, top[k + SIZE])
			// (Under a fluid, its floor's seen from its surface.)
			if (fluid[k] != 0) m = minOf(m, top[k])
			m
		}
		return Columns(top, fluidTop, fluid, biome, blocks, lowest).also { g.columns = it }
	}

	/** Where the surface rules weren't asked (another generator): grass (sand under a fluid), dirt, stone. */
	private fun fallback(layer: Int, wet: Boolean): BlockState = when (layer) {
		0 -> if (wet) Blocks.SAND.defaultBlockState() else Blocks.GRASS_BLOCK.defaultBlockState()
		1 -> if (wet) Blocks.SAND.defaultBlockState() else Blocks.DIRT.defaultBlockState()
		else -> Blocks.STONE.defaultBlockState()
	}

	companion object {
		/** Tiles kept, and asked for at once. */
		const val KEPT = 6000
		const val IN_FLIGHT = 48
	}
}
