package net.kernelpanicsoft.astronautics.client.space

import com.mojang.blaze3d.systems.RenderSystem
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.sublevel.ClientSubLevel
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.lod.BlockKinds
import net.kernelpanicsoft.astronautics.client.lod.LodGpu
import net.kernelpanicsoft.astronautics.client.lod.LodLit
import net.kernelpanicsoft.astronautics.client.lod.LodMesher
import net.kernelpanicsoft.astronautics.client.lod.LodModels
import net.kernelpanicsoft.astronautics.client.pack.PackFar
import net.kernelpanicsoft.astronautics.client.pack.PackSun
import net.kernelpanicsoft.astronautics.lod.LodFormat
import net.kernelpanicsoft.astronautics.lod.LodFormat.SIZE
import net.kernelpanicsoft.astronautics.lod.LodMapper
import net.kernelpanicsoft.astronautics.lod.ShipVoxels
import net.kernelpanicsoft.astronautics.space.FarShips
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.Direction
import net.minecraft.core.SectionPos
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent
import net.neoforged.neoforge.client.event.RenderLevelStageEvent
import net.neoforged.neoforge.common.NeoForge
import org.joml.Matrix4f
import org.joml.Quaterniond
import org.joml.Quaternionf
import org.joml.Vector3d
import org.joml.Vector3f
import org.lwjgl.opengl.GL11
import qouteall.imm_ptl.core.render.context_management.PortalRendering
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.max

/**
 * Ships too far off for Sable to send (space.FarShips), drawn from voxels of their blocks: five levels of them, a voxel from 1 to
 * 16 blocks, the coarsest whose voxels are no more than [PIXELS] across on screen; meshed as the far ground is (LodMesher) and
 * drawn by its shaders (LodGpu: along the ship's own axes, on no sphere), a shader pack's too. Each is drawn till the ship itself is
 * here and ready to be.
 */
object FarShipView {
	/** How many pixels across a voxel may be, for one half as fine to be drawn instead. */
	private const val PIXELS = 1.5

	/** How long a ship's still drawn at the most once it's here itself (ticks), if that's never all ready to be. */
	private const val OVERLAP = 100

	/** Farther than anything's drawn (blocks): where a haze there isn't would begin. */
	private const val NEVER = 1e9f

	/** A ship's place: where it was told to be last, and before that. */
	private class Place(var from: FarShips.At, var to: FarShips.At)

	/** A section of a level meshed, by its place; then on the GPU. */
	private class Meshed(val x: Int, val y: Int, val z: Int, val mesh: LodMesher.Mesh)
	private class Drawn(val span: LodGpu.Span, val slot: Int, val clear: Int, val size: Int)

	/** A ship's blocks as one revision has them, under a pack or not ([sky]: what light its air has). */
	private class Model(val bytes: ByteArray, val sky: Int) {
		/** Its voxels, the finest first. */
		lateinit var levels: List<Map<Long, LongArray>>
		val low = Vector3d(Double.MAX_VALUE)
		val high = Vector3d(-Double.MAX_VALUE)
		var read: CompletableFuture<Unit>? = null
		val making = arrayOfNulls<CompletableFuture<List<Meshed>>>(LodFormat.LEVELS)
		val drawn = arrayOfNulls<List<Drawn>>(LodFormat.LEVELS)
	}

	private class Copy {
		var parts: Array<ByteArray?> = emptyArray()
		var coming = -1
		var bytes: ByteArray? = null
		/** What's drawn, and what's to be once it's as ready. */
		var model: Model? = null
		var next: Model? = null
	}

	private var level = ""
	private val places = LinkedHashMap<UUID, Place>()
	private var arrived = 0L
	private val copies = HashMap<UUID, Copy>()

	/** Since when each ship's been here itself (the level's time), and those that are drawn themselves by now. */
	private val here = HashMap<UUID, Long>()
	private val ready = HashSet<UUID>()

	private val workers = Executors.newFixedThreadPool(2) { Thread(it, "Astronautics far ships").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
	private val mapper = LodMapper { _, _ -> }
	private var gpu: LodGpu? = null
	private var frame = 0L

	/** Which ships were drawn from voxels last frame, and at which level (for tests). */
	val seen = LinkedHashMap<UUID, Int>()

	fun init() {
		FarShips.onPlaces = ::placed
		FarShips.onBlocks = ::came
		FarShips.onGone = { id -> copies.remove(id)?.let { c -> c.model?.let(::release); c.next?.let(::release) }; places -= id }
		NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent::class.java, ::render)
		NeoForge.EVENT_BUS.addListener<ClientPlayerNetworkEvent.LoggingOut> { forget() }
	}

