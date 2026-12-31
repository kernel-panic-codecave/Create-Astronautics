package net.kernelpanicsoft.astronautics.client.space

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexBuffer
import com.mojang.blaze3d.vertex.VertexFormat
import net.kernelpanicsoft.astronautics.client.map.Surveyed
import net.kernelpanicsoft.astronautics.client.pack.PackFar
import dev.nyon.klf.MOD_BUS
import net.kernelpanicsoft.astronautics.client.pack.PackPatches
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.lod.LodGpu
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.world.MapMove
import net.kernelpanicsoft.astronautics.space.LodTiles
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.FogRenderer
import net.minecraft.client.renderer.GameRenderer
import net.minecraft.client.renderer.ShaderInstance
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceLocation
import net.minecraft.tags.BiomeTags
import net.minecraft.tags.TagKey
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.material.FogType
import net.minecraft.world.phys.Vec3
import net.neoforged.fml.ModList
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent
import net.neoforged.neoforge.client.event.RegisterShadersEvent
import net.neoforged.neoforge.client.event.RenderLevelStageEvent
import net.neoforged.neoforge.client.event.ViewportEvent
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.common.Tags
import org.joml.Matrix4f
import org.lwjgl.opengl.GL11
import qouteall.imm_ptl.core.render.context_management.PortalRendering
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * A planet's far terrain drawn round you on its surface (docs/space.md: the planet ↔ space boundary; LodTiles' tiles):
 * out to the horizon at your height, finer near you and coarser far (a tile no wider than [DETAIL] times its distance),
 * each tile's mesh made once as it arrives (its places on the map from its middle, its heights over the sea, where the
 * real ground's top is: a column's middle, its top block's top face, a fluid's surface); one not here yet asked for, and
 * a coarser one over it drawn meanwhile. Laid on the planet's sphere as the globes chart it, round the camera
 * ([SHADER]: far_terrain.vsh), so it's the flat level's ground near you and the true sphere far off, and the globe
 * seen from orbit (its own tiles, the same way) is where it was as you cross. Drawn after the sky, its depth then
 * cleared: the real chunks always over it; where they're loaded round you (low down), none of it drawn over them.
 */
object LodTerrain {
	/** How wide a tile may be against its distance from you (its cells some thirty times finer). */
	private const val DETAIL = 1.0

	/** How many tiles are kept drawn, and asked for at once. */
	private const val KEPT = 1500
	private const val ASKING = 48

	/** How many arrived tiles are made into meshes a frame. */
	private const val MADE_A_FRAME = 8

	/** The highest ground a horizon's reckoned to show over (blocks over the sea): mountains beyond it. */
	private const val PEAKS = 1500.0

	/**
	 * Whether the heightfield's drawn: no, the voxel LOD's made from the same tiles all the way out (VoxelLod,
	 * LodGenerated); this pass sets up its view (projection to the horizon, haze) and draws it.
	 */
	private const val HEIGHTFIELD = false

	private data class Key(val dimension: String, val level: Int, val tx: Long, val tz: Long)

	private class Drawn(val buffer: VertexBuffer, val texture: ResourceLocation, var used: Long) {
		fun close() {
			buffer.close()
			Minecraft.getInstance().textureManager.release(texture)
		}
	}

	/** The shader it's drawn with (far_terrain: laid on the sphere, hazed), once loaded. */
	var SHADER: ShaderInstance? = null

	/** Loads [SHADER] with the game's others. */
	fun registerShaders(event: RegisterShadersEvent) {
		event.registerShader(ShaderInstance(event.resourceProvider,
			CreateAstronautics.id("far_terrain"), DefaultVertexFormat.POSITION_TEX_COLOR)) { SHADER = it }
	}

	private val drawn = HashMap<Key, Drawn>()
	private val asked = HashSet<Key>()
	private val arrived = ConcurrentLinkedQueue<LodTiles.Tile>()
	private var frame = 0L

	/** How many tiles were drawn last frame, wanted, and of those here; and how many are kept (for tests). */
	@Volatile
	var shownLast = 0
		private set

	@Volatile
	var wantedLast = 0
		private set

	@Volatile
	var wantedHere = 0
		private set

	val kept: Int get() = drawn.size

	/** How far the far terrain reached last frame (blocks; 0 if it wasn't drawn): the haze's, the chunks' fog's too. */
	@Volatile
	private var reachLast = 0.0

