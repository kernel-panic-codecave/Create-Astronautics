package net.kernelpanicsoft.astronautics.client.space

import com.mojang.blaze3d.systems.RenderSystem
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.lod.LodGpu
import net.kernelpanicsoft.astronautics.client.lod.LodGpuWalk
import net.kernelpanicsoft.astronautics.client.lod.LodGenerated
import net.kernelpanicsoft.astronautics.client.lod.LodKey as Key
import net.kernelpanicsoft.astronautics.client.lod.LodMesher
import net.kernelpanicsoft.astronautics.client.lod.LodModels
import net.kernelpanicsoft.astronautics.client.lod.LodTree
import net.kernelpanicsoft.astronautics.lod.LodFormat
import net.kernelpanicsoft.astronautics.lod.LodFormat.SIZE
import net.kernelpanicsoft.astronautics.lod.LodFormat.VOLUME
import net.kernelpanicsoft.astronautics.lod.LodMapper
import net.kernelpanicsoft.astronautics.lod.LodStore
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.BlockPos
import net.minecraft.core.Holder
import net.minecraft.core.SectionPos
import net.minecraft.world.level.EmptyBlockGetter
import net.minecraft.world.level.LightLayer
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.biome.BiomeManager
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.DataLayer
import net.minecraft.world.level.chunk.LevelChunk
import net.minecraft.world.level.chunk.PalettedContainer
import net.minecraft.world.level.chunk.PalettedContainerRO
import net.minecraft.world.level.storage.LevelResource
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.level.ChunkEvent
import org.joml.Matrix4f
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.floor
import kotlin.math.max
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
 * distance, laid on the sphere as the far terrain is (LodTerrain's shader), over it.
 */
object VoxelLod {
	const val LEVELS = LodFormat.LEVELS

	/** The faces as the LOD numbers them: down, up, north, south, west, east. */
	private val FACES = arrayOf(net.minecraft.core.Direction.DOWN, net.minecraft.core.Direction.UP, net.minecraft.core.Direction.NORTH,
		net.minecraft.core.Direction.SOUTH, net.minecraft.core.Direction.WEST, net.minecraft.core.Direction.EAST)

	/** Where in a chunk (block offsets) its ground's looked for, for [chunksShown]: its middle and its four corners. */
	private val GROUND_AT = listOf(8 to 8, 0 to 0, 15 to 0, 0 to 15, 15 to 15)

	/** How many sections are kept in memory (each some 64 KB). */
	private const val KEPT = 4000

	/** How often (frames) changed sections are written. */
	private const val WRITE_EVERY = 120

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
	private val workers = java.util.concurrent.ThreadPoolExecutor(3, 3, 30L, java.util.concurrent.TimeUnit.SECONDS, java.util.concurrent.LinkedBlockingQueue()) {
		Thread(it, "Astronautics voxel LOD").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
	}

	/** [workers] sized as the config has it now (growing, the most first; shrinking, the core first). */
	private fun resizeWorkers() {
		val n = runCatching { net.kernelpanicsoft.astronautics.config.AstronauticsConfig.Client.Render.lodThreads }.getOrDefault(3).coerceAtLeast(1)
		if (n == workers.maximumPoolSize) return
		if (n > workers.maximumPoolSize) { workers.maximumPoolSize = n; workers.corePoolSize = n }
		else { workers.corePoolSize = n; workers.maximumPoolSize = n }
	}
	/** The stores' own thread: writes, and reads for what's come near. */
	private val io = Executors.newSingleThreadExecutor { Thread(it, "Astronautics voxel LOD store").apply { isDaemon = true } }
	@Volatile
	private var frame = 0L
	/** The GPU's side (render thread): its buffers, and a tree a level. */
	private var gpu: LodGpu? = null
	private var walk: LodGpuWalk? = null
	private val trees = HashMap<String, LodTree>()

	/** How many sections are kept and were drawn last frame (for tests). */
	val kept: Int get() = sections.size

	@Volatile
	var drawnLast = 0
		private set

	/** How many sections have been read in from stores (for tests). */
	@Volatile
	var readIn = 0
		private set

	/** What the tree's drawing (for tests): drawn by level, nodes, asks out. */
	fun treeStats(level: ClientLevel): String = trees[level.dimension().location().toString()]?.let { "drawn ${it.drawn} (by level, the CPU's walk: ${it.drawnByLevel.toList()}), ${it.size} nodes, ${it.asksOut} asks out, ${gpu?.models?.count} blocks drawn" } ?: "no tree"

	/**
	 * How the LOD's coming along (for tests): sections drawn; what's still to come (meshes being made, sections waiting
	 * on their tiles, tiles wanted or on their way); tiles here.
	 */
	fun progress(level: ClientLevel): Triple<Int, Int, Int> {
		val name = level.dimension().location().toString()
		val tree = trees[name]
		val gen = generated[name]
		return Triple(tree?.drawn ?: 0, (tree?.asksOut ?: 0) + (tree?.waiting ?: 0) + (gen?.pending ?: 0), gen?.count ?: 0)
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
	fun describe(level: ClientLevel, x: Int, y: Int, z: Int): String = trees[level.dimension().location().toString()]?.describe(x, y, z) ?: "no tree"

	/** Whether a level's store's open (for tests): its folder. */
	fun storeOf(level: ClientLevel): Path? = places[level.dimension().location().toString()]?.store?.dir

	fun init() {
		NeoForge.EVENT_BUS.addListener<ChunkEvent.Load> { e -> (e.chunk as? LevelChunk)?.takeIf { it.level?.isClientSide == true }?.let(::ingest) }
		NeoForge.EVENT_BUS.addListener<ChunkEvent.Unload> { e -> (e.chunk as? LevelChunk)?.takeIf { it.level?.isClientSide == true }?.let(::ingest) }
		NeoForge.EVENT_BUS.addListener<net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingIn> { taking = true }
		NeoForge.EVENT_BUS.addListener<net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut> { taking = false; forget() }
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
		sections.clear(); changed.clear(); absent.clear(); generated.clear(); tilesIn.clear()
		RenderSystem.recordRenderCall {
			trees.values.forEach { it.close() }
			trees.clear()
		}
	}

	/** [level]'s place (opened as it's first needed: its store). */
	private fun placeOf(level: ClientLevel): Place = places.computeIfAbsent(level.dimension().location().toString()) {
		val name = level.dimension().location().toString().replace(':', '_').replace('/', '_')
		val singleplayer = Minecraft.getInstance().singleplayerServer != null
		val store = runCatching { LodStore.open(storeBase().resolve(name), biomeSeed(level), cache = !singleplayer) }
			.onFailure { e -> CreateAstronautics.LOGGER.warn("Voxel LOD: no store for {}; kept in memory only", level.dimension().location(), e) }.getOrNull()
		if (store != null) CreateAstronautics.LOGGER.info("Voxel LOD: {} kept in {}", level.dimension().location(), store.dir)
		Place(store?.mapper ?: LodMapper { _, _ -> }, store)
	}

	/**
	 * Where this game's stores are, a folder a level under it: its world's `data/astronautics/lod/`, or for a server's,
	 * `.astronautics/lod/<server>/` in the game's folder (its address's colons underscores).
	 */
	private fun storeBase(): Path {
		val mc = Minecraft.getInstance()
		mc.singleplayerServer?.let { return it.getWorldPath(LevelResource.ROOT).resolve("data").resolve("astronautics").resolve("lod").normalize().toAbsolutePath() }
		val server = mc.currentServer
		val name = when {
			server == null -> "UNKNOWN"
			server.isRealm -> "realms"
			else -> server.ip.replace(':', '_')
		}
		return mc.gameDirectory.toPath().resolve(".astronautics").resolve("lod").resolve(name).normalize().toAbsolutePath()
	}

	/** The (hashed) seed [level]'s biomes are zoomed with, as the server sent it: which world a store's of. */
	private fun biomeSeed(level: ClientLevel): Long =
		BiomeManager::class.java.getDeclaredField("biomeZoomSeed").apply { isAccessible = true }.getLong(level.biomeManager)

	/** [chunk]'s blocks, biomes and light into level 0's sections (copies, read off the thread), and up. */
	private fun ingest(chunk: LevelChunk) {
		val level = chunk.level as? ClientLevel ?: return
		if (!taking || PlanetGravity.of(level) == null) return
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
			// (Sky light straight down each column, from the top: less by what each block stops (leaves and water a
			// little, opaque all), as the game's does at least: the light to fall back on.)
			val column = IntArray(256) { 15 }
			for (c in copies.sortedByDescending { it.sy }) {
				val ox = (pos.x and 1) * 16; val oy = (c.sy and 1) * 16; val oz = (pos.z and 1) * 16
				val voxels = LongArray(16 * 16 * 16)
				val straight = IntArray(16 * 16 * 16)
				for (y in 15 downTo 0) for (i in 0 until 256) {
					straight[y * 256 + i] = column[i]
					val dims = c.states.get(i and 15, y, i shr 4).getLightBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO)
					column[i] = maxOf(0, column[i] - dims)
				}
				for (y in 0 until 16) for (z in 0 until 16) for (x in 0 until 16) {
					// (A plant standing in water's surface, the water: only a block's own faces are drawn, the water in it isn't.)
					val state = c.states.get(x, y, z).let { s ->
						if (!s.fluidState.isEmpty && s.block !is net.minecraft.world.level.block.LiquidBlock && !s.blocksMotion() && y < 15 && c.states.get(x, y + 1, z).isAir)
							s.fluidState.createLegacyBlock() else s
					}
					// (Sky light at least what falls straight down to it (a chunk's light isn't there yet as it comes, and is
					// gone as it goes: its layers there, but empty), more where it's been lit.)
					val sky = maxOf(straight[y * 256 + z * 16 + x], c.sky?.get(x, y, z) ?: 0)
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
				trees[key.dimension]?.changed(key)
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
	 * [key] as it's kept, for one past its planet's map's edge (seen ground's only on the map): the section it wraps
	 * round to, where a whole number of its level's sections spans the map that way (finer levels), else itself.
	 */
	private fun wrapped(key: Key): Key {
		val m = generated[key.dimension]?.shape ?: return key
		val span = LodFormat.SIZE.toLong() shl key.level
		fun wrap(at: Int, origin: Int, side: Int): Int {
			if (side % span != 0L || origin % span != 0L) return at
			val first = Math.floorDiv(origin.toLong(), span); val n = side / span
			return (Math.floorMod(at - first, n) + first).toInt()
		}
		val x = wrap(key.x, m.centreX - m.half, m.side); val z = wrap(key.z, m.centreZ - m.halfZ, m.sideZ)
		return if (x == key.x && z == key.z) key else Key(key.dimension, key.level, x, key.y, z)
	}

	/** The tree's sections: from memory or the store (kept in memory as they're asked for). */
	private val source = object : LodTree.Source {
		override fun section(key: Key, ask: Boolean): LodTree.Got {
			val place = places[key.dimension] ?: return LodTree.Got.NONE
			// (What's been seen (the levels kept of it), over what the generator makes: a column that's anything in what's been
			// seen is as it was seen.)
			val seen = if (key.level < LodFormat.LEVELS) load(wrapped(key), place) else null
			val made = generatedOf(key.dimension).section(key, place.mapper, ask)
			if (made == null) return if (seen != null) LodTree.Got(seen.voxels(), seen.childMask, seen = true) else LodTree.Got.WAITING
			if (seen == null) return LodTree.Got(made.first, made.second)
			val was = seen.voxels()
			val out = made.first
			for (z in 0 until SIZE) for (x in 0 until SIZE) {
				var any = false
				for (y in 0 until SIZE) if (LodFormat.block(was[LodFormat.index(x, y, z)]) != 0) { any = true; break }
				if (any) for (y in 0 until SIZE) out[LodFormat.index(x, y, z)] = was[LodFormat.index(x, y, z)]
			}
			return LodTree.Got(out, made.second or seen.childMask, seen = true)
		}

		override fun kind(dimension: String, block: Int): LodMesher.Kind {
			val state = places[dimension]?.mapper?.state(block) ?: return LodMesher.Kind.AIR
			return kindOf(state)
		}
	}

	/** Each level's sections made from its generator (far-terrain tiles). */
	private val generated = ConcurrentHashMap<String, LodGenerated>()

	private fun generatedOf(dimension: String) = generated.computeIfAbsent(dimension) { LodGenerated(it) }

	/** Tiles come from the server, to be taken on the render thread. */
	private val tilesIn = java.util.concurrent.ConcurrentLinkedQueue<net.kernelpanicsoft.astronautics.space.LodTiles.Tile>()

	/** A far-terrain tile come (any thread): what's made from it, and the sections over it made again. */
	fun tileArrived(tile: net.kernelpanicsoft.astronautics.space.LodTiles.Tile) {
		generatedOf(tile.dimension).arrived(tile)
		tilesIn += tile
	}

	/** Section [key] in memory, or read in from its store; null if there's none. */
	private fun load(key: Key, place: Place): Section? {
		sections[key]?.let { it.touched = frame; return it }
		if (key in absent) return null
		val s = read(key, place) ?: run { absent += key; return null }
		s.touched = frame
		return sections.putIfAbsent(key, s) ?: s
	}

	/** How a block hides and is hidden, to the mesher. */
	private fun kindOf(state: BlockState): LodMesher.Kind = when {
		state.isAir -> LodMesher.Kind.AIR
		state.block is net.minecraft.world.level.block.LiquidBlock ->
			if (net.minecraft.client.renderer.ItemBlockRenderTypes.getRenderLayer(state.fluidState) == net.minecraft.client.renderer.RenderType.translucent()) LodMesher.Kind.CLEAR_FLUID else LodMesher.Kind.FLUID
		state.block is net.minecraft.world.level.block.LeavesBlock || state.isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) -> LodMesher.Kind.OPAQUE
		net.minecraft.client.renderer.ItemBlockRenderTypes.getChunkRenderType(state) == net.minecraft.client.renderer.RenderType.translucent() -> LodMesher.Kind.CLEAR
		!state.fluidState.isEmpty -> LodMesher.Kind.WATERLOGGED
		else -> LodMesher.Kind.SEE_THROUGH
	}

	/**
	 * Draws [level]'s voxel LOD round the camera at [cx], [cy], [cz] (its tree's choice), laid on its planet's sphere
	 * ([radius]), hazed as the far terrain is; called inside LodTerrain's draw, before the real chunks.
	 */
	fun draw(level: ClientLevel, modelView: Matrix4f, projection: Matrix4f, cx: Double, cy: Double, cz: Double, radius: Double,
			hazeStart: Float, hazeEnd: Float, haze: FloatArray) {
		frame++
		if (frame % 20 == 0L) resizeWorkers()
		val place = placeOf(level)
		val name = level.dimension().location().toString()
		if (frame % WRITE_EVERY == 0L) writeChanged(256)
		val planet = PlanetGravity.of(level)
		val top = planet?.let { LodTree.capFor(it.shape.side) } ?: LodTree.TOP
		generatedOf(name).shape = planet?.shape?.takeIf { net.kernelpanicsoft.astronautics.world.PlanetSurfaces.wraps(level) }
		generatedOf(name).tick(cx, cz, top)
		val gpu = gpu ?: LodGpu().also { gpu = it; it.models = LodModels(workers) }
		gpu.models.update(place.mapper.blockCount + 1, place.mapper::state, place.mapper.biomeCount, place.mapper::biomeName)
		if (walk == null && LodGpu.gpuDriven) walk = LodGpuWalk(gpu).also { CreateAstronautics.LOGGER.info("Voxel LOD: chosen and drawn on the GPU") }
		gpu.colours(place.mapper.blockCount + 1) { id -> if (id == 0) 0 else colourOf(place.mapper.state(id)) }
		val tree = trees.getOrPut(name) { LodTree(name, top, gpu, source, workers, walk) }
		// (Sections over tiles just come made again: they're more than what was seen of them now.)
		while (true) {
			val t = tilesIn.poll() ?: break
			if (t.dimension != name) continue
			val span = LodFormat.SIZE.toLong() shl t.level
			for (y in Math.floorDiv(level.minBuildHeight.toLong(), span)..Math.floorDiv(level.maxBuildHeight - 1L, span))
				tree.changed(Key(name, t.level, t.tx.toInt(), y.toInt(), t.tz.toInt()))
		}
		val shade = FloatArray(6) { level.getShade(FACES[it], true) }
		val view = LodGpu.View(modelView, projection, cx, cy, cz, level.seaLevel, radius.toFloat(), hazeStart, hazeEnd, haze, shade)
		val window = Minecraft.getInstance().window
		val focal = projection.m11() * window.height / 2.0
		gpu.chunkMask(chunksShown(level, cx, cz))
		tree.draw(view, focal, level.minBuildHeight, level.maxBuildHeight, hazeEnd.toDouble())
		tree.drawTranslucent(view)
		drawnLast = tree.drawn
		trim()
	}

	/**
	 * What [draw] chose this frame drawn again, from the same camera ([cx], [cy], [cz]), in a view through one of the
	 * planet's edge portals ([modelView], [projection] its; its camera [shiftX], [shiftZ] from ours, a whole map's width
	 * or height: what's past the edge, the far side's). Over the far side's real chunks drawn there (the game's list of
	 * them this pass, moved by the shift back to where they're seen), it's left out, as over ours.
	 */
	fun redraw(level: ClientLevel, modelView: Matrix4f, projection: Matrix4f, cx: Double, cy: Double, cz: Double, radius: Double,
			hazeStart: Float, hazeEnd: Float, haze: FloatArray, shiftX: Long, shiftZ: Long) {
		val tree = trees[level.dimension().location().toString()] ?: return
		val gpu = gpu ?: return
		val shown = chunksShown(level, cx + shiftX, cz + shiftZ)
		gpu.chunkMask(LodGpu.ChunkMask(shown.x - (shiftX / 16).toInt(), shown.z - (shiftZ / 16).toInt(), shown.size, shown.shown))
		val shade = FloatArray(6) { level.getShade(FACES[it], true) }
		val view = LodGpu.View(modelView, projection, cx, cy, cz, level.seaLevel, radius.toFloat(), hazeStart, hazeEnd, haze, shade)
		tree.redraw(view)
		tree.drawTranslucent(view)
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
		val ox = Math.floorDiv(Math.floor(cx).toInt(), 16) - r
		val oz = Math.floorDiv(Math.floor(cz).toInt(), 16) - r
		val renderer = Minecraft.getInstance().levelRenderer
		val drawn = it.unimi.dsi.fastutil.longs.LongOpenHashSet()
		val visible = (renderer as net.kernelpanicsoft.astronautics.mixin.client.VisibleSectionsAccessor).`astronautics$visibleSections`()
		for (section in visible) {
			if (section.compiled.get() === net.minecraft.client.renderer.chunk.SectionRenderDispatcher.CompiledSection.UNCOMPILED) continue
			drawn.add(net.minecraft.core.SectionPos.asLong(section.origin))
		}
		val shown = ByteArray(n * n)
		// (-Dastronautics.lod.mask=false: none, the LOD drawn over everything; for telling what the mask hides.)
		if (drawn.isEmpty() || System.getProperty("astronautics.lod.mask") == "false") return LodGpu.ChunkMask(ox, oz, n, shown)
		val surface = net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE
		for (j in 0 until n) for (i in 0 until n) {
			val bx = (ox + i) * 16; val bz = (oz + j) * 16
			var all = true
			var floor = true
			val floors = if (level.chunkSource.hasChunk(ox + i, oz + j)) floorsOf(level, ox + i, oz + j) else null
			for ((g, at) in GROUND_AT.withIndex()) {
				val (dx, dz) = at
				val x = bx + dx; val z = bz + dz
				val y = level.getHeight(surface, x, z) - 1
				if (y < level.minBuildHeight || !drawn.contains(net.minecraft.core.SectionPos.asLong(x shr 4, y shr 4, z shr 4))) { all = false; break }
				if (floors != null && floors[g] < y && !drawn.contains(net.minecraft.core.SectionPos.asLong(x shr 4, floors[g] shr 4, z shr 4))) floor = false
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
		val key = net.minecraft.world.level.ChunkPos.asLong(cx, cz)
		floors.get(key)?.let { if (it.first === chunk) return it.second }
		val p = BlockPos.MutableBlockPos()
		val out = IntArray(GROUND_AT.size) { g ->
			val (dx, dz) = GROUND_AT[g]
			p.set(cx * 16 + dx, level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, cx * 16 + dx, cz * 16 + dz) - 1, cz * 16 + dz)
			while (p.y > level.minBuildHeight && !chunk.getFluidState(p).isEmpty) p.move(0, -1, 0)
			p.y
		}
		floors.put(key, chunk to out)
		return out
	}

	/** Past [KEPT], the longest unasked let go (those changed written first, let go after). */
	private fun trim() {
		if (sections.size <= KEPT) return
		val old = sections.entries.sortedBy { it.value.touched }.take(sections.size - KEPT)
		var toWrite = false
		for ((k, s) in old) {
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
		if (s.fluidState.`is`(net.minecraft.tags.FluidTags.WATER)) return 0x3463BE
		val c = s.getMapColor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).col
		return if (c == 0) 0x7F7F7F else c
	}


}
