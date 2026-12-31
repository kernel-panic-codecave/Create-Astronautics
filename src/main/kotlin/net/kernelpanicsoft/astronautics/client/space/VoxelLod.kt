package net.kernelpanicsoft.astronautics.client.space

import com.mojang.blaze3d.systems.RenderSystem
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.lod.LodGpu
import net.kernelpanicsoft.astronautics.client.lod.LodGpuWalk
import net.kernelpanicsoft.astronautics.client.lod.LodLit
import net.kernelpanicsoft.astronautics.client.lod.LodGenerated
import net.kernelpanicsoft.astronautics.client.lod.LodKey as Key
import net.kernelpanicsoft.astronautics.client.lod.LodMesher
import net.kernelpanicsoft.astronautics.client.lod.LodModels
import net.kernelpanicsoft.astronautics.client.lod.LodTree
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.lod.LodFormat
import net.kernelpanicsoft.astronautics.lod.LodLight
import net.kernelpanicsoft.astronautics.lod.LodFormat.SIZE
import net.kernelpanicsoft.astronautics.lod.LodFormat.VOLUME
import net.kernelpanicsoft.astronautics.lod.LodMapper
import net.kernelpanicsoft.astronautics.lod.LodStore
import net.kernelpanicsoft.astronautics.mixin.client.VisibleSectionsAccessor
import net.kernelpanicsoft.astronautics.physics.galaxy.GuyouMap
import net.kernelpanicsoft.astronautics.space.LodTiles
import net.kernelpanicsoft.astronautics.client.map.Surveyed
import net.kernelpanicsoft.astronautics.map.Satellites
import net.kernelpanicsoft.astronautics.physics.galaxy.Survey
import net.kernelpanicsoft.astronautics.world.MapMove
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.world.PlanetNoise
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.client.GraphicsStatus
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.ItemBlockRenderTypes
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.Holder
import net.minecraft.core.SectionPos
import net.minecraft.tags.FluidTags
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.EmptyBlockGetter
import net.minecraft.world.level.LightLayer
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.biome.BiomeManager
import net.minecraft.world.level.block.BushBlock
import net.minecraft.world.level.block.LeavesBlock
import net.minecraft.world.level.block.LiquidBlock
import net.minecraft.world.level.block.PowderSnowBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.DataLayer
import net.minecraft.world.level.chunk.LevelChunk
import net.minecraft.world.level.chunk.PalettedContainer
import net.minecraft.world.level.chunk.PalettedContainerRO
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.level.storage.LevelResource
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.level.ChunkEvent
import org.joml.Matrix4f
import org.joml.Vector3f
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The near world past the loaded chunks, in voxels (docs/space.md: far terrain, near voxel sections; Voxy's way, our own
 * code): what the client's seen of a planet's surface kept as it was (builds and all), in voxels and sections
 * ([LodFormat]: [SIZE]³ voxels over [LodFormat.LEVELS] levels, a voxel 1 block at level 0 and twice as wide each up,
 * a coarser one the mip of its eight), and on disk our own way ([LodStore]: a level's store opened as it's first seen,
 * sections written as they change and read as they're come near).
 *
 * Taken from each chunk as it loads and as it unloads (its blocks as they were left, their biomes and light); meshed off
 * the render thread, each face against air or a see-through neighbour a quad, merged greedily into rectangles of one
 * colour (its block's map colour), lit by facing as blocks are; drawn where its chunks aren't drawn, the level by
 * distance, laid on the sphere as the far terrain is (LodTerrain's shader), over it. From space, a planet's globe is the
 * same sections ([globe]; Globes).
 */
object VoxelLod {
	const val LEVELS = LodFormat.LEVELS

	/** The faces as the LOD numbers them: down, up, north, south, west, east. */
	private val FACES = arrayOf(Direction.DOWN, Direction.UP, Direction.NORTH,
		Direction.SOUTH, Direction.WEST, Direction.EAST)

	/** Where in a chunk (block offsets) its ground's looked for, for [chunksShown]: its middle and its four corners. */
	private val GROUND_AT = listOf(8 to 8, 0 to 0, 15 to 0, 0 to 15, 15 to 15)

	/** How many sections are kept in memory (each some 64 KB). */
	private const val KEPT = 4000

	/** How often (frames) changed sections are written. */
	private const val WRITE_EVERY = 120

	/** How long a level's drawing is kept with nothing of it drawn (nanoseconds). */
	private const val IDLE = 60_000_000_000L

	/** How many times round a planet it's drawn from past its map's edge before it's drawn from the map again. */
	private const val ROUNDS = 8L

	/** How far the camera goes in a frame (blocks) with no thought that it's gone round an edge. */
	private const val STEP = 64.0

	/** How much higher than its build height a planet's ground is reckoned to show past its horizon (blocks: a coarse level's rounding). */
	private const val PEAKS = 1024.0

	/** How a globe's faces are lit, by which way they face: as the overworld's blocks are. */
	private val GLOBE_SHADE = floatArrayOf(0.5f, 1f, 0.8f, 0.8f, 0.6f, 0.6f)

	/**
	 * A section's voxels: a table of the voxels it has and an index into it per voxel (or the first for all), and which
	 * of its children aren't empty. Changed only under its lock, by [edit] (which marks it changed, to be written).
	 */
	private class Section {
		private var table = LongArray(8).also { it[0] = LodFormat.OPEN_AIR }
		private var tableSize = 1
		private val lookup = Long2IntOpenHashMap().apply { defaultReturnValue(-1); put(LodFormat.OPEN_AIR, 0) }
		private var indices: ShortArray? = null
		var childMask = 0
		@Volatile var version = 0
		var changed = false
		var dropped = false
		/** When it was last asked for (frames): the longest unasked let go first. */
		@Volatile var touched = 0L

		@Synchronized
		fun get(i: Int): Long = table[indices?.get(i)?.toInt()?.and(0xFFFF) ?: 0]

		/** Only under its lock. */
		fun set(i: Int, v: Long) {
			var at = lookup.get(v)
			if (at < 0) {
				if (tableSize == 0xFFFF) compact()
				if (tableSize == table.size) table = table.copyOf(table.size * 2)
				at = tableSize++
				table[at] = v
				lookup.put(v, at)
			}
			val idx = indices ?: if (at == 0) return else ShortArray(VOLUME).also { indices = it }
			idx[i] = at.toShort()
		}

		/** Its table made again of only the voxels it has (it only grows as they change). */
		private fun compact() {
			val all = voxels()
			table = LongArray(8).also { it[0] = all[0] }; tableSize = 1
			lookup.clear(); lookup.put(all[0], 0)
			indices = null
			for (i in 0 until VOLUME) set(i, all[i])
		}

		@Synchronized
		fun voxels(): LongArray {
			val idx = indices ?: return LongArray(VOLUME) { table[0] }
			return LongArray(VOLUME) { table[idx[it].toInt() and 0xFFFF] }
		}

		/** Only under its lock. */
		fun fill(voxels: LongArray) { for (i in 0 until VOLUME) set(i, voxels[i]) }

		/** Whether any voxel's something (not air). */
		@Synchronized
		fun nonEmpty(): Boolean {
			val idx = indices ?: return LodFormat.block(table[0]) != 0
			val solid = BooleanArray(tableSize) { LodFormat.block(table[it]) != 0 }
			for (i in 0 until VOLUME) if (solid[idx[i].toInt() and 0xFFFF]) return true
			return false
		}
	}

	/** A level's own: its ids, and its store (null if none: one couldn't be opened, or it's of a newer format). */
	private class Place(val mapper: LodMapper, val store: LodStore?)

	/** A changed section on its way to the store (read from here till it's there). */
	private class Writing(val mask: Int, val voxels: LongArray)

	private val places = ConcurrentHashMap<String, Place>()
	private val sections = ConcurrentHashMap<Key, Section>()
	private val changed = ConcurrentHashMap.newKeySet<Key>()
	private val writing = ConcurrentHashMap<Key, Writing>()
	/** Sections looked for in the store and not there (not looked for again). */
	private val absent = ConcurrentHashMap.newKeySet<Key>()
	/** Where sections are taken in, meshed and blocks drawn: as many threads as the client's config says (resized as it's changed). */
	private val workers = ThreadPoolExecutor(3, 3, 30L, TimeUnit.SECONDS, LinkedBlockingQueue()) {
		Thread(it, "Astronautics voxel LOD").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
	}

	/** [workers] sized as the config has it now (growing, the most first; shrinking, the core first). */
	private fun resizeWorkers() {
		val n = runCatching { AstronauticsConfig.Client.Render.lodThreads }.getOrDefault(3).coerceAtLeast(1)
		if (n == workers.maximumPoolSize) return
		if (n > workers.maximumPoolSize) { workers.maximumPoolSize = n; workers.corePoolSize = n }
		else { workers.corePoolSize = n; workers.maximumPoolSize = n }
	}
	/** The stores' own thread: writes, and reads for what's come near. */
	private val io = Executors.newSingleThreadExecutor { Thread(it, "Astronautics voxel LOD store").apply { isDaemon = true } }
	@Volatile
	private var frame = 0L
	/**
	 * A level as it's drawn (render thread): its own buffers on the GPU (its blocks numbered its own way), its tree and its
	 * walk; from its surface and, its globe, from space. Drawn from past its map's edges as it's gone round, not from the
	 * other side ([move]: from the map to where it's drawn), so nothing's made again as an edge is crossed.
	 */
	private class Drawing(val name: String, place: Place, top: Int, source: LodTree.Source = VoxelLod.source) {
		val gpu = LodGpu().also { it.models = LodModels(workers) }
		private val walk = if (LodGpu.gpuDriven) LodGpuWalk(gpu) else null
		val tree = LodTree(name, top, gpu, source, workers, walk)
		/** Tiles come from the server, to be taken on the render thread. */
		val tilesIn = ConcurrentLinkedQueue<LodTiles.Tile>()
		@Volatile var move = MapMove.NONE
			private set
		/** Where the camera is as it's drawn, and its planet's map. */
		@Volatile private var at: Pair<Double, Double>? = null
		@Volatile private var map: PlanetNoise.Shape? = null
		/** When it was last drawn; whether its globe's been all there to see. */
		var last = System.nanoTime()
		var shown = false
		/** For a map, what'd been seen from orbit as it was made. */
		var survey: Survey? = null

		init { CreateAstronautics.LOGGER.info("Voxel LOD: {} chosen and drawn on the {} ({} blocks known)", name, if (walk != null) "GPU" else "CPU", place.mapper.blockCount) }

		/**
		 * Now drawn round ([x], [z]) on its map: moved so it's nearest where it was (at most [ROUNDS] maps on: back to the
		 * map then); as it was, while that's near (halfway along a fold, turned or not would be as near).
		 */
		fun follow(x: Double, z: Double, shape: PlanetNoise.Shape?) {
			val was = at
			map = shape
			tree.foldedHalf = shape?.half ?: 0
			if (shape == null || was == null) move = MapMove.NONE
			else if (maxOf(abs(move.x(x) - was.first), abs(move.z(z) - was.second)) > STEP) {
				move = shape.near(x, z, was.first, was.second)
				if (maxOf(abs(move.x), abs(move.z)) > ROUNDS * shape.side) move = MapMove.NONE
			}
			at = move.x(x) to move.z(z)
		}

		/**
		 * Section [key] (on the map) changed, wherever it's drawn (any thread): where it's nearest the camera, turned and
		 * not, so past an edge as well; what's drawn there before its tile's come is only what's been seen of it.
		 */
		fun changed(key: Key) {
			tree.changed(key)
			val m = map ?: return
			val (cx, cz) = at ?: return
			val span = SIZE.toLong() shl key.level
			val mx = (key.x + 0.5) * span; val mz = (key.z + 0.5) * span
			for (turned in listOf(false, true)) {
				val move = m.near(mx, mz, cx, cz, turned)
				if (move == MapMove.NONE) continue
				// (Across several there, where the map's width isn't a whole number of its level's.)
				val x = move.startX(key.x * span, span); val z = move.startZ(key.z * span, span)
				for (i in x.floorDiv(span)..(x + span - 1).floorDiv(span)) for (j in z.floorDiv(span)..(z + span - 1).floorDiv(span))
					tree.changed(Key(key.dimension, key.level, i.toInt(), key.y, j.toInt()))
			}
		}

		fun close() { tree.close(); walk?.close(); gpu.close() }
	}
	private val drawings = ConcurrentHashMap<String, Drawing>()

	/** How many sections are kept and were drawn last frame (for tests). */
	val kept: Int get() = sections.size

	@Volatile
	var drawnLast = 0
		private set

	/** How the last level or globe drawn was seen, and which it was (for tests). */
	@Volatile
	var lastView: Pair<String, LodGpu.View>? = null
		private set

	/** How many sections have been read in from stores (for tests). */
	@Volatile
	var readIn = 0
		private set

	/** What the tree's drawing (for tests): drawn by level, nodes, asks out. */
	fun treeStats(level: ClientLevel): String = treeStats(level.dimension().location().toString())
	fun treeStats(name: String): String = drawings[name]?.let { "drawn ${it.tree.drawn} (by level, the CPU's walk: ${it.tree.drawnByLevel.toList()}), ${it.tree.size} nodes, ${it.tree.asksOut} asks out, ${it.tree.waiting} waiting, seen whole ${it.shown}, ${it.gpu.models.count} blocks drawn" } ?: "no tree"

	/**
	 * How the LOD's coming along (for tests): sections drawn; what's still to come (meshes being made, sections waiting
	 * on their tiles, tiles wanted or on their way); tiles here.
	 */
	fun progress(level: ClientLevel): Triple<Int, Int, Int> = progress(level.dimension().location().toString())

	/** [progress] of the level called [name] (its globe's, seen from space). */
	fun progress(name: String): Triple<Int, Int, Int> {
		val tree = drawings[name]?.tree
		val gen = generated[name.removeSuffix(GLOBE)]
		return Triple(tree?.drawn ?: 0, (tree?.asksOut ?: 0) + (tree?.waiting ?: 0) + (gen?.pending ?: 0), gen?.count ?: 0)
	}

	/** What of [level]'s is still to come, each kind by itself (for tests). */
	fun toCome(level: ClientLevel): String {
		val name = level.dimension().location().toString()
		val tree = drawings[name]?.tree; val gen = generated[name]
		return "${tree?.size} nodes of ${tree?.quads} quads, ${tree?.drawn} drawn; ${tree?.asksOut} to mesh, ${tree?.waiting} waiting on tiles; tiles ${gen?.count} here, ${gen?.pending} to come; ${workers.queue.size} jobs before a new one"
	}

	/**
	 * What's in the sections over block ([x], [y], [z]) of [level] at levels 0 to 4 (for tests): voxels that are
	 * something in what's been seen and in what's made, and how many of its columns the seen's taken over.
	 */
	fun inspect(level: ClientLevel, x: Int, y: Int, z: Int): String {
		val name = level.dimension().location().toString()
		val place = places[name] ?: return "no place"
		return (0 until LodFormat.LEVELS).joinToString("; ") { l ->
			val key = Key(name, l, x shr (5 + l), y shr (5 + l), z shr (5 + l))
			val seen = load(key, place)?.voxels()
			val made = generatedOf(name).section(key, place.mapper, ask = false)?.first
			fun count(v: LongArray?) = v?.count { LodFormat.block(it) != 0 } ?: -1
			var columns = 0
			if (seen != null) for (cz in 0 until SIZE) for (cx in 0 until SIZE) if ((0 until SIZE).any { LodFormat.block(seen[LodFormat.index(cx, it, cz)]) != 0 }) columns++
			"$l (${key.x}, ${key.y}, ${key.z}): seen ${count(seen)}, made ${count(made)} (tile ${generatedOf(name).state(key)}), seen columns $columns"
		}
	}

	/** What the far terrain has at block column ([x], [z]) of [level] at levels 0 to 4 (for tests): biome, surface block, height. */
	fun columnAt(level: ClientLevel, x: Int, z: Int): String {
		val name = level.dimension().location().toString()
		val place = places[name] ?: return "no place"
		return (0..4).joinToString("; ") { l -> "$l: ${generatedOf(name).columnAt(l, x, z, place.mapper) ?: "-"}" }
	}

	/** What the LOD's tree has over block ([x], [y], [z]) of [level], level by level (for tests). */
	fun describe(level: ClientLevel, x: Int, y: Int, z: Int): String = drawings[level.dimension().location().toString()]?.tree?.describe(x, y, z) ?: "no tree"

	/** The tiles block column ([x], [z]) of [level] is made from at every level from [top] down, and whether each is here (for tests). */
	fun tilesOver(level: ClientLevel, x: Int, z: Int, top: Int = LodTree.TOP): String {
		val name = level.dimension().location().toString()
		return (top downTo 0).joinToString("; ") { l -> "$l: ${generatedOf(name).state(Key(name, l, x shr (5 + l), 0, z shr (5 + l)))}" }
	}

	/** Whether a level's store's open (for tests): its folder. */
	fun storeOf(level: ClientLevel): Path? = places[level.dimension().location().toString()]?.store?.dir

	fun init() {
		NeoForge.EVENT_BUS.addListener<ChunkEvent.Load> { e -> (e.chunk as? LevelChunk)?.takeIf { it.level?.isClientSide == true }?.let(::ingest) }
		NeoForge.EVENT_BUS.addListener<ChunkEvent.Unload> { e -> (e.chunk as? LevelChunk)?.takeIf { it.level?.isClientSide == true }?.let(::ingest) }
		NeoForge.EVENT_BUS.addListener<ClientPlayerNetworkEvent.LoggingIn> { taking = true }
		NeoForge.EVENT_BUS.addListener<ClientPlayerNetworkEvent.LoggingOut> { taking = false; forget() }
	}

	/** Whether chunks are taken in (not as the game's leaving a world: its chunks unloading then would open stores again). */
	@Volatile
	private var taking = true

	/**
	 * Everything let go: what's changed written, the stores closed (waited for: one's not to be opened again while it's
	 * open), the GPU's meshes freed.
	 */
	fun forget() {
		drawnLast = 0
		writeChanged(Int.MAX_VALUE)
		val closing = places.values.mapNotNull { it.store }
		places.clear()
		io.submit { closing.forEach { runCatching { it.close() }.onFailure { e -> CreateAstronautics.LOGGER.warn("Voxel LOD: a store not closed", e) } } }.get()
		sections.clear(); changed.clear(); absent.clear(); generated.clear(); orbits.clear()
		RenderSystem.recordRenderCall {
			drawings.values.forEach { it.close() }
			drawings.clear()
		}
	}

	/** [level]'s place (opened as it's first needed: its store). */
	private fun placeOf(level: ClientLevel): Place = placeOf(level.dimension().location().toString()) { biomeSeed(level) }

	/** The place of the level called [dimension], of the world its (hashed) [seed]'s of; the level here or not. */
	private fun placeOf(dimension: String, seed: Long): Place = placeOf(dimension) { seed }

	private inline fun placeOf(dimension: String, crossinline seed: () -> Long): Place = places[dimension] ?: places.computeIfAbsent(dimension) {
		val name = dimension.replace(':', '_').replace('/', '_')
		val singleplayer = Minecraft.getInstance().singleplayerServer != null
		val store = runCatching { LodStore.open(storeBase().resolve(name), seed(), cache = !singleplayer) }
			.onFailure { e -> CreateAstronautics.LOGGER.warn("Voxel LOD: no store for {}; kept in memory only", dimension, e) }.getOrNull()
		if (store != null) CreateAstronautics.LOGGER.info("Voxel LOD: {} kept in {}", dimension, store.dir)
		Place(store?.mapper ?: LodMapper { _, _ -> }, store)
	}

	/**
	 * Where this game's stores (or its [kind]) are, a folder a level under it: its world's `data/astronautics/lod/`, or for a server's,
	 * `.astronautics/lod/<server>/` in the game's folder (its address's colons underscores).
	 */
	internal fun storeBase(kind: String = "lod"): Path {
		val mc = Minecraft.getInstance()
		mc.singleplayerServer?.let { return it.getWorldPath(LevelResource.ROOT).resolve("data").resolve("astronautics").resolve(kind).normalize().toAbsolutePath() }
		val server = mc.currentServer
		val name = when {
			server == null -> "UNKNOWN"
			server.isRealm -> "realms"
			else -> server.ip.replace(':', '_')
		}
		return mc.gameDirectory.toPath().resolve(".astronautics").resolve(kind).resolve(name).normalize().toAbsolutePath()
	}

	/** The (hashed) seed [level]'s biomes are zoomed with, as the server sent it: which world a store's of. */
	internal fun biomeSeed(level: ClientLevel): Long =
		BiomeManager::class.java.getDeclaredField("biomeZoomSeed").apply { isAccessible = true }.getLong(level.biomeManager)

	/** [chunk]'s blocks, biomes and light into level 0's sections (copies, read off the thread), and up. */
	private fun ingest(chunk: LevelChunk) {
		val level = chunk.level as? ClientLevel ?: return
		if (!taking || !on || PlanetGravity.of(level) == null) return
		val place = placeOf(level)
		val name = level.dimension().location().toString()
		val pos = chunk.pos
		val light = level.lightEngine
		class Copy(val sy: Int, val states: PalettedContainer<BlockState>, val biomes: PalettedContainerRO<Holder<Biome>>, val sky: DataLayer?, val block: DataLayer?)
		val copies = chunk.sections.mapIndexedNotNull { i, s ->
			val sy = chunk.getSectionYFromSectionIndex(i)
			if (s.hasOnlyAir()) null else Copy(sy, s.states.copy(), (s.biomes as PalettedContainer<Holder<Biome>>).copy(),
				light.getLayerListener(LightLayer.SKY).getDataLayerData(SectionPos.of(pos, sy))?.copy(),
				light.getLayerListener(LightLayer.BLOCK).getDataLayerData(SectionPos.of(pos, sy))?.copy())
		}
		val airSections = chunk.sections.indices.filter { chunk.sections[it].hasOnlyAir() }.map { chunk.getSectionYFromSectionIndex(it) }
		workers.execute {
			val biomeIds = HashMap<Holder<Biome>, Int>()
			// (Sky light as it falls on this chunk's blocks alone, less by what each stops (leaves and water a little, opaque
			// all): the light to fall back on.)
			val low = (copies.minOfOrNull { it.sy } ?: 0) * 16
			val height = ((copies.maxOfOrNull { it.sy } ?: 0) + 1) * 16 - low
			val dims = ByteArray(height * 256)
			for (c in copies) for (y in 0 until 16) for (i in 0 until 256)
				dims[(c.sy * 16 - low + y) * 256 + i] = c.states.get(i and 15, y, i shr 4).getLightBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).toByte()
			val fallen = LodLight.sky(dims, height)
			for (c in copies) {
				val ox = (pos.x and 1) * 16; val oy = (c.sy and 1) * 16; val oz = (pos.z and 1) * 16
				val voxels = LongArray(16 * 16 * 16)
				for (y in 0 until 16) for (z in 0 until 16) for (x in 0 until 16) {
					// (A plant standing in water's surface, the water: only a block's own faces are drawn, the water in it isn't.)
					val state = c.states.get(x, y, z).let { s ->
						if (!s.fluidState.isEmpty && s.block !is LiquidBlock && !s.blocksMotion() && y < 15 && c.states.get(x, y + 1, z).isAir)
							s.fluidState.createLegacyBlock() else s
					}
					// (Sky light at least what gets to it past the chunk's own blocks (a chunk's light isn't there yet as it comes, and is
					// gone as it goes: its layers there, but empty), more where it's been lit.)
					val sky = maxOf(fallen[(c.sy * 16 - low + y) * 256 + z * 16 + x].toInt(), c.sky?.get(x, y, z) ?: 0)
					val blockLight = c.block?.get(x, y, z) ?: 0
					val id = place.mapper.block(state)
					val biome = if (id == 0) 0 else biomeIds.getOrPut(c.biomes.get(x shr 2, y shr 2, z shr 2)) {
						c.biomes.get(x shr 2, y shr 2, z shr 2).unwrapKey().map { place.mapper.biome(it.location().toString()) }.orElse(0)
					}
					voxels[(y * 16 + z) * 16 + x] = LodFormat.voxel(id, biome, sky, blockLight)
				}
				put(name, pos.x shr 1, c.sy shr 1, pos.z shr 1, ox, oy, oz, voxels, place)
			}
			// (Its sections now air, where there was something: air now.)
			for (sy in airSections) {
				val key = Key(name, 0, pos.x shr 1, sy shr 1, pos.z shr 1)
				if (!sections.containsKey(key) && (key in absent || read(key, place) == null)) continue
				val ox = (pos.x and 1) * 16; val oy = (sy and 1) * 16; val oz = (pos.z and 1) * 16
				put(name, key.x, key.y, key.z, ox, oy, oz, LongArray(16 * 16 * 16) { LodFormat.OPEN_AIR }, place)
			}
		}
	}

	/** [voxels] (16³) into level-0 section [x], [y], [z] at ([ox], [oy], [oz]), and carried up the levels. */
	private fun put(name: String, x: Int, y: Int, z: Int, ox: Int, oy: Int, oz: Int, voxels: LongArray, place: Place) {
		val key = Key(name, 0, x, y, z)
		var region: LongArray? = null
		edit(key, place) { s ->
			for (vy in 0 until 16) for (vz in 0 until 16) for (vx in 0 until 16)
				s.set(LodFormat.index(ox + vx, oy + vy, oz + vz), voxels[(vy * 16 + vz) * 16 + vx])
			s.childMask = if (s.nonEmpty()) 0xFF else 0
			region = voxels
		}
		mipUp(key, ox, oy, oz, 16, region!!, place)
	}

	/**
	 * The region [n] voxels a side at ([ox], [oy], [oz]) of section [key] (its voxels [region], n³ by y, z, x) carried up
	 * the levels, each parent's voxels the mip of their eight; and the parent's child mask kept: whether this child's
	 * anything.
	 */
	private fun mipUp(key: Key, ox: Int, oy: Int, oz: Int, n: Int, region: LongArray, place: Place) {
		if (key.level + 1 >= LEVELS) return
		val childMask = sections[key]?.childMask ?: 0
		val parentKey = Key(key.dimension, key.level + 1, key.x shr 1, key.y shr 1, key.z shr 1)
		// (The parent's voxels over this region: half as many, offset by which half of the parent this child is.)
		val bx = (key.x and 1) * SIZE / 2 + ox / 2; val by = (key.y and 1) * SIZE / 2 + oy / 2; val bz = (key.z and 1) * SIZE / 2 + oz / 2
		val m = max(1, n / 2)
		val up = LongArray(m * m * m)
		val eight = LongArray(8)
		for (vy in 0 until m) for (vz in 0 until m) for (vx in 0 until m) {
			for (dx in 0..1) for (dy in 0..1) for (dz in 0..1) {
				val cx = vx * 2 + dx; val cy = vy * 2 + dy; val cz = vz * 2 + dz
				eight[dx * 4 + dy * 2 + dz] = if (cx < n && cy < n && cz < n) region[(cy * n + cz) * n + cx] else LodFormat.OPEN_AIR
			}
			up[(vy * m + vz) * m + vx] = LodFormat.mip(eight, place.mapper::opacity)
		}
		val slot = LodFormat.childSlot(key.x, key.y, key.z)
		edit(parentKey, place) { p ->
			for (vy in 0 until m) for (vz in 0 until m) for (vx in 0 until m)
				p.set(LodFormat.index(bx + vx, by + vy, bz + vz), up[(vy * m + vz) * m + vx])
			p.childMask = if (childMask != 0) p.childMask or (1 shl slot) else p.childMask and (1 shl slot).inv()
		}
		mipUp(parentKey, bx, by, bz, m, up, place)
	}

	/** [change] made to section [key] under its lock (it read in first if it's kept, or made), marked to be written. */
	private inline fun edit(key: Key, place: Place, change: (Section) -> Unit) {
		while (true) {
			val s = sectionAt(key, place)
			synchronized(s) {
				if (s.dropped) return@synchronized
				change(s)
				s.changed = true
				s.version++
				changed += key
				drawings[key.dimension]?.changed(key)
				drawings[key.dimension + MAP]?.changed(key)
				drawings[key.dimension + GLOBE]?.changed(key)
				return
			}
		}
	}

	/** Section [key]: in memory, or on its way to the store, or read from it, or made empty. */
	private fun sectionAt(key: Key, place: Place): Section {
		sections[key]?.let { return it }
		val s = read(key, place) ?: Section()
		absent -= key
		return sections.putIfAbsent(key, s) ?: s
	}

	/** Section [key] as it was last written (or is being), if it was. */
	private fun read(key: Key, place: Place): Section? {
		writing[key]?.let { w -> return Section().apply { synchronized(this) { fill(w.voxels); childMask = w.mask } } }
		val r = runCatching { place.store?.read(key.id) }.getOrNull() ?: return null
		readIn++
		return Section().apply { synchronized(this) { fill(r.voxels); childMask = r.childMask } }
	}

	/** Up to [most] changed sections on their way to their stores. */
	private fun writeChanged(most: Int) {
		var n = 0
		// (A store's together: one transaction (one sync) for them all.)
		val batches = HashMap<LodStore, MutableList<Pair<Key, Writing>>>()
		for (key in changed.toList()) {
			if (n++ >= most) break
			changed -= key
			val place = places[key.dimension] ?: continue
			val store = place.store ?: continue
			val s = sections[key] ?: continue
			val w = synchronized(s) { if (!s.changed) return@synchronized null; s.changed = false; Writing(s.childMask, s.voxels()) } ?: continue
			writing[key] = w
			batches.getOrPut(store) { ArrayList() } += key to w
		}
		for ((store, batch) in batches) io.execute {
			runCatching { store.writeAll(batch.map { (key, w) -> Triple(key.id, w.mask, w.voxels) }) }
				.onFailure { e -> CreateAstronautics.LOGGER.warn("Voxel LOD: {} sections not written", batch.size, e) }
			for ((key, w) in batch) writing.remove(key, w)
		}
	}

	/**
	 * What's been seen of [key]: its voxels and child mask, null for nothing. Of one past its planet's map's edge, or across
	 * it (what's seen is only kept on the map), a column at a time from where each really is, turned as it is there; and
	 * any child it might have.
	 */
	private fun seen(key: Key, place: Place): Pair<LongArray, Int>? {
		val span = SIZE.toLong() shl key.level
		val m = generated[key.dimension]?.shape
		if (m == null || m.within(key.x * span, key.z * span, span)) return load(key, place)?.let { it.voxels() to it.childMask }
		val v = 1L shl key.level
		val from = HashMap<Key, Pair<LongArray, Int>?>()
		val out = LongArray(LodFormat.VOLUME) { LodFormat.OPEN_AIR }
		for (j in 0 until SIZE) for (i in 0 until SIZE) {
			val x = key.x * span + i * v + v / 2; val z = key.z * span + j * v + v / 2
			val move = m.onto(x, z)
			val bx = move.blockX(x); val bz = move.blockZ(z)
			val at = Key(key.dimension, key.level, bx.floorDiv(span).toInt(), key.y, bz.floorDiv(span).toInt())
			val (voxels, _) = from.getOrPut(at) { load(at, place)?.let { it.voxels() to it.childMask } } ?: continue
			val fx = (bx.mod(span) / v).toInt(); val fz = (bz.mod(span) / v).toInt()
			for (y in 0 until SIZE) {
				val was = voxels[LodFormat.index(fx, y, fz)]
				val block = LodFormat.block(was)
				out[LodFormat.index(i, y, j)] = if (move.turned && block != 0) LodFormat.withBlock(was, place.mapper.turned(block)) else was
			}
		}
		val masks = from.values.mapNotNull { it?.second }
		if (masks.isEmpty()) return null
		// (A child's slot: its x, z and y's lowest bits. Any of a layer's, all of it: which is where isn't kept.)
		val any = masks.reduce(Int::or)
		return out to ((if (any and 0x0F != 0) 0x0F else 0) or (if (any and 0xF0 != 0) 0xF0 else 0))
	}

	/** The tree's sections: from memory or the store (kept in memory as they're asked for). */
	private val source = object : LodTree.Source {
		override fun section(key: Key, ask: Boolean): LodTree.Got {
			val place = places[key.dimension] ?: return LodTree.Got.NONE
			// (What's been seen (the levels kept of it), over what the generator makes: a column that's anything in what's been
			// seen is as it was seen.)
			val seen = if (key.level < LodFormat.LEVELS) seen(key, place) else null
			val made = generatedOf(key.dimension).section(key, place.mapper, ask)
			// (Some of it seen, the rest not made yet: waited for, what's coarser drawn meanwhile, not what's seen of it with
			// holes round it. Unless none of its level's ever made: then what's seen is all there'll be.)
			if (made == null) return if (seen != null && generatedOf(key.dimension).count == 0) LodTree.Got(seen.first, seen.second, seen = true) else LodTree.Got.WAITING
			if (seen == null) return LodTree.Got(made.first, made.second)
			val was = seen.first
			val out = made.first
			for (z in 0 until SIZE) for (x in 0 until SIZE) {
				var any = false
				for (y in 0 until SIZE) if (LodFormat.block(was[LodFormat.index(x, y, z)]) != 0) { any = true; break }
				if (any) for (y in 0 until SIZE) out[LodFormat.index(x, y, z)] = was[LodFormat.index(x, y, z)]
			}
			return LodTree.Got(out, made.second or seen.second, seen = true)
		}

		override fun kind(dimension: String, block: Int): LodMesher.Kind {
			val state = places[dimension]?.mapper?.state(block) ?: return LodMesher.Kind.AIR
			return kindOf(state)
		}
	}

	/** What's been seen from orbit of a level's ground, for its map: its tiles, how finely each place of it has been, and what that's of ([map]'s). */
	private class Orbit(val made: LodGenerated, @Volatile var layer: Surveyed.Layer?)
	private val orbits = ConcurrentHashMap<String, Orbit>()

	/** What's been seen and nothing else, cut off where that ends: a map's. Where only from orbit, no finer than it was. */
	private val seenOnly = object : LodTree.Source {
		override val cut get() = true
		override fun section(key: Key, ask: Boolean): LodTree.Got {
			val place = places[key.dimension] ?: return LodTree.Got.NONE
			val own = seen(key, place)
			val orbit = orbits[key.dimension]
			val layer = orbit?.layer ?: return if (own == null) LodTree.Got.NONE else LodTree.Got(own.first, own.second, seen = true)
			val out = own?.first
			val had = out?.let { voxels -> BooleanArray(SIZE * SIZE) { k -> (0 until SIZE).any { LodFormat.block(voxels[LodFormat.index(k % SIZE, it, k / SIZE)]) != 0 } } }
			val far = orbit.made.surveyed(key, place.mapper, ask, had) { x, z -> layer.map.seenAt(x, z) } ?: return LodTree.Got.WAITING
			val voxels = far.voxels ?: return if (own == null) LodTree.Got.NONE else LodTree.Got(own.first, own.second, seen = true)
			if (out == null) return LodTree.Got(voxels, far.mask, seen = true)
			for (k in far.known.indices) if (far.known[k]) for (y in 0 until SIZE) LodFormat.index(k % SIZE, y, k / SIZE).let { out[it] = voxels[it] }
			return LodTree.Got(out, own.second or far.mask, seen = true)
		}
		override fun kind(dimension: String, block: Int): LodMesher.Kind = source.kind(dimension, block)
	}

	/** Each level's sections made from its generator (far-terrain tiles). */
	private val generated = ConcurrentHashMap<String, LodGenerated>()

	private fun generatedOf(dimension: String) = generated.computeIfAbsent(dimension) { LodGenerated(it) }

	/** Whether [tile]'s one it's asked for. */
	fun awaits(tile: LodTiles.Tile): Boolean = generated[tile.dimension]?.awaits(tile) == true || orbits[tile.dimension]?.made?.awaits(tile) == true

	/** A far-terrain tile come (any thread): what's made from it, and the sections over it made again. */
	fun tileArrived(tile: LodTiles.Tile) {
		orbits[tile.dimension]?.made?.takeIf { it.awaits(tile) }?.let { it.arrived(tile); if (generated[tile.dimension]?.awaits(tile) != true) return }
		generatedOf(tile.dimension).arrived(tile)
		for (key in arrayOf(tile.dimension, tile.dimension + GLOBE)) drawings[key]?.let { it.tilesIn += tile }
	}

	/** Section [key] in memory, or read in from its store; null if there's none. */
	private fun load(key: Key, place: Place): Section? {
		sections[key]?.let { it.touched = frame; return it }
		if (key in absent) return null
		val s = read(key, place) ?: run { absent += key; return null }
		s.touched = frame
		return sections.putIfAbsent(key, s) ?: s
	}

	/** Whether leaves have gaps, as the game's setting has them. */
	@Volatile private var fancy = true

	/** How a block hides and is hidden, to the mesher. */
	private fun kindOf(state: BlockState): LodMesher.Kind = when {
		state.isAir -> LodMesher.Kind.AIR
		state.block is LiquidBlock ->
			if (ItemBlockRenderTypes.getRenderLayer(state.fluidState) == RenderType.translucent()) LodMesher.Kind.CLEAR_FLUID else LodMesher.Kind.FLUID
		state.block is LeavesBlock -> if (fancy) LodMesher.Kind.LEAVES else LodMesher.Kind.OPAQUE
		state.isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) -> LodMesher.Kind.OPAQUE
		// (Whole to look at, whatever the game says: else lit from within, black where it's ground.)
		state.block is PowderSnowBlock -> LodMesher.Kind.OPAQUE
		ItemBlockRenderTypes.getChunkRenderType(state) == RenderType.translucent() -> LodMesher.Kind.CLEAR
		!state.fluidState.isEmpty -> LodMesher.Kind.WATERLOGGED
		state.block is BushBlock -> LodMesher.Kind.PLANT
		else -> LodMesher.Kind.SEE_THROUGH
	}

	/** Whether far terrain's drawn at all (the client's config): off, what's kept of it let go, and globes painted (Globes). */
	val on: Boolean get() {
		val on = runCatching { AstronauticsConfig.Client.Render.farTerrain }.getOrDefault(true)
		if (!on && wasOn) forget()
		wasOn = on
		return on
	}
	private var wasOn = true

	/** What's to be done now and then, whatever's drawn: changes written, threads resized, drawings not drawn for a while let go. */
	private fun keep() {
		frame++
		// (Leaves are another shape fast than fancy: all of it drawn anew.)
		val now = Minecraft.getInstance().options.graphicsMode().get() != GraphicsStatus.FAST
		if (now != fancy) { fancy = now; drawings.values.forEach { it.close() }; drawings.clear() }
		if (frame % 20 == 0L) resizeWorkers()
		if (frame % WRITE_EVERY == 0L) writeChanged(256)
		if (frame % 200 == 0L) for ((name, d) in drawings) if (System.nanoTime() - d.last > IDLE) { drawings.remove(name); d.close() }
		trim()
	}

	/** Level [name]'s drawing made ready for a frame round ([x], [z]) on its map, [height] over its sea: tiles asked for, blocks and colours up to date. From [space], the coarsest looking first. */
	private fun drawing(name: String, place: Place, shape: PlanetNoise.Shape?, side: Int?,
			x: Double, z: Double, height: Double, bottom: Int, roof: Int, sea: Int, focal: Double, radius: Double, modelView: Matrix4f, space: Boolean = false, key: String = name): Drawing {
		val top = side?.let { LodTree.capFor(it) } ?: LodTree.TOP
		val d = drawings.getOrPut(key) { Drawing(name, place, top) }
		d.last = System.nanoTime()
		d.follow(x, z, shape)
		val made = generatedOf(name)
		made.shape = shape
		// (The finest level drawn from this high, the finest wanted under the camera.)
		val near = maxOf(1.0, height - (roof - sea))
		val least = floor(log2(LodTree.SPLIT_MADE * near / focal / SIZE)).toInt().coerceIn(0, top)
		made.tick(x, z, top, height, least, radius, Vector3f(-modelView.m02(), -modelView.m12(), -modelView.m22()), space)
		d.gpu.models.update(place.mapper.blockCount + 1, place.mapper::state, place.mapper.biomeCount, place.mapper::biomeName)
		d.gpu.colours(place.mapper.blockCount + 1) { id -> if (id == 0) 0 else colourOf(place.mapper.state(id)) }
		// (Sections over tiles just come made again: they're more than what was seen of them now.)
		while (true) {
			val t = d.tilesIn.poll() ?: break
			val span = SIZE.toLong() shl t.level
			for (y in bottom.toLong().floorDiv(span)..(roof - 1L).floorDiv(span)) d.changed(Key(name, t.level, t.tx.toInt(), y.toInt(), t.tz.toInt()))
		}
		return d
	}

	/** How many pixels a unit is at a distance of one, through [projection]. */
	private fun focal(projection: Matrix4f): Double = projection.m11() * Minecraft.getInstance().window.height / 2.0

	/**
	 * How a planet of [radius] is seen as a sphere from [height] over its [sea], its ground from [bottom] up to [roof]: its
	 * ground out to the horizon, and what stands past it as high as that.
	 */
	fun round(radius: Double, height: Double, bottom: Int, roof: Int, sea: Int): LodGpu.Round =
		LodGpu.Round(acos(radius / (radius + maxOf(height, 0.0))) + acos(radius / (radius + maxOf(roof - sea, 0) + PEAKS)), bottom, roof)

	/** How far across the map (blocks) anything that shows of a planet of [radius] seen [round] is: its corners' the farthest. */
	private fun across(round: LodGpu.Round, radius: Double): Double =
		radius * sqrt(2.0) * acos(sqrt(maxOf(cos(minOf(round.horizon, PI)), 0.0)))

	/** The same where its ground's a map of its globe, the camera over ([x], [z]) on it: the short way round to the farthest that shows, at either scale. */
	private fun across(round: LodGpu.Round, radius: Double, shape: PlanetNoise.Shape, globe: GuyouMap,
			x: Double, z: Double): Double {
		val f = DoubleArray(9).also { globe.frame(x, z, it) }
		val at = DoubleArray(2)
		var most = across(round, radius)
		for (ring in 1..4) {
			val off = minOf(round.horizon, PI) * ring / 4
			for (k in 0 until 32) {
				val e = sin(off) * cos(PI * k / 16); val n = sin(off) * sin(PI * k / 16)
				fun way(i: Int) = cos(off) * f[i] + e * f[3 + i] + n * f[6 + i]
				globe.toGround(way(0), way(1), way(2), at)
				val move = shape.near(at[0], at[1], x, z)
				most = maxOf(most, 1.1 * hypot(move.x(at[0]) - x, move.z(at[1]) - z))
			}
		}
		return minOf(most, sqrt(2.0) * shape.half)
	}

	/** How much of where its ground really is on its globe a planet of [radius]'s seen by from [height]: none at its orbit boundary, as its surface has it there; all from [TRUE_FROM] times as high. */
	internal fun trueFrom(height: Double, radius: Double): Double {
		val t = (ln(height / (PlanetGravity.BOUNDARY_SHARE * radius)) / ln(TRUE_FROM)).coerceIn(0.0, 1.0)
		return t * t * (3.0 - 2.0 * t)
	}

	/** (Earth's: some 250 000 blocks up, a fifth of its radius.) */
	private const val TRUE_FROM = 8.0

	/**
	 * Draws [level]'s voxel LOD round the camera at [cx], [cy], [cz] (its tree's choice), laid on its planet's sphere
	 * ([radius]), hazed as the far terrain is, lit by its star as [sun] says; [round]: from high up, chosen as its globe is
	 * from space ([globe]), so it's the same either side of its boundary. Called inside LodTerrain's draw, before the real
	 * chunks.
	 */
	fun draw(level: ClientLevel, modelView: Matrix4f, projection: Matrix4f, cx: Double, cy: Double, cz: Double, radius: Double,
			hazeStart: Float, hazeEnd: Float, haze: FloatArray, sun: FloatArray, round: LodGpu.Round?) {
		keep()
		val place = placeOf(level)
		val name = level.dimension().location().toString()
		val planet = PlanetGravity.of(level)
		val shape = planet?.shape?.takeIf { PlanetSurfaces.wraps(level) }
		val focal = focal(projection)
		val d = drawing(name, place, shape, planet?.shape?.side, cx, cz, cy - level.seaLevel, level.minBuildHeight, level.maxBuildHeight, level.seaLevel, focal, radius, modelView)
		val clear = if (SurfaceSky.airless(level)) LodTerrain.CLEAR.toFloat() else 1f
		val view = LodGpu.View(turned(modelView, d.move.turned), projection, d.move.x(cx), cy, d.move.z(cz), level.seaLevel, radius.toFloat(), hazeStart * clear, hazeEnd * clear, haze, shade(level),
			turned(sun, d.move.turned), round, turned(SurfaceSky.seen(level), d.move.turned), turned = d.move.turned)
		d.gpu.chunkMask(moved(chunksShown(level, cx, cz), d.move))
		lit(d.gpu, place)
		d.tree.prepare(view, level.minBuildHeight, level.maxBuildHeight, if (round != null) across(round, radius) else hazeEnd.toDouble())
		d.tree.draw(view, focal)
		translucent(d, view)
		drawnLast = d.tree.drawn
		lastView = name to view
	}

	private fun shade(level: ClientLevel) = FloatArray(6) { level.getShade(FACES[it], true) }

	/** [m] as it is moved by [move] (whole chunks). */
	private fun moved(m: LodGpu.ChunkMask, move: MapMove) = LodGpu.ChunkMask((move.startX(m.x * 16L, m.size * 16L) / 16).toInt(), (move.startZ(m.z * 16L, m.size * 16L) / 16).toInt(),
		m.size, if (move.turned) m.shown.reversedArray() else m.shown)

	/** [modelView] from the map's axes, from the same turned half round if [turned]; the [sun]'s way and the sky's likewise. */
	private fun turned(modelView: Matrix4f, turned: Boolean) = if (turned) Matrix4f(modelView).scale(-1f, 1f, -1f) else modelView
	private fun turned(sun: FloatArray, turned: Boolean) = if (turned) floatArrayOf(-sun[0], sun[1], -sun[2], sun[3]) else sun
	private fun turned(sky: SurfaceSky.Seen?, turned: Boolean) =
		if (turned && sky != null) SurfaceSky.Seen(sky.texture, floatArrayOf(-sky.sun[0], -sky.sun[1], sky.sun[2], sky.sun[3]), sky.tint, sky.rain) else sky

	/**
	 * What [draw] chose this frame drawn again, from the same camera ([cx], [cy], [cz]), in a view through one of the
	 * planet's edge portals ([modelView], [projection] its; its camera where [across] takes ours, among what's
	 * past the edge, the far side's). Over the far side's real chunks drawn there (the game's list of
	 * them this pass, moved back to where they're seen), it's left out, as over ours.
	 */
	fun redraw(level: ClientLevel, modelView: Matrix4f, projection: Matrix4f, cx: Double, cy: Double, cz: Double, radius: Double,
			hazeStart: Float, hazeEnd: Float, haze: FloatArray, sun: FloatArray, round: LodGpu.Round?, across: MapMove) {
		val d = drawings[level.dimension().location().toString()] ?: return
		d.gpu.chunkMask(moved(chunksShown(level, across.x(cx), across.z(cz)), across.back.then(d.move)))
		val clear = if (SurfaceSky.airless(level)) LodTerrain.CLEAR.toFloat() else 1f
		// (The view's and the sky's from the far side's axes, the sun's from ours.)
		val turn = across.turned != d.move.turned
		val view = LodGpu.View(turned(modelView, turn), projection, d.move.x(cx), cy, d.move.z(cz), level.seaLevel, radius.toFloat(), hazeStart * clear, hazeEnd * clear, haze, shade(level),
			turned(sun, d.move.turned), round, turned(SurfaceSky.seen(level), turn), turned = turn)
		lit(d.gpu, placeOf(level))
		d.tree.redraw(view)
		translucent(d, view)
	}

	/** Whether it's a shader pack's to draw, asked anew. */
	private fun lit(gpu: LodGpu, place: Place) {
		gpu.lit = LodLit.now()
		gpu.numbers(place.mapper.blockCount + 1, place.mapper::state)
	}

	/** What's translucent of what's just been drawn: now, or when the pack that's drawing it says, over the same chunks then as now. */
	private fun translucent(d: Drawing, view: LodGpu.View) {
		val lit = d.gpu.lit ?: return d.tree.drawTranslucent(view)
		val mask = d.gpu.mask
		lit.later {
			mask?.let(d.gpu::chunkMask)
			d.gpu.lit = lit
			d.tree.drawTranslucent(view)
		}
	}

	/** What a level's drawing for its map is called, after its own name. */
	private const val MAP = " (map)"

	/** And its globe's for the map of its system, seen from elsewhere than the world is. */
	const val GLOBE = " (globe)"

	/** How far off a map's ground is drawn (blocks across it). */
	const val MAP_REACH = 4096.0

	/** Whether [level]'s ground is kept in voxels, so there's any for [map] to draw. */
	fun keeps(level: ClientLevel): Boolean = on && PlanetGravity.of(level) != null

	/**
	 * [level]'s ground as it's been seen, and none that hasn't, drawn for its map (client/map/CloseUp) from ([cx], [cy], [cz]) into what's
	 * bound, whose depth is empty: lit as its globe is from space ([sun], its star there: [globe]), unhazed, all by our own programs under a shader pack too.
	 * A drawing of its own, let go when the map's been shut a while: the world's own goes on round the player.
	 */
	fun map(level: ClientLevel, modelView: Matrix4f, projection: Matrix4f, cx: Double, cy: Double, cz: Double, sun: FloatArray) {
		if (!keeps(level)) return
		keep()
		val place = placeOf(level)
		val name = level.dimension().location().toString()
		val planet = PlanetGravity.of(level)!!
		val shape = planet.shape.takeIf { PlanetSurfaces.wraps(level) }
		generatedOf(name).shape = shape
		// (What's been seen from orbit: more of what's in reach since, and all of it's made again.)
		val layer = Surveyed.of(Satellites.Planet(planet.star, planet.body.path), planet.shape)
		val orbit = orbits.computeIfAbsent(name) { Orbit(LodGenerated(name), null) }
		orbit.made.shape = shape
		val survey = layer?.survey
		drawings[name + MAP]?.let { if (it.survey !== survey) {
			if (orbit.layer !== layer || !same(it.survey, survey, planet.shape, cx, cz)) { drawings.remove(name + MAP); it.close() } else it.survey = survey
		} }
		orbit.layer = layer
		val d = drawings.getOrPut(name + MAP) { Drawing(name, place, LodFormat.LEVELS - 1, seenOnly).also { it.survey = survey } }
		d.last = System.nanoTime()
		if (layer != null) orbit.made.tick(cx, cz, -1, cy - level.seaLevel, 0, planet.radius, Vector3f(-modelView.m02(), -modelView.m12(), -modelView.m22()))
		d.follow(cx, cz, shape)
		d.gpu.models.update(place.mapper.blockCount + 1, place.mapper::state, place.mapper.biomeCount, place.mapper::biomeName)
		d.gpu.colours(place.mapper.blockCount + 1) { id -> if (id == 0) 0 else colourOf(place.mapper.state(id)) }
		d.gpu.noMask()
		d.gpu.lit = null
		val view = LodGpu.View(turned(modelView, d.move.turned), projection, d.move.x(cx), cy, d.move.z(cz), level.seaLevel, planet.radius.toFloat(), 1e9f, 2e9f,
			floatArrayOf(0f, 0f, 0f), GLOBE_SHADE, turned(sun, d.move.turned))
		d.tree.prepare(view, level.minBuildHeight, level.maxBuildHeight, MAP_REACH)
		d.tree.draw(view, focal(projection))
		d.tree.drawTranslucent(view)
	}

	/** Whether [a] and [b] have the ground a map shows from ([x], [z]) seen alike. */
	private fun same(a: Survey?, b: Survey?, shape: PlanetNoise.Shape, x: Double, z: Double): Boolean {
		if (a == null || b == null) return a === b
		val i0 = floor((x + shape.half) / shape.side * Survey.WIDE).toInt(); val j0 = floor((z + shape.halfZ) / shape.sideZ * Survey.HIGH).toInt()
		val wide = ceil(2 * MAP_REACH / shape.side * Survey.WIDE).toInt() + 2; val high = ceil(2 * MAP_REACH / shape.sideZ * Survey.HIGH).toInt() + 2
		return (-high..high).all { j -> (-wide..wide).all { i -> Survey.beside(i0 + i, j0 + j).let { a.cells[it] == b.cells[it] } } }
	}

	/** [progress] of [level]'s map (for tests): sections drawn, those to come, and quads kept. */
	fun mapProgress(level: ClientLevel): Triple<Int, Int, Int> = drawings[level.dimension().location().toString() + MAP]?.tree
		?.let { Triple(it.drawn, it.asksOut + it.waiting, it.quads) } ?: Triple(0, 0, 0)

	/** A planet's globe ready to be [draw]n: [covered], all of it that's in sight here (else what isn't is left empty); put on the screen by [projection]. */
	class Globe(val covered: Boolean, val projection: Matrix4f, val draw: () -> Unit)

	/**
	 * Planet [surface]'s globe seen from space, from its surface's own sections: the same tree the surface itself is drawn
	 * by ([draw]), from the place on its map ([x], [z]) under the camera and [height] over its sea, so it's the same to the
	 * voxel either side of its boundary. [modelView] the turn from the map's axes there (east, up, south) to the view's;
	 * [projection] the view's; [sun] its star's way along those axes. Null till there's something of all of it to see.
	 * [apart]: by a tree of its own, not the world's (the map of its system).
	 */
	fun globe(surface: LodTiles.Surface, shape: PlanetNoise.Shape,
			modelView: Matrix4f, projection: Matrix4f, x: Double, z: Double, height: Double, radius: Double, sun: FloatArray, apart: Boolean = false): Globe? {
		keep()
		val place = placeOf(surface.dimension, surface.seed)
		val focal = focal(projection)
		val d = drawing(surface.dimension, place, shape, shape.side, x, z, height, surface.bottom, surface.top, surface.sea, focal, radius, modelView, space = true, key = if (apart) surface.dimension + GLOBE else surface.dimension)
		val round = round(radius, height, surface.bottom, surface.top, surface.sea)
		// (Its depths: from what's nearest under the camera, wherever in view it is, to the planet's middle.)
		val far = Matrix4f(projection)
		val near = maxOf(4.0, 0.3 * (height - (surface.top - surface.sea))).toFloat()
		val end = (radius + height).toFloat()
		far.m22(-(end + near) / (end - near))
		far.m32(-2f * end * near / (end - near))
		val view = LodGpu.View(turned(modelView, d.move.turned), far, d.move.x(x), surface.sea + height, d.move.z(z), surface.sea, radius.toFloat(), 1e9f, 2e9f, floatArrayOf(0f, 0f, 0f),
			GLOBE_SHADE, turned(sun, d.move.turned), round, globe = LodGpu.OnGlobe(shape.globe, d.move.x(x), d.move.z(z), trueFrom(height, radius)))
		d.tree.prepare(view, surface.bottom, surface.top, across(round, radius, shape, shape.globe, x, z))
		val covered = d.tree.covered(view)
		if (covered) d.shown = true
		if (!d.shown) return null
		return Globe(covered, far) {
			d.gpu.noMask()
			// (A globe from space: ours, with a pack or none.)
			d.gpu.lit = null
			d.tree.draw(view, focal)
			d.tree.drawTranslucent(view)
			drawnLast = d.tree.drawn
			lastView = "globe " + surface.dimension to view
		}
	}

	/**
	 * The chunks round the camera (its chunk at [cx], [cz]) the game's drawing itself: those whose ground (the sections
	 * it's in, at the chunk's middle and corners) is in its list of what it's drawing this frame, compiled. Not those only
	 * loaded, nor only compiled (it may not draw them), nor those with only a cave of theirs drawn (the occlusion graph
	 * lets through what's below as well). Under water both its surface and its floor (seen through it): where only its
	 * surface's drawn, the LOD's floor is still seen, not its water. (The LOD's left out over them, a chunk at a time: LodGpu's chunk mask.)
	 * Vanilla's list: with Sodium (which draws its own way) it's empty, and the LOD's drawn over its chunks; Sodium's
	 * own's to come.
	 */
	private fun chunksShown(level: ClientLevel, cx: Double, cz: Double): LodGpu.ChunkMask {
		val r = Minecraft.getInstance().options.renderDistance().get() + 1
		val n = 2 * r + 1
		val ox = (floor(cx).toInt()).floorDiv(16) - r
		val oz = (floor(cz).toInt()).floorDiv(16) - r
		val renderer = Minecraft.getInstance().levelRenderer
		val drawn = it.unimi.dsi.fastutil.longs.LongOpenHashSet()
		val visible = (renderer as VisibleSectionsAccessor).`astronautics$visibleSections`()
		for (section in visible) {
			if (section.compiled.get() === SectionRenderDispatcher.CompiledSection.UNCOMPILED) continue
			drawn.add(SectionPos.asLong(section.origin))
		}
		val shown = ByteArray(n * n)
		// (-Dastronautics.lod.mask=false: none, the LOD drawn over everything; for telling what the mask hides.)
		if (drawn.isEmpty() || System.getProperty("astronautics.lod.mask") == "false") return LodGpu.ChunkMask(ox, oz, n, shown)
		val surface = Heightmap.Types.WORLD_SURFACE
		for (j in 0 until n) for (i in 0 until n) {
			val bx = (ox + i) * 16; val bz = (oz + j) * 16
			var all = true
			var floor = true
			val floors = if (level.chunkSource.hasChunk(ox + i, oz + j)) floorsOf(level, ox + i, oz + j) else null
			for ((g, at) in GROUND_AT.withIndex()) {
				val (dx, dz) = at
				val x = bx + dx; val z = bz + dz
				val y = level.getHeight(surface, x, z) - 1
				if (y < level.minBuildHeight || !drawn.contains(SectionPos.asLong(x shr 4, y shr 4, z shr 4))) { all = false; break }
				if (floors != null && floors[g] < y && !drawn.contains(SectionPos.asLong(x shr 4, floors[g] shr 4, z shr 4))) floor = false
			}
			if (all) shown[j * n + i] = if (floor) LodGpu.ChunkMask.ALL else LodGpu.ChunkMask.WATER
		}
		return LodGpu.ChunkMask(ox, oz, n, shown)
	}

	/** Chunks' floors at [GROUND_AT] (the ground under their water), and the chunk they were found in (looked for again every so often). */
	private val floors = Long2ObjectOpenHashMap<Pair<LevelChunk, IntArray>>()

	/** [level]'s chunk ([cx], [cz])'s floors: down from its surface through what has a fluid in it. */
	private fun floorsOf(level: ClientLevel, cx: Int, cz: Int): IntArray {
		if (frame % 200 == 0L) floors.clear()
		val chunk = level.getChunk(cx, cz)
		val key = ChunkPos.asLong(cx, cz)
		floors.get(key)?.let { if (it.first === chunk) return it.second }
		val p = BlockPos.MutableBlockPos()
		val out = IntArray(GROUND_AT.size) { g ->
			val (dx, dz) = GROUND_AT[g]
			p.set(cx * 16 + dx, level.getHeight(Heightmap.Types.WORLD_SURFACE, cx * 16 + dx, cz * 16 + dz) - 1, cz * 16 + dz)
			while (p.y > level.minBuildHeight && !chunk.getFluidState(p).isEmpty) p.move(0, -1, 0)
			p.y
		}
		floors.put(key, chunk to out)
		return out
	}

	/** How many times sections have been let go of, past [KEPT] (for tests). */
	@Volatile
	var trims = 0
		private set

	/** Past [KEPT], the longest unasked let go (those changed written first, let go after). */
	private fun trim() {
		if (sections.size <= KEPT) return
		// (When each was last asked for, as it stands now: they're asked for on other threads while this sorts.)
		val asked = sections.entries.map { Triple(it.key, it.value, it.value.touched) }
		val old = asked.sortedBy { it.third }.take(maxOf(0, asked.size - KEPT))
		trims++
		var toWrite = false
		for ((k, s, _) in old) {
			synchronized(s) {
				if (s.changed) { toWrite = true; return@synchronized }
				s.dropped = true
				sections.remove(k)
			}
		}
		if (toWrite) writeChanged(256)
	}

	/** A block's colour as maps draw it (its map colour); water as the far terrain's (vanilla water's own blue, not the map's). */
	private fun colourOf(s: BlockState): Int {
		if (s.fluidState.`is`(FluidTags.WATER)) return 0x3463BE
		val c = s.getMapColor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).col
		return if (c == 0) 0x7F7F7F else c
	}


}
