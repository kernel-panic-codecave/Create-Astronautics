package net.kernelpanicsoft.astronautics.client.space

import com.mojang.blaze3d.systems.RenderSystem
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.sublevel.ClientSubLevel
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.lens.capture.LensCaptures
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
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.Direction
import net.minecraft.core.SectionPos
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent
import net.neoforged.neoforge.client.event.RenderFrameEvent
import net.neoforged.neoforge.client.event.RenderLevelStageEvent
import net.neoforged.neoforge.common.NeoForge
import org.joml.Matrix4f
import org.joml.Quaterniond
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
 * Ships that aren't here themselves, drawn from voxels of their blocks: those too far off for Sable to send (FarShipView), and
 * rocks that are ships only for who's by them (DebrisView). Five levels of voxels each, from 1 to 16 blocks across, the coarsest
 * whose voxels are no more than [PIXELS] across on screen; meshed as the far ground is (LodMesher) and drawn by its shaders
 * (LodGpu: each along its own axes, on no sphere), all in one draw; a shader pack's too, if it has code for far ground.
 */
object ShipLods {
	/**
	 * A ship to be drawn this frame: [key] whose it is, always the same; its [blocks], called for on another thread, once and
	 * again when [what] is another; and the point [about] of its blocks' axes [at] its place in the level, those axes [turn]ed.
	 */
	class Ship(val key: Any, val what: Any, val at: Vector3d, val turn: Quaterniond, val about: Vector3d, val blocks: ((x: Int, y: Int, z: Int, state: BlockState) -> Unit) -> Unit)

	/** What says which ships are to be drawn in a level now. */
	val sources = ArrayList<(ClientLevel) -> List<Ship>>()

	/** How many pixels across a voxel may be, for one half as fine to be drawn instead. */
	private const val PIXELS = 1.5

	/** How long a ship's still drawn from voxels at the most once it's here itself (ticks), if that's never all ready to be. */
	private const val OVERLAP = 100

	/** How long one's voxels are kept with it not drawn (frames), and how many levels of them are put on the GPU a frame. */
	private const val KEPT = 1200
	private const val A_FRAME = 32

	/** Farther than anything's drawn (blocks): where a haze there isn't would begin. */
	private const val NEVER = 1e9f

	private class Meshed(val x: Int, val y: Int, val z: Int, val mesh: LodMesher.Mesh)
	private class Drawn(val span: LodGpu.Span, val slot: Int, val clear: Int, val size: Int)

	/** A ship's blocks as they are at one time. */
	private class Model(val what: Any) {
		/** Its voxels, the finest first, and how far they reach. */
		lateinit var levels: List<Map<Long, LongArray>>
		val low = Vector3d(Double.MAX_VALUE)
		val high = Vector3d(-Double.MAX_VALUE)
		lateinit var read: CompletableFuture<Unit>
		val making = arrayOfNulls<CompletableFuture<List<Meshed>>>(LodFormat.LEVELS)
		val drawn = arrayOfNulls<List<Drawn>>(LodFormat.LEVELS)
	}

	/** A ship's place on the GPU ([row] of LodGpu's ships), what's drawn of it, and what's to be once it's as ready. */
	private class Kept(val row: Int) {
		var model: Model? = null
		var next: Model? = null
		var used = 0L
	}

	private val kept = HashMap<Any, Kept>()
	private val freeRows = ArrayDeque<Int>()
	private var rows = 0

	/** Since when each ship's been here itself (the level's time), and those that are drawn themselves by now. */
	private val here = HashMap<UUID, Long>()
	private val ready = HashSet<UUID>()

	private val workers = Executors.newFixedThreadPool(2) { Thread(it, "Astronautics ship voxels").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
	private val mapper = LodMapper { _, _ -> }
	private var gpu: LodGpu? = null
	private var frame = 0L
	private var room = A_FRAME

	/** Which ships were last drawn in each level (the far side of a wormhole's drawn too, in another), and how fine (for tests). */
	private val seen = HashMap<ResourceKey<Level>, Map<Any, Int>>()

	/** How many levels of ships have been put on the GPU (for tests). */
	var made = 0
		private set

	fun seen(level: Level): Map<Any, Int> = seen[level.dimension()].orEmpty()

	fun init() {
		NeoForge.EVENT_BUS.addListener<RenderFrameEvent.Pre> { frame++; room = A_FRAME; if (frame % 100 == 0L) trim() }
		NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent::class.java, ::render)
		NeoForge.EVENT_BUS.addListener<ClientPlayerNetworkEvent.LoggingOut> { forget() }
	}

