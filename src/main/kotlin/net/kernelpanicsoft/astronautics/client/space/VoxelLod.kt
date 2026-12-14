package net.kernelpanicsoft.astronautics.client.space

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.VertexBuffer
import com.mojang.blaze3d.vertex.VertexFormat
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.lod.VoxyFormat
import net.kernelpanicsoft.astronautics.lod.VoxyFormat.SIZE
import net.kernelpanicsoft.astronautics.lod.VoxyFormat.VOLUME
import net.kernelpanicsoft.astronautics.lod.VoxyMapper
import net.kernelpanicsoft.astronautics.lod.VoxyStore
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
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.level.storage.LevelResource
import net.neoforged.fml.ModList
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.level.ChunkEvent
import org.joml.Matrix4f
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sqrt

/**
 * The near world past the loaded chunks, in voxels (docs/space.md: far terrain, near voxel sections; Voxy's way, our own
 * code): what the client's seen of a planet's surface kept as it was (builds and all), in Voxy's own voxels and sections
 * ([VoxyFormat]: [SIZE]³ voxels over [VoxyFormat.LEVELS] levels, a voxel 1 block at level 0 and twice as wide each up,
 * a coarser one Voxy's mip of its eight), and on disk where and as Voxy keeps them ([VoxyStore]: a level's store opened as
 * it's first seen, sections written as they change and read as they're come near), so each opens the other's.
 *
 * Taken from each chunk as it loads and as it unloads (its blocks as they were left, their biomes and light); meshed off
 * the render thread, each face against air or a see-through neighbour a quad, merged greedily into rectangles of one
 * colour (its block's map colour), lit by facing as blocks are; drawn where its chunks aren't drawn, the level by
 * distance, laid on the sphere as the far terrain is (LodTerrain's shader), over it.
 *
 * With Voxy itself loaded, nothing's kept on disk (Voxy's store is its own while it runs): ours in memory only.
 */
object VoxelLod {
	const val LEVELS = VoxyFormat.LEVELS

	/** How far (blocks) each level's drawn to: level 0 out to [NEAR_REACH], each next twice as far. */
	private const val NEAR_REACH = 384.0

	/** How many sections are kept in memory (each some 64 KB), and meshed a frame onto the GPU. */
	private const val KEPT = 4000
	private const val UPLOADED_A_FRAME = 16

	/** How often (frames) changed sections are written. */
	private const val WRITE_EVERY = 120

	private data class Key(val dimension: String, val level: Int, val x: Int, val y: Int, val z: Int) {
		val id: Long get() = VoxyFormat.sectionId(level, x, y, z)
	}