	private fun forget() {
		places.clear(); copies.clear(); here.clear(); ready.clear(); seen.clear()
		level = ""
		gpu?.close()
		gpu = null
	}

	private fun placed(told: FarShips.Places) {
		if (told.level != level) { places.clear(); level = told.level }
		arrived = System.nanoTime()
		val now = told.ships.associateBy { it.id }
		places.keys.retainAll(now.keys)
		for ((id, at) in now) places.getOrPut(id) { Place(at, at) }.let { it.from = it.to; it.to = at }
	}

	/** Everything in the level put elsewhere in it at once (FrameShifts). */
	fun shifted(about: Vector3d, to: Vector3d, turn: Quaterniond) {
		fun put(at: FarShips.At) = FarShips.At(at.id, turn.transform(Vector3d(at.at).sub(about)).add(to), Quaterniond(turn).mul(at.turn).normalize(), at.about)
		for (place in places.values) { place.from = put(place.from); place.to = put(place.to) }
	}

	private fun came(part: FarShips.Blocks) {
		val copy = copies.getOrPut(part.ship, ::Copy)
		if (copy.coming != part.revision) { copy.coming = part.revision; copy.parts = arrayOfNulls(part.parts) }
		copy.parts[part.part] = part.data
		if (copy.parts.any { it == null }) return
		copy.bytes = copy.parts.fold(ByteArray(0)) { all, more -> all + more!! }
		copy.parts = emptyArray()
		copy.coming = -1
	}

	/** Whether all of [ship]'s blocks have been made ready to draw. */
	fun compiled(ship: ClientSubLevel): Boolean {
		if (!ship.isFinalized) return false
		val bounds = ship.plot.boundingBox ?: return false
		val data = ship.renderData ?: return false
		for (x in (bounds.minX() shr 4)..(bounds.maxX() shr 4)) for (y in (bounds.minY() shr 4)..(bounds.maxY() shr 4)) for (z in (bounds.minZ() shr 4)..(bounds.maxZ() shr 4))
			if (!data.isSectionCompiled(x, y, z)) return false
		return true
	}

	/** Whether ship [id]'s drawn itself in [level]: here, and ready to be. */
	private fun itself(level: ClientLevel, id: UUID): Boolean {
		val ship = SubLevelContainer.getContainer(level)?.getSubLevel(id) as? ClientSubLevel
		if (ship == null || ship.isRemoved) { here.remove(id); ready.remove(id); return false }
		if (id !in ready && (compiled(ship) || level.gameTime - here.getOrPut(id) { level.gameTime } >= OVERLAP)) ready += id
		return id in ready
	}

	/** One to be drawn this frame: how it's turned, the camera's place along its axes, and how far off the farthest of it is. */
	private class Seen(val id: UUID, val drawn: List<Drawn>, val turn: Quaterniond, val camera: Vector3d, val far: Double)

