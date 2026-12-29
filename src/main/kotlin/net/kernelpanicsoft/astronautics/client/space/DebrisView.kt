package net.kernelpanicsoft.astronautics.client.space

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.BufferBuilder
import com.mojang.blaze3d.vertex.ByteBufferBuilder
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.VertexBuffer
import com.mojang.blaze3d.vertex.VertexFormat
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.sublevel.ClientSubLevel
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.pack.PackSun
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.DebrisField
import net.kernelpanicsoft.astronautics.space.Debris
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.NaturalWormholes
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.ShaderInstance
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.core.Direction
import net.minecraft.resources.ResourceKey
import net.minecraft.world.inventory.InventoryMenu
import net.minecraft.world.level.Level
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent
import net.neoforged.neoforge.client.event.RegisterShadersEvent
import net.neoforged.neoforge.client.event.RenderLevelStageEvent
import net.neoforged.neoforge.common.NeoForge
import org.joml.Matrix4f
import org.joml.Quaterniond
import org.joml.Quaternionf
import org.joml.Vector3f
import org.lwjgl.opengl.GL11
import qouteall.imm_ptl.core.render.context_management.PortalRendering
import java.util.UUID
import java.util.concurrent.CompletableFuture

/**
 * Rocks round wormholes' mouths (space.Debris) that aren't ships now, drawn where their rails have them: one mesh for a whole ring,
 * its blocks' faces in their own textures, turned with the ring, all but those that are ships here or gone. Lit as ships are: by
 * their star, each face as it's turned to it (SpaceLight; in the End, as blocks are there), or by a shader pack, as things are.
 *
 * In a frame a mouth's seen from (through the wormhole) there are no ships, so there they're all drawn. Past the far plane
 * they're drawn first, behind all else.
 */
object DebrisView {
	/** What they're drawn with (debris.fsh), once loaded. */
	private var SHADER: ShaderInstance? = null

	/** How long a rock's still drawn at the most once its ship's here (ticks), if that's never all ready to be. */
	private const val OVERLAP = 100

	/** A ring's faces: which of [quads] each rock's are (its first, and one past its last). */
	private class Mesh(val field: DebrisField, val packed: Boolean, val starts: IntArray, val buffer: VertexBuffer)

	private class Making(val field: DebrisField, val packed: Boolean, val made: CompletableFuture<Pair<IntArray, List<Quad>>>)

	/** A block's face: its corners, their shades, its way (all along the ring's axes), and what's on it. */
	private class Quad(val corners: FloatArray, val shades: FloatArray, val normal: Vector3f, val material: Int)

	private val meshes = HashMap<LocalFrames.Mouth, Mesh>()
	private val making = HashMap<LocalFrames.Mouth, Making>()

	/** Since when each rock's ship's been here (the level's time), and those that are drawn themselves by now. */
	private val here = HashMap<UUID, Long>()
	private val ready = HashSet<UUID>()

	/** How many rocks were last drawn in each level (for tests; the far side of a wormhole's drawn too, in another). */
	private val drawn = HashMap<ResourceKey<Level>, Int>()

	/** How many rings' meshes have been made (for tests: each once). */
	var made = 0
		private set

	fun drawn(level: Level): Int = drawn[level.dimension()] ?: 0

