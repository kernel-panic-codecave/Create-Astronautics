package net.kernelpanicsoft.astronautics.gametest

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.Grid
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.block.Blocks
import org.joml.Vector3d
import kotlin.math.abs

/** Ships near each other share a frame (LocalFrames: merge, split; docs/space.md: frames). */
@Suppress("unused")
class FrameGroupsGameTest {
	/**
	 * Two ships (3 × 3 × 3 blocks of iron), each in a frame of its own in home's system, [APART] true blocks apart and
	 * at rest against each other: their frames are merged into one, the two ships [APART] apart in it, still at rest.
	 * One sent off at [SPEED] true blocks a second: past [SPLIT] from the other, the frame's split, a ship in each, and
	 * the two still where they were against each other, moving apart at [SPEED] (each its frame's motion and its own
	 * in it, in true blocks).
	 */
	@GameTest(template = SMALL, batch = "astronautics_frame_groups", timeoutTicks = 600)
	fun GameTestHelper.shipsNearEachOtherShareAFrame() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val systemKey = SystemDimensions.key(galaxy.home.id)
		val grid = Grid.scale(galaxy, systemKey)
		val before = Triple(LocalFrames.mergeDistance, LocalFrames.splitDistance, LocalFrames.recentreDistance)
		val forced = ArrayList<Pair<ServerLevel, ChunkPos>>()
		var merged = -1L
		val problems = ArrayList<String>()
		var tick = 0
		var stage = 0
		var since = 0
		var mergesBefore = 0
		var splitsBefore = 0

		fun force(level: ServerLevel, fromX: Double, toX: Double) {
			for (x in ChunkPos(BlockPos.containing(fromX, 0.0, 0.0)).x - 2..ChunkPos(BlockPos.containing(toX, 0.0, 0.0)).x + 2) for (z in -2..2) {
				level.setChunkForced(x, z, true); forced += level to ChunkPos(x, z)
			}
		}

		fun frames() = LocalFrames.frames(server).filter { it.parent == systemKey }

		fun velocity(ship: ServerSubLevel): Vector3d = RigidBodyHandle.of(ship)!!.getLinearVelocity(Vector3d())

		fun build(level: ServerLevel) {
			val base = BlockPos(0, 0, 0)
			val blocks = ArrayList<BlockPos>()
			for (dx in 0..2) for (dy in 0..2) for (dz in 0..2) base.offset(dx, dy, dz).also { level.setBlock(it, Blocks.IRON_BLOCK.defaultBlockState(), 3); blocks += it }
			SubLevelAssemblyHelper.assembleBlocks(level, base.offset(1, 1, 1), blocks, BoundingBox3i(blocks.first(), blocks.last()))
		}

		/** Each of [frames]' ships' true place and velocity in the system's map's terms (true blocks from the frame's parent's origin). */
		fun truly(frame: LocalFrames.Frame, t: Double): List<Pair<Vector3d, Vector3d>> {
			val l = server.getLevel(frame.key) ?: return emptyList()
			val r = DoubleArray(3)
			val v = DoubleArray(3)
			frame.at(t, r, v)
			return LocalFrames.ships(l).map { ship ->
				val p = ship.logicalPose().position()
				Vector3d(r[0] * grid + p.x(), r[1] * grid + p.y(), r[2] * grid + p.z()) to velocity(ship).add(v[0] * grid, v[1] * grid, v[2] * grid)
			}
		}

		fun done() {
			LocalFrames.mergeDistance = before.first
			LocalFrames.splitDistance = before.second
			LocalFrames.recentreDistance = before.third
			for ((l, c) in forced) l.setChunkForced(c.x, c.z, false)
			for (frame in frames().toList()) LocalFrames.remove(server, frame.id)
			clearHomeSystem(server)
			if (problems.isEmpty()) succeed() else fail(problems.joinToString("; "))
		}