	private fun render(event: RenderLevelStageEvent) {
		val sky = event.stage == RenderLevelStageEvent.Stage.AFTER_SKY
		if (!sky && event.stage != RenderLevelStageEvent.Stage.AFTER_SOLID_BLOCKS) return
		if (PortalRendering.isRendering()) return
		val mc = Minecraft.getInstance()
		val level = mc.level ?: return
		if (sky) { frame++; seen.clear() }
		if (places.isEmpty() || level.dimension().location().toString() != this.level) return
		val lit = LodLit.now()
		// (A pack draws them all at once, into depths of their own; else those past the far plane first, behind all else, and the rest among what's near.)
		if (!sky && lit != null) return
		val gpu = gpu ?: LodGpu().also { it.models = LodModels(workers); gpu = it }
		if (sky) {
			gpu.models.update(mapper.blockCount + 1, mapper::state, mapper.biomeCount, mapper::biomeName)
			gpu.colours(mapper.blockCount + 1) { id -> if (id == 0) 0 else BlockKinds.colour(mapper.state(id)) }
		}
		val focal = event.projectionMatrix.m11() * mc.window.height / 2.0
		val clip = mc.gameRenderer.depthFar.toDouble()
		val eye = event.camera.position.let { Vector3d(it.x, it.y, it.z) }
		val all = places.values.mapNotNull { find(gpu, level, it, eye, focal, sky) }
		val now = if (lit != null) all else all.filter { (it.far > clip) == sky }
		if (now.isEmpty()) return
		val projection = if (sky) further(event.projectionMatrix, (now.maxOf { it.far } * 1.1).toFloat()) else Matrix4f(event.projectionMatrix)
		gpu.lit = lit
		gpu.numbers(mapper.blockCount + 1, mapper::state)
		if (lit != null) PackFar.seen(event.modelViewMatrix, projection, event.projectionMatrix, now.maxOf { it.far }, frame,
			PackSun.way()?.let { event.modelViewMatrix.transformDirection(Vector3f(it)) })
		gpu.noMask()
		RenderSystem.enableDepthTest()
		RenderSystem.depthMask(true)
		RenderSystem.disableCull()
		RenderSystem.disableBlend()
		val views = now.map { view(level, it, event.modelViewMatrix, projection) to it.drawn }
		for ((view, drawn) in views) {
			gpu.begin(view)
			gpu.drawRuns(IntArray(drawn.size) { drawn[it].span.first + drawn[it].clear }, IntArray(drawn.size) { drawn[it].size - drawn[it].clear }, drawn.size)
			gpu.end()
		}
		fun clear() {
			for ((view, drawn) in views) {
				val with = drawn.filter { it.clear > 0 }.ifEmpty { continue }
				gpu.translucent(view) { gpu.drawRuns(IntArray(with.size) { with[it].span.first }, IntArray(with.size) { with[it].clear }, with.size) }
			}
		}
		if (lit != null) lit.later { gpu.lit = lit; clear() } else clear()
		RenderSystem.enableCull()
		// (What's near drawn over them, whatever its depth.)
		if (sky && lit == null) RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX)
	}

	/** [projection] with its far plane at [f], its near one a little out. */
	private fun further(projection: Matrix4f, f: Float): Matrix4f = Matrix4f(projection).also {
		val near = 4f
		it.m22(-(f + near) / (f - near))
		it.m32(-2f * f * near / (f - near))
	}

	/** The ship at [place] as it's to be drawn from [eye], or null if it isn't: drawn itself, or nothing of it ready yet. */
	private fun find(gpu: LodGpu, level: ClientLevel, place: Place, eye: Vector3d, focal: Double, first: Boolean): Seen? {
		val id = place.to.id
		if (itself(level, id)) return null
		val copy = copies[id] ?: return null
		if (first) ready(copy)
		val model = copy.model ?: return null
		// (Between the last two places told, a telling behind.)
		val t = ((System.nanoTime() - arrived) / (FarShips.EVERY * 5e7)).coerceIn(0.0, 1.0)
		val at = Vector3d(place.from.at).lerp(place.to.at, t)
		val turn = Quaterniond(place.from.turn).slerp(place.to.turn, t)
		val camera = turn.transformInverse(Vector3d(eye).sub(at)).add(place.to.about)
		val near = Vector3d(camera).max(model.low).min(model.high).distance(camera)
		val far = Vector3d(max(camera.x - model.low.x, model.high.x - camera.x), max(camera.y - model.low.y, model.high.y - camera.y), max(camera.z - model.low.z, model.high.z - camera.z)).length()
		val wanted = floor(log2(PIXELS * max(near, 1.0) / focal)).toInt().coerceIn(0, LodFormat.LEVELS - 1)
		if (first) make(gpu, model, wanted)
		// (Till that's ready, the nearest to it that is.)
		val shown = model.drawn.indices.filter { model.drawn[it] != null }.minByOrNull { abs(it - wanted) } ?: return null
		seen[id] = shown
		return Seen(id, model.drawn[shown]!!, turn, camera, far)
	}

	/** [copy]'s newest blocks read, and taken for what's drawn of it once there's something of them to draw. */
	private fun ready(copy: Copy) {
		val sky = if (SurfaceSky.packed()) 15 else SpaceLight.SUN
		val bytes = copy.bytes ?: return
		val newest = copy.next ?: copy.model
		if (newest == null || newest.bytes !== bytes || newest.sky != sky) {
			copy.next?.let(::release)
			val model = Model(bytes, sky)
			model.read = CompletableFuture.supplyAsync({ read(model) }, workers)
			copy.next = model
		}
		val next = copy.next ?: return
		if (next.read?.isDone != true) return
		// (Drawn first as coarsely as it's drawn now.)
		val was = copy.model?.drawn?.indexOfFirst { it != null } ?: (LodFormat.LEVELS - 1)
		make(gpu!!, next, was.coerceAtLeast(0))
		if (next.drawn.all { it == null }) return
		copy.model?.let(::release)
		copy.model = next
		copy.next = null
	}

	/** [model]'s voxels from its blocks as they came, at every level. */
	private fun read(model: Model) {
		val biome = mapper.biome("minecraft:plains")
		val air = LodFormat.voxel(0, 0, model.sky, 0)
		val finest = HashMap<Long, LongArray>()
		FarShips.read(model.bytes) { x, y, z, blocks ->
			val section = finest.getOrPut(SectionPos.asLong(x shr 1, y shr 1, z shr 1)) { LongArray(LodFormat.VOLUME) { air } }
			for ((n, state) in blocks.withIndex()) {
				if (state.isAir) continue
				val bx = n and 15; val by = n shr 8; val bz = (n shr 4) and 15
				section[LodFormat.index((x and 1) * 16 + bx, (y and 1) * 16 + by, (z and 1) * 16 + bz)] = LodFormat.voxel(mapper.block(state), biome, model.sky, 0)
				val px = x * 16.0 + bx; val py = y * 16.0 + by; val pz = z * 16.0 + bz
				model.low.min(Vector3d(px, py, pz)); model.high.max(Vector3d(px + 1, py + 1, pz + 1))
			}
		}
		model.levels = generateSequence<Map<Long, LongArray>>(finest) { ShipVoxels.coarser(it, air, mapper::opacity) }.take(LodFormat.LEVELS).toList()
	}

	/** Level [n] of [model] made and put on the GPU, as far as it's got. */
	private fun make(gpu: LodGpu, model: Model, n: Int) {
		if (model.drawn[n] != null) return
		val making = model.making[n] ?: CompletableFuture.supplyAsync({ mesh(gpu, model, n) }, workers).also { model.making[n] = it }
		if (!making.isDone) return
		model.making[n] = null
		val made = runCatching { making.join() }.onFailure { CreateAstronautics.LOGGER.error("A far ship can't be made ready to draw", it) }.getOrDefault(emptyList())
		model.drawn[n] = made.mapNotNull { m ->
			val slot = gpu.slot(m.x, m.y, m.z, n)
			val span = gpu.allocate(m.mesh.size, slot) ?: run { gpu.releaseSlot(slot); return@mapNotNull null }
			gpu.upload(span, m.mesh.quads, m.mesh.extra)
			Drawn(span, slot, m.mesh.counts[0], m.mesh.size)
		}
	}

	private fun mesh(gpu: LodGpu, model: Model, n: Int): List<Meshed> {
		val sections = model.levels[n]
		val air = LodFormat.voxel(0, 0, model.sky, 0)
		return sections.mapNotNull { (key, voxels) ->
			val x = SectionPos.x(key); val y = SectionPos.y(key); val z = SectionPos.z(key)
			val p = IntArray(3)
			val beside = Direction.entries.map { sections[SectionPos.asLong(x + it.stepX, y + it.stepY, z + it.stepZ)] }
			// (As if the finest, whichever it is: none of it's lit by the lie of the ground.)
			val mesh = LodMesher.mesh(voxels, { BlockKinds.of(mapper.state(it)) }, gpu.models::tintOf, 0, 16, 0, { _, _ -> -1 }, { _, _ -> -1 }) { face, a, b ->
				val there = beside[face] ?: return@mesh air
				LodMesher.place(when (face shr 1) { 0 -> 1; 1 -> 2; else -> 0 }, if (face and 1 == 0) SIZE - 1 else 0, a, b, p)
				there[LodFormat.index(p[0], p[1], p[2])]
			}
			if (mesh.size == 0) null else Meshed(x, y, z, mesh)
		}
	}

	private fun release(model: Model) {
		val gpu = gpu ?: return
		for (level in model.drawn) for (d in level.orEmpty()) { gpu.release(d.span); gpu.releaseSlot(d.slot) }
		model.drawn.fill(null)
	}

	/** How [ship]'s seen: along its own axes from the camera's place on them. */
	private fun view(level: ClientLevel, ship: Seen, modelView: Matrix4f, projection: Matrix4f): LodGpu.View {
		val turned = Quaternionf(ship.turn)
		val star = SpaceLight.star()
		val way = PackSun.way()
		val shade = FloatArray(6)
		val faces = IntArray(6)
		for ((face, side) in Direction.entries.withIndex()) {
			val n = turned.transform(Vector3f(side.stepX.toFloat(), side.stepY.toFloat(), side.stepZ.toFloat()))
			val nearest = Direction.getNearest(n.x, n.y, n.z)
			faces[face] = nearest.get3DDataValue()
			shade[face] = if (star != null && way != null) SpaceLight.facing(n, way) else level.getShade(nearest, true)
		}
		val camera = ship.camera
		return LodGpu.View(Matrix4f(modelView).rotate(turned), projection, camera.x, camera.y, camera.z, floor(camera.y).toInt(), 0f, NEVER, 2 * NEVER,
			floatArrayOf(0f, 0f, 0f), shade, faces = faces)
	}
}
