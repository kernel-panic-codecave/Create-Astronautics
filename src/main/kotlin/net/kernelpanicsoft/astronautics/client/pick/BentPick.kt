package net.kernelpanicsoft.astronautics.client.pick

import net.kernelpanicsoft.astronautics.spacetime.CompiledFieldTypes
import net.kernelpanicsoft.astronautics.physics.compile.FieldSet
import net.kernelpanicsoft.astronautics.physics.integrate.LightPath
import net.kernelpanicsoft.astronautics.spacetime.BlackHole
import net.kernelpanicsoft.astronautics.spacetime.BlackHoleKind
import net.kernelpanicsoft.astronautics.spacetime.FieldSource
import net.kernelpanicsoft.astronautics.spacetime.FieldSourceInstances
import net.kernelpanicsoft.astronautics.spacetime.GameFrame
import net.kernelpanicsoft.astronautics.spacetime.SpacetimeField
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.projectile.ProjectileUtil
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import net.kernelpanicsoft.astronautics.spacetime.ofKind

/**
 * Crosshair picking along the bent light path: you click what you see, however the lens bends it. Mirrors vanilla's pick
 * (nearest block within block reach, unless an entity within entity reach is closer), but distances are measured along
 * the light leaving the eye instead of a straight line, followed as the renderer bends it: through the compiled field
 * of every source together ([path]). Only used when something bends the sight line noticeably within reach.
 */
object BentPick {
	/** A hole whose closest approach to the straight sight line is within this many r_s bends the ray within reach. */
	private const val INFLUENCE = 40.0

	/** How far apart the path's points are (blocks): finer than a block, so the clip between them follows the bend. */
	private const val SPACING = 0.1

	@JvmStatic
	fun pick(entity: Entity, blockRange: Double, entityRange: Double, partialTick: Float): HitResult? {
		val level = entity.level()
		val eye = entity.getEyePosition(partialTick)
		val view = entity.getViewVector(partialTick)
		val reach = maxOf(blockRange, entityRange)
		val points = path(level, eye, view, reach) ?: return null
		var traveled = 0.0
		for (i in 0 until points.size - 1) {
			val a = points[i]
			val b = points[i + 1]
			val segment = a.distanceTo(b)
			if (segment <= 0.0) continue
			val block = level.clip(ClipContext(a, b, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, entity))
			val blockAt = if (block.type != HitResult.Type.MISS) a.distanceTo(block.location) else Double.POSITIVE_INFINITY
			val box = AABB(a, b).inflate(1.0)
			val hitEntity = ProjectileUtil.getEntityHitResult(entity, a, b, box, { !it.isSpectator && it.isPickable }, segment * segment)
			val entityAt = hitEntity?.let { a.distanceTo(it.location) } ?: Double.POSITIVE_INFINITY

			if (hitEntity != null && entityAt < blockAt) {
				return if (traveled + entityAt <= entityRange) hitEntity else miss(hitEntity.location, b.subtract(a))
			}
			if (block.type != HitResult.Type.MISS) {
				return if (traveled + blockAt <= blockRange) block else miss(block.location, b.subtract(a))
			}
			traveled += segment
		}
		// Nothing within reach, or the ray fell into the hole.
		val last = points.last()
		val heading = if (points.size > 1) last.subtract(points[points.size - 2]) else view
		return miss(last, heading)
	}

	/**
	 * The light seen along [view] from [eye], as the renderer bends it, out to about [reach] blocks of path (game
	 * coordinates): physics-core's LightPath through the registered field types' compiled field (every source alike,
	 * overlaps included), followed back from the eye; null if nothing bends it noticeably (vanilla's pick then).
	 * Captured light stops where the hole took it, and nothing past it is picked.
	 */
	fun path(level: Level, eye: Vec3, view: Vec3, reach: Double): List<Vec3>? {
		val sources = SpacetimeField.sources(level)
		if (sources.isEmpty()) return null
		val holes = sources.ofKind(BlackHoleKind)
		// (Holes bend far beyond their size; the rest only near their walls: worth tracing when either is in reach.)
		val eyeAt = Vector3d(eye.x, eye.y, eye.z)
		if (holes.none { bends(it, eye, view, reach) } && sources.none { it.kind !== BlackHoleKind && it.strengthAt(eyeAt) > 0.0 || it.excludes(eyeAt) }
			&& sources.none { it.kind !== BlackHoleKind && it.strengthAt(Vector3d(eye.x + view.x * reach, eye.y + view.y * reach, eye.z + view.z * reach)) > 0.0 }) return null
		val types = CompiledFieldTypes.all().map { it.second.type }
		val field = FieldSet(
			FieldSet.ordered(FieldSourceInstances.inPhysics(sources, eyeAt), types),
			CompiledFieldTypes::of)
		val d = DoubleArray(3)
		GameFrame.toPhysics(Vector3d(view.x, view.y, view.z).normalize(), d)
		val traced = LightPath(field)
			.trace(LightPath.Trace(doubleArrayOf(0.0, 0.0, 0.0), d, arriving = true), reach, maxSegment = SPACING)
		val point = DoubleArray(3)
		val game = Vector3d()
		val points = (0 until traced.size).map { i ->
			traced.point(i, point)
			GameFrame.toGame(point, 0, game)
			Vec3(game.x + eye.x, game.y + eye.y, game.z + eye.z)
		}
		// (Straight to within a thousandth of a block all the way: vanilla's pick does as well.)
		val bent = points.any { p ->
			val rel = p.subtract(eye)
			rel.subtract(view.scale(rel.dot(view))).length() > 1e-3
		}
		return if (points.size > 2 && bent) points else null
	}

	/** Whether [hole] bends the straight sight line noticeably within [reach]. */
	private fun bends(hole: BlackHole, eye: Vec3, view: Vec3, reach: Double): Boolean {
		val toHole = Vec3(hole.x - eye.x, hole.y - eye.y, hole.z - eye.z)
		val along = toHole.dot(view).coerceIn(0.0, reach)
		val closest = eye.add(view.scale(along)).distanceTo(Vec3(hole.x, hole.y, hole.z))
		return closest <= INFLUENCE * hole.schwarzschildRadius
	}

	private fun miss(at: Vec3, heading: Vec3): HitResult =
		BlockHitResult.miss(at, Direction.getNearest(heading.x, heading.y, heading.z), BlockPos.containing(at))
}