		onEachTick {
			tick++
			if (tick == 1) {
				clearHomeSystem(server)
				LocalFrames.mergeDistance = 0.0
				LocalFrames.splitDistance = SPLIT
				LocalFrames.recentreDistance = 1e9
				// (Far above the Sun, out of the planets' way.)
				val r = doubleArrayOf(0.0, 2.0 * Grid.AU / grid, 0.0)
				val a = LocalFrames.make(server, systemKey, r, DoubleArray(3))
				val b = LocalFrames.make(server, systemKey, doubleArrayOf(APART / grid, r[1], 0.0), DoubleArray(3))
				force(a.second, -APART, SPLIT + APART)
				force(b.second, -APART, SPLIT + APART)
				build(a.second)
				build(b.second)
			}
			if (tick == 8 && stage == 0) {
				val counts = frames().map { f -> server.getLevel(f.key)?.let { LocalFrames.ships(it).size } ?: 0 }
				if (counts != listOf(1, 1)) { problems += "ships in each frame: $counts"; return@onEachTick done() }
				mergesBefore = LocalFrames.merges
				LocalFrames.mergeDistance = MERGE
				stage = 1
				since = tick
			}
			if (stage == 1) {
				if (LocalFrames.merges == mergesBefore) {
					if (tick - since > 40) { problems += "never merged"; done() }
					return@onEachTick
				}
				val frame = frames().singleOrNull() ?: run { problems += "${frames().size} frames after merging"; return@onEachTick done() }
				val l = server.getLevel(frame.key)!!
				val ships = LocalFrames.ships(l)
				if (ships.size != 2) { problems += "${ships.size} ships in the merged frame"; return@onEachTick done() }
				val (p, q) = ships.map { Vector3d(it.logicalPose().position()) }
				val gap = p.distance(q)
				merged = frame.id
				CreateAstronautics.LOGGER.info("Frame groups test: merged into {}, ships {} and {} ({} apart), moving {} and {}", frame.id, p, q, gap, velocity(ships[0]), velocity(ships[1]))
				if (abs(gap - APART) > 2.0) problems += "merged $gap apart, not $APART"
				if (velocity(ships[0]).distance(velocity(ships[1])) > 0.5) problems += "merged moving ${velocity(ships[0])} and ${velocity(ships[1])}"
				// (The one farther along x sent on along it.)
				val runner = ships.maxBy { it.logicalPose().position().x() }
				RigidBodyHandle.of(runner)!!.addLinearAndAngularVelocity(Vector3d(SPEED, 0.0, 0.0), Vector3d())
				splitsBefore = LocalFrames.splits
				stage = 2
				since = tick
			}
			if (stage == 2) {
				if (LocalFrames.splits == splitsBefore) {
					if (tick - since > 300) { problems += "never split"; done() }
					return@onEachTick
				}
				val live = frames()
				val each = live.map { truly(it, LocalFrames.now(server)) }
				CreateAstronautics.LOGGER.info("Frame groups test: split into {}: {}", live.map { it.id }, each)
				if (live.size != 2 || each.any { it.size != 1 }) { problems += "after splitting: ${each.map { it.size }} ships in ${live.size} frames"; return@onEachTick done() }
				val (a, b) = each.map { it.single() }
				val gap = a.first.distance(b.first)
				val closing = Vector3d(a.second).sub(b.second).length()
				if (gap < SPLIT || gap > SPLIT + 2.0 * SPEED) problems += "split $gap apart"
				if (abs(closing - SPEED) > 0.05 * SPEED) problems += "moving apart at $closing, not $SPEED"
				// (The new frame made on its ship: it at its origin, at rest there.)
				live.singleOrNull { it.id != merged }?.let { f ->
					val ship = LocalFrames.ships(server.getLevel(f.key)!!).single()
					val at = Vector3d(ship.logicalPose().position())
					if (at.length() > 16.0 || velocity(ship).length() > 1.0) problems += "frame ${f.id}'s ship at $at moving ${velocity(ship)} in it"
				} ?: run { problems += "the merged frame ${merged} gone in splitting" }
				done()
			}
		}
	}

	companion object {
		/** How far apart the two start (true blocks), within [MERGE]; how near frames merge, how far groups split in it. */
		const val APART = 200.0
		const val MERGE = 300.0
		const val SPLIT = 600.0

		/** How fast the one sent off goes (true blocks a second). */
		const val SPEED = 200.0
	}
}
