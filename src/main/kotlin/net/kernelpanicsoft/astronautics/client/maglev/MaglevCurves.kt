package net.kernelpanicsoft.astronautics.client.maglev

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import com.simibubi.create.content.trains.track.BezierConnection
import com.simibubi.create.content.trains.track.TrackBlockEntity
import dev.engine_room.flywheel.api.instance.Instance
import dev.engine_room.flywheel.api.instance.InstancerProvider
import dev.engine_room.flywheel.lib.instance.InstanceTypes
import dev.engine_room.flywheel.lib.instance.TransformedInstance
import dev.engine_room.flywheel.lib.model.baked.BakedModelBuilder
import net.kernelpanicsoft.astronautics.content.maglev.Maglev
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.LevelRenderer
import net.minecraft.client.renderer.block.model.BakedQuad
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.core.BlockPos
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.minecraft.world.level.ChunkPos
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Maglev track's curves: the guideway ([MaglevGuideway]) swept along each (no pieces stretched between rail points, so
 * nothing opens on the outside of a bend), sliced where other maglev track runs through it, at
 * any angle (a junction: the straight going on, other curves leaving the same blocks; a crossing). Drawn as Flywheel
 * instances in Create's track visual (TrackVisualMixin), or straight into the buffer where Flywheel is off
 * (TrackRendererMixin); indexed by where they reach, for the blocks and curves they run through.
 */
object MaglevCurves {
	/** How far up from a curve's points (Create's) the profile's origin is, so curves meet the blocks flush. */
	private const val DROP = 0.197

	/**
	 * Curves' ranks ([MaglevGuideway.Line]) start here: above every straight direction's. Each curve takes the lowest not
	 * taken by a curve its floor overlaps that comes before it ([key] order), so no two overlapping curves have the same.
	 */
	const val RANK = 4

	/** [curve]'s rank: [RANK] and up, the lowest the overlapping curves before it leave free. */
	private fun rank(curve: BezierConnection, ranks: HashMap<Pair<BlockPos, BlockPos>, Int> = HashMap()): Int {
		val self = key(curve)
		ranks[self]?.let { return it }
		val taken = HashSet<Int>()
		for (other in near(bounds(curve))) {
			if (before(key(other), self) && overlaps(curve, other)) taken += rank(other, ranks)
		}
		var r = RANK
		while (r in taken) r += 1
		ranks[self] = r
		return r
	}

	/** Whether [a]'s key comes before [b]'s. */
	private fun before(a: Pair<BlockPos, BlockPos>, b: Pair<BlockPos, BlockPos>): Boolean {
		val first = a.first.compareTo(b.first)
		return if (first != 0) first < 0 else a.second < b.second
	}

	/** Whether [a]'s and [b]'s floors overlap: their centre lines come within a floor's width of each other. */
	private fun overlaps(a: BezierConnection, b: BezierConnection): Boolean {
		val origin = a.bePositions.first
		val line = centreLine(b, origin, RANK)
		val width = 2 * FLOOR_HALF_WIDTH
		for (segment in a) {
			val p = segment.position
			if (line.nearest(p.x, p.z) < width) return true
		}
		return false
	}

	/** A floor's half-width (blocks): the ladder's, inside the rails. */
	private const val FLOOR_HALF_WIDTH = 15.0 / 16.0

	@JvmStatic
	fun isMaglev(curve: BezierConnection): Boolean = Maglev.isGuideway(curve.material)

	/** [curve]'s centre line, of [rank], seen from above, relative to [origin]. (Its points are relative to its first block.) */
	fun centreLine(curve: BezierConnection, origin: BlockPos, rank: Int): MaglevGuideway.Line {
		val first = curve.bePositions.first
		val points = ArrayList<Double>()
		for (segment in curve) {
			points += segment.position.x + first.x - origin.x
			points += segment.position.z + first.z - origin.z
		}
		return MaglevGuideway.Line(points, rank)
	}