	fun init() {
		LodTiles.received = { if (!Surveyed.arrived(it) || VoxelLod.awaits(it)) { if (HEIGHTFIELD) arrived += it; VoxelLod.tileArrived(it) } }
		NeoForge.EVENT_BUS.addListener(::render)
		NeoForge.EVENT_BUS.addListener(::fog)
		if (ModList.get().isLoaded("iris")) {
			PackFar.init()
			MOD_BUS.addListener(PackPatches::registerReload)
		}
		NeoForge.EVENT_BUS.addListener<ClientPlayerNetworkEvent.LoggingOut> { forget() }
	}

	/** Every tile let go (a world left). */
	fun forget() {
		RenderSystem.recordRenderCall {
			drawn.values.forEach { it.close() }
			drawn.clear()
			asked.clear()
			arrived.clear()
			Clouds.forget()
			CloudShell.forget()
		}
	}

	/**
	 * On a planet's surface, with the far terrain drawn, the real chunks' fog is its haze (as far out, as thick): they
	 * don't fade out at the render distance, where the far terrain goes on at the same heights, but haze as it does with
	 * distance. (Not under a fluid, nor for the sky's own fog.)
	 */
	private fun fog(event: ViewportEvent.RenderFog) {
		val reach = reachLast
		if (reach <= 0.0 || event.mode != FogRenderer.FogMode.FOG_TERRAIN) return
		if (event.camera.fluidInCamera != FogType.NONE) return
		val level = Minecraft.getInstance().level ?: return
		if (PlanetGravity.of(level) == null) return
		// (No air, no haze.)
		val clear = if (SurfaceSky.airless(level)) CLEAR else 1.0
		// (Deep in a cave, dark before the last chunk.)
		val far = CutGround.far(reach * clear)
		event.nearPlaneDistance = (0.3 * far).toFloat()
		event.farPlaneDistance = far.toFloat()
		event.isCanceled = true
	}

	/** How many times as far the haze is where there's no air for it. */
	const val CLEAR = 1000.0

	private fun render(event: RenderLevelStageEvent) {
		if (event.stage != RenderLevelStageEvent.Stage.AFTER_SKY) return
		// (In a portal's view, only across the planet's edges: there what's past them, as from the camera's own.)
		if (PortalRendering.isRendering()) { acrossEdge(event); return }
		val mc = Minecraft.getInstance()
		val level = mc.level ?: return
		val planet = PlanetGravity.of(level)?.takeIf { VoxelLod.on } ?: run { reachLast = 0.0; mainCamera = null; return }
		frame++
		take(level)
		val camera = event.camera.position
		mainCamera = camera
		mainLooks.set(event.modelViewMatrix)
		val radius = planet.radius
		val height = max(camera.y - planet.sea, 1.0)
		// (As far as the ground can be seen: the horizon at your height, and mountains past it.)
		val reach = min(sqrt(2.0 * radius * (height + 200.0)) + sqrt(2.0 * radius * PEAKS), 0.5 * radius)
		reachLast = reach
		// (Low down, the real chunks round you: the tiles wholly among them left out.)
		val hole = if (PlanetGravity.isHigh(level, camera.y)) 0.0 else max(0.0, (mc.options.renderDistance().get() - 2) * 16.0)
		// (From high up, seen and lit as the planet's globe is from space, wholly so by its boundary: the same either side.)
		round = if (PlanetGravity.isHigh(level, camera.y)) VoxelLod.round(radius, height, level.minBuildHeight, level.maxBuildHeight, planet.sea) else null
		val out = ((height / planet.boundary - 0.3) / 0.6).coerceIn(0.0, 1.0)
		sun = if (out > 0.0) Globes.sunOver(level, planet, camera.x, camera.z, event.partialTick.getGameTimeDeltaPartialTick(false), (out * out * (3.0 - 2.0 * out)).toFloat()) else NO_SUN
		val name = level.dimension().location().toString()
		val wanted = ArrayList<Key>()
		if (!HEIGHTFIELD) {
			// (The voxels go all the way out now: only the view's set up for them.)
			draw(emptyList(), event.modelViewMatrix, event.projectionMatrix, camera.x, camera.y - planet.sea, camera.z, radius, reach, hole)
			if (out > 0.0 && SurfaceSky.seen(level) != null) SpaceAir.overGround(planet, height, sun, SurfaceSky.above(planet, height), event.modelViewMatrix, event.projectionMatrix)
			return
		}
		var top = 0
		while (top < LodTiles.TOP && LodTiles.span(top) < reach) top++
		val span = LodTiles.span(top).toDouble()
		for (tx in floor((camera.x - reach) / span).toLong()..floor((camera.x + reach) / span).toLong())
			for (tz in floor((camera.z - reach) / span).toLong()..floor((camera.z + reach) / span).toLong())
				choose(name, top, tx, tz, camera.x, camera.z, height, reach, hole, wanted)
		// (Each wanted tile here, or the nearest coarser one over it that is; each drawn once.)
		val shown = LinkedHashSet<Key>()
		for (key in wanted) {
			var at: Key? = key
			if (key !in drawn) ask(key)
			while (at != null && at !in drawn) at = if (at.level >= LodTiles.TOP) null else Key(name, at.level + 1, at.tx.floorDiv(2), at.tz.floorDiv(2))
			at?.let { shown += it }
		}
		shownLast = shown.size
		wantedLast = wanted.size
		wantedHere = wanted.count { it in drawn }
		if (shown.isEmpty()) return
		draw(shown, event.modelViewMatrix, event.projectionMatrix, camera.x, camera.y - planet.sea, camera.z, radius, reach, hole)
		trim()
	}

