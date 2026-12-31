package net.kernelpanicsoft.astronautics.sable

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.neoforge.event.ForgeSablePrePhysicsTickEvent
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.ryanhcode.sable.sublevel.SubLevel
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.content.warp.WarpCoreBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.ImpulseDrive
import net.kernelpanicsoft.astronautics.content.warp.WarpDrive
import net.kernelpanicsoft.astronautics.content.warp.WarpFlight
import net.kernelpanicsoft.astronautics.physics.WarpPower
import net.kernelpanicsoft.astronautics.physics.WarpScale
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.spacetime.FieldSource
import net.kernelpanicsoft.astronautics.spacetime.WarpBubble
import net.kernelpanicsoft.astronautics.spacetime.SpacetimeField
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import org.joml.Vector3d
import org.joml.Vector3dc
import java.util.UUID
import java.util.WeakHashMap
import kotlin.math.sqrt

/**
 * Warp ships: a Sable ship carrying a formed, running [WarpDrive] is carried the way its core faces at the drive's
 * warp (its velocity along that way steered there, spooling up over [SPOOL_SECONDS]), inside a warp bubble
 * ([WarpBubble]) round its bounds: an ellipsoid through its box's corners, a block clear.
 */
object ShipWarp {
	/** How long a ship takes to reach its drive's warp from rest (seconds), at the least. */
	private const val SPOOL_SECONDS = 10.0

	/** A bubble's wall thickness across its box's narrowest way, and its flat margin round the box (blocks: around). */
	private const val WALL = 2.0
	private const val MARGIN = 0.5

	/** A running drive aboard a ship: the ship, and where the drive carries it (world unit direction, times c). */
	class Drive(val ship: SubLevel, val core: WarpCoreBlockEntity, val direction: Vector3d, val speed: Double)

	private class Cached(val tick: Long, val drives: List<Drive>, val bubbles: List<WarpBubble>)

	private val cache = WeakHashMap<Level, Cached>()

	fun init() {
		SpacetimeField.addProvider { level -> cached(level).bubbles.map { it.source() } }
	}

	/** The running drives aboard [level]'s ships (one a ship: its fastest). */
	fun drives(level: Level): List<Drive> = cached(level).drives

	@Synchronized
	private fun cached(level: Level): Cached {
		val tick = level.gameTime
		cache[level]?.takeIf { it.tick == tick }?.let { return it }
		val drives = compute(level)
		val c = AstronauticsConfig.speedOfLight(level.dimension())
		val made = Cached(tick, drives, drives.mapNotNull { drive ->
			// The bubble moves at the ship's spooled speed (not yet its drive's warp, spooling up).
			val speed = synchronized(spool) { spool[drive.ship.uniqueId]?.speed } ?: return@mapNotNull null
			bubble(drive.ship, drive.direction, speed / c).takeIf { speed > 0.0 }
		})
		cache[level] = made
		return made
	}

	private fun compute(level: Level): List<Drive> {
		val container = SubLevelContainer.getContainer(level) ?: return emptyList()
		val byShip = HashMap<SubLevel, Drive>()
		for (pos in WarpDrive.loaded(level)) {
			if (!container.inBounds(pos)) continue
			val core = level.getBlockEntity(pos) as? WarpCoreBlockEntity ?: continue
			if (!core.formed || !core.runs || core.speed <= 0.0) continue
			val ship = container.getPlot(ChunkPos(pos))?.subLevel ?: continue
			if (ship.isRemoved) continue
			val facing = core.blockState.getValue(BlockStateProperties.FACING)
			val direction = ship.logicalPose().transformNormal(Vector3d(facing.stepX.toDouble(), facing.stepY.toDouble(), facing.stepZ.toDouble())).normalize()
			val drive = Drive(ship, core, direction, core.speed)
			if ((byShip[ship]?.speed ?: 0.0) < drive.speed) byShip[ship] = drive
		}
		return byShip.values.toList()
	}

	/** The ship [core]'s aboard, if it is one. */
	fun aboard(core: WarpCoreBlockEntity): SubLevel? {
		val container = SubLevelContainer.getContainer(core.level ?: return null)?.takeIf { it.inBounds(core.blockPos) } ?: return null
		return container.getPlot(ChunkPos(core.blockPos))?.subLevel?.takeUnless { it.isRemoved }
	}

	/** The highest warp [core] gets the ship it's aboard to; null aboard none. */
	fun reach(core: WarpCoreBlockEntity): Double? {
		val ship = aboard(core) ?: return null
		val (a, b, c) = bubble(ship, Vector3d(1.0, 0.0, 0.0), 0.0).axes.map { it.length() }
		return WarpPower.reaches(core.power, WarpPower.wall(a, b, c))
	}

	/** The warp drives aboard [ship] have its panels' [share] of the way up, off at nothing. */
	fun ask(ship: ServerSubLevel, share: Double) {
		val container = SubLevelContainer.getContainer(ship.level) ?: return
		for (pos in WarpDrive.loaded(ship.level)) if (container.inBounds(pos) && container.getPlot(ChunkPos(pos))?.subLevel === ship)
			(ship.level.getBlockEntity(pos) as? WarpCoreBlockEntity)?.ask(share.toFloat())
	}