	/** [curve]'s cross-sections, relative to its first block (as its points are), a whole number of the pattern long. */
	private fun frames(curve: BezierConnection): List<MaglevGuideway.Frame> {
		val frames = ArrayList<MaglevGuideway.Frame>()
		var s = 0.0
		var last: Vec3? = null
		for (segment in curve) {
			val p = segment.position
			val up = segment.faceNormal
			val across = segment.normal
			last?.let { s += it.distanceTo(p) }
			last = p
			frames += MaglevGuideway.Frame(
				p.x - up.x * DROP, p.y - up.y * DROP, p.z - up.z * DROP,
				across.x, across.y, across.z, up.x, up.y, up.z, s,
			)
		}
		val scale = if (s > 0) s.roundToInt().coerceAtLeast(1) / s else 1.0
		return frames.map { MaglevGuideway.Frame(it.x, it.y, it.z, it.rx, it.ry, it.rz, it.ux, it.uy, it.uz, it.s * scale) }
	}

	/** What runs through [curve]: every maglev block along it (each its paths), every other maglev curve near it. */
	private fun others(level: Level, curve: BezierConnection): List<MaglevGuideway.Line> {
		val origin = curve.bePositions.first
		val lines = LinkedHashSet<MaglevGuideway.Line>()
		val blocks = HashSet<BlockPos>()
		val reach = ceil(2 * MaglevGuideway.HALF_WIDTH).toInt()
		for (segment in curve) {
			val x = floor(segment.position.x + origin.x).toInt()
			val y = floor(segment.position.y + origin.y).toInt()
			val z = floor(segment.position.z + origin.z).toInt()
			for (dx in -reach..reach) for (dy in -1..0) for (dz in -reach..reach) blocks += BlockPos(x + dx, y + dy, z + dz)
		}
		for (block in blocks) lines += MaglevTrackModel.centreLines(level.getBlockState(block), block.x - origin.x, block.z - origin.z)
		val self = key(curve)
		val ranks = HashMap<Pair<BlockPos, BlockPos>, Int>()
		for (other in near(bounds(curve))) if (key(other) != self) lines += centreLine(other, origin, rank(other, ranks))
		return lines.toList()
	}

	/** A curve's ends, the same from either of them. */
	private fun key(curve: BezierConnection): Pair<BlockPos, BlockPos> {
		val (a, b) = curve.bePositions.first to curve.bePositions.second
		return if (a < b) a to b else b to a
	}

	// Every loaded maglev curve (each once, from the block it leads from), by the map columns (16 x 16) within reach of
	// it: what runs through a block or curve, at any angle.
	private var indexed: Level? = null
	private val byColumn = ConcurrentHashMap<Long, MutableSet<BezierConnection>>()
	private val byBlock = ConcurrentHashMap<BlockPos, List<BezierConnection>>()

	/** [curve]'s extent seen from above (blocks: min x, min z, max x, max z), out to where it can cut another's. */
	private fun bounds(curve: BezierConnection): IntArray {
		val origin = curve.bePositions.first
		var minX = Double.MAX_VALUE
		var minZ = Double.MAX_VALUE
		var maxX = -Double.MAX_VALUE
		var maxZ = -Double.MAX_VALUE
		for (segment in curve) {
			minX = minOf(minX, segment.position.x)
			maxX = maxOf(maxX, segment.position.x)
			minZ = minOf(minZ, segment.position.z)
			maxZ = maxOf(maxZ, segment.position.z)
		}
		val reach = 2 * MaglevGuideway.HALF_WIDTH + 1
		return intArrayOf(
			floor(minX - reach).toInt() + origin.x, floor(minZ - reach).toInt() + origin.z,
			ceil(maxX + reach).toInt() + origin.x, ceil(maxZ + reach).toInt() + origin.z,
		)
	}

	private fun columns(b: IntArray): List<Long> {
		val columns = ArrayList<Long>()
		for (cx in (b[0] shr 4)..(b[2] shr 4)) for (cz in (b[1] shr 4)..(b[3] shr 4)) columns += ChunkPos.asLong(cx, cz)
		return columns
	}

	/** The maglev curves whose reach (bounds) meets [b] (min x, min z, max x, max z). */
	fun near(b: IntArray): List<BezierConnection> {
		val found = LinkedHashSet<BezierConnection>()
		for (column in columns(b)) for (curve in byColumn[column] ?: continue) {
			val c = bounds(curve)
			if (c[0] <= b[2] && b[0] <= c[2] && c[1] <= b[3] && b[1] <= c[3]) found += curve
		}
		return found.toList()
	}

