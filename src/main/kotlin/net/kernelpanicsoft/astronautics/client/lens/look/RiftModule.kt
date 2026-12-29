package net.kernelpanicsoft.astronautics.client.lens.look

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import qouteall.imm_ptl.core.compat.sable_integration.IPSableBridge
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.physics.galaxy.Rift
import net.kernelpanicsoft.astronautics.spacetime.RiftKind
import net.kernelpanicsoft.astronautics.spacetime.RiftSource
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.world.phys.Vec3
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import org.lwjgl.opengl.GL30
import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * A tear in space (lens_modules/rift.glsl): a flat sheet with a jagged edge, the other side seen straight through it (what's
 * round its other end: LensCaptures' views), light along its edge. Nothing's bent by it.
 *
 * Its record: centre (from the camera), across, up, normal, reach, its view's slot (−1: not seen through), how far past it
 * a ship that's partway through sticks out on the far side from the camera ([past]), whether the camera's gone through and
 * is still to be moved to its other end ([through]), and where each face of its view was seen from, from its middle. Its shape's a texture: how far from its edge each place in its plane is.
 */
object RiftModule : LensModule<RiftSource>(RiftKind) {
	override val solver = CreateAstronautics.id("rift")

	override val most = 2

	override val prelude = "uniform sampler2D RiftShape;\nconst float RIFT_MARGIN = $MARGIN;\n"

	override val textures = mapOf("RiftShape" to ::shape)

	/** How far its texture goes, in its reach, and how many places a side. */
	private const val MARGIN = 1.1f
	private const val SIDE = 1024

	private var texture = 0
	private var drawn: Rift? = null
	private var wanted: Rift? = null

	/** Its shape's texture, drawn again when it's another galaxy's: how far within its edge a place is, in its reach. */
	private fun shape(): Int {
		if (texture == 0) texture = GL11.glGenTextures()
		else if (drawn === wanted) return texture
		val rift = wanted
		val side = if (rift == null) 1 else SIDE
		val buffer = BufferUtils.createFloatBuffer(side * side)
		if (rift != null) IntStream.range(0, side).parallel().forEach { j ->
			for (i in 0 until side) {
				fun at(k: Int) = ((k + 0.5) / side * 2.0 - 1.0) * MARGIN * rift.reach
				buffer.put(j * side + i, (rift.clearance(at(i), at(j)) / rift.reach).toFloat())
			}
		}
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture)
		GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_R32F, side, side, 0, GL11.GL_RED, GL11.GL_FLOAT, buffer)
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR)
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR)
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE)
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE)
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
		drawn = rift
		return texture
	}

	/** The camera from the tear's middle, as last seen, in which level; and since when (ms) it's been through ([through]; 0: it's not). */
	private var last: Pair<ClientLevel, DoubleArray>? = null
	private var throughSince = 0L

	/** Whether it's taken to be through now (tests). */
	val isThrough: Boolean get() = throughSince != 0L

	/** How long (ms) the camera's taken to be through and about to be moved: if it isn't by then, it's not going. */
	private const val WAIT = 1000L

	/** How far (blocks) the camera goes between frames at most: farther, it's been put elsewhere (a tick has the last level's place still as another's begins). */
	private const val JUMP = 32.0

	/**
	 * Whether the camera, now at [place] by [rift]'s axes, has crossed it and is still to be moved: the server moves what
	 * crosses, a tick or two on, and till then what's seen is the other side already.
	 */
	private fun through(level: ClientLevel, rift: Rift, place: DoubleArray): Boolean {
		val before = last?.takeIf { it.first === level && sqrt((0..2).sumOf { i -> (it.second[i] - place[i]) * (it.second[i] - place[i]) }) < JUMP }?.second
		last = level to place
		if (before == null) throughSince = 0L
		else if (rift.crossed(before, place) != null) throughSince = if (throughSince == 0L) System.currentTimeMillis() else 0L
		if (throughSince != 0L && System.currentTimeMillis() - throughSince > WAIT) throughSince = 0L
		return throughSince != 0L
	}

	/** How far a ship partway through [rift], at [centre], sticks out past it on the far side from a camera on [side] (blocks; 0: none is). */
	private fun past(level: ClientLevel, rift: Rift, centre: Vec3, side: Double): Double {
		val (nx, ny, nz) = rift.normal
		return SubLevelContainer.getContainer(level)?.allSubLevels.orEmpty().maxOfOrNull { ship ->
			if (ship.isRemoved) return@maxOfOrNull 0.0
			val box = IPSableBridge.worldAabb(ship)
			val at = box.center.subtract(centre)
			if (at.length() > rift.reach) return@maxOfOrNull 0.0
			val d = (at.x * nx + at.y * ny + at.z * nz) * side
			val half = (box.xsize * abs(nx) + box.ysize * abs(ny) + box.zsize * abs(nz)) / 2.0
			if (abs(d) < half) half - d else 0.0
		} ?: 0.0
	}

	override fun pack(data: RiftSource, context: LensContext, out: LensPacker): Shown? {
		val rift = data.rift
		val at = context.relative(data.center)
		if (at.length() > context.reach + rift.reach) return null
		wanted = rift
		val centre = at.add(context.camera)
		val slot = context.views.indexOfFirst { it.near.rift && it.near.originPos.distanceToSqr(centre) < 1e-4 }
		val place = rift.place(-at.x, -at.y, -at.z)
		val side = if (place[2] > 0.0) 1.0 else -1.0
		out.put(at)
		for (axis in listOf(rift.across, rift.up, rift.normal)) for (v in axis) out.put(v)
		out.put(rift.reach).put(slot).put(past(context.level, rift, centre, side)).put(if (through(context.level, rift, place)) 1 else 0)
		for (k in 0 until 6) out.put(context.views.getOrNull(slot)?.farCapture?.centres?.get(k) ?: Vec3.ZERO)
		return Shown(at.length())
	}
}