	/** The bubbles round ships at warp in space, for the lens: its own flat inside's as if there were none, to all else in it (the ship's still in its frame, which is what goes). */
	fun shown(level: Level): List<FieldSource<*>> = listOfNotNull(bubble(level)?.source())

	/** On the client: the bubble of the ship whose frame [level] is, if it's at warp. */
	fun bubble(level: Level): WarpBubble? {
		val going = LocalFrames.clientFrame(level.dimension())?.warp ?: return null
		val drive = drives(level).firstOrNull() ?: return null
		return bubble(drive.ship, Vector3d(going.way[0], going.way[1], going.way[2]), WarpScale.speed(going.factor))
	}

	/** The bubble round [ship], moving at [speed] (times c) along [direction]: through its box's corners (√3 its half-extents), a block clear. */
	private fun bubble(ship: SubLevel, direction: Vector3dc, speed: Double): WarpBubble {
		val pose = ship.logicalPose()
		val box = ship.plot.boundingBox
		val centre = Vector3d((box.minX() + box.maxX() + 1) / 2.0, (box.minY() + box.maxY() + 1) / 2.0, (box.minZ() + box.maxZ() + 1) / 2.0)
		val halves = doubleArrayOf((box.maxX() + 1 - box.minX()) / 2.0, (box.maxY() + 1 - box.minY()) / 2.0, (box.maxZ() + 1 - box.minZ()) / 2.0)
		val axes = (0..2).map { a ->
			val unit = Vector3d(if (a == 0) 1.0 else 0.0, if (a == 1) 1.0 else 0.0, if (a == 2) 1.0 else 0.0)
			pose.transformNormal(unit).normalize(halves[a])
		}
		return around(pose.transformPosition(centre), axes, direction, speed)
	}

	/**
	 * The bubble round a box centred at [centre] with half-extent vectors [halves], moving along [direction] at [speed]
	 * (times c), the box exactly flat inside it whatever the speed: the compact wall (WarpEllipsoid's inner) from the
	 * ellipsoid through the box's corners (√3 its half-extents) grown by μ ([MARGIN] blocks clear of them across the
	 * narrowest way) out to that grown by λ ([WALL] blocks more): μ = 1 + MARGIN / (√3 h_min), λ = μ + WALL / (√3 h_min).
	 */
	fun around(centre: Vector3dc, halves: List<Vector3dc>, direction: Vector3dc, speed: Double): WarpBubble {
		val narrowest = sqrt(3.0) * halves.minOf { it.length() }.coerceAtLeast(0.5)
		val flat = 1.0 + MARGIN / narrowest
		val grow = flat + WALL / narrowest
		return WarpBubble(Vector3d(centre), halves.map { Vector3d(it).normalize(it.length() * sqrt(3.0) * grow) }, Vector3d(direction).normalize(), speed, inner = flat / grow)
	}

	/** Each warp ship's speed along its drive's way (blocks/s), spooling up to the drive's warp; and the tick it's for. */
	private class Spool(var speed: Double, var tick: Long)

	/** A spool not run for this long (ticks) is let go: its drive stopped or its ship gone. */
	private const val FORGET_TICKS = 40

	private val spool = HashMap<UUID, Spool>()

	/**
	 * Carries each warp ship along its drive's way at its spooling speed: the velocity's part along that way set to it
	 * each step (the bubble carries the ship whatever it rests on or pulls it: friction, gravity).
	 */
	fun onPrePhysicsTick(event: ForgeSablePrePhysicsTickEvent) {
		val system = event.physicsSystem
		val level = system.level
		val c = AstronauticsConfig.speedOfLight(level.dimension())
		val tick = level.gameTime
		val velocity = Vector3d()
		val running = drives(level)
		// (In space it's its frame that goes, not it: WarpFlight.)
		if (LocalFrames.idOf(level.dimension()) != null) {
			if (ImpulseDrive.may(level)) for (drive in running) if (!drive.ship.isRemoved) WarpFlight.order(drive.ship as ServerSubLevel, level, drive.direction, drive.core.warp)
			return
		}
		synchronized(spool) {
			spool.values.removeIf { tick - it.tick > FORGET_TICKS }
			for (drive in running) {
				if (drive.ship.isRemoved) continue
				val handle = system.getPhysicsHandle(drive.ship as ServerSubLevel)
				handle.getLinearVelocity(velocity)
				val target = drive.speed * c
				// (Spooled a tick at a time: this runs each physics substep.)
				val state = spool.getOrPut(drive.ship.uniqueId) { Spool(velocity.dot(drive.direction).coerceAtLeast(0.0), tick) }
				if (state.tick != tick) {
					val step = target / SPOOL_SECONDS * (tick - state.tick).coerceIn(0, 20) / 20.0
					state.speed = if (state.speed < target) minOf(state.speed + step, target) else maxOf(state.speed - step, target)
					state.tick = tick
				}
				val change = state.speed - velocity.dot(drive.direction)
				// (As an impulse that wakes it: a resting ship's body sleeps, and takes no velocity.)
				val mass = drive.ship.massTracker.takeUnless { it.isInvalid }?.mass ?: continue
				// (An impulse's along the ship's own axes; the drive's way, the level's.)
				if (change != 0.0) handle.applyLinearAndAngularImpulse(
					drive.ship.logicalPose().transformNormalInverse(Vector3d(drive.direction).mul(change * mass)), Vector3d(), true)
			}
		}
	}
}