	/**
	 * Track at [pos] now leads [curves] (none: gone): indexes its maglev ones anew and re-meshes the blocks they
	 * cut, before and after.
	 */
	@JvmStatic
	fun update(level: Level, pos: BlockPos, curves: Collection<BezierConnection>) {
		if (!level.isClientSide) return
		if (level !== indexed) {
			byColumn.clear()
			byBlock.clear()
			indexed = level
		}
		drawn.clear()
		val old = byBlock.remove(pos) ?: emptyList()
		for (curve in old) for (column in columns(bounds(curve))) byColumn[column]?.remove(curve)
		val new = curves.filter { it.isPrimary && isMaglev(it) }
		if (new.isNotEmpty()) byBlock[pos.immutable()] = new
		for (curve in new) for (column in columns(bounds(curve))) byColumn.computeIfAbsent(column) { ConcurrentHashMap.newKeySet() } += curve
		val renderer = Minecraft.getInstance().levelRenderer
		for (curve in old + new) {
			val b = bounds(curve)
			val y = curve.bePositions.first.y
			renderer.setBlocksDirty(b[0], y - 2, b[1], b[2], y + 2, b[3])
		}
	}

	/** [curve]'s quads, relative to its first block. */
	fun quads(level: Level, curve: BezierConnection): List<BakedQuad> {
		val quads = ArrayList<BakedQuad>()
		MaglevGuideway.build(frames(curve), false, others(level, curve), rank(curve), curve.material === Maglev.KRASNIKOV, quads)
		return quads
	}

	/** Flywheel instances of [entity]'s maglev curves (those it leads), at [visualPos]: to be [delete]d. */
	@JvmStatic
	fun instances(provider: InstancerProvider, entity: TrackBlockEntity, visualPos: BlockPos): List<Instance> {
		val level = entity.level ?: return emptyList()
		return entity.connections.values.filter { it.isPrimary && isMaglev(it) }.map { curve ->
			val model = BakedModelBuilder(QuadsModel(quads(level, curve))).build()
			provider.instancer(InstanceTypes.TRANSFORMED, model).createInstance().apply {
				setIdentityTransform()
				translate(visualPos.x.toFloat(), visualPos.y.toFloat(), visualPos.z.toFloat())
				// (Lit as at its middle.)
				val middle = curve.getPosition(0.5)
				val pos = BlockPos.containing(middle.x, middle.y + 0.5, middle.z)
				val now = LevelRenderer.getLightColor(level, pos)
				light(now)
				setChanged()
				lit[this] = Lit(level, pos, now)
			}
		}
	}

	@JvmStatic
	fun delete(instances: List<Instance>) {
		for (instance in instances) {
			lit.remove(instance)
			instance.delete()
		}
	}

	/** Where a curve's instance takes its light from, and what it was. */
	private class Lit(val level: Level, val pos: BlockPos, var light: Int)
	private val lit = ConcurrentHashMap<Instance, Lit>()

	/**
	 * Lights curves anew where it's changed, now and then: Flywheel isn't told of it (a curve may be made before its
	 * chunk's light has come).
	 */
	fun relight(level: Level) {
		if (level.gameTime % 10 != 0L) return
		for ((instance, at) in lit) {
			if (at.level !== level) continue
			val now = LevelRenderer.getLightColor(level, at.pos)
			if (now == at.light) continue
			at.light = now
			(instance as TransformedInstance).light(now).setChanged()
		}
	}

	/** [curve] straight into [buffer] (where Flywheel is off), lit as at its first block. */
	@JvmStatic
	fun render(level: Level, curve: BezierConnection, pose: PoseStack, buffer: VertexConsumer) {
		if (!curve.isPrimary) return
		val light = LevelRenderer.getLightColor(level, curve.bePositions.first.above())
		val now = level.gameTime
		val key = key(curve)
		val drawn = drawn[key]?.takeIf { it.level === level && now - it.time in 0 until KEPT } ?: Drawn(level, now, quads(level, curve)).also { drawn[key] = it }
		for (quad in drawn.quads) buffer.putBulkData(pose.last(), quad, 1f, 1f, 1f, 1f, light, OverlayTexture.NO_OVERLAY)
	}

	/** A curve's quads as drawn straight into a buffer, made at [time]: kept [KEPT] ticks, for the blocks through it may change. */
	private class Drawn(val level: Level, val time: Long, val quads: List<BakedQuad>)
	private const val KEPT = 40L
	private val drawn = HashMap<Pair<BlockPos, BlockPos>, Drawn>()
}