	/** How this frame's voxels are seen and lit (LodGpu.View's round and sun). */
	private var round: LodGpu.Round? = null
	private val NO_SUN = floatArrayOf(0f, 1f, 0f, 0f)
	private var sun = NO_SUN

	/** How many times the voxels have been drawn again across an edge, in its portals' views (for tests). */
	@Volatile
	var acrossDrawn = 0L
		private set

	/** Portals' views seen at all (for tests), and the last one's camera from ours. */
	@Volatile
	var portalViews = 0L
		private set
	@Volatile
	var lastPortalShift = ""
		private set

	/** Where the camera's own view was drawn from this frame (null: not over a planet). */
	private var mainCamera: Vec3? = null
	private val mainLooks = Matrix4f()

	/**
	 * In the view through one of the planet's edge portals (its camera at the far side's edge, turned half round
	 * past a fold): the voxel LOD this frame chose drawn again, from our camera, so past the edge the far side goes
	 * on in it as it does in the real chunks there. Other portals' views (elsewhere, other levels) left be.
	 */
	private fun acrossEdge(event: RenderLevelStageEvent) {
		portalViews++
		mainCamera?.let { m -> val c = event.camera.position; lastPortalShift = "${c.x - m.x}, ${c.y - m.y}, ${c.z - m.z} (level ${Minecraft.getInstance().level?.dimension()?.location()})" }
		val level = Minecraft.getInstance().level ?: return
		val planet = PlanetGravity.of(level) ?: return
		if (!PlanetSurfaces.wraps(level)) return
		val main = mainCamera ?: return
		val camera = event.camera.position
		val shape = planet.shape
		// (Turned, by how it looks: halfway along a fold its camera's where ours is.)
		val looks = event.modelViewMatrix
		val turned = looks.m00() * mainLooks.m00() + looks.m01() * mainLooks.m01() + looks.m02() * mainLooks.m02() +
			looks.m20() * mainLooks.m20() + looks.m21() * mainLooks.m21() + looks.m22() * mainLooks.m22() < 0f
		val across = shape.near(main.x, main.z, camera.x, camera.z, turned)
		if (across == MapMove.NONE || abs(across.x(main.x) - camera.x) > 0.5 || abs(across.z(main.z) - camera.z) > 0.5 || abs(camera.y - main.y) > 0.5) return
		draw(emptyList(), event.modelViewMatrix, event.projectionMatrix, main.x, main.y - planet.sea, main.z, planet.radius, reachLast, 0.0, across)
		acrossDrawn++
	}

	/** The tiles to draw under tile [level] at [tx], [tz]: it, or (too coarse for how near it is) its four quarters'. */
	private fun choose(name: String, level: Int, tx: Long, tz: Long, cx: Double, cz: Double, height: Double, reach: Double, hole: Double, out: MutableList<Key>) {
		val span = LodTiles.span(level).toDouble()
		val x0 = tx * span; val z0 = tz * span
		val dx = max(0.0, max(x0 - cx, cx - (x0 + span)))
		val dz = max(0.0, max(z0 - cz, cz - (z0 + span)))
		if (sqrt(dx * dx + dz * dz) > reach) return
		// (Wholly among the real chunks round you.)
		if (hole > 0.0 && x0 >= cx - hole && x0 + span <= cx + hole && z0 >= cz - hole && z0 + span <= cz + hole) return
		val distance = sqrt(dx * dx + dz * dz + height * height)
		if (level > 0 && span > DETAIL * distance) {
			for (a in 0..1) for (b in 0..1) choose(name, level - 1, 2 * tx + a, 2 * tz + b, cx, cz, height, reach, hole, out)
			return
		}
		out += Key(name, level, tx, tz)
	}

