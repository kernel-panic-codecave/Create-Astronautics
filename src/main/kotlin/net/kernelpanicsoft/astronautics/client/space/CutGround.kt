package net.kernelpanicsoft.astronautics.client.space

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.BufferUploader
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexFormat
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.client.Minecraft
import qouteall.imm_ptl.core.render.context_management.PortalRendering
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.GameRenderer
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ChunkTrackingView
import net.minecraft.world.level.LightLayer
import net.minecraft.world.level.chunk.LevelChunk
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.level.material.FogType
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.ViewportEvent
import org.joml.Matrix4f
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow

/**
 * The ground closed off where the game's own chunks end, as seen from under it: the far terrain past there ([VoxelLod]) is only a
 * surface, with nothing below it, so a cave that went on past the last chunk would look out through the ground at the land and
 * sky beyond. A dark face there, from the bottom of the world up to just under the surface, so what's seen
 * out of a cave's mouth is still seen. Over the far terrain, under the real chunks. And deep in the ground, a fog as dark
 * ([colour], [far]), thick before the last chunk, so where they end isn't seen (the user's).
 */
object CutGround {
	/** The dark's colour, its face's and its fog's. */
	private const val RED = 0.03f
	private const val GREEN = 0.03f
	private const val BLUE = 0.04f
	/** How far down (blocks) under all the ground round about it's wholly dark; how far off that's looked at. */
	private const val DEEP = 12.0
	private const val ROUND = 24
	/** How long the dark takes to come or go, mostly (seconds). */
	private const val SLOW = 0.7
	/** How often (frames) where it is is worked out again; how many blocks along each piece of it goes. */
	private const val EVERY = 20
	private const val PIECE = 4

	/** A piece of it: along from ([x0], [z0]) to ([x1], [z1]), up to [top]. */
	private class Face(val x0: Int, val z0: Int, val x1: Int, val z1: Int, val top: Int)

	private var faces: List<Face> = emptyList()
	private var of: ClientLevel? = null
	private var left = 0

	/** How much of it there was when last drawn (for tests): none, over the ground. */
	@Volatile
	var drawn = 0
		private set

	/** How dark it is where the camera is: 0 in the open, 1 deep in the ground with no sky's light. */
	@Volatile
	var dark = 0.0
		private set
	private var target = 0.0
	private var last = 0L
	private var looked = 0

	/** The fog's colour before the dark's in it, which the far terrain's still hazed by; null, no dark. */
	var open: FloatArray? = null
		private set

	/** The fog's colour, darkened as it is where the camera is. After the sky's own (SurfaceSky). */
	fun colour(event: ViewportEvent.ComputeFogColor) {
		val level = Minecraft.getInstance().level
		if (level == null || !VoxelLod.on || PlanetGravity.of(level) == null) { dark = 0.0; target = 0.0; open = null; return }
		if (!PortalRendering.isRendering()) {
			if (looked-- <= 0) { target = darkAt(level, event.camera.position); looked = 5 }
			val now = System.nanoTime()
			val gone = ((now - last) / 1.0e9).coerceIn(0.0, 10.0)
			last = now
			dark += (target - dark) * (1.0 - exp(-gone / SLOW))
			if (abs(target - dark) < 0.005) dark = target
		}
		open = null
		if (dark == 0.0 || event.camera.fluidInCamera != FogType.NONE) return
		open = floatArrayOf(event.red, event.green, event.blue, 1f)
		val by = dark.toFloat()
		event.red += (RED - event.red) * by
		event.green += (GREEN - event.green) * by
		event.blue += (BLUE - event.blue) * by
	}

	/** How far the real chunks' fog reaches, [open] of it in the open: in the dark, no farther than the last of them. */
	fun far(open: Double): Double {
		if (dark == 0.0) return open
		val end = maxOf(16.0, (Minecraft.getInstance().options.effectiveRenderDistance - 1) * 16.0)
		return if (open <= end) open else open * (end / open).pow(dark)
	}

	/** By the sky's light there, and how far under all the ground round about it is (not in a house, nor by a cliff's face). */
	private fun darkAt(level: ClientLevel, eye: Vec3): Double {
		val at = BlockPos.containing(eye)
		if (level.chunkSource.getChunkNow(at.x shr 4, at.z shr 4) == null) return 0.0
		val sky = level.getBrightness(LightLayer.SKY, at)
		if (sky >= 8) return 0.0
		var least = Double.MAX_VALUE
		for (dx in -ROUND..ROUND step ROUND) for (dz in -ROUND..ROUND step ROUND) {
			val chunk = level.chunkSource.getChunkNow((at.x + dx) shr 4, (at.z + dz) shr 4) ?: continue
			least = minOf(least, ground(level, chunk, at.x + dx, at.z + dz) - eye.y)
		}
		return (least / DEEP).coerceIn(0.0, 1.0) * (1.0 - sky / 8.0)
	}

