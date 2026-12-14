package net.kernelpanicsoft.astronautics.client.space

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.VertexBuffer
import com.mojang.blaze3d.vertex.VertexFormat
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.BlockPos
import net.minecraft.world.level.EmptyBlockGetter
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.LevelChunk
import net.neoforged.neoforge.event.level.ChunkEvent
import net.neoforged.neoforge.common.NeoForge
import org.joml.Matrix4f
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The near world past the loaded chunks, in voxels (docs/space.md: far terrain, near voxel sections; Voxy's way, our own
 * code): what the client's seen of a planet's surface kept as it was (builds and all) in sections of [SIZE]³ voxels over
 * [LEVELS] levels, a voxel 1 block at level 0 and twice as wide each up, a coarser one the most solid of its eight (the
 * top ones first, so the ground's seen from over it). Taken from each chunk as it loads and as it unloads (its blocks as
 * they were left); meshed off the render thread, each face against air or a see-through neighbour a quad, merged
 * greedily into rectangles of one colour (its block's map colour), lit by facing as blocks are; drawn where its chunks
 * aren't loaded, the level by distance, laid on the sphere as the far terrain is (LodTerrain's shader), over it.
 */
object VoxelLod {
	/** A section's voxels a side, and how many levels there are. */
	const val SIZE = 32
	const val LEVELS = 5

	/** How far (blocks) each level's drawn to: level 0 out to [NEAR_REACH], each next twice as far. */
	private const val NEAR_REACH = 384.0

	/** How many sections are kept (each a few tens of KB), and meshed a frame onto the GPU. */
	private const val KEPT = 6000
	private const val UPLOADED_A_FRAME = 16

	private data class Key(val dimension: String, val level: Int, val x: Int, val y: Int, val z: Int)

	/**
	 * A section's voxels: a palette of block states and an index into it per voxel ((y·SIZE + z)·SIZE + x), or one state
	 * for all.
	 */
	private class Section {
		val palette = java.util.concurrent.CopyOnWriteArrayList<BlockState>(listOf(AIR))
		var indices: ShortArray? = null
		@Volatile var version = 0

		fun get(i: Int): BlockState = palette[indices?.get(i)?.toInt() ?: 0]

		@Synchronized
		fun set(i: Int, state: BlockState) {
			var at = palette.indexOf(state)
			if (at < 0) { palette.add(state); at = palette.size - 1 }
			val idx = indices ?: if (at == 0) return else ShortArray(SIZE * SIZE * SIZE).also { indices = it }
			idx[i] = at.toShort()
		}
	}

	private class Drawn(val buffer: VertexBuffer, val version: Int, var used: Long)

	private val AIR: BlockState = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState()

	private val sections = ConcurrentHashMap<Key, Section>()
	private val drawn = HashMap<Key, Drawn>()
	private val meshing = ConcurrentHashMap.newKeySet<Key>()
	/** A mesh made off the render thread: its data and the memory it's in (freed once it's on the GPU). */
	private class Made(val version: Int, val data: com.mojang.blaze3d.vertex.MeshData?, val memory: com.mojang.blaze3d.vertex.ByteBufferBuilder)