	private fun forget() {
		kept.clear(); freeRows.clear(); here.clear(); ready.clear(); seen.clear()
		rows = 0
		gpu?.close()
		gpu = null
	}

	/** Those long not drawn let go. */
	private fun trim() {
		kept.values.removeIf { each ->
			if (frame - each.used < KEPT) return@removeIf false
			each.model?.let(::release)
			each.next?.let(::release)
			freeRows += each.row
			true
		}
	}

	/** Whether ship [id]'s drawn itself in [level]: here, and all its blocks ready to be. */
	fun itself(level: ClientLevel, id: UUID): Boolean {
		val ship = SubLevelContainer.getContainer(level)?.getSubLevel(id) as? ClientSubLevel
		if (ship == null || ship.isRemoved) { here.remove(id); ready.remove(id); return false }
		if (id !in ready && (compiled(ship) || level.gameTime - here.getOrPut(id) { level.gameTime } >= OVERLAP)) ready += id
		return id in ready
	}

	private fun compiled(ship: ClientSubLevel): Boolean {
		if (!ship.isFinalized) return false
		val bounds = ship.plot.boundingBox ?: return false
		val data = ship.renderData ?: return false
		for (x in (bounds.minX() shr 4)..(bounds.maxX() shr 4)) for (y in (bounds.minY() shr 4)..(bounds.maxY() shr 4)) for (z in (bounds.minZ() shr 4)..(bounds.maxZ() shr 4))
			if (!data.isSectionCompiled(x, y, z)) return false
		return true
	}

	/** One to be drawn now: what of it, and how far off its nearest and farthest are. */
	private class Seen(val key: Any, val level: Int, val drawn: List<Drawn>, val near: Double, val far: Double, val row: Int, val turn: Quaterniond, val from: Vector3d)

