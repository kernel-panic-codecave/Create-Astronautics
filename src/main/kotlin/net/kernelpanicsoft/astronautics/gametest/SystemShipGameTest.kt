package net.kernelpanicsoft.astronautics.gametest

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.BoundaryPatches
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
	 * A ship (a 3 × 3 × 3 block of iron) put in home's cell [START] blocks outside its system's boundary, flown at the
	 * star at [SPEED] blocks a second (its velocity held so each tick, as a pilot would): a patch is put under it, and it
	 * crosses: it's then in the system's dimension, inside the boundary, none left in the cell. Flown back out: in the
	 * cell again. (Home's cell and system as an earlier run may have left them are removed first; what's made is removed
	 * before anything's judged.)
	 */
	// (Not required until local frames carry ships across: the boundary's now ~10⁶ blocks out, where Sable can't move a
	// ship, its Rapier positions 32-bit; docs/space.md.)
	@GameTest(template = SMALL, batch = "relativity_space_ships", timeoutTicks = 1000, required = false)
	fun GameTestHelper.shipCrossesSystemBoundary() {
		val server = level.server
		val made = ArrayList<ResourceKey<Level>>()
		val forced = ArrayList<Pair<ServerLevel, ChunkPos>>()
		lateinit var cell: ServerLevel
		lateinit var system: ServerLevel
		var r = 0.0
		var tick = 0
		var stage = 0
		var sawPatch = false
		var failure: String? = null

		fun ships(l: ServerLevel) = SubLevelContainer.getContainer(l)?.allSubLevels?.filter { !it.isRemoved }.orEmpty()

		/** [ship]'s velocity held at [vx] blocks a second along x (an impulse: its mass times the change). */
		fun fly(ship: ServerSubLevel, vx: Double) {
			val handle = RigidBodyHandle.of(ship) ?: return
			val mass = ship.massTracker.takeUnless { it.isInvalid }?.mass ?: return
			val v = handle.getLinearVelocity(Vector3d())
			handle.applyLinearAndAngularImpulse(Vector3d(vx - v.x, -v.y, -v.z).mul(mass), Vector3d(), true)
		}

		fun finish() {
			for ((l, c) in forced) l.setChunkForced(c.x, c.z, false)
			forced.clear()
			removeAll(server, made)
		}

		onEachTick {
			tick++
			if (stage == 3) {
				for (key in made) if (server.getLevel(key) != null) failure = (failure?.let { "$it; " } ?: "") + "${key.location()} wasn't removed"
				assertTrue(failure == null, failure ?: "")
				succeed()
				return@onEachTick
			}
			if (tick > 900) {
				failure = "the ship didn't cross (stage $stage): cell ${ships(cell).size}, system ${ships(system).size}, patch seen: $sawPatch"
				finish()
				stage = 3
				return@onEachTick
			}
			if (tick == 1) clearHomeSystem(server)
			if (tick == 3) {
				val galaxy = GalaxyWorld.of(server)
				val id = galaxy.home.id
				cell = SpaceDimensions.level(server, galaxy, id)
				made += cell.dimension()
				r = SystemDimensions.boundary(galaxy.system(galaxy.home))
				SystemDimensions.approach(cell, Vec3(2.0 * r, 0.0, 0.0))
				system = server.getLevel(SystemDimensions.key(id))!!
				made += system.dimension()
				// (The path's chunks loaded in both: no player's near.)
				val x0 = floor(r + START).toInt()
				for (l in listOf(cell, system)) for (x in ((x0 - 2 * START.toInt()) shr 4)..((x0 + 8) shr 4)) for (z in -1..1) {
					l.setChunkForced(x, z, true)
					forced += l to ChunkPos(x, z)
				}
				val blocks = ArrayList<BlockPos>()
				for (dx in 0..2) for (dy in 0..2) for (dz in -1..1) BlockPos(x0 + dx, dy, dz).also { cell.setBlock(it, Blocks.IRON_BLOCK.defaultBlockState(), 3); blocks += it }
				SubLevelAssemblyHelper.assembleBlocks(cell, BlockPos(x0 + 1, 1, 0), blocks, BoundingBox3i(blocks.first(), blocks.last()))
			}
			if (tick <= 3) return@onEachTick
			if (BoundaryPatches.patches(cell).isNotEmpty()) sawPatch = true
			val inCell = ships(cell)
			val inSystem = ships(system)
			if (tick % 20 == 0) CreateAstronautics.LOGGER.info("Ship crossing (stage {}): cell {}, system {}, patches {}/{}", stage,
				inCell.map { IPSableBridge.worldAabb(it).center }, inSystem.map { IPSableBridge.worldAabb(it).center },
				BoundaryPatches.patches(cell).size, BoundaryPatches.patches(system).size)
			when (stage) {
				0 -> {
					(inCell + inSystem).forEach { fly(it, -SPEED) }
					val there = inSystem.firstOrNull() ?: return@onEachTick
					val at = IPSableBridge.worldAabb(there).center
					if (inCell.isNotEmpty() || at.length() > r - 4.0) return@onEachTick
					CreateAstronautics.LOGGER.info("Ship crossing: in the system at {} ({} from the star, boundary {})", at, at.length(), r)
					if (!sawPatch) failure = "no patch was put under the ship"
					stage = 1
				}
				1 -> {
					(inCell + inSystem).forEach { fly(it, SPEED) }
					val back = inCell.firstOrNull() ?: return@onEachTick
					val at = IPSableBridge.worldAabb(back).center
					if (inSystem.isNotEmpty() || at.length() < r + 4.0) return@onEachTick
					CreateAstronautics.LOGGER.info("Ship crossing: back in the cell at {}", at)
					finish()
					stage = 3
				}
			}
		}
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