	private val meshed = ConcurrentLinkedQueue<Pair<Key, Made>>()
	private val workers = Executors.newFixedThreadPool(2) { Thread(it, "Astronautics voxel LOD").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
	private var frame = 0L

	/** How many sections are kept and were drawn last frame (for tests). */
	val kept: Int get() = sections.size

	@Volatile
	var drawnLast = 0
		private set

	fun init() {
		NeoForge.EVENT_BUS.addListener<ChunkEvent.Load> { e -> (e.chunk as? LevelChunk)?.takeIf { it.level?.isClientSide == true }?.let(::ingest) }
		NeoForge.EVENT_BUS.addListener<ChunkEvent.Unload> { e -> (e.chunk as? LevelChunk)?.takeIf { it.level?.isClientSide == true }?.let(::ingest) }
		NeoForge.EVENT_BUS.addListener<net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut> { forget() }
	}

	fun forget() {
		sections.clear()
		RenderSystem.recordRenderCall {
			drawn.values.forEach { it.buffer.close() }
			drawn.clear()
			meshed.clear()
		}
	}

	/** [chunk]'s blocks into level 0's sections (a copy of each of its sections' states, read off the thread), and up. */
	private fun ingest(chunk: LevelChunk) {
		val level = chunk.level as? ClientLevel ?: return
		if (PlanetGravity.of(level) == null) return
		val name = level.dimension().location().toString()
		val pos = chunk.pos
		val copies = chunk.sections.mapIndexed { i, s -> (chunk.getSectionYFromSectionIndex(i)) to (if (s.hasOnlyAir()) null else s.states.copy()) }
		workers.execute {
			for ((sy, states) in copies) {
				val sx = pos.x shr 1; val sz = pos.z shr 1; val sy0 = sy shr 1
				val key = Key(name, 0, sx, sy0, sz)
				if (states == null && !sections.containsKey(key)) continue
				val section = sections.getOrPut(key) { Section() }
				val ox = (pos.x and 1) * 16; val oy = (sy and 1) * 16; val oz = (pos.z and 1) * 16
				for (y in 0 until 16) for (z in 0 until 16) for (x in 0 until 16)
					section.set(((oy + y) * SIZE + oz + z) * SIZE + ox + x, states?.get(x, y, z) ?: AIR)
				section.version++
				mipUp(name, 0, sx, sy0, sz, ox, oy, oz, 16)
			}
		}
	}

	/** The region [n] voxels a side at ([ox], [oy], [oz]) of section [x], [y], [z] at [level] carried up the levels. */
	private fun mipUp(name: String, level: Int, x: Int, y: Int, z: Int, ox: Int, oy: Int, oz: Int, n: Int) {
		if (level + 1 >= LEVELS) return
		val child = sections[Key(name, level, x, y, z)] ?: return
		val px = x shr 1; val py = y shr 1; val pz = z shr 1
		val parentKey = Key(name, level + 1, px, py, pz)
		val parent = sections.getOrPut(parentKey) { Section() }
		// (The parent's voxels over this region: half as many, offset by which half of the parent this child is.)
		val bx = (x and 1) * SIZE / 2 + ox / 2; val by = (y and 1) * SIZE / 2 + oy / 2; val bz = (z and 1) * SIZE / 2 + oz / 2
		val m = max(1, n / 2)
		for (vy in 0 until m) for (vz in 0 until m) for (vx in 0 until m) {
			var best = AIR
			var rank = -1
			// (Top children first: the ground's seen from over it.)
			for (dy in 1 downTo 0) for (dz in 0..1) for (dx in 0..1) {
				val cx = ox + vx * 2 + dx; val cy = oy + vy * 2 + dy; val cz = oz + vz * 2 + dz
				if (cx >= SIZE || cy >= SIZE || cz >= SIZE) continue
				val s = child.get((cy * SIZE + cz) * SIZE + cx)
				val r = rank(s)
				if (r > rank) { rank = r; best = s }
			}
			parent.set(((by + vy) * SIZE + bz + vz) * SIZE + bx + vx, best)
		}
		parent.version++
		mipUp(name, level + 1, px, py, pz, bx, by, bz, m)
	}

	/** How solid a block is, for keeping in a coarser voxel: opaque, then fluid, then anything, then air. */
	private fun rank(s: BlockState): Int = when {
		s.isAir -> 0
		s.canOcclude() -> 3
		!s.fluidState.isEmpty -> 2
		else -> 1
	}

	/** Whether a face of a voxel against [s] is seen: it's air, or see-through. */
	private fun open(s: BlockState): Boolean = s.isAir || !s.canOcclude()

	/**
	 * Draws the sections round the camera on [level]'s planet (its chunks not loaded), each at the level its distance
	 * asks for, through LodTerrain's shader (its uniforms set but for TileOffset); called inside LodTerrain's draw.
	 */
	fun draw(level: ClientLevel, shader: net.minecraft.client.renderer.ShaderInstance, modelView: Matrix4f, projection: Matrix4f, cx: Double, cy: Double, cz: Double, sea: Int) {
		frame++
		take()
		val name = level.dimension().location().toString()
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
					workers.execute { meshed += key to mesh(section, version, lvl, key, sea); meshing.remove(key) }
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

	private fun trim() {
		if (sections.size > KEPT) {
			// (The farthest-unused first: those not drawn lately.)
			val old = sections.keys.sortedBy { drawn[it]?.used ?: 0L }.take(sections.size - KEPT)
			for (k in old) { sections.remove(k); drawn.remove(k)?.buffer?.close() }
		}
	}

	/**
	 * [section] at [lvl] ([key]) meshed: each voxel's faces against air or a see-through neighbour (outside the section,
	 * taken as open), merged greedily per slice into rectangles of one colour; places from the section's middle (x, z) and
	 * over the sea ([sea]: y). Null if it has none.
	 */
	private fun mesh(section: Section, version: Int, lvl: Int, key: Key, sea: Int): Made {
		val v = (1 shl lvl).toFloat()
		val half = SIZE * v / 2f
		val y0 = key.y * SIZE * v - sea
		val memory = com.mojang.blaze3d.vertex.ByteBufferBuilder(16384)
		val builder = com.mojang.blaze3d.vertex.BufferBuilder(memory, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR)
		var any = false
		fun at(x: Int, y: Int, z: Int): BlockState =
			if (x < 0 || y < 0 || z < 0 || x >= SIZE || y >= SIZE || z >= SIZE) AIR else section.get((y * SIZE + z) * SIZE + x)
		val colour = IntArray(SIZE * SIZE)
		val done = BooleanArray(SIZE * SIZE)
		// (Each of the six ways: its axis, its sign, and the two axes across it.)
		for (face in 0 until 6) {
			val axis = face / 2; val sign = if (face % 2 == 0) -1 else 1
			val u = (axis + 1) % 3; val w = (axis + 2) % 3
			val light = when (axis) { 1 -> if (sign > 0) 1.0f else 0.5f; 0 -> 0.8f; else -> 0.65f }
			for (slice in 0 until SIZE) {
				// (Which voxels in this slice show this face, and their colours: 0 none.)
				for (a in 0 until SIZE) for (b in 0 until SIZE) {
					val p = IntArray(3); p[axis] = slice; p[u] = a; p[w] = b
					val s = at(p[0], p[1], p[2])
					val q = p.copyOf(); q[axis] += sign
					colour[a * SIZE + b] = if (s.isAir || !open(at(q[0], q[1], q[2])) || s == at(q[0], q[1], q[2])) 0 else (colourOf(s) or 0x1000000)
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
						val p = FloatArray(3); p[axis] = plane; p[u] = (a + da) * v; p[w] = (b + db) * v
						builder.addVertex(p[0] - half, p[1] + y0, p[2] - half).setUv(0.5f, 0.5f).setColor(r, g, bb, 1f)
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
