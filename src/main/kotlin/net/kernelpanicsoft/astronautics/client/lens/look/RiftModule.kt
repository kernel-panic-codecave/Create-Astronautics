package net.kernelpanicsoft.astronautics.client.lens.look

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import qouteall.imm_ptl.core.compat.sable_integration.IPSableBridge
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Rift
import net.kernelpanicsoft.astronautics.physics.galaxy.SeededRandom
import net.kernelpanicsoft.astronautics.spacetime.RiftKind
import net.kernelpanicsoft.astronautics.spacetime.RiftSource
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import org.lwjgl.opengl.GL30
import org.lwjgl.system.MemoryUtil
import java.nio.FloatBuffer
import java.util.concurrent.CompletableFuture
import java.util.stream.IntStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A tear in space (lens_modules/rift.glsl): a solid, branching shape, the other side seen straight on through its faces (what's
 * round its other end: LensCaptures' views), light round it and along its edges, and what passes by it bent in to
 * it, whichever way it goes there: what's behind it is seen in a ring of its own outline (with the lens on).
 *
 * Its record: centre (from the camera), across, up, normal, reach, its view's slot (−1: not seen through), how far into it a ship
 * that's partway in may be ([past]), how the camera is with it ([state]), where
 * each face of its view was seen from, from its middle, how hard it bends light, how bright
 * its tendrils are, which way the camera went in, and each tendril ([Tendril]). Its shape's a solid texture: how far inside it each place round it is, and which way's deeper.
 */
object RiftModule : LensModule<RiftSource>(RiftKind) {
	override val solver = CreateAstronautics.id("rift")

	override val most = 2

	override val prelude = "uniform sampler3D RiftShape;\nconst float RIFT_MARGIN = $MARGIN;\nconst int RIFT_TENDRILS = $TENDRILS;\nconst int RIFT_JOINTS = $JOINTS;\n"

	override val volumes = mapOf("RiftShape" to ::shape)

	/** How far its texture goes, in its reach (past all its light), and how many places a side. */
	private const val MARGIN = 1.35f
	private const val SIDE = 176
	private const val BLOCK = 4

	/** How hard it bends light, in its reach: light [d] off a face is turned some 2.5 times this over [d] in all, so what's straight behind it is seen in a ring. */
	private const val BENDS = 0.018

	private const val TENDRILS = 28
	private const val JOINTS = 13

	/**
	 * A tendril of purple light out of a tear: from [root] in it (by the level's axes, from its middle) out [way], [length] long,
	 * waving to either side ([side], [other]), its waves running out along it, more the farther out; drawn in and let out slowly.
	 */
	private class Tendril(val root: Vector3d, val way: Vector3d, val side: Vector3d, val other: Vector3d, val length: Double, val phase: Double) {
		/** Into [out], [seconds] on: a sphere round it, then its joints. */
		fun pack(seconds: Double, thick: Double, out: LensPacker) {
			val long = length * (0.8 + 0.2 * sin(0.21 * seconds + phase))
			val joints = List(JOINTS) { k ->
				val s = k / (JOINTS - 1.0)
				val swing = 0.15 * long * s
				Vector3d(root).fma(s * long, way)
					.fma(swing * sin(phase + 7.0 * s - 1.1 * seconds), side).fma(swing * cos(1.7 * phase + 5.0 * s - 0.83 * seconds), other)
			}
			val middle = Vector3d(joints.first()).add(joints.last()).mul(0.5)
			out.put(middle).put(joints.maxOf { it.distance(middle) } + 5.0 * thick)
			for (joint in joints) out.put(joint)
		}
	}

	private var tendrils: Pair<Rift, List<Tendril>>? = null

	/** [rift]'s tendrils: out of its trunk and thicker branches, every way. */
	private fun tendrils(rift: Rift): List<Tendril> {
		tendrils?.let { if (it.first === rift) return it.second }
		val random = SeededRandom(rift.normal[0].toRawBits())
		fun world(v: DoubleArray) = Vector3d().fma(v[0], Vector3d(rift.across)).fma(v[1], Vector3d(rift.up)).fma(v[2], Vector3d(rift.normal))
		fun any() = Vector3d(random.gaussian(), random.gaussian(), random.gaussian()).normalize()
		val from = rift.pieces.filter { it.from > 0.02 * rift.reach }
		val made = List(TENDRILS) {
			val piece = from[random.nextInt(from.size)]
			val s = random.nextDouble()
			val a = world(piece.a)
			val b = world(piece.b)
			val along = Vector3d(b).sub(a).normalize()
			val way = any().let { v -> v.fma(-0.8 * v.dot(along), along).normalize() }
			val side = Vector3d(way).cross(any()).normalize()
			Tendril(a.lerp(b, s), way, side, Vector3d(way).cross(side), piece.from + rift.reach * random.range(0.35, 0.8), random.range(0.0, 2.0 * PI))
		}
		tendrils = rift to made
		return made
	}

	private var texture = 0
	private var drawn: Rift? = null

	/** The shape being worked out, off the game's thread (and not among the chunks' work, which may be minutes long): some five million places. */
	private var making: Pair<Rift, CompletableFuture<FloatBuffer>>? = null

	/** Begins on the galaxy's tear once it's known, before it's anywhere near. */
	fun prepare() {
		GalaxyWorld.client?.let { ready(it.wormholes.endRift) }
	}

	/** Whether [rift]'s shape is there to draw; begins on it if not. */
	private fun ready(rift: Rift): Boolean {
		if (drawn === rift) return true
		val made = making?.takeIf { it.first === rift } ?: (rift to CompletableFuture.supplyAsync { volume(rift) }).also { making = it }
		if (!made.second.isDone) return false
		val shape = made.second.join()
		upload(SIDE, shape)
		MemoryUtil.memFree(shape)
		drawn = rift
		making = null
		return true
	}

	/** How far inside [rift] each place round it is (blocks) and how fast it gets deeper each way there, across fastest, then up, then along its normal. */
	private fun volume(rift: Rift): FloatBuffer {
		val depths = FloatArray(SIDE * SIDE * SIDE)
		fun at(k: Int) = ((k + 0.5) / SIDE * 2.0 - 1.0) * MARGIN * rift.reach
		val began = System.nanoTime()
		// (In blocks of places, each by only the pieces that matter there.)
		val half = (BLOCK - 1) / 2.0
		val round = half * 2.0 * MARGIN * rift.reach / SIDE * sqrt(3.0)
		fun middle(b: Int) = ((b * BLOCK + half + 0.5) / SIDE * 2.0 - 1.0) * MARGIN * rift.reach
		IntStream.range(0, SIDE / BLOCK).parallel().forEach { bk ->
			val q = DoubleArray(3)
			for (bj in 0 until SIDE / BLOCK) for (bi in 0 until SIDE / BLOCK) {
				val near = rift.around(middle(bi), middle(bj), middle(bk), round)
				for (k in bk * BLOCK until (bk + 1) * BLOCK) for (j in bj * BLOCK until (bj + 1) * BLOCK) for (i in bi * BLOCK until (bi + 1) * BLOCK)
					depths[(k * SIDE + j) * SIDE + i] = rift.clearance(at(i), at(j), at(k), near, q).toFloat()
			}
		}
		val buffer = MemoryUtil.memAllocFloat(4 * depths.size)
		val apart = (2.0 * MARGIN * rift.reach / SIDE).toFloat()
		IntStream.range(0, SIDE).parallel().forEach { k ->
			for (j in 0 until SIDE) for (i in 0 until SIDE) {
				val n = (k * SIDE + j) * SIDE + i
				fun slope(at: Int, step: Int): Float {
					val less = if (at > 0) step else 0
					val more = if (at < SIDE - 1) step else 0
					return (depths[n + more] - depths[n - less]) / (apart * (more + less) / step)
				}
				buffer.put(4 * n, depths[n]).put(4 * n + 1, slope(i, 1)).put(4 * n + 2, slope(j, SIDE)).put(4 * n + 3, slope(k, SIDE * SIDE))
			}
		}
		CreateAstronautics.LOGGER.info("Rift: its shape worked out in {} ms", (System.nanoTime() - began) / 1_000_000)
		return buffer
	}

	private fun upload(side: Int, buffer: FloatBuffer) {
		if (texture == 0) texture = GL11.glGenTextures()
		GL11.glBindTexture(GL12.GL_TEXTURE_3D, texture)
		for (store in listOf(GL11.GL_UNPACK_ROW_LENGTH, GL11.GL_UNPACK_SKIP_ROWS, GL11.GL_UNPACK_SKIP_PIXELS)) GL11.glPixelStorei(store, 0)
		GL12.glTexImage3D(GL12.GL_TEXTURE_3D, 0, GL30.GL_RGBA16F, side, side, side, 0, GL11.GL_RGBA, GL11.GL_FLOAT, buffer)
		GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR)
		GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR)
		for (wrap in listOf(GL11.GL_TEXTURE_WRAP_S, GL11.GL_TEXTURE_WRAP_T, GL12.GL_TEXTURE_WRAP_R)) GL11.glTexParameteri(GL12.GL_TEXTURE_3D, wrap, GL12.GL_CLAMP_TO_EDGE)
		GL11.glBindTexture(GL12.GL_TEXTURE_3D, 0)
	}

	/** Its shape's texture; one place of nothing before there's any (a sampler's always to have one of its own kind). */
	private fun shape(): Int {
		if (texture == 0) upload(1, BufferUtils.createFloatBuffer(4).put(0, -1e3f))
		return texture
	}

	/** The camera from the tear's middle, as last seen, in which level. */
	private var last: Pair<ClientLevel, DoubleArray>? = null

	/** Since when (ms) it's been far from there; 0: it isn't. */
	private var farSince = 0L

	/** Which way the camera was going as it went in, by the tear's axes, while it's in it; none: it's not, or it didn't come through it. */
	private var way: DoubleArray? = null

	/** Gone across, and still to be moved: [IN], or back [OUT] the way it came; else [HERE]. And since when (ms). */
	private var going = HERE
	private var goingSince = 0L

	/** What its record says of the camera: [HERE], [IN], [WITHIN] (come through, and in it still), [OUT]. */
	private const val HERE = 0
	private const val IN = 1
	private const val WITHIN = 2
	private const val OUT = 3

	/** Whether it's taken to be going across now (tests). */
	val isThrough: Boolean get() = going != HERE

	/** Whether it's come through and is in it still (tests). */
	val isWithin: Boolean get() = way != null

	/** How long (ms) the camera's taken to be through and about to be moved: if it isn't by then, it's not going. */
	private const val WAIT = 1000L

	/** How far (blocks) the camera goes between frames at most: farther, it's been put elsewhere (a tick has the last level's place still as another's begins). */
	private const val JUMP = 32.0

	/**
	 * How the camera, now at [place] by [rift]'s axes, is with it. The server moves what goes across, a tick or two on, and till
	 * then what's seen is as it will be: gone in, the other side ahead and this one behind; come out the way it went in, all of it.
	 */
	private fun state(level: ClientLevel, rift: Rift, place: DoubleArray): Int {
		val near = last?.takeIf { sqrt((0..2).sumOf { i -> (it.second[i] - place[i]) * (it.second[i] - place[i]) }) < JUMP }
		// (Far off all at once: as likely the last level's place still, a frame or two into another. It's so if it stays so.)
		if (last != null && near == null) {
			if (farSince == 0L) farSince = System.currentTimeMillis()
			if (System.currentTimeMillis() - farSince < WAIT) return HERE
		}
		farSince = 0L
		val before = near?.takeIf { it.first === level }?.second
		last = level to place
		val inside = rift.clearance(place) >= 0.0
		if (before == null) {
			going = HERE
			// (Moved before it was ever seen to go in: it went in between.)
			if (way == null && inside && near != null && rift.clearance(near.second) < 0.0) {
				val step = DoubleArray(3) { place[it] - near.second[it] }
				val length = sqrt(step.sumOf { it * it })
				way = DoubleArray(3) { step[it] / length }
			}
		}
		else if (going == HERE) {
			val step = DoubleArray(3) { place[it] - before[it] }
			val into = way
			if (into != null) {
				if (!inside && rift.clearance(before) >= 0.0 && (0..2).sumOf { step[it] * into[it] } < 0.0) go(OUT)
			} else if (rift.entered(before, place) != null) {
				val length = sqrt(step.sumOf { it * it })
				way = DoubleArray(3) { step[it] / length }
				go(IN)
			}
		}
		if (going != HERE && System.currentTimeMillis() - goingSince > WAIT) {
			going = HERE
			way = null
		}
		if (!inside && going != IN) way = null
		return if (going == HERE && way != null) WITHIN else going
	}

	private fun go(how: Int) {
		going = how
		goingSince = System.currentTimeMillis()
	}

	/** How far into [rift], at [centre], a ship that may be partway in could reach along a line of sight (blocks; 0: none's by it). */
	private fun past(level: ClientLevel, rift: Rift, centre: Vec3): Double =
		SubLevelContainer.getContainer(level)?.allSubLevels.orEmpty().maxOfOrNull { ship ->
			if (ship.isRemoved) return@maxOfOrNull 0.0
			val box = IPSableBridge.worldAabb(ship)
			val at = box.center.subtract(centre)
			val size = sqrt(box.xsize * box.xsize + box.ysize * box.ysize + box.zsize * box.zsize)
			if (at.length() < rift.reach + size && rift.clearance(rift.place(at.x, at.y, at.z)) > -size / 2.0) size else 0.0
		} ?: 0.0

	override fun pack(data: RiftSource, context: LensContext, out: LensPacker): Shown? {
		val rift = data.rift
		val at = context.relative(data.center)
		if (at.length() > context.reach + rift.reach) return null
		if (!ready(rift)) return null
		val centre = at.add(context.camera)
		val slot = context.views.indexOfFirst { it.near.rift && it.near.originPos.distanceToSqr(centre) < 1e-4 }
		val place = rift.place(-at.x, -at.y, -at.z)
		out.put(at)
		for (axis in listOf(rift.across, rift.up, rift.normal)) for (v in axis) out.put(v)
		out.put(rift.reach).put(slot).put(past(context.level, rift, centre)).put(state(context.level, rift, place))
		for (k in 0 until 6) out.put(context.views.getOrNull(slot)?.farCapture?.centres?.get(k) ?: Vec3.ZERO)
		out.put(if (Lens.enabled) BENDS * rift.reach else 0.0)
		// (None from in it, and fainter close by its face: going in, there's no telling the one end's from the other's.)
		out.put((-rift.clearance(place) / 8.0).coerceIn(0.0, 1.0))
		out.put(way?.let { Vec3(it[0], it[1], it[2]) } ?: Vec3.ZERO)
		val seconds = (context.level.gameTime + Minecraft.getInstance().timer.getGameTimeDeltaPartialTick(false).toDouble()) / 20.0
		for (tendril in tendrils(rift)) tendril.pack(seconds, 0.016 * rift.reach, out)
		return Shown(at.length())
	}
}