	fun draw(level: ClientLevel, modelView: Matrix4f, eye: Vec3) {
		drawn = 0
		val x = floor(eye.x).toInt(); val z = floor(eye.z).toInt()
		val here = level.chunkSource.getChunkNow(x shr 4, z shr 4)
		if (here == null || eye.y > ground(level, here, x, z)) { left = 0; return }
		if (level !== of || left-- <= 0) { faces = around(level, x shr 4, z shr 4); of = level; left = EVERY }
		if (faces.isEmpty()) return
		val stack = RenderSystem.getModelViewStack()
		stack.pushMatrix()
		stack.set(modelView)
		RenderSystem.applyModelViewMatrix()
		RenderSystem.setShader(GameRenderer::getPositionColorShader)
		RenderSystem.enableDepthTest()
		RenderSystem.depthMask(true)
		RenderSystem.disableBlend()
		RenderSystem.disableCull()
		val builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR)
		val low = (level.minBuildHeight - eye.y).toFloat()
		fun corner(x: Int, y: Float, z: Int) {
			builder.addVertex((x - eye.x).toFloat(), y, (z - eye.z).toFloat()).setColor(RED, GREEN, BLUE, 1f)
		}
		for (f in faces) {
			val high = (f.top - eye.y).toFloat()
			corner(f.x0, low, f.z0); corner(f.x1, low, f.z1); corner(f.x1, high, f.z1); corner(f.x0, high, f.z0)
		}
		BufferUploader.drawWithShader(builder.buildOrThrow())
		RenderSystem.enableCull()
		stack.popMatrix()
		RenderSystem.applyModelViewMatrix()
		drawn = faces.size
	}

	/** Its faces round chunk ([cx], [cz]): between each chunk the game can draw and any beside it that it can't. */
	private fun around(level: ClientLevel, cx: Int, cz: Int): List<Face> {
		val far = Minecraft.getInstance().options.effectiveRenderDistance
		val r = far + 1; val n = 2 * r + 1
		val here = BooleanArray((n + 2) * (n + 2)) { level.chunkSource.hasChunk(cx - r - 1 + it % (n + 2), cz - r - 1 + it / (n + 2)) }
		// (A chunk's drawn once all those round it have come.)
		val shown = BooleanArray(n * n) {
			val i = it % n; val j = it / n
			ChunkTrackingView.isInViewDistance(cx, cz, far, cx - r + i, cz - r + j) && (0..2).all { b -> (0..2).all { a -> here[(j + b) * (n + 2) + i + a] } }
		}
		val shape = PlanetGravity.of(level)?.shape?.takeIf { PlanetSurfaces.wraps(level) }
		val out = ArrayList<Face>()
		for (j in 0 until n) for (i in 0 until n) {
			if (!shown[j * n + i]) continue
			val x = cx - r + i; val z = cz - r + j
			val chunk = level.chunkSource.getChunkNow(x, z) ?: continue
			for ((dx, dz) in SIDES) {
				val a = i + dx; val b = j + dz
				if (a in 0 until n && b in 0 until n && shown[b * n + a]) continue
				// (Past the map's edge the land goes on, seen through its portals.)
				if (shape != null && !shape.touches((x + dx) * 16L, (z + dz) * 16L, 16L)) continue
				for (p in 0 until 16 step PIECE) {
					// (The lowest of the ground along it: never up out of it.)
					val top = (p until p + PIECE).minOf { k -> ground(level, chunk, x * 16 + if (dx == 0) k else if (dx > 0) 15 else 0, z * 16 + if (dz == 0) k else if (dz > 0) 15 else 0) }
					val ex = x * 16 + if (dx > 0) 16 else 0; val ez = z * 16 + if (dz > 0) 16 else 0
					out += if (dx == 0) Face(ex + p, ez, ex + p + PIECE, ez, top) else Face(ex, ez + p, ex, ez + p + PIECE, top)
				}
			}
		}
		return out
	}

	private val SIDES = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)

	/** The top of the ground of [chunk] at block ([x], [z]): down from its surface through water, leaves and the like. */
	private fun ground(level: ClientLevel, chunk: LevelChunk, x: Int, z: Int): Int {
		val at = BlockPos.MutableBlockPos(x, chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z), z)
		while (at.y > level.minBuildHeight && !chunk.getBlockState(at).isSolidRender(level, at)) at.move(0, -1, 0)
		return at.y
	}
}
