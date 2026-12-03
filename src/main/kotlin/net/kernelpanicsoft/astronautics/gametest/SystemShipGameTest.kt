package net.kernelpanicsoft.astronautics.gametest

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.ryanhcode.sable.sublevel.SubLevel
import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import qouteall.imm_ptl.core.compat.sable_integration.IPSableBridge
import kotlin.math.floor

/** Sable ships in space: weightless (SpaceGravityMixin), and through a star system's boundary (SystemDimensions) by its tangent patches (BoundaryPatches). */
@Suppress("unused")
class SystemShipGameTest {
	/**
	 * A ship (a 3 × 3 × 3 block of iron) in a local frame (LocalFrames) falling into home's system from [START] blocks
	 * outside its boundary at [SPEED] blocks a second: the frame passes from the star's cell into its system, the ship
	 * still in it at its origin. Then flown outward at twice that relative to the frame till the frame's recentred on it
	 * (its velocity taken into the frame's orbit), and let coast: the frame goes back out into the cell, the ship again
	 * near its origin. (A million blocks out: where Sable can't move a ship, but a frame's orbit, 64-bit, can.)
	 */
	@GameTest(template = SMALL, batch = "relativity_space_ships", timeoutTicks = 800)
	fun GameTestHelper.frameCarriesShipAcrossSystemBoundary() {
		val server = level.server
		val made = ArrayList<ResourceKey<Level>>()
		val forced = ArrayList<ChunkPos>()
		lateinit var frame: LocalFrames.Frame
		lateinit var inside: ServerLevel
		lateinit var cellKey: ResourceKey<Level>
		lateinit var systemKey: ResourceKey<Level>
		var tick = 0
		var stage = 0
		var crossedAt = 0
		var failure: String? = null
		val before = LocalFrames.recentreDistance

		fun ships() = SubLevelContainer.getContainer(inside)?.allSubLevels?.filter { !it.isRemoved }.orEmpty()

		fun finish() {
			LocalFrames.recentreDistance = before
			for (c in forced) inside.setChunkForced(c.x, c.z, false)
			LocalFrames.remove(server, frame.id)
			removeAll(server, made)
		}

		fun check(what: String) {
			val ship = ships().singleOrNull()
			val at = ship?.let { IPSableBridge.worldAabb(it).center }
			CreateAstronautics.LOGGER.info("Frame crossing ({}): frame in {}, ship at {}", what, frame.parent.location(), at)
			if (at == null) failure = "$what: ${ships().size} ships in the frame, not one"
			else if (at.length() > 24.0) failure = "$what: the ship's $at from the frame's origin"
		}

		onEachTick {
			tick++
			if (stage == 3) return@onEachTick
			if (tick > 760) {
				failure = "the frame didn't cross (stage $stage): in ${frame.parent.location()}"
				finish()
				stage = 3
			}
			if (stage == 3) {
				assertTrue(false, failure ?: "")
				return@onEachTick
			}
			if (tick == 1) {
				clearHomeSystem(server)
				for (f in LocalFrames.frames(server).toList()) LocalFrames.remove(server, f.id)
			}
			if (tick == 3) {
				val galaxy = GalaxyWorld.of(server)
				val id = galaxy.home.id
				cellKey = SpaceDimensions.key(galaxy, id)
				systemKey = SystemDimensions.key(id)
				made += cellKey
				made += systemKey
				val r = SystemDimensions.boundary(galaxy.system(galaxy.home))
				val (f, l) = LocalFrames.make(server, cellKey, doubleArrayOf(r + START, 0.0, 0.0), doubleArrayOf(-SPEED, 0.0, 0.0))
				frame = f
				inside = l
				LocalFrames.recentreDistance = 16.0
				for (x in -3..3) for (z in -3..3) { inside.setChunkForced(x, z, true); forced += ChunkPos(x, z) }
				val blocks = ArrayList<BlockPos>()
				for (dx in -1..1) for (dy in -1..1) for (dz in -1..1) BlockPos(dx, dy, dz).also { inside.setBlock(it, Blocks.IRON_BLOCK.defaultBlockState(), 3); blocks += it }
				SubLevelAssemblyHelper.assembleBlocks(inside, BlockPos.ZERO, blocks, BoundingBox3i(blocks.first(), blocks.last()))
			}
			if (tick <= 3) return@onEachTick
			when (stage) {
				0 -> if (frame.parent == systemKey) {
					check("in the system")
					crossedAt = tick
					stage = 1
				}
				1 -> {
					// (Flown out till the frame's recentred on it: its fall then outward.)
					val v = DoubleArray(3)
					frame.at(LocalFrames.now(server), null, v)
					if (v[0] > 0.0) stage = 2
					else ships().forEach { fly(it, 2.0 * SPEED) }
				}
				2 -> if (frame.parent == cellKey) {
					check("back in the cell")
					CreateAstronautics.LOGGER.info("Frame crossing: in {} ticks, out {} later", crossedAt, tick - crossedAt)
					finish()
					stage = 3
					assertTrue(failure == null, failure ?: "")
					succeed()
				}
			}
		}
	}