	private fun ask(key: Key) {
		if (key in asked || asked.size - drawn.size > ASKING) return
		asked += key
		AstronauticsNetwork.toServer(LodTiles.Ask(key.dimension, key.level, key.tx, key.tz))
	}

	/** Tiles arrived since, made into meshes (a few a frame). */
	private fun take(level: ClientLevel) {
		repeat(MADE_A_FRAME) {
			val tile = arrived.poll() ?: return
			val key = Key(tile.dimension, tile.level, tile.tx, tile.tz)
			if (tile.dimension != level.dimension().location().toString()) return@repeat
			drawn.remove(key)?.close()
			val (buffer, texture) = mesh(level, tile)
			drawn[key] = Drawn(buffer, texture, frame)
		}
	}

	/** The least lately drawn let go, past [KEPT]. */
	private fun trim() {
		if (drawn.size <= KEPT) return
		val old = drawn.entries.sortedBy { it.value.used }.take(drawn.size - KEPT)
		for ((key, d) in old) { d.close(); drawn.remove(key); asked.remove(key) }
	}

	/**
	 * [shown] drawn round the camera at [cx], [cz] on the map, [height] over the sea: each tile at its middle's place from
	 * the camera, laid on the sphere by the shader; through [projection] reaching [reach]; none of it over the real
	 * chunks [hole] round the camera; hazed toward the sky's colour out to the horizon. [across]: in an edge portal's
	 * view, what takes our camera to its: the voxels this frame chose drawn again, none chosen.
	 */
	private fun draw(shown: Collection<Key>, modelView: Matrix4f, projection: Matrix4f, cx: Double, height: Double, cz: Double, radius: Double,
			reach: Double, hole: Double, across: MapMove? = null) {
		val shader = SHADER ?: return
		val far = Matrix4f(projection)
		// (Its far plane out past the horizon, its near one a little out.)
		val near = 4.0f
		val f = (reach * 1.5).toFloat()
		far.m22(-(f + near) / (f - near))
		far.m32(-2f * f * near / (f - near))
		RenderSystem.enableDepthTest()
		RenderSystem.depthMask(true)
		RenderSystem.disableCull()
		RenderSystem.disableBlend()
		shader.safeGetUniform("Radius").set(radius.toFloat())
		shader.safeGetUniform("CameraHeight").set(height.toFloat())
		shader.safeGetUniform("Hole").set(hole.toFloat())
		val fog = CutGround.open ?: RenderSystem.getShaderFogColor()
		shader.safeGetUniform("HazeColor").set(fog[0], fog[1], fog[2], 1f)
		shader.safeGetUniform("HazeStart").set((0.3 * reach).toFloat())
		shader.safeGetUniform("HazeEnd").set(reach.toFloat())
		for (key in shown) {
			val d = drawn[key] ?: continue
			d.used = frame
			val span = LodTiles.span(key.level).toDouble()
			// (Its middle from the camera, on the map.)
			shader.safeGetUniform("TileOffset").set((key.tx * span + span / 2.0 - cx).toFloat(), (key.tz * span + span / 2.0 - cz).toFloat())
			RenderSystem.setShaderTexture(0, d.texture)
			d.buffer.bind()
			d.buffer.drawWithShader(modelView, far, shader)
		}
		VertexBuffer.unbind()
		// (What's been seen near, in voxels, over the far terrain: where it's there, it's nearer the truth.)
		Minecraft.getInstance().level?.let {
			val haze = floatArrayOf(fog[0], fog[1], fog[2])
			if (SurfaceSky.packed()) PackFar.seen(modelView, far, projection, reach, frame)
			if (across != null) VoxelLod.redraw(it, modelView, far, cx, height + it.seaLevel, cz, radius, (0.3 * reach).toFloat(), reach.toFloat(), haze, sun, round, across)
			else VoxelLod.draw(it, modelView, far, cx, height + it.seaLevel, cz, radius, (0.3 * reach).toFloat(), reach.toFloat(), haze, sun, round)
			if (across == null) ShipLods.among(it, Vec3(cx, height + it.seaLevel, cz), modelView, far, projection, reach, haze)
		}
		// (The far clouds, before its depth goes: behind its mountains.)
		Minecraft.getInstance().level?.let { Clouds.far(it, modelView, far, Vec3(across?.x(cx) ?: cx, height + PlanetGravity.of(it)!!.sea, across?.z(cz) ?: cz)) }
		RenderSystem.enableCull()
		// (The real chunks drawn over it, whatever its depth.)
		RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX)
		if (across == null) Minecraft.getInstance().level?.let { CutGround.draw(it, modelView, Vec3(cx, height + PlanetGravity.of(it)!!.sea, cz)) }
	}

	/**
	 * [tile]'s mesh, in voxels: each sample a column a cell wide round its place (from the tile's middle), flat-topped at
	 * its ground's top (or the fluid's over it), and between it and a neighbour standing lower, a wall down to that one's
	 * top; round the tile's edges, walls down a skirt's depth, so a coarser neighbour's never seen through. Each column one
	 * colour (its biome's, or its fluid's: a texel of its texture), lit as a block's faces are: its top full, its walls
	 * less by which way they face.
	 */
	private fun mesh(level: ClientLevel, tile: LodTiles.Tile): Pair<VertexBuffer, ResourceLocation> {
		val s = tile.samples()
		val n = LodTiles.SAMPLES
		val cell = LodTiles.cell(tile.level).toDouble()
		val half = LodTiles.span(tile.level) / 2.0
		val biomes = level.registryAccess().registryOrThrow(Registries.BIOME)
		val looks = tile.palette.map { biomes.get(ResourceLocation.parse(it)) }
		val sea = level.seaLevel
		// (Each its real ground's top over the sea: its top block's top face; a fluid's surface, near its top block's top.)
		val ys = DoubleArray(n * n)
		val colours = IntArray(n * n)
		for (k in 0 until n * n) {
			val ground = s.heights[k].toDouble()
			val fluid = s.fluids[k].toInt()
			val wet = fluid != 0 && s.fluidTops[k] > s.heights[k]
			ys[k] = (if (wet) s.fluidTops[k] + 0.9 else ground + 1.0) - sea
			val biome = looks.getOrNull(s.biomes[k].toInt())
			colours[k] = if (wet) {
				val name = tile.fluids.getOrNull(fluid - 1) ?: ""
				if (name.contains("lava")) 0xD05010 else shade(biome?.waterColor ?: 0x3F76E4, (0.9 - 0.004 * (s.fluidTops[k] - s.heights[k])).coerceIn(0.45, 0.9))
			} else ground(biome, ground + 1.0 - sea)
		}
		val texture = texture(tile, colours, n)
		val builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR)
		val c = cell / 2.0
		fun corner(x: Double, y: Double, z: Double, k: Int, light: Float) {
			builder.addVertex(x.toFloat(), y.toFloat(), z.toFloat())
				.setUv(((k % n) + 0.5f) / n, ((k / n) + 0.5f) / n).setColor(light, light, light, 1f)
		}
		// (Its column's middle, from the tile's middle.)
		fun mx(i: Int) = i * cell + 0.5 - half
		val skirt = cell * 2.0
		for (j in 0 until n) for (i in 0 until n) {
			val k = j * n + i
			val x = mx(i); val z = mx(j); val y = ys[k]
			corner(x - c, y, z - c, k, TOP); corner(x - c, y, z + c, k, TOP); corner(x + c, y, z + c, k, TOP); corner(x + c, y, z - c, k, TOP)
			// (East and south: a wall from the higher column down to the lower; past the tile's edge, a skirt. West and
			// north only at the edge: inside, the neighbour's east and south are these.)
			val east = if (i < n - 1) ys[k + 1] else y - skirt
			val south = if (j < n - 1) ys[k + n] else y - skirt
			if (east != y) {
				val top = max(y, east); val bottom = min(y, east); val by = if (east < y) k else k + 1
				corner(x + c, top, z - c, by, SIDE_X); corner(x + c, top, z + c, by, SIDE_X); corner(x + c, bottom, z + c, by, SIDE_X); corner(x + c, bottom, z - c, by, SIDE_X)
			}
			if (south != y) {
				val top = max(y, south); val bottom = min(y, south); val by = if (south < y) k else k + n
				corner(x - c, top, z + c, by, SIDE_Z); corner(x + c, top, z + c, by, SIDE_Z); corner(x + c, bottom, z + c, by, SIDE_Z); corner(x - c, bottom, z + c, by, SIDE_Z)
			}
			if (i == 0) { corner(x - c, y, z - c, k, SIDE_X); corner(x - c, y, z + c, k, SIDE_X); corner(x - c, y - skirt, z + c, k, SIDE_X); corner(x - c, y - skirt, z - c, k, SIDE_X) }
			if (j == 0) { corner(x - c, y, z - c, k, SIDE_Z); corner(x + c, y, z - c, k, SIDE_Z); corner(x + c, y - skirt, z - c, k, SIDE_Z); corner(x - c, y - skirt, z - c, k, SIDE_Z) }
		}
		val buffer = VertexBuffer(VertexBuffer.Usage.STATIC)
		buffer.bind()
		buffer.upload(builder.buildOrThrow())
		VertexBuffer.unbind()
		return buffer to texture
	}

	/** How a voxel's faces are lit: its top full, its east and west faces less, its north and south less again (as blocks are). */
	private const val TOP = 1.0f
	private const val SIDE_X = 0.8f
	private const val SIDE_Z = 0.65f

	/** A tile's texture: its samples' [colours] ([n] a side), a texel each. */
	private fun texture(tile: LodTiles.Tile, colours: IntArray, n: Int): ResourceLocation {
		val image = NativeImage(n, n, false)
		for (y in 0 until n) for (x in 0 until n) {
			val rgb = colours[y * n + x]
			image.setPixelRGBA(x, y, (0xFF shl 24) or ((rgb and 0xFF) shl 16) or (rgb and 0xFF00) or ((rgb shr 16) and 0xFF))
		}
		val world = tile.dimension.replace(Regex("[^a-z0-9/._-]"), "_")
		val id = CreateAstronautics.id("far/$world/${tile.level}/${tile.tx}_${tile.tz}".replace('-', 'm'))
		Minecraft.getInstance().textureManager.register(id, DynamicTexture(image).also { it.setFilter(false, false) })
		return id
	}

	/** The ground's colour in [biome], [over] blocks over the sea: by what its tags say it is, rock high up, snow higher. */
	private fun ground(biome: Biome?, over: Double): Int {
		if (biome == null) return 0x7A8A5A
		val holder = Minecraft.getInstance().level?.registryAccess()?.registryOrThrow(Registries.BIOME)?.wrapAsHolder(biome)
		fun has(tag: TagKey<Biome>) = holder?.`is`(tag) == true
		val base = when {
			has(Tags.Biomes.IS_SNOWY) || has(Tags.Biomes.IS_ICY) -> 0xEEF2F5
			has(Tags.Biomes.IS_DESERT) || has(BiomeTags.IS_BEACH) -> 0xDCCB91
			has(BiomeTags.IS_BADLANDS) -> 0xB0623A
			has(Tags.Biomes.IS_DENSE_VEGETATION) || has(BiomeTags.IS_JUNGLE) -> shade(mix(biome.getGrassColor(0.0, 0.0), biome.foliageColor, 0.6), 0.75)
			has(BiomeTags.IS_FOREST) || has(BiomeTags.IS_TAIGA) -> shade(mix(biome.getGrassColor(0.0, 0.0), biome.foliageColor, 0.5), 0.8)
			else -> biome.getGrassColor(0.0, 0.0)
		}
		// (Bare rock high up, snow higher.)
		return when {
			over > 260 -> mix(base, 0xF2F4F6, ((over - 260) / 80).coerceIn(0.0, 1.0))
			over > 170 -> mix(base, 0x8A8580, ((over - 170) / 60).coerceIn(0.0, 1.0))
			else -> base
		}
	}

	private fun shade(rgb: Int, by: Double): Int {
		fun ch(s: Int) = (((rgb shr s) and 0xFF) * by).toInt().coerceIn(0, 255) shl s
		return ch(16) or ch(8) or ch(0)
	}

	private fun mix(a: Int, b: Int, t: Double): Int {
		val u = t.coerceIn(0.0, 1.0)
		fun ch(s: Int) = (((a shr s) and 0xFF) * (1 - u) + ((b shr s) and 0xFF) * u).toInt() shl s
		return ch(16) or ch(8) or ch(0)
	}
}