	fun init() {
		NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent::class.java, ::render)
		NeoForge.EVENT_BUS.addListener<ClientPlayerNetworkEvent.LoggingOut> { forget() }
	}

	fun registerShaders(event: RegisterShadersEvent) {
		event.registerShader(ShaderInstance(event.resourceProvider, CreateAstronautics.id("debris"), DefaultVertexFormat.NEW_ENTITY)) { SHADER = it }
	}

	private fun forget() {
		for (mesh in meshes.values) mesh.buffer.close()
		meshes.clear()
		making.clear()
		here.clear()
		ready.clear()
		made = 0
		drawn.clear()
	}

	private fun render(event: RenderLevelStageEvent) {
		val far = event.stage == RenderLevelStageEvent.Stage.AFTER_SKY
		if (!far && event.stage != RenderLevelStageEvent.Stage.AFTER_SOLID_BLOCKS) return
		val mc = Minecraft.getInstance()
		val level = mc.level ?: return
		if (Debris.client.isEmpty()) return
		val seen = Debris.client[level.dimension().location().toString()] ?: return
		val galaxy = GalaxyWorld.client ?: return
		val field = Debris.of(galaxy, seen.mouth) ?: return
		// (From the ring's middle.)
		val camera = event.camera.position.subtract(NaturalWormholes.middle(galaxy, level.dimension()))
		// (All of it within the far plane: nothing to draw behind.)
		val clip = mc.gameRenderer.depthFar
		if (far && (camera.length() + field.outer < clip || SurfaceSky.packed() || PortalRendering.isRendering())) return
		val mesh = mesh(seen.mouth, field) ?: return
		val hidden = hidden(level, seen)
		val ticks = level.gameTime + event.partialTick.getGameTimeDeltaPartialTick(false).toDouble()
		val turned = Debris.turned(field, ticks)
		val view = Matrix4f(event.modelViewMatrix).translate(-camera.x.toFloat(), -camera.y.toFloat(), -camera.z.toFloat())
			.rotate(Quaternionf(turned.x.toFloat(), turned.y.toFloat(), turned.z.toFloat(), turned.w.toFloat()))
		val projection = if (far) further(event.projectionMatrix, (camera.length() + field.outer * 1.1).toFloat()) else event.projectionMatrix
		drawn[level.dimension()] = draw(mesh, hidden, view, projection, turned)
		if (far) RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX)
	}

	/** [projection] with its far plane at [f], its near one a little out. */
	private fun further(projection: Matrix4f, f: Float): Matrix4f = Matrix4f(projection).also {
		val near = 4f
		it.m22(-(f + near) / (f - near))
		it.m32(-2f * f * near / (f - near))
	}

	/** The rocks not to draw in [level]: those gone, and those whose ships are here and ready to be drawn: one or the other, never neither, nor both. */
	private fun hidden(level: ClientLevel, seen: Debris.Seen): Set<Int> {
		val hidden = HashSet(seen.away)
		val container = SubLevelContainer.getContainer(level) ?: return hidden
		for ((index, name) in seen.live) {
			val id = UUID.fromString(name)
			val ship = container.getSubLevel(id) as? ClientSubLevel
			if (ship == null) { here.remove(id); ready.remove(id); continue }
			if (id !in ready && (compiled(ship) || level.gameTime - here.getOrPut(id) { level.gameTime } >= OVERLAP)) ready += id
			if (id in ready) hidden += index
		}
		return hidden
	}

	/** Whether all of [ship]'s blocks have been made ready to draw. */
	private fun compiled(ship: ClientSubLevel): Boolean {
		if (!ship.isFinalized) return false
		val bounds = ship.plot.boundingBox ?: return false
		val data = ship.renderData ?: return false
		for (x in (bounds.minX() shr 4)..(bounds.maxX() shr 4)) for (y in (bounds.minY() shr 4)..(bounds.maxY() shr 4)) for (z in (bounds.minZ() shr 4)..(bounds.maxZ() shr 4))
			if (!data.isSectionCompiled(x, y, z)) return false
		return true
	}

	private fun draw(mesh: Mesh, hidden: Set<Int>, view: Matrix4f, projection: Matrix4f, turned: Quaterniond): Int {
		val type = RenderType.entitySolid(InventoryMenu.BLOCK_ATLAS)
		type.setupRenderState()
		var count = 0
		val shader = if (mesh.packed) RenderSystem.getShader() else SHADER
		if (shader != null) {
			if (!mesh.packed) {
				// (Where the star is along the ring's own axes, as its faces are.)
				val star = SpaceLight.star()
				val way = PackSun.way()?.let { Quaternionf(turned.x.toFloat(), turned.y.toFloat(), turned.z.toFloat(), turned.w.toFloat()).conjugate().transform(Vector3f(it)) }
				shader.safeGetUniform("StarWay").set(way ?: Vector3f())
				shader.safeGetUniform("StarLight").set(star ?: Vector3f())
				shader.safeGetUniform("Faint").set(SpaceLight.FAINT)
				// (In the End, no star's: as blocks on a ship are there.)
				shader.safeGetUniform("Turned").set(turned.x.toFloat(), turned.y.toFloat(), turned.z.toFloat(), turned.w.toFloat())
				shader.safeGetUniform("Plain").set(if (star == null) 1f else 0f)
			}
			mesh.buffer.bind()
			shader.setDefaultUniforms(VertexFormat.Mode.QUADS, view, projection, Minecraft.getInstance().window)
			shader.apply()
			val indices = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS).type()
			var first = 0
			// (In runs, broken where one's hidden.)
			fun run(until: Int) {
				val from = mesh.starts[first]
				val quads = mesh.starts[until] - from
				if (quads > 0) GL11.glDrawElements(GL11.GL_TRIANGLES, quads * 6, indices.asGLType, from * 6L * indices.bytes)
				count += until - first
			}
			for (index in 0 until mesh.starts.size - 1) if (index in hidden) { run(index); first = index + 1 }
			run(mesh.starts.size - 1)
			shader.clear()
			VertexBuffer.unbind()
		}
		type.clearRenderState()
		return count
	}

	/** [mouth]'s ring's mesh, or null while it's being made. */
	private fun mesh(mouth: LocalFrames.Mouth, field: DebrisField): Mesh? {
		val packed = SurfaceSky.packed()
		meshes[mouth]?.let { if (it.field === field && it.packed == packed) return it }
		val making = making[mouth]?.takeIf { it.field === field && it.packed == packed }
			?: Making(field, packed, CompletableFuture.supplyAsync({ quads(field) }, Util.backgroundExecutor())).also { this.making[mouth] = it }
		if (!making.made.isDone) return null
		this.making.remove(mouth)
		val (starts, quads) = making.made.join()
		made++
		meshes.remove(mouth)?.buffer?.close()
		if (meshes.size >= KEPT) { for (each in meshes.values) each.buffer.close(); meshes.clear() }
		return Mesh(field, packed, starts, upload(mouth, field, quads)).also { meshes[mouth] = it }
	}

	private const val KEPT = 4

	private fun upload(mouth: LocalFrames.Mouth, field: DebrisField, quads: List<Quad>): VertexBuffer {
		val sprites = Array<TextureAtlasSprite?>(DebrisField.ORE + 1) {
			if (it == DebrisField.NONE) null else Minecraft.getInstance().blockRenderer.blockModelShaper.getParticleIcon(Debris.block(it, mouth, field))
		}
		val buffer = VertexBuffer(VertexBuffer.Usage.STATIC)
		ByteBufferBuilder(quads.size * 4 * DefaultVertexFormat.NEW_ENTITY.vertexSize + 1024).use { bytes ->
			val builder = BufferBuilder(bytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY)
			for (quad in quads) {
				val sprite = sprites[quad.material]!!
				for (c in 0..3) {
					val shade = quad.shades[c]
					builder.addVertex(quad.corners[c * 3], quad.corners[c * 3 + 1], quad.corners[c * 3 + 2])
						.setColor(shade, shade, shade, 1f)
						.setUv(sprite.getU(if (c == 0 || c == 3) 0f else 1f), sprite.getV(if (c < 2) 1f else 0f))
						.setOverlay(OverlayTexture.NO_OVERLAY)
						.setLight(FULL_SKY)
						.setNormal(quad.normal.x, quad.normal.y, quad.normal.z)
				}
			}
			buffer.bind()
			buffer.upload(builder.buildOrThrow())
			VertexBuffer.unbind()
		}
		return buffer
	}

	/** Skylight, all of it, and no lamps', as packed in a vertex: what a pack lights by its Sun. */
	private const val FULL_SKY = 15 shl 20

	/** Every face of [field]'s rocks that isn't against another block, rock by rock, and where each rock's begin. */
	private fun quads(field: DebrisField): Pair<IntArray, List<Quad>> {
		val quads = ArrayList<Quad>()
		val starts = IntArray(field.rocks.size + 1)
		for (rock in field.rocks) {
			starts[rock.index] = quads.size
			val wide = 2 * rock.reach + 5
			val half = rock.reach + 2
			val there = ByteArray(wide * wide * wide)
			val blocks = ArrayList<IntArray>()
			fun index(x: Int, y: Int, z: Int) = ((x + half) * wide + y + half) * wide + z + half
			rock.blocks { x, y, z, material -> there[index(x, y, z)] = material.toByte(); blocks += intArrayOf(x, y, z, material) }
			fun solid(x: Int, y: Int, z: Int) = there[index(x, y, z)] != 0.toByte()
			val turn = Quaternionf(rock.turn[0].toFloat(), rock.turn[1].toFloat(), rock.turn[2].toFloat(), rock.turn[3].toFloat())
			val corner = Vector3f()
			for ((x, y, z, material) in blocks) for (side in Direction.entries) {
				val n = side.normal
				if (solid(x + n.x, y + n.y, z + n.z)) continue
				// (Two ways along the face, their cross product out of it, so its corners go round anticlockwise from outside.)
				val u = when (side.axis) { Direction.Axis.Y -> intArrayOf(1, 0, 0); else -> intArrayOf(n.z, 0, -n.x) }
				val v = when (side.axis) { Direction.Axis.Y -> intArrayOf(0, 0, -n.y); else -> intArrayOf(0, 1, 0) }
				val corners = FloatArray(12)
				val shades = FloatArray(4)
				for (c in 0..3) {
					val a = if (c == 0 || c == 3) -1 else 1
					val b = if (c < 2) -1 else 1
					turn.transform(corner.set(x + 0.5f * (n.x + a * u[0] + b * v[0]), y + 0.5f * (n.y + a * u[1] + b * v[1]), z + 0.5f * (n.z + a * u[2] + b * v[2])))
					corners[c * 3] = rock.at[0].toFloat() + corner.x
					corners[c * 3 + 1] = rock.at[1].toFloat() + corner.y
					corners[c * 3 + 2] = rock.at[2].toFloat() + corner.z
					// (Darker in corners, as the game's smooth lighting has blocks.)
					fun dark(i: Int, j: Int) = if (solid(x + n.x + i * a * u[0] + j * b * v[0], y + n.y + i * a * u[1] + j * b * v[1], z + n.z + i * a * u[2] + j * b * v[2])) 0.2f else 1f
					shades[c] = (1f + dark(1, 0) + dark(0, 1) + dark(1, 1)) / 4f
				}
				quads += Quad(corners, shades, turn.transform(Vector3f(n.x.toFloat(), n.y.toFloat(), n.z.toFloat())), material)
			}
		}
		starts[field.rocks.size] = quads.size
		return starts to quads
	}
}
