package net.kernelpanicsoft.astronautics.client.space

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexBuffer
import com.mojang.blaze3d.vertex.VertexFormat
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.space.LodTiles
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.GameRenderer
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceLocation
import net.minecraft.tags.BiomeTags
import net.minecraft.world.level.biome.Biome
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent
import net.neoforged.neoforge.client.event.RenderLevelStageEvent
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.common.Tags
import org.joml.Matrix4f
import org.lwjgl.opengl.GL11
import java.util.concurrent.ConcurrentLinkedQueue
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

	private data class Key(val dimension: String, val level: Int, val tx: Long, val tz: Long)

	private class Drawn(val buffer: VertexBuffer, val texture: ResourceLocation, var used: Long) {
		fun close() {
			buffer.close()
			Minecraft.getInstance().textureManager.release(texture)
		}
	}

	/** The shader it's drawn with (far_terrain: laid on the sphere, hazed), once loaded. */
	var SHADER: net.minecraft.client.renderer.ShaderInstance? = null

	/** Loads [SHADER] with the game's others. */
	fun registerShaders(event: net.neoforged.neoforge.client.event.RegisterShadersEvent) {
		event.registerShader(net.minecraft.client.renderer.ShaderInstance(event.resourceProvider,
			net.kernelpanicsoft.astronautics.CreateAstronautics.id("far_terrain"), DefaultVertexFormat.POSITION_TEX_COLOR)) { SHADER = it }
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

	fun init() {
		LodTiles.received = { arrived += it }
		NeoForge.EVENT_BUS.addListener(::render)
		NeoForge.EVENT_BUS.addListener<ClientPlayerNetworkEvent.LoggingOut> { forget() }
	}

	/** Every tile let go (a world left). */
	fun forget() {
		RenderSystem.recordRenderCall {
			drawn.values.forEach { it.close() }
			drawn.clear()
			asked.clear()
			arrived.clear()
		}
	}

	private fun render(event: RenderLevelStageEvent) {
		if (event.stage != RenderLevelStageEvent.Stage.AFTER_SKY) return
		// (Not in a portal's view: only the camera's own.)
		if (qouteall.imm_ptl.core.render.context_management.PortalRendering.isRendering()) return
		val mc = Minecraft.getInstance()
		val level = mc.level ?: return
		val planet = PlanetGravity.of(level) ?: return
		frame++
		take(level)
		val camera = event.camera.position
		val radius = planet.radius
		val height = max(camera.y - planet.sea, 1.0)
		// (As far as the ground can be seen: the horizon at your height, and mountains past it.)
		val reach = min(sqrt(2.0 * radius * (height + 200.0)) + sqrt(2.0 * radius * PEAKS), 0.5 * radius)
		// (Low down, the real chunks round you: the tiles wholly among them left out.)
		val hole = if (PlanetGravity.isHigh(level, camera.y)) 0.0 else max(0.0, (mc.options.renderDistance().get() - 2) * 16.0)
		val name = level.dimension().location().toString()
		val wanted = ArrayList<Key>()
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
			while (at != null && at !in drawn) at = if (at.level >= LodTiles.TOP) null else Key(name, at.level + 1, Math.floorDiv(at.tx, 2), Math.floorDiv(at.tz, 2))
			at?.let { shown += it }
		}
		shownLast = shown.size
		wantedLast = wanted.size
		wantedHere = wanted.count { it in drawn }
		if (shown.isEmpty()) return
		draw(shown, event.modelViewMatrix, event.projectionMatrix, camera.x, camera.y - planet.sea, camera.z, radius, reach, hole)
		trim()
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
	 * chunks [hole] round the camera; hazed toward the sky's colour out to the horizon.
	 */
	private fun draw(shown: Collection<Key>, modelView: Matrix4f, projection: Matrix4f, cx: Double, height: Double, cz: Double, radius: Double,
			reach: Double, hole: Double) {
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
		val fog = RenderSystem.getShaderFogColor()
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
		RenderSystem.enableCull()
		// (The real chunks drawn over it, whatever its depth.)
		RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX)
	}

	/**
	 * [tile]'s mesh: a quad a cell, each corner its ground (or the fluid over it) round the tile's middle, bowed by the
	 * planet's curve there, shaded by its slope; and a skirt down round its edges, so a coarser neighbour's never seen
	 * through. Coloured by its texture: each sample's colour by its biome (or the fluid on it) a texel, scaled up with its
	 * edges smoothed as the globes' maps are (EdgeScaler), its own edge samples repeated round it first so nothing's
	 * smoothed toward the far side.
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
		val scale = EdgeScaler.SCALE
		val side = (n * scale).toFloat()
		val builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR)
		fun light(i: Int, j: Int): Double {
			val e = ys[j * n + min(i + 1, n - 1)]; val w = ys[j * n + max(i - 1, 0)]
			val so = ys[min(j + 1, n - 1) * n + i]; val no = ys[max(j - 1, 0) * n + i]
			val gx = (e - w) / (2 * cell); val gz = (so - no) / (2 * cell)
			// (Its slope's way up against a light from over the south-west, half of it ambient.)
			val l = sqrt(gx * gx + 1 + gz * gz)
			return 0.55 + 0.45 * ((-gx * 0.3 + 1.0 + -gz * 0.2) / (l * sqrt(1.13))).coerceIn(0.0, 1.0)
		}
		fun vertex(i: Int, j: Int, drop: Double = 0.0) {
			// (Its column's middle, from the tile's middle.)
			val x = i * cell + 0.5 - half
			val z = j * cell + 0.5 - half
			val k = j * n + i
			val y = ys[k] - drop
			val l = (light(i, j) * (if (drop > 0.0) 0.6 else 1.0)).toFloat()
			// (Its texel's middle.)
			builder.addVertex(x.toFloat(), y.toFloat(), z.toFloat())
				.setUv((i * scale + scale / 2f) / side, (j * scale + scale / 2f) / side).setColor(l, l, l, 1f)
		}
		for (j in 0 until n - 1) for (i in 0 until n - 1) {
			vertex(i, j); vertex(i, j + 1); vertex(i + 1, j + 1); vertex(i + 1, j)
		}
		// (Skirts: each edge's samples, and as far again down as a cell, a quad between each pair.)
		val skirt = cell * 2.0
		for (t in 0 until n - 1) {
			vertex(t, 0); vertex(t + 1, 0); vertex(t + 1, 0, skirt); vertex(t, 0, skirt)
			vertex(t, n - 1); vertex(t, n - 1, skirt); vertex(t + 1, n - 1, skirt); vertex(t + 1, n - 1)
			vertex(0, t); vertex(0, t, skirt); vertex(0, t + 1, skirt); vertex(0, t + 1)
			vertex(n - 1, t); vertex(n - 1, t + 1); vertex(n - 1, t + 1, skirt); vertex(n - 1, t, skirt)
		}
		val buffer = VertexBuffer(VertexBuffer.Usage.STATIC)
		buffer.bind()
		buffer.upload(builder.buildOrThrow())
		VertexBuffer.unbind()
		return buffer to texture
	}

	/** A tile's texture: its samples' [colours] ([n] a side) scaled up by EdgeScaler, padded a sample round by its edges' own. */
	private fun texture(tile: LodTiles.Tile, colours: IntArray, n: Int): ResourceLocation {
		val p = n + 2
		val padded = IntArray(p * p) { k -> colours[(k / p - 1).coerceIn(0, n - 1) * n + (k % p - 1).coerceIn(0, n - 1)] }
		val big = EdgeScaler.scale(padded, p, p)
		val scale = EdgeScaler.SCALE
		val bw = p * scale
		val side = n * scale
		val image = NativeImage(side, side, false)
		for (y in 0 until side) for (x in 0 until side) {
			val rgb = big[(y + scale) * bw + x + scale]
			image.setPixelRGBA(x, y, (0xFF shl 24) or ((rgb and 0xFF) shl 16) or (rgb and 0xFF00) or ((rgb shr 16) and 0xFF))
		}
		val world = tile.dimension.replace(Regex("[^a-z0-9/._-]"), "_")
		val id = net.kernelpanicsoft.astronautics.CreateAstronautics.id("far/$world/${tile.level}/${tile.tx}_${tile.tz}".replace('-', 'm'))
		Minecraft.getInstance().textureManager.register(id, DynamicTexture(image).also { it.setFilter(false, false) })
		return id
	}

	/** The ground's colour in [biome], [over] blocks over the sea: by what its tags say it is, rock high up, snow higher. */
	private fun ground(biome: Biome?, over: Double): Int {
		if (biome == null) return 0x7A8A5A
		val holder = Minecraft.getInstance().level?.registryAccess()?.registryOrThrow(Registries.BIOME)?.wrapAsHolder(biome)
		fun has(tag: net.minecraft.tags.TagKey<Biome>) = holder?.`is`(tag) == true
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