	private fun render(event: RenderLevelStageEvent) {
		val sky = event.stage == RenderLevelStageEvent.Stage.AFTER_SKY
		if (!sky && event.stage != RenderLevelStageEvent.Stage.AFTER_SOLID_BLOCKS) return
		val mc = Minecraft.getInstance()
		val level = mc.level ?: return
		val lit = LodLit.now()
		// (A pack draws them all at once, into depths of their own; else those past the far plane first, behind all else, and the rest
		// among what's near. In a portal's view, only those: what's drawn round it has its depths already.)
		val inPortal = PortalRendering.isRendering()
		if (lit != null && !sky) return
		if (lit == null && sky && inPortal) return
		if (sky || inPortal) seen.remove(level.dimension())
		val ships = sources.flatMap { it(level) }
		if (ships.isEmpty()) return
		val gpu = gpu ?: LodGpu().also { it.models = LodModels(workers); gpu = it }
		gpu.models.update(mapper.blockCount + 1, mapper::state, mapper.biomeCount, mapper::biomeName)
		gpu.colours(mapper.blockCount + 1) { id -> if (id == 0) 0 else BlockKinds.colour(mapper.state(id)) }
		val focal = event.projectionMatrix.m11() * mc.window.height / 2.0
		val clip = mc.gameRenderer.depthFar.toDouble()
		val eye = event.camera.position.let { Vector3d(it.x, it.y, it.z) }
		val now = ships.mapNotNull { find(gpu, it, eye, focal) }.filter { lit != null || inPortal || (it.far > clip) == sky }
		if (now.isEmpty()) return
		seen[level.dimension()] = seen(level) + now.associate { it.key to it.level }
		val reach = now.maxOf { it.far }
		val projection = if (sky) further(event.projectionMatrix, (reach * 1.1).toFloat()) else Matrix4f(event.projectionMatrix)
		gpu.lit = lit
		gpu.numbers(mapper.blockCount + 1, mapper::state)
		val apart = inPortal || LensCaptures.capturing
		// (PackFar is only there with Iris.)
		val before = if (lit != null) PackFar.view else null
		if (lit != null) PackFar.seen(event.modelViewMatrix, projection, event.projectionMatrix, reach, frame, PackSun.way()?.let { event.modelViewMatrix.transformDirection(Vector3f(it)) })
		gpu.noMask()
		RenderSystem.enableDepthTest()
		RenderSystem.depthMask(true)
		RenderSystem.disableCull()
		RenderSystem.disableBlend()
		val view = view(event.modelViewMatrix, projection)
		val all = now.flatMap { it.drawn }
		gpu.begin(view)
		opaque(gpu, all)
		gpu.end()
		val clear = all.filter { it.clear > 0 }
		fun clear() {
			if (clear.isEmpty()) return
			gpu.translucent(view) { gpu.drawRuns(IntArray(clear.size) { clear[it].span.first }, IntArray(clear.size) { clear[it].clear }, clear.size) }
		}
		if (lit == null) clear() else {
			// (Those among what's near hide what's behind them of it.)
			val near = now.filter { it.near < clip }.flatMap { it.drawn }
			if (near.isNotEmpty()) {
				gpu.depths(view(event.modelViewMatrix, Matrix4f(event.projectionMatrix)))
				opaque(gpu, near)
				gpu.end()
			}
			if (clear.isNotEmpty() && !apart) lit.later {
				// (Another view may have been drawn since, from elsewhere.)
				for (each in now) gpu.ship(each.row, each.turn, each.from)
				gpu.lit = lit
				clear()
			}
			// (Not how the frame's seen: how something in it is.)
			if (apart && before != null) PackFar.view = before
		}
		RenderSystem.enableCull()
		// (What's near drawn over them, whatever its depth.)
		if (sky && lit == null) RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX)
	}

	private fun opaque(gpu: LodGpu, of: List<Drawn>) = gpu.drawRuns(IntArray(of.size) { of[it].span.first + of[it].clear }, IntArray(of.size) { of[it].size - of[it].clear }, of.size)

	/** [projection] with its far plane at [f], its near one a little out. */
	private fun further(projection: Matrix4f, f: Float): Matrix4f = Matrix4f(projection).also {
		val near = 4f
		it.m22(-(f + near) / (f - near))
		it.m32(-2f * f * near / (f - near))
	}

	/** How ships are seen and lit: each along its own axes, lit as ships' blocks are (SpaceLight), or where there's no star, as the level's are. */
	private fun view(modelView: Matrix4f, projection: Matrix4f): LodGpu.View {
		val star = SpaceLight.star()
		val way = PackSun.way()
		val sun = if (star != null && way != null) floatArrayOf(way.x, way.y, way.z, SpaceLight.FAINT) else floatArrayOf(0f, 0f, 0f, -1f)
		return LodGpu.View(Matrix4f(modelView), projection, 0.0, 0.0, 0.0, 0, 0f, NEVER, 2 * NEVER, FloatArray(3), FloatArray(6),
			ships = LodGpu.Ships(sun, if (SurfaceSky.packed()) 15 else if (star != null) SpaceLight.SUN else 0))
	}

	/** [ship] as it's to be drawn from [eye], or null if nothing of it's ready yet. */
	private fun find(gpu: LodGpu, ship: Ship, eye: Vector3d, focal: Double): Seen? {
		val kept = kept.getOrPut(ship.key) { Kept(freeRows.removeFirstOrNull() ?: rows++) }
		kept.used = frame
		ready(gpu, kept, ship)
		val model = kept.model ?: return null
		// (Of no blocks at all.)
		if (model.low.x > model.high.x) return null
		val camera = ship.turn.transformInverse(Vector3d(eye).sub(ship.at)).add(ship.about)
		val near = Vector3d(camera).max(model.low).min(model.high).distance(camera)
		val far = Vector3d(max(camera.x - model.low.x, model.high.x - camera.x), max(camera.y - model.low.y, model.high.y - camera.y), max(camera.z - model.low.z, model.high.z - camera.z)).length()
		val wanted = floor(log2(PIXELS * max(near, 1.0) / focal)).toInt().coerceIn(0, LodFormat.LEVELS - 1)
		make(gpu, model, wanted, kept.row)
		// (Till that's ready, the nearest to it that is.)
		val shown = model.drawn.indices.filter { model.drawn[it] != null }.minByOrNull { abs(it - wanted) } ?: return null
		val from = Vector3d(ship.at).sub(eye).sub(ship.turn.transform(Vector3d(ship.about)))
		gpu.ship(kept.row, ship.turn, from)
		return Seen(ship.key, shown, model.drawn[shown]!!, near, far, kept.row, ship.turn, from)
	}

	/** [ship]'s newest blocks read, and taken for what's drawn of it once there's something of them to draw. */
	private fun ready(gpu: LodGpu, kept: Kept, ship: Ship) {
		if ((kept.next ?: kept.model)?.what !== ship.what) {
			kept.next?.let(::release)
			kept.next = Model(ship.what).also { model -> model.read = CompletableFuture.supplyAsync({ read(model, ship) }, workers) }
		}
		val next = kept.next ?: return
		if (!next.read.isDone) return
		// (Drawn first as coarsely as it's drawn now.)
		val was = kept.model?.drawn?.indexOfFirst { it != null }?.takeIf { it >= 0 } ?: (LodFormat.LEVELS - 1)
		make(gpu, next, was, kept.row)
		if (next.drawn.all { it == null }) return
		kept.model?.let(::release)
		kept.model = next
		kept.next = null
	}

	/** [model]'s voxels from [ship]'s blocks, at every level. */
	private fun read(model: Model, ship: Ship) {
		val biome = mapper.biome("minecraft:plains")
		val finest = HashMap<Long, LongArray>()
		ship.blocks { x, y, z, state ->
			if (state.isAir) return@blocks
			val section = finest.getOrPut(SectionPos.asLong(x shr 5, y shr 5, z shr 5)) { LongArray(LodFormat.VOLUME) }
			section[LodFormat.index(x and 31, y and 31, z and 31)] = LodFormat.voxel(mapper.block(state), biome, 0, 0)
			model.low.min(Vector3d(x.toDouble(), y.toDouble(), z.toDouble()))
			model.high.max(Vector3d(x + 1.0, y + 1.0, z + 1.0))
		}
		model.levels = generateSequence<Map<Long, LongArray>>(finest) { ShipVoxels.coarser(it, 0L, mapper::opacity) }.take(LodFormat.LEVELS).toList()
	}

	/** Level [n] of [model] made and put on the GPU as the ship's in [row], as far as it's got. */
	private fun make(gpu: LodGpu, model: Model, n: Int, row: Int) {
		if (model.drawn[n] != null) return
		val making = model.making[n] ?: CompletableFuture.supplyAsync({ mesh(gpu, model, n) }, workers).also { model.making[n] = it }
		if (!making.isDone || room <= 0) return
		room--
		made++
		model.making[n] = null
		val meshes = runCatching { making.join() }.onFailure { CreateAstronautics.LOGGER.error("A ship can't be made ready to draw from voxels", it) }.getOrDefault(emptyList())
		model.drawn[n] = meshes.mapNotNull { m ->
			val slot = gpu.shipSlot(m.x, m.y, m.z, n, row)
			val span = gpu.allocate(m.mesh.size, slot) ?: run { gpu.releaseSlot(slot); return@mapNotNull null }
			gpu.upload(span, m.mesh.quads, m.mesh.extra)
			Drawn(span, slot, m.mesh.counts[0], m.mesh.size)
		}
	}

	private fun mesh(gpu: LodGpu, model: Model, n: Int): List<Meshed> {
		val sections = model.levels[n]
		return sections.mapNotNull { (key, voxels) ->
			val x = SectionPos.x(key); val y = SectionPos.y(key); val z = SectionPos.z(key)
			val p = IntArray(3)
			val beside = Direction.entries.map { sections[SectionPos.asLong(x + it.stepX, y + it.stepY, z + it.stepZ)] }
			// (As if the finest, whichever it is: none of it's lit by the lie of the ground.)
			val mesh = LodMesher.mesh(voxels, { BlockKinds.of(mapper.state(it)) }, gpu.models::tintOf, 0, 16, 0, { _, _ -> -1 }, { _, _ -> -1 }) { face, a, b ->
				val there = beside[face] ?: return@mesh 0L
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
}
