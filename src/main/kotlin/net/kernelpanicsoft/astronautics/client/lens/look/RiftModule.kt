package net.kernelpanicsoft.astronautics.client.lens.look

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import qouteall.imm_ptl.core.compat.sable_integration.IPSableBridge
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Rift
import net.kernelpanicsoft.astronautics.physics.galaxy.SeededRandom
import net.kernelpanicsoft.astronautics.physics.wormhole.RiftThroat
import net.kernelpanicsoft.astronautics.space.Passage
import net.kernelpanicsoft.astronautics.space.RiftPassage
import net.kernelpanicsoft.astronautics.spacetime.RiftKind
import net.kernelpanicsoft.astronautics.spacetime.RiftSource
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.world.level.Level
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
 * A tear in space (lens_modules/rift.glsl): a solid, branching shape, what's seen in at its faces what light through its jagged throat
 * (physics-core RiftThroat) comes to, at its other end or this one (what's round both: LensCaptures' views), light round it and along its edges, and what passes by it bent in to
 * it, whichever way it goes there: what's behind it is seen in a ring of its own outline (with the lens on). From in the throat it's all there is
 * ([inside]).
 *
 * Its record: centre (from the camera), across, up, normal, reach, its view's slot (−1: not seen through), how far into it a ship
 * that's partway in may be ([past]), which end of its throat it is, how hard it bends light, how bright
 * its tendrils are, and each tendril ([Tendril]). Its shape's a solid texture: how far inside it each place round it is, and which way's deeper;
 * its throat's another, and what its knots make of it along it.
 */
object RiftModule : LensModule<RiftSource>(RiftKind) {
	override val solver = CreateAstronautics.id("rift")

	override val most = 2

	override val prelude = "uniform sampler3D RiftShape;\nuniform sampler3D RiftSoft;\nuniform sampler2D RiftKnots;\nconst int RIFT_ALONG = $ALONG;\nconst float RIFT_MARGIN = $MARGIN;\nconst int RIFT_TENDRILS = $TENDRILS;\nconst int RIFT_JOINTS = $JOINTS;\n"

	override val volumes = mapOf("RiftShape" to { shape.id() }, "RiftSoft" to { soft.id() })

	override val textures = mapOf("RiftKnots" to ::laid)

	/** Its throat's length and reach, then the camera in it ([inside]): where, square to the sheet, where the level's axes lead; from how far off what's drawn isn't what's by it; the tear's axes; the captures round its ends. */
	override val globals = 34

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

	/** A solid texture of four floats a place; one place of nothing before there's any (a sampler's always to have one of its own kind). */
	private class Solid {
		private var id = 0

		fun id(): Int {
			if (id == 0) upload(1, BufferUtils.createFloatBuffer(4).put(0, -1e3f))
			return id
		}

