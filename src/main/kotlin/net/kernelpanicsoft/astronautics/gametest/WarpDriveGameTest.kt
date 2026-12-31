package net.kernelpanicsoft.astronautics.gametest


import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason
import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.content.warp.WarpCoilBlock
import net.kernelpanicsoft.astronautics.content.warp.WarpCoreBlockEntity
import net.kernelpanicsoft.astronautics.content.warp.WarpDrive
import net.kernelpanicsoft.astronautics.physics.WarpScale
import net.kernelpanicsoft.astronautics.sable.ShipWarp
import net.kernelpanicsoft.astronautics.spacetime.SpacetimeField
import net.kernelpanicsoft.astronautics.spacetime.WarpBubbleKind
import net.kernelpanicsoft.astronautics.time.LocalClocks
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.kernelpanicsoft.astronautics.spacetime.ofKind
import org.joml.Vector3d
import kotlin.math.abs
import kotlin.math.sqrt

/** The warp drive: of as many tiers as its core has coils over and under it, set on that, throttled by redstone. */
@Suppress("unused")
class WarpDriveGameTest {
	/** Tiers of coils over and under its core make a drive, each only on the ones before it; along whichever axis, but never the way it goes. */
	@GameTest(template = MEDIUM, batch = "astronautics_warp", timeoutTicks = 200)
	fun GameTestHelper.formsSetsAndThrottles() {
		val core = BlockPos(6, 6, 6)
		val coil = AstronauticsBlocks.WARP_COIL.get().defaultBlockState()
		setBlock(core, AstronauticsBlocks.WARP_CORE.get().defaultBlockState().setValue(BlockStateProperties.FACING, Direction.NORTH))
		val first = WarpDrive.layer(core, Direction.Axis.Y, 1)
		val second = WarpDrive.layer(core, Direction.Axis.Y, 2)
		for (pos in first.drop(1) + second) setBlock(pos, coil)
		var stage = 0
		var tick = 0
		onEachTick {
			tick++
			// (Its core's taken away at the last.)
			val entity by lazy { getBlockEntity<WarpCoreBlockEntity>(core) }
			fun formed(places: List<BlockPos>) = places.count { getBlockState(it).let { s -> s.block is WarpCoilBlock && s.getValue(WarpDrive.FORMED) } }
			when (stage) {
				0 -> if (tick == 25) {
					assertTrue(!entity.formed && formed(first + second) == 0) { "Formed with a coil missing" }
					setBlock(first.first(), coil)
					stage = 1
				}
				1 -> if (tick == 50) {
					assertTrue(entity.tier == 2 && entity.axis == Direction.Axis.Y && formed(first + second) == first.size + second.size) { "Whole, it's of ${entity.tier} tiers along ${entity.axis}, ${formed(first + second)} coils in it" }
					entity.setting.value = 45
					assertTrue(entity.maxWarp == 4.5 && entity.warp == 0.0) { "Unpowered: max ${entity.maxWarp}, warp ${entity.warp}" }
					// A redstone block against a coil: full throttle.
					setBlock(core.offset(0, 3, 0), Blocks.REDSTONE_BLOCK)
					stage = 2
				}
				2 -> if (tick == 75) {
					assertTrue(entity.signal == 15 && entity.warp == 4.5) { "Powered: signal ${entity.signal}, warp ${entity.warp}" }
					assertTrue(abs(entity.speed - WarpScale.speed(4.5)) < 1e-9) { "Speed ${entity.speed} c" }
					setBlock(second.last(), Blocks.AIR)
					stage = 3
				}
				3 -> if (tick == 100) {
					assertTrue(entity.tier == 1 && formed(first) == first.size && formed(second) == 0) { "With one of its second tier's coils gone, it's of ${entity.tier} tiers, ${formed(second)} of those in it" }
					setBlock(first.last(), Blocks.AIR)
					stage = 4
				}
				4 -> if (tick == 125) {
					assertTrue(!entity.formed && entity.maxWarp == 0.0 && formed(first) == 0) { "Still formed with a coil gone" }
					// Lying down, across the way it goes; along it, nothing.
					for (pos in first) setBlock(pos, Blocks.AIR)
					for (pos in WarpDrive.layer(core, Direction.Axis.X, 1)) setBlock(pos, coil)
					stage = 5
				}
				5 -> if (tick == 150) {
					assertTrue(entity.tier == 1 && entity.axis == Direction.Axis.X) { "Lying, it's of ${entity.tier} tiers along ${entity.axis}" }
					setBlock(core, Blocks.AIR)
					stage = 6
				}
				6 -> if (tick == 155) {
					assertTrue(formed(WarpDrive.layer(core, Direction.Axis.X, 1)) == 0) { "Its core gone, its coils are still a drive's" }
					succeed()
				}
			}
		}
	}