	/** [ship]'s velocity held at [vx] blocks a second along x (an impulse: its mass times the change). */
	private fun fly(ship: SubLevel, vx: Double) {
		val handle = RigidBodyHandle.of(ship as ServerSubLevel) ?: return
		val mass = ship.massTracker.takeUnless { it.isInvalid }?.mass ?: return
		val v = handle.getLinearVelocity(Vector3d())
		handle.applyLinearAndAngularImpulse(Vector3d(vx - v.x, -v.y, -v.z).mul(mass), Vector3d(), true)
	}

	/**
	 * A ship (a 3 × 3 × 3 block of iron) put in home's cell, far from its system's boundary, and let be: after [FLOAT_TICKS]
	 * it hasn't fallen or drifted (space has no gravity), its speed under [STILL] blocks a second.
	 */
	@GameTest(template = SMALL, batch = "relativity_space_weightless", timeoutTicks = 200)
	fun GameTestHelper.shipFloatsInSpace() {
		val server = level.server
		val made = ArrayList<ResourceKey<Level>>()
		val forced = ArrayList<ChunkPos>()
		lateinit var cell: ServerLevel
		lateinit var start: Vec3
		var tick = 0
		onEachTick {
			tick++
			if (tick == 1) clearHomeSystem(server)
			if (tick == 3) {
				val galaxy = GalaxyWorld.of(server)
				cell = SpaceDimensions.level(server, galaxy, galaxy.home.id)
				made += cell.dimension()
				// (Twice the boundary out: no system made, no patch.)
				val x0 = floor(2.0 * SystemDimensions.boundary(galaxy.system(galaxy.home))).toInt()
				for (x in (x0 shr 4) - 1..(x0 shr 4) + 1) for (z in -1..1) { cell.setChunkForced(x, z, true); forced += ChunkPos(x, z) }
				val blocks = ArrayList<BlockPos>()
				for (dx in 0..2) for (dy in 0..2) for (dz in -1..1) BlockPos(x0 + dx, dy, dz).also { cell.setBlock(it, Blocks.IRON_BLOCK.defaultBlockState(), 3); blocks += it }
				SubLevelAssemblyHelper.assembleBlocks(cell, BlockPos(x0 + 1, 1, 0), blocks, BoundingBox3i(blocks.first(), blocks.last()))
			}
			// (Where it is once Sable's placed it: a few ticks on.)
			if (tick == 8) start = SubLevelContainer.getContainer(cell)!!.allSubLevels.single().let { IPSableBridge.worldAabb(it).center }
			if (tick == 8 + FLOAT_TICKS) {
				val ships = SubLevelContainer.getContainer(cell)?.allSubLevels?.filter { !it.isRemoved }.orEmpty()
				val ship = ships.singleOrNull()
				val at = ship?.let { IPSableBridge.worldAabb(it).center }
				val v = ship?.let { RigidBodyHandle.of(it)?.getLinearVelocity(Vector3d()) }
				CreateAstronautics.LOGGER.info("Ship in space: from {} to {} in {} ticks, velocity {}", start, at, FLOAT_TICKS, v)
				for (c in forced) cell.setChunkForced(c.x, c.z, false)
				removeAll(server, made)
				assertTrue(ship != null && at != null && v != null, "${ships.size} ships in the cell, not one with a body")
				assertTrue(v!!.length() < STILL, "the ship moves at $v")
				assertTrue(at!!.distanceTo(start) < 0.5, "the ship went from $start to $at")
				succeed()
			}
		}
	}

	private companion object {
		/** How far outside the boundary the ship starts (blocks), and how fast it's flown (blocks a second). */
		const val START = 48.0
		const val SPEED = 20.0

		/** How long a ship's let be, and the speed it's still under (blocks a second). */
		const val FLOAT_TICKS = 60
		const val STILL = 0.05
	}
}