		fun upload(side: Int, buffer: FloatBuffer) {
			if (id == 0) id = GL11.glGenTextures()
			GL11.glBindTexture(GL12.GL_TEXTURE_3D, id)
			for (store in listOf(GL11.GL_UNPACK_ROW_LENGTH, GL11.GL_UNPACK_SKIP_ROWS, GL11.GL_UNPACK_SKIP_PIXELS)) GL11.glPixelStorei(store, 0)
			GL12.glTexImage3D(GL12.GL_TEXTURE_3D, 0, GL30.GL_RGBA16F, side, side, side, 0, GL11.GL_RGBA, GL11.GL_FLOAT, buffer)
			GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR)
			GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR)
			for (wrap in listOf(GL11.GL_TEXTURE_WRAP_S, GL11.GL_TEXTURE_WRAP_T, GL12.GL_TEXTURE_WRAP_R)) GL11.glTexParameteri(GL12.GL_TEXTURE_3D, wrap, GL12.GL_CLAMP_TO_EDGE)
			GL11.glBindTexture(GL12.GL_TEXTURE_3D, 0)
		}
	}

	private val shape = Solid()
	private val soft = Solid()
	private var drawn: Rift? = null

	/** Places along the throat its knots are worked out at. */
	private const val ALONG = 512
	private var knots = 0

	/** What [throat]'s knots make of it, all along it: how deep in A's shape and in B's, how much narrower, how far aside, and how fast each changes. */
	private fun lay(throat: RiftThroat) {
		val out = BufferUtils.createFloatBuffer(3 * 4 * ALONG)
		for (i in 0 until ALONG) {
			val w = throat.length * i / (ALONG - 1.0)
			val k = throat.knots.indexOfFirst { it.w >= w }.coerceIn(1, throat.knots.size - 1)
			val a = throat.knots[k - 1]
			val b = throat.knots[k]
			fun put(row: Int, vararg each: Pair<Double, Boolean>) = each.forEachIndexed { c, (v, _) -> out.put(4 * (row * ALONG + i) + c, v.toFloat()) }
			fun at(p: Double, q: Double) = (p + (q - p) * (w - a.w) / (b.w - a.w)) to true
			fun by(p: Double, q: Double) = (q - p) / (b.w - a.w) to false
			put(0, at(a.a, b.a), at(a.b, b.b), at(a.bulge, b.bulge), at(a.aside[0], b.aside[0]))
			put(1, at(a.aside[1], b.aside[1]), at(a.aside[2], b.aside[2]), by(a.a, b.a), by(a.b, b.b))
			put(2, by(a.bulge, b.bulge), by(a.aside[0], b.aside[0]), by(a.aside[1], b.aside[1]), by(a.aside[2], b.aside[2]))
		}
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, laid())
		for (store in listOf(GL11.GL_UNPACK_ROW_LENGTH, GL11.GL_UNPACK_SKIP_ROWS, GL11.GL_UNPACK_SKIP_PIXELS)) GL11.glPixelStorei(store, 0)
		GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA32F, ALONG, 3, 0, GL11.GL_RGBA, GL11.GL_FLOAT, out)
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
	}

	private fun laid(): Int {
		if (knots == 0) {
			knots = GL11.glGenTextures()
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, knots)
			GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA32F, 1, 1, 0, GL11.GL_RGBA, GL11.GL_FLOAT, BufferUtils.createFloatBuffer(4))
			for (filter in listOf(GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_TEXTURE_MAG_FILTER)) GL11.glTexParameteri(GL11.GL_TEXTURE_2D, filter, GL11.GL_LINEAR)
			for (wrap in listOf(GL11.GL_TEXTURE_WRAP_S, GL11.GL_TEXTURE_WRAP_T)) GL11.glTexParameteri(GL11.GL_TEXTURE_2D, wrap, GL12.GL_CLAMP_TO_EDGE)
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
		}
		return knots
	}

	/** The shape being worked out, off the game's thread (and not among the chunks' work, which may be minutes long): some five million places; and its throat's. */
	private var making: Pair<Rift, CompletableFuture<Pair<FloatBuffer, FloatBuffer>>>? = null

	/** Begins on the galaxy's tear once it's known, before it's anywhere near. */
	fun prepare() {
		GalaxyWorld.client?.let { ready(it.wormholes.endThroat) }
	}

	/** Whether [throat]'s tear's shape, and its own, are there to draw; begins on them if not. */
	private fun ready(throat: RiftThroat): Boolean {
		val rift = throat.rift
		if (drawn === rift) return true
		val made = making?.takeIf { it.first === rift }
			?: (rift to CompletableFuture.supplyAsync { volume(rift) to MemoryUtil.memAllocFloat(throat.soft.size).put(0, throat.soft) }).also { making = it }
		if (!made.second.isDone) return false
		val (sharp, blurred) = made.second.join()
		shape.upload(SIDE, sharp)
		soft.upload(RiftThroat.SIDE, blurred)
		lay(throat)
		MemoryUtil.memFree(sharp)
		MemoryUtil.memFree(blurred)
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

	/** The camera in a throat: where, and from how far off (blocks) what's drawn isn't what's in there with it; the captures round its ends A and B. */
	class Inside(val spot: RiftPassage.Spot, val past: Double, val a: Int, val b: Int)

	/** Set before a frame's packed (LensCaptures.riftView): the camera's in a throat, there; null: it isn't. */
	var inside: Inside? = null

	override fun packGlobals(context: LensContext, out: LensPacker) {
		val throat = GalaxyWorld.client?.wormholes?.endThroat ?: return
		out.put(throat.length).put(throat.rift.reach)
		val at = inside ?: return
		for (v in at.spot.at.x) out.put(v)
		for (v in at.spot.at.n) out.put(v)
		for (way in at.spot.at.ways) for (v in way) out.put(v)
		out.put(at.past)
		for (axis in listOf(throat.rift.across, throat.rift.up, throat.rift.normal)) for (v in axis) out.put(v)
		out.put(at.a).put(at.b)
	}

	/** The camera by the tear's axes, as last seen, in which level, and when (ms). */
	private class Seen(val level: ClientLevel, val place: DoubleArray, val at: Long)

	private var last: Seen? = null

	/** Gone in at a face, and the server's still to move it: where on the sheet it went in ([at]), where in its level that was, since when (ms). */
	private class Crossing(val level: ClientLevel, val spot: RiftPassage.Spot, val at: Vec3, val since: Long)

	private var crossing: Crossing? = null

	/** Whether it's taken to be going in now (tests). */
	val isThrough: Boolean get() = crossing != null

	/** How long (ms) the camera's taken to be in and about to be moved: if it isn't by then, it's not going. */
	private const val WAIT = 1000L

	/** How long ago (ms) the camera may have last been seen to have gone in since. */
	private const val LAPSE = 500L

	/** Nothing's gone in: it's in the throat, as the server has it, or nowhere near. */
	fun settle() {
		last = null
		crossing = null
	}

	/**
	 * Where the camera, at [camera] in [level], is in the throat of the tear whose end [atB] is at [centre], if it's gone in at a face: the server moves what goes in, a tick or two on, and till
	 * then what's seen is as it will be. Null if it hasn't.
	 */
	fun gone(level: ClientLevel, centre: Vec3, atB: Boolean, camera: Vec3): RiftPassage.Spot? {
		val throat = GalaxyWorld.client?.wormholes?.endThroat ?: return null
		if (drawn !== throat.rift) return null
		val rel = camera.subtract(centre)
		val place = throat.rift.place(rel.x, rel.y, rel.z)
		val now = System.currentTimeMillis()
		val before = last?.takeIf { it.level === level && now - it.at < LAPSE }
		last = Seen(level, place, now)
		crossing?.let { if (it.level !== level || now - it.since > WAIT || throat.rift.clearance(place) < 0.0) crossing = null }
		if (crossing == null && before != null) throat.rift.entered(before.place, place)?.let { hit ->
			val at = centre.add(Vec3(throat.rift.across[0], throat.rift.across[1], throat.rift.across[2]).scale(hit[0]))
				.add(Vec3(throat.rift.up[0], throat.rift.up[1], throat.rift.up[2]).scale(hit[1])).add(Vec3(throat.rift.normal[0], throat.rift.normal[1], throat.rift.normal[2]).scale(hit[2]))
			crossing = Crossing(level, RiftPassage.spot(throat, hit, atB, Vec3.ZERO), at, now)
		}
		return crossing?.let { it.spot.moved(Passage.of(camera.subtract(it.at))) }
	}

	/** How far off (blocks) what's drawn is taken to be by the camera, gone in at a face, not behind it: its ship, all of it. */
	fun by(level: ClientLevel, centre: Vec3): Double = maxOf(past(level, GalaxyWorld.client!!.wormholes.endRift, centre), 64.0)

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
		val throat = GalaxyWorld.client?.wormholes?.endThroat?.takeIf { it.rift === rift } ?: return null
		if (!ready(throat)) return null
		val centre = at.add(context.camera)
		val slot = context.views.indexOfFirst { it.near.rift && it.near.originPos.distanceToSqr(centre) < 1e-4 }
		val place = rift.place(-at.x, -at.y, -at.z)
		out.put(at)
		for (axis in listOf(rift.across, rift.up, rift.normal)) for (v in axis) out.put(v)
		out.put(rift.reach).put(slot).put(past(context.level, rift, centre)).put(if (context.level.dimension() == Level.END) 1 else 0)
		out.put(if (Lens.enabled) BENDS * rift.reach else 0.0)
		// (None from in it, and fainter close by its face: going in, there's no telling the one end's from the other's.)
		out.put((-rift.clearance(place) / 8.0).coerceIn(0.0, 1.0))
		val seconds = (context.level.gameTime + Minecraft.getInstance().timer.getGameTimeDeltaPartialTick(false).toDouble()) / 20.0
		for (tendril in tendrils(rift)) tendril.pack(seconds, 0.016 * rift.reach, out)
		return Shown(at.length())
	}
}