	/** A compact drive runs with no coils, at modest warp at the most. */
	@GameTest(template = MEDIUM, batch = "astronautics_warp", timeoutTicks = 60)
	fun GameTestHelper.compactDrive() {
		val at = BlockPos(6, 3, 6)
		setBlock(at, AstronauticsBlocks.COMPACT_WARP_DRIVE.get().defaultBlockState())
		setBlock(at.above(), Blocks.REDSTONE_BLOCK)
		runAfterDelay(25) {
			val entity = getBlockEntity<WarpCoreBlockEntity>(at)
			entity.setting.setValue(90)
			assertTrue(entity.formed && entity.signal == 15 && entity.warp == 3.0) { "Formed ${entity.formed}, signal ${entity.signal}, warp ${entity.warp}" }
			succeed()
		}
	}

	/**
	 * A ship carrying a running drive (warp 1, facing east) is carried east, spooling up, inside a warp bubble round it,
	 * its clock slowed by its own motion through the bubble alone.
	 */
	@GameTest(template = MEDIUM, batch = "astronautics_warp_ship", timeoutTicks = 100)
	fun GameTestHelper.carriesAShip() {
		keepChunksLoaded()
		clearHoles()
		val core = BlockPos(5, 5, 5)
		// Facing east, along the test's longest clear run (it's walled in: blocks stop a warp ship as any other).
		setBlock(core, AstronauticsBlocks.WARP_CORE.get().defaultBlockState().setValue(BlockStateProperties.FACING, Direction.EAST))
		val shell = WarpDrive.coils(core, Direction.Axis.Y, 1)
		for (pos in shell) setBlock(pos, AstronauticsBlocks.WARP_COIL.get().defaultBlockState())
		setBlock(core.offset(0, 2, 0), Blocks.REDSTONE_BLOCK)
		var ship: ServerSubLevel? = null
		var tick = 0
		// When the drive was first seen running aboard (the spool starts then).
		var running = -1
		onEachTick {
			tick++
			if (tick == 25) {
				val entity = getBlockEntity<WarpCoreBlockEntity>(core)
				assertTrue(entity.formed && entity.signal == 15) { "Drive formed ${entity.formed}, signal ${entity.signal}" }
				entity.setting.value = 10
				val blocks = (shell + core + core.offset(0, 2, 0)).map(::absolutePos)
				val bounds = BoundingBox3i(absolutePos(core.offset(-1, -1, -1)), absolutePos(core.offset(1, 2, 1)))
				ship = SubLevelAssemblyHelper.assembleBlocks(level as ServerLevel, absolutePos(core), blocks, bounds)
			}
			if (ship != null && running < 0 && ShipWarp.drives(level).isNotEmpty()) running = tick
			assertTrue(tick < 90 || running >= 0) { "No warp drive running aboard the ship" }
			if (running >= 0 && tick == running + 30) {
				val ship = ship!!
				val handle = requireNotNull(RigidBodyHandle.of(ship))
				val v = handle.getLinearVelocity(Vector3d())
				val c = AstronauticsConfig.speedOfLight(level.dimension())
				val drives = ShipWarp.drives(level)
				CreateAstronautics.LOGGER.info("Warp ship: velocity {} ({} c), drives {}", v, v.length() / c, drives.map { "${it.direction} ${it.speed}" })
				assertTrue(drives.size == 1) { "${drives.size} warp drives aboard ships" }
				// A second and a half of a ten-second spool to warp 1: 15% of its speed, the way its drive faces.
				val target = WarpScale.speed(1.0) * c
				val along = v.dot(drives[0].direction)
				assertTrue(along > 0.1 * target && along < 0.2 * target) { "Ship at $along blocks/s along its drive, expected about 15% of $target" }
				val bubbles = SpacetimeField.fieldSources(level).ofKind(WarpBubbleKind)
				assertTrue(bubbles.size == 1 && bubbles[0].radius(ship.logicalPose().transformPosition(Vector3d(ship.plot.boundingBox.minX() + 1.5, ship.plot.boundingBox.minY() + 1.5, ship.plot.boundingBox.minZ() + 1.5))) < 0.9) {
					"Bubbles ${bubbles.size}, the ship's middle not inside"
				}
				val box = ship.plot.boundingBox
				val rate = LocalClocks.rateAt(level, BlockPos(box.minX(), box.minY(), box.minZ()))
				// Only its motion through the bubble (any drift) slows its clock, not the bubble's.
				val through = Vector3d(v).sub(Vector3d(drives[0].direction).mul(v.dot(drives[0].direction)))
				val expected = sqrt(1.0 - through.lengthSquared() / (c * c))
				assertTrue(abs(rate - expected) < 0.03) { "A warp ship's clock runs at $rate, expected $expected (its own motion through the bubble alone)" }
				SubLevelContainer.getContainer(level as ServerLevel)?.removeSubLevel(ship, SubLevelRemovalReason.REMOVED)
				succeed()
			}
		}
	}
}