	/**
	 * A section's voxels: a table of the voxels it has and an index into it per voxel (or the first for all), and which
	 * of its children aren't empty. Changed only under its lock, by [edit] (which marks it changed, to be written).
	 */
	private class Section {
		private var table = LongArray(8).also { it[0] = VoxyFormat.OPEN_AIR }
		private var tableSize = 1
		private val lookup = Long2IntOpenHashMap().apply { defaultReturnValue(-1); put(VoxyFormat.OPEN_AIR, 0) }
		private var indices: ShortArray? = null
		var childMask = 0
		@Volatile var version = 0
		var changed = false
		var dropped = false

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
			val idx = indices ?: return VoxyFormat.block(table[0]) != 0
			val solid = BooleanArray(tableSize) { VoxyFormat.block(table[it]) != 0 }
			for (i in 0 until VOLUME) if (solid[idx[i].toInt() and 0xFFFF]) return true
			return false
		}
	}

	/** A level's own: its ids, and its store (null if none: Voxy's running, or one couldn't be opened). */
	private class Place(val mapper: VoxyMapper, val store: VoxyStore?)

	private class Drawn(val buffer: VertexBuffer, val version: Int, var used: Long)

	/** A mesh made off the render thread: its data and the memory it's in (freed once it's on the GPU). */
	private class Made(val version: Int, val data: com.mojang.blaze3d.vertex.MeshData?, val memory: com.mojang.blaze3d.vertex.ByteBufferBuilder)

	/** A changed section on its way to the store (read from here till it's there). */
	private class Writing(val mask: Int, val voxels: LongArray)

	private val places = ConcurrentHashMap<String, Place>()
	private val sections = ConcurrentHashMap<Key, Section>()
	private val changed = ConcurrentHashMap.newKeySet<Key>()
	private val writing = ConcurrentHashMap<Key, Writing>()
	/** Sections looked for in the store and not there (not looked for again). */
	private val absent = ConcurrentHashMap.newKeySet<Key>()
	private val drawn = HashMap<Key, Drawn>()
	private val meshing = ConcurrentHashMap.newKeySet<Key>()
	private val meshed = ConcurrentLinkedQueue<Pair<Key, Made>>()
	private val workers = Executors.newFixedThreadPool(2) { Thread(it, "Astronautics voxel LOD").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
	/** The stores' own thread: writes, and reads for what's come near. */
	private val io = Executors.newSingleThreadExecutor { Thread(it, "Astronautics voxel LOD store").apply { isDaemon = true } }
	private var frame = 0L
	/** Where the sections round the camera were last looked for (its level-0 section column). */
	private var lookedFrom: Key? = null

	/** How many sections are kept and were drawn last frame (for tests). */
	val kept: Int get() = sections.size

	@Volatile
	var drawnLast = 0
		private set

	/** How many sections have been read in from stores (for tests). */
	@Volatile
	var readIn = 0
		private set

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
		writeChanged(Int.MAX_VALUE)
		val closing = places.values.mapNotNull { it.store }
		places.clear()
		io.submit { closing.forEach { runCatching { it.close() }.onFailure { e -> CreateAstronautics.LOGGER.warn("Voxel LOD: a store not closed", e) } } }.get()
		sections.clear(); changed.clear(); absent.clear()
		lookedFrom = null
		RenderSystem.recordRenderCall {
			drawn.values.forEach { it.buffer.close() }
			drawn.clear()
			meshed.clear()
		}
	}

	/** [level]'s place (opened as it's first needed: its store, unless Voxy's running). */
	private fun placeOf(level: ClientLevel): Place = places.computeIfAbsent(level.dimension().location().toString()) {
		val store = if (ModList.get().isLoaded("voxy")) null else runCatching { VoxyStore.open(storeBase(), VoxyStore.worldId(biomeSeed(level), level.dimension().toString())) }
			.onFailure { e -> CreateAstronautics.LOGGER.warn("Voxel LOD: no store for {}; kept in memory only", level.dimension().location(), e) }.getOrNull()
		if (store != null) CreateAstronautics.LOGGER.info("Voxel LOD: {} kept in {}", level.dimension().location(), store.dir)
		Place(store?.mapper ?: VoxyMapper { _, _ -> }, store)
	}

	/** Where this game's stores are (Voxy's choice): its world's `voxy/`, or `.voxy/saves/<server>/` (its address's colons underscores). */
	private fun storeBase(): Path {
		val mc = Minecraft.getInstance()
		mc.singleplayerServer?.let { return it.getWorldPath(LevelResource.ROOT).resolve("voxy").normalize().toAbsolutePath() }
		val server = mc.currentServer
		val name = when {
			server == null -> "UNKNOWN"
			server.isRealm -> "realms"
			else -> server.ip.replace(':', '_')
		}
		return mc.gameDirectory.toPath().resolve(".voxy").resolve("saves").resolve(name).normalize().toAbsolutePath()
	}

	/** The (hashed) seed [level]'s biomes are zoomed with, as the server sent it: a level's store's named by it. */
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
		val heights = IntArray(256) { chunk.getHeight(Heightmap.Types.WORLD_SURFACE, it and 15, it shr 4) }
		class Copy(val sy: Int, val states: PalettedContainer<BlockState>, val biomes: PalettedContainerRO<Holder<Biome>>, val sky: DataLayer?, val block: DataLayer?)
		val copies = chunk.sections.mapIndexedNotNull { i, s ->
			val sy = chunk.getSectionYFromSectionIndex(i)
			if (s.hasOnlyAir()) null else Copy(sy, s.states.copy(), s.biomes.recreate(),
				light.getLayerListener(LightLayer.SKY).getDataLayerData(SectionPos.of(pos, sy))?.copy(),
				light.getLayerListener(LightLayer.BLOCK).getDataLayerData(SectionPos.of(pos, sy))?.copy())
		}
		val airSections = chunk.sections.indices.filter { chunk.sections[it].hasOnlyAir() }.map { chunk.getSectionYFromSectionIndex(it) }
		workers.execute {
			val biomeIds = HashMap<Holder<Biome>, Int>()
			for (c in copies) {
				val ox = (pos.x and 1) * 16; val oy = (c.sy and 1) * 16; val oz = (pos.z and 1) * 16
				val voxels = LongArray(16 * 16 * 16)
				for (y in 0 until 16) for (z in 0 until 16) for (x in 0 until 16) {
					val state = c.states.get(x, y, z)
					// (Sky light as it's lit; not yet (a chunk just come), open sky over the ground, none under it.)
					val sky = c.sky?.get(x, y, z) ?: if (c.sy * 16 + y >= heights[z * 16 + x]) 15 else 0
					val blockLight = c.block?.get(x, y, z) ?: 0
					val id = place.mapper.block(state)
					val biome = if (id == 0) 0 else biomeIds.getOrPut(c.biomes.get(x shr 2, y shr 2, z shr 2)) {
						c.biomes.get(x shr 2, y shr 2, z shr 2).unwrapKey().map { place.mapper.biome(it.location().toString()) }.orElse(0)
					}
					voxels[(y * 16 + z) * 16 + x] = VoxyFormat.voxel(id, biome, sky, blockLight)
				}
				put(name, pos.x shr 1, c.sy shr 1, pos.z shr 1, ox, oy, oz, voxels, place)
			}
			// (Its sections now air, where there was something: air now.)
			for (sy in airSections) {
				val key = Key(name, 0, pos.x shr 1, sy shr 1, pos.z shr 1)
				if (!sections.containsKey(key) && (key in absent || read(key, place) == null)) continue
				val ox = (pos.x and 1) * 16; val oy = (sy and 1) * 16; val oz = (pos.z and 1) * 16
				put(name, key.x, key.y, key.z, ox, oy, oz, LongArray(16 * 16 * 16) { VoxyFormat.OPEN_AIR }, place)
			}
		}
	}

	/** [voxels] (16³) into level-0 section [x], [y], [z] at ([ox], [oy], [oz]), and carried up the levels. */
	private fun put(name: String, x: Int, y: Int, z: Int, ox: Int, oy: Int, oz: Int, voxels: LongArray, place: Place) {
		val key = Key(name, 0, x, y, z)
		var region: LongArray? = null
		edit(key, place) { s ->
			for (vy in 0 until 16) for (vz in 0 until 16) for (vx in 0 until 16)
				s.set(VoxyFormat.index(ox + vx, oy + vy, oz + vz), voxels[(vy * 16 + vz) * 16 + vx])
			s.childMask = if (s.nonEmpty()) 0xFF else 0
			region = voxels
		}
		mipUp(key, ox, oy, oz, 16, region!!, place)
	}

	/**
	 * The region [n] voxels a side at ([ox], [oy], [oz]) of section [key] (its voxels [region], n³ by y, z, x) carried up
	 * the levels, each parent's voxels Voxy's mip of their eight; and the parent's child mask kept: whether this child's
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
				eight[dx * 4 + dy * 2 + dz] = if (cx < n && cy < n && cz < n) region[(cy * n + cz) * n + cx] else VoxyFormat.OPEN_AIR
			}
			up[(vy * m + vz) * m + vx] = VoxyFormat.mip(eight, place.mapper::opacity)
		}
		val slot = VoxyFormat.childSlot(key.x, key.y, key.z)
		edit(parentKey, place) { p ->
			for (vy in 0 until m) for (vz in 0 until m) for (vx in 0 until m)
				p.set(VoxyFormat.index(bx + vx, by + vy, bz + vz), up[(vy * m + vz) * m + vx])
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
		return Section().apply { synchronized(this) { fill(r.voxels); childMask = r.childMask } }
	}

	/** Up to [most] changed sections on their way to their stores. */
	private fun writeChanged(most: Int) {
		var n = 0
		for (key in changed.toList()) {
			if (n++ >= most) break
			changed -= key
			val place = places[key.dimension] ?: continue
			val store = place.store ?: continue
			val s = sections[key] ?: continue
			val w = synchronized(s) { if (!s.changed) return@synchronized null; s.changed = false; Writing(s.childMask, s.voxels()) } ?: continue
			writing[key] = w
			io.execute {
				runCatching { store.write(key.id, w.mask, w.voxels) }.onFailure { e -> CreateAstronautics.LOGGER.warn("Voxel LOD: a section not written", e) }
				writing.remove(key, w)
			}
		}
	}

	/**
	 * The sections round the camera (each level's, out to its reach) not in memory looked for in [place]'s store, read
	 * in off the thread; when the camera's come to another section (level 0's), or seldom.
	 */
	private fun lookAround(name: String, place: Place, level: ClientLevel, cx: Double, cz: Double) {
		val store = place.store ?: return
		val here = Key(name, 0, floor(cx / SIZE).toInt(), 0, floor(cz / SIZE).toInt())
		if (here == lookedFrom && frame % 600 != 0L) return
		lookedFrom = here
		val wanted = ArrayList<Key>()
		for (lvl in 0 until LEVELS) {
			val span = SIZE shl lvl
			val r = (NEAR_REACH * (1 shl lvl) / span).toInt() + 1
			val sx0 = floor(cx / span).toInt(); val sz0 = floor(cz / span).toInt()
			val y0 = Math.floorDiv(level.minBuildHeight, span); val y1 = Math.floorDiv(level.maxBuildHeight - 1, span)
			for (sx in sx0 - r..sx0 + r) for (sz in sz0 - r..sz0 + r) for (sy in y0..y1) {
				val key = Key(name, lvl, sx, sy, sz)
				if (!sections.containsKey(key) && key !in absent) wanted += key
			}
		}
		if (wanted.isEmpty()) return
		io.execute {
			for (key in wanted) {
				if (sections.containsKey(key)) continue
				val r = runCatching { store.read(key.id) }.getOrNull()
				if (r == null) { absent += key; continue }
				readIn++
				val s = Section().apply { synchronized(this) { fill(r.voxels); childMask = r.childMask } }
				sections.putIfAbsent(key, s)
			}
		}
	}

	/** How solid a block is, for a face against it: seen if it's air, or see-through. */
	private fun open(s: BlockState): Boolean = s.isAir || !s.canOcclude()

	/**
	 * Draws the sections round the camera on [level]'s planet (its chunks not drawn), each at the level its distance
	 * asks for, through LodTerrain's shader (its uniforms set but for TileOffset); called inside LodTerrain's draw.
	 */
	fun draw(level: ClientLevel, shader: net.minecraft.client.renderer.ShaderInstance, modelView: Matrix4f, projection: Matrix4f, cx: Double, cy: Double, cz: Double, sea: Int) {
		frame++
		take()
		val name = level.dimension().location().toString()
		val place = placeOf(level)
		lookAround(name, place, level, cx, cz)
		if (frame % WRITE_EVERY == 0L) writeChanged(256)
		var count = 0
		RenderSystem.setShaderTexture(0, white())
		for (lvl in 0 until LEVELS) {
			val span = SIZE shl lvl
			val inner = if (lvl == 0) 0.0 else NEAR_REACH * (1 shl (lvl - 1))
			val outer = NEAR_REACH * (1 shl lvl)
			val r = (outer / span).toInt() + 1
			val sx0 = floor(cx / span).toInt(); val sz0 = floor(cz / span).toInt()
			for ((key, section) in sections) {
				if (key.level != lvl || key.dimension != name) continue
				if (kotlin.math.abs(key.x - sx0) > r || kotlin.math.abs(key.z - sz0) > r) continue
				val x0 = key.x.toDouble() * span; val z0 = key.z.toDouble() * span
				val dx = max(0.0, max(x0 - cx, cx - (x0 + span))); val dz = max(0.0, max(z0 - cz, cz - (z0 + span)))
				val d = sqrt(dx * dx + dz * dz)
				// (Its band of distance: nearer's a finer level's, farther a coarser's.)
				if (d < inner || d >= outer) continue
				// (Its chunks all drawn (not only loaded: meshed, their sections compiled), the real ones are there; till
				// then, it stands in for them.)
				if (lvl == 0 && shownReal(key)) continue
				val d0 = drawn[key]
				if ((d0 == null || d0.version != section.version) && meshing.add(key)) {
					val version = section.version
					workers.execute { meshed += key to mesh(section, version, lvl, key, sea, place.mapper); meshing.remove(key) }
				}
				val dd = drawn[key] ?: continue
				dd.used = frame
				// (Its middle from the camera, on the map.)
				shader.safeGetUniform("TileOffset").set((x0 + span / 2.0 - cx).toFloat(), (z0 + span / 2.0 - cz).toFloat())
				dd.buffer.bind()
				dd.buffer.drawWithShader(modelView, projection, shader)
				count++
			}
		}
		VertexBuffer.unbind()
		drawnLast = count
		trim()
	}

	/** Whether the game's drawing [key]'s blocks itself: each of its chunks' sections there compiled to draw. */
	private fun shownReal(key: Key): Boolean {
		val renderer = Minecraft.getInstance().levelRenderer
		for (dx in 0..1) for (dz in 0..1) for (dy in 0..1) {
			val at = BlockPos((key.x * 2 + dx) * 16 + 8, (key.y * 2 + dy) * 16 + 8, (key.z * 2 + dz) * 16 + 8)
			if (!renderer.isSectionCompiled(at)) return false
		}
		return true
	}

	/** Meshes made since, onto the GPU (a few a frame). */
	private fun take() {
		repeat(UPLOADED_A_FRAME) {
			val (key, made) = meshed.poll() ?: return
			drawn.remove(key)?.buffer?.close()
			val data = made.data
			if (data == null) { made.memory.close(); return@repeat }
			val buffer = VertexBuffer(VertexBuffer.Usage.STATIC)
			buffer.bind()
			buffer.upload(data)
			VertexBuffer.unbind()
			made.memory.close()
			drawn[key] = Drawn(buffer, made.version, frame)
		}
	}

	/** Past [KEPT], the longest undrawn let go (those changed written first, let go after). */
	private fun trim() {
		if (sections.size <= KEPT) return
		val old = sections.keys.sortedBy { drawn[it]?.used ?: 0L }.take(sections.size - KEPT)
		var toWrite = false
		for (k in old) {
			val s = sections[k] ?: continue
			synchronized(s) {
				if (s.changed) { toWrite = true; return@synchronized }
				s.dropped = true
				sections.remove(k)
			}
			drawn.remove(k)?.buffer?.close()
		}
		if (toWrite) writeChanged(256)
	}

	/**
	 * [section] at [lvl] ([key]) meshed: each voxel's faces against air or a see-through neighbour (outside the section,
	 * taken as open), merged greedily per slice into rectangles of one colour; places from the section's middle (x, z) and
	 * over the sea ([sea]: y). Null if it has none.
	 */
	private fun mesh(section: Section, version: Int, lvl: Int, key: Key, sea: Int, mapper: VoxyMapper): Made {
		val v = (1 shl lvl).toFloat()
		val half = SIZE * v / 2f
		val y0 = key.y * SIZE * v - sea
		val memory = com.mojang.blaze3d.vertex.ByteBufferBuilder(16384)
		val builder = com.mojang.blaze3d.vertex.BufferBuilder(memory, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR)
		var any = false
		val voxels = section.voxels()
		val blocks = IntArray(VOLUME) { VoxyFormat.block(voxels[it]) }
		// (Per block id: its colour, and whether it's open to see past.)
		val colours = HashMap<Int, Int>()
		val opens = HashMap<Int, Boolean>()
		fun at(x: Int, y: Int, z: Int): Int =
			if (x < 0 || y < 0 || z < 0 || x >= SIZE || y >= SIZE || z >= SIZE) 0 else blocks[VoxyFormat.index(x, y, z)]
		fun isOpen(b: Int) = b == 0 || opens.getOrPut(b) { open(mapper.state(b)) }
		val colour = IntArray(SIZE * SIZE)
		val done = BooleanArray(SIZE * SIZE)
		// (Each of the six ways: its axis, its sign, and the two axes across it.)
		for (face in 0 until 6) {
			val axis = face / 2; val sign = if (face % 2 == 0) -1 else 1
			val u = (axis + 1) % 3; val w = (axis + 2) % 3
			val light = when (axis) { 1 -> if (sign > 0) 1.0f else 0.5f; 0 -> 0.8f; else -> 0.65f }
			val p = IntArray(3)
			for (slice in 0 until SIZE) {
				// (Which voxels in this slice show this face, and their colours: 0 none.)
				for (a in 0 until SIZE) for (b in 0 until SIZE) {
					p[axis] = slice; p[u] = a; p[w] = b
					val s = at(p[0], p[1], p[2])
					p[axis] += sign
					val n = at(p[0], p[1], p[2])
					colour[a * SIZE + b] = if (s == 0 || !isOpen(n) || s == n) 0 else (colours.getOrPut(s) { colourOf(mapper.state(s)) } or 0x1000000)
					done[a * SIZE + b] = false
				}
				for (a in 0 until SIZE) for (b in 0 until SIZE) {
					val c = colour[a * SIZE + b]
					if (c == 0 || done[a * SIZE + b]) continue
					// (As far along b as it's the same, then along a as each whole row is.)
					var bl = 1
					while (b + bl < SIZE && colour[a * SIZE + b + bl] == c && !done[a * SIZE + b + bl]) bl++
					var al = 1
					grow@ while (a + al < SIZE) {
						for (k in 0 until bl) if (colour[(a + al) * SIZE + b + k] != c || done[(a + al) * SIZE + b + k]) break@grow
						al++
					}
					for (i in 0 until al) for (k in 0 until bl) done[(a + i) * SIZE + b + k] = true
					any = true
					val r = ((c shr 16) and 0xFF) / 255f * light; val g = ((c shr 8) and 0xFF) / 255f * light; val bb = (c and 0xFF) / 255f * light
					val plane = (slice + if (sign > 0) 1 else 0) * v
					fun corner(da: Int, db: Int) {
						val q = FloatArray(3); q[axis] = plane; q[u] = (a + da) * v; q[w] = (b + db) * v
						builder.addVertex(q[0] - half, q[1] + y0, q[2] - half).setUv(0.5f, 0.5f).setColor(r, g, bb, 1f)
					}
					corner(0, 0); corner(al, 0); corner(al, bl); corner(0, bl)
				}
			}
		}
		return Made(version, if (any) builder.build() else null, memory)
	}

	/** A block's colour as maps draw it (its map colour); water as the far terrain's (vanilla water's own blue, not the map's). */
	private fun colourOf(s: BlockState): Int {
		if (s.fluidState.`is`(net.minecraft.tags.FluidTags.WATER)) return 0x3463BE
		val c = s.getMapColor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).col
		return if (c == 0) 0x7F7F7F else c
	}

	private var whiteId: net.minecraft.resources.ResourceLocation? = null

	private fun white(): net.minecraft.resources.ResourceLocation = whiteId ?: net.kernelpanicsoft.astronautics.CreateAstronautics.id("voxel_lod/white").also { id ->
		val image = com.mojang.blaze3d.platform.NativeImage(1, 1, false)
		image.setPixelRGBA(0, 0, -1)
		Minecraft.getInstance().textureManager.register(id, net.minecraft.client.renderer.texture.DynamicTexture(image))
		whiteId = id
	}
}
