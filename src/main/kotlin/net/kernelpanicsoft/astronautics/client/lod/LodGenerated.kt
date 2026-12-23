package net.kernelpanicsoft.astronautics.client.lod

import net.kernelpanicsoft.astronautics.lod.LodFormat
import net.kernelpanicsoft.astronautics.lod.LodFormat.SIZE
import net.kernelpanicsoft.astronautics.lod.LodMapper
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
	/**
	 * The planet's map ([tick]'s; none, not a planet): it wraps both ways at its edges, so a section past one (or across
	 * it) is made of the map's own tiles, a column at a time, each from where it wraps to. Only the map's tiles are made.
	 */
	@Volatile
	var shape: net.kernelpanicsoft.astronautics.world.PlanetNoise.Shape? = null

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
					if (!tiles.containsKey(k) && k !in asked && onMap(k)) wanted += k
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

	/** What the level-[level] far terrain has at block column ([x], [z]) (for tests): its biome, surface block and ground's top; null if its tile isn't here. */
	fun columnAt(level: Int, x: Int, z: Int, mapper: LodMapper): String? {
		val span = SIZE shl level
		val key = LodKey(dimension, level, Math.floorDiv(x, span), 0, Math.floorDiv(z, span))
		val c = columnsOf(key, mapper, false) ?: return null
		val n = (Math.floorMod(z, span) shr level) * SIZE + (Math.floorMod(x, span) shr level)
		return "${mapper.biomeName(c.biome[n])}, ${mapper.state(c.blocks[0][n])}, top ${c.top[n]}${if (c.fluid[n] != 0) ", fluid to ${c.fluidTop[n]}" else ""}"
	}

	/** How far [key]'s tile is from the camera for its size (across the ground, to its nearest edge, in its own spans): least first. */
	private fun rank(key: TileKey): Double {
		val span = (SIZE.toLong() shl key.level).toDouble()
		val dx = maxOf(0.0, key.tx * span - camX, camX - (key.tx + 1) * span)
		val dz = maxOf(0.0, key.tz * span - camZ, camZ - (key.tz + 1) * span)
		return Math.sqrt(dx * dx + dz * dz) / span
	}

	/** Whether tile [k] has any of the map in it (all of it, not a planet). */
	private fun onMap(k: TileKey): Boolean {
		val m = shape ?: return true
		val span = SIZE.toLong() shl k.level
		val x0 = (m.centreX - m.half).toLong(); val z0 = (m.centreZ - m.halfZ).toLong()
		return k.tx * span < x0 + m.side && (k.tx + 1) * span > x0 && k.tz * span < z0 + m.sideZ && (k.tz + 1) * span > z0
	}

	/** Whether tile [k] is wholly on the map (all of it, not a planet): its columns all its own. */
	private fun withinMap(k: TileKey): Boolean {
		val m = shape ?: return true
		val span = SIZE.toLong() shl k.level
		val x0 = (m.centreX - m.half).toLong(); val z0 = (m.centreZ - m.halfZ).toLong()
		return k.tx * span >= x0 && (k.tx + 1) * span <= x0 + m.side && k.tz * span >= z0 && (k.tz + 1) * span <= z0 + m.sideZ
	}

	private fun gen(key: LodKey, ask: Boolean): Gen? = gen(TileKey(key.level, key.x, key.z), ask)

	private fun gen(tk: TileKey, ask: Boolean): Gen? {
		val g = tiles[tk]
		if (g == null) { if (ask && tk !in asked) wanted += tk; return null }
		g.used = clock
		return g
	}

	/** [key]'s generated voxels and child mask, in [mapper]'s ids; null if its tile isn't here yet (asked for, if [ask]). */
	fun section(key: LodKey, mapper: LodMapper, ask: Boolean = true): Pair<LongArray, Int>? {
		val c = columnsOf(key, mapper, ask) ?: return null
		val v = 1 shl key.level
		val y0 = key.y.toLong() * SIZE * v
		val voxels = LongArray(LodFormat.VOLUME)
		for (j in 0 until SIZE) for (i in 0 until SIZE) {
			val n = j * SIZE + i
			for (k in 0 until SIZE) voxels[LodFormat.index(i, k, j)] = voxel(c, n, y0 + k.toLong() * v, v)
		}
		return voxels to mask(c, key.level, y0, v)
	}

	/**
	 * [key]'s columns: its tile's, if it's wholly on the map; else (past an edge, or across one) each column the one it
	 * wraps round to, from the map's own tiles (the nearest column, where the map's width isn't a whole number of
	 * them). Null if any tile's not here yet (asked for, if [ask]).
	 */
	private fun columnsOf(key: LodKey, mapper: LodMapper, ask: Boolean): Columns? {
		val own = TileKey(key.level, key.x, key.z)
		val m = shape
		if (m == null || withinMap(own)) return gen(own, ask)?.let { columns(it, mapper, key.level) }
		val span = SIZE.toLong() shl key.level
		val v = 1L shl key.level
		val x0 = (m.centreX - m.half).toLong(); val z0 = (m.centreZ - m.halfZ).toLong()
		val from = HashMap<TileKey, Columns?>()
		val top = IntArray(SIZE * SIZE); val fluidTop = IntArray(SIZE * SIZE); val fluid = IntArray(SIZE * SIZE)
		val biome = IntArray(SIZE * SIZE); val blocks = Array(3) { IntArray(SIZE * SIZE) }
		var missing = false
		for (j in 0 until SIZE) for (i in 0 until SIZE) {
			val wx = Math.floorMod(key.x * span + i * v - x0, m.side.toLong()) + x0
			val wz = Math.floorMod(key.z * span + j * v - z0, m.sideZ.toLong()) + z0
			val tk = TileKey(key.level, Math.floorDiv(wx, span).toInt(), Math.floorDiv(wz, span).toInt())
			val c = from.getOrPut(tk) { gen(tk, ask)?.let { columns(it, mapper, key.level) } }
			if (c == null) { missing = true; continue }
			val at = ((wz - tk.tz * span) / v).toInt() * SIZE + ((wx - tk.tx * span) / v).toInt()
			val k = j * SIZE + i
			top[k] = c.top[at]; fluidTop[k] = c.fluidTop[at]; fluid[k] = c.fluid[at]; biome[k] = c.biome[at]
			for (l in 0 until 3) blocks[l][k] = c.blocks[l][at]
		}
		if (missing) return null
		return Columns(top, fluidTop, fluid, biome, blocks, lowestOf(top, fluid))
	}

	/**
	 * Column [n]'s voxel from [yb], [v] blocks tall, its top where the column's is ([LodFormat.fill]: a voxel's 32nds, a
	 * block or finer up to 32-block voxels, so a plain lies at one height at every level; coarser, its height rounded to
	 * the nearest 32nd, the same for every column). Under the ground's surface, ground (its surface block if its top's
	 * the surface, its filler just under, rock further down); over it, a fluid's surface higher (the sea, a lake) makes it
	 * fluid up to there (so a coarse voxel holding the sea's floor and the water over it is the water, seen from above
	 * as it is: the floor's under it); else air.
	 */
	private fun voxel(c: Columns, n: Int, yb: Long, v: Int): Long {
		val q = maxOf(1, v / 32).toLong()
		fun quantized(y: Long) = Math.floorDiv(y + q / 2, q) * q
		// (Wet or not decided before rounding: rounded alike, shallow water and its floor would meet and the coast go.)
		val fluid = if (c.fluid[n] != 0 && c.fluidTop[n] > c.top[n]) quantized(c.fluidTop[n] + 1L) else null
		val ground = quantized(c.top[n] + 1L).let { if (fluid != null) minOf(it, fluid - q) else it }
		val yt = yb + v
		return when {
			yt <= ground -> {
				// (Ground above this voxel's top: its surface block where that's the surface, filler just under, rock below.)
				val over = ground - yt
				val block = when {
					over == 0L -> c.blocks[0][n]
					over < (if (v >= 4) v / 2 else 0) + 3 -> c.blocks[1][n]
					else -> c.blocks[2][n]
				}
				LodFormat.voxel(block, c.biome[n], 0, 0)
			}
			fluid != null && yb < fluid -> {
				val fill = if (fluid >= yt) 0 else ((fluid - yb) * 32 / v).toInt()
				LodFormat.withFill(LodFormat.voxel(c.fluid[n], c.biome[n], maxOf(0, 15 - (fluid - yt).toInt()), 0), fill)
			}
			yb < ground -> LodFormat.withFill(LodFormat.voxel(c.blocks[0][n], c.biome[n], 0, 0), ((ground - yb) * 32 / v).toInt())
			else -> LodFormat.OPEN_AIR
		}
	}

	/**
	 * Which of a level-[level] section's children (from [y0], voxels [v] blocks) can be seen, at their size or any finer
	 * (a column's top at every level where it is, but for rounding to a 32nd of a coarse voxel): those whose height comes within that of
	 * the span from some column's surface down to the lowest of its and its neighbours' (a cliff's face, or just its top).
	 * None wholly buried or empty.
	 */
	private fun mask(c: Columns, level: Int, y0: Long, v: Int): Int {
		if (level == 0) return 0
		val half = maxOf(1, v / 32)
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
	 * [g]'s voxel columns in [mapper]'s ids (made once). Each column all one sample's, never a blend (so its contours,
	 * coast and palette agree: a plain stays at its height, a cliff's foot and top stay where they are with no ledge made
	 * halfway, the shore's sand where the shore is): at level 0 its own block's (its cell's first corner is its block);
	 * coarser, its cell's corner whose ground's nearest their mean (what's over most of it), the lower of two as near (so
	 * hills and coasts don't grow level by level). Its ground, fluid (and its top), biome and surface blocks that one's.
	 */
	private fun columns(g: Gen, mapper: LodMapper, level: Int): Columns {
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
			val here = if (level == 0) corners[0] else {
				val mean = corners.sumOf { s.heights[it].toInt() } / 4.0
				corners.sortedWith(compareBy({ kotlin.math.abs(s.heights[it] - mean) }, { s.heights[it] })).first()
			}
			top[k] = s.heights[here].toInt()
			val wet = s.fluids[here] != 0.toByte()
			if (wet) { fluid[k] = fluids[(s.fluids[here].toInt() and 0xFF) - 1]; fluidTop[k] = s.fluidTops[here].toInt() }
			biome[k] = biomes.getOrElse(s.biomes[here].toInt() and 0xFF) { 0 }
			for (l in 0 until 3) {
				val at = s.surface[l][here].toInt() and 0xFF
				blocks[l][k] = id(if (at != 0) states[at - 1] else fallback(l, wet))
			}
		}
		return Columns(top, fluidTop, fluid, biome, blocks, lowestOf(top, fluid)).also { g.columns = it }
	}

	/** Each column's least ground, of its own and its four neighbours' (under a fluid, its own). */
	private fun lowestOf(top: IntArray, fluid: IntArray): IntArray =
		IntArray(SIZE * SIZE) { k ->
			val i = k % SIZE; val j = k / SIZE
			var m = top[k]
			if (i > 0) m = minOf(m, top[k - 1]); if (i < SIZE - 1) m = minOf(m, top[k + 1])
			if (j > 0) m = minOf(m, top[k - SIZE]); if (j < SIZE - 1) m = minOf(m, top[k + SIZE])
			// (Under a fluid, its floor's seen from its surface.)
			if (fluid[k] != 0) m = minOf(m, top[k])
			m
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
