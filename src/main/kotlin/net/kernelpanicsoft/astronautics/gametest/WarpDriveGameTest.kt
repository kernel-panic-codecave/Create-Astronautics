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
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.WarpScale
import net.kernelpanicsoft.astronautics.physics.galaxy.OrbitState
import net.kernelpanicsoft.astronautics.sable.ShipWarp
import net.kernelpanicsoft.astronautics.space.Grid
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.spacetime.SpacetimeField
import net.kernelpanicsoft.astronautics.spacetime.WarpBubbleKind
import net.kernelpanicsoft.astronautics.time.LocalClocks
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.Block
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
				assertTrue(entity.fuelled.insertItem(0, ItemStack(AstronauticsBlocks.EXOTIC_MATTER.get()), false).isEmpty && !entity.runs && entity.fuelled.insertItem(1, ItemStack(AstronauticsBlocks.EXOTIC_MATTER.get()), false).count == 1) { "It runs on exotic matter alone" }
				assertTrue(entity.fuelled.insertItem(1, ItemStack(AstronauticsBlocks.DEGENERATE_MATTER.get(), 20), false).count == 4 && entity.runs) { "It isn't fuelled as it's to be" }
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

	/**
	 * Out in space a drive carries its ship's frame, the ship at rest in it: no higher than its power takes a bubble that size; as it went before once it's
	 * let down; over into the next cell past a face, a warp going farther out there; and stopped short of the Earth, in orbit round it.
	 */
	@GameTest(template = SMALL, batch = "astronautics_warp_space", timeoutTicks = 550)
	fun GameTestHelper.carriesAFrame() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val earth = SystemDimensions.play(galaxy.system(galaxy.home)).bodies.single { it.body?.overworld == true }
		val key = SphereFrames.mapKey(galaxy.home.id, earth.path)
		val grid = Grid.scale(galaxy, key)
		val radius = SphereFrames.trueRadius(earth)
		val light = SystemDimensions.LIGHT
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		val (frame, inside) = LocalFrames.make(server, key, doubleArrayOf(20.0 * radius / grid, 0.0, 0.0), doubleArrayOf(0.0, 0.0, 900.0 / grid))
		for (x in -4..4) for (z in -4..4) inside.setChunkForced(x, z, true)
		val core = BlockPos(0, 64, 0)
		val power = core.offset(0, 2, 0)
		var ship: ServerSubLevel? = null
		var tick = 0
		fun drive() = WarpDrive.loaded(inside).firstNotNullOfOrNull { inside.getBlockEntity(it) as? WarpCoreBlockEntity }
		fun redstone(on: Boolean) = drive()!!.blockPos.above(2).let { inside.setBlock(it, (if (on) Blocks.REDSTONE_BLOCK else Blocks.GLOWSTONE).defaultBlockState(), Block.UPDATE_ALL) }
		fun speed() = frame.at(LocalFrames.now(server), r, v).let { sqrt(v.sumOf { it * it }) * Grid.scale(galaxy, frame.parent) / light }
		onEachTick {
			tick++
			if (tick == 2) {
				inside.setBlock(core, AstronauticsBlocks.WARP_CORE.get().defaultBlockState().setValue(BlockStateProperties.FACING, Direction.SOUTH), Block.UPDATE_ALL)
				val coils = WarpDrive.coils(core, Direction.Axis.Y, 1)
				for (pos in coils) inside.setBlock(pos, AstronauticsBlocks.WARP_COIL.get().defaultBlockState(), Block.UPDATE_ALL)
				inside.setBlock(power, Blocks.GLOWSTONE.defaultBlockState(), Block.UPDATE_ALL)
				ship = SubLevelAssemblyHelper.assembleBlocks(inside, core, coils + core + power, BoundingBox3i(core.offset(-1, -1, -1), core.offset(1, 2, 1)))
			}
			if (tick == 40) {
				drive()!!.setting.value = 90
				drive()!!.fill()
				redstone(true)
			}
			if (tick == 240) {
				val reach = drive()!!.reach
				val going = requireNotNull(frame.warp) { "Not at warp" }
				val still = requireNotNull(RigidBodyHandle.of(ship!!)).getLinearVelocity(Vector3d()).length()
				CreateAstronautics.LOGGER.info("Warp: at {} of {} it reaches, {} times light's speed, in {}; the ship going {} in its frame, its clock {}", going.factor, reach, speed(), frame.parent.location(), still, LocalClocks.rateAt(inside, drive()!!.blockPos))
				assertTrue(reach in 5.5..7.5 && abs(going.factor - reach) < 0.02 && abs(speed() / WarpScale.speed(reach) - 1.0) < 0.02) { "At warp ${going.factor} of $reach, ${speed()} times light's speed" }
				assertTrue(frame.parent == SystemDimensions.key(galaxy.home.id) && still < 0.5 && LocalClocks.rateAt(inside, drive()!!.blockPos) > 0.999) { "In ${frame.parent.location()}, the ship going $still in its frame" }
				// (Some ten seconds of the six hundred a bead of each lasts.)
				val spent = (0..1).map { 16.0 - drive()!!.fuel(it) }
				CreateAstronautics.LOGGER.info("Warp: {} beads of each spent", spent)
				assertTrue(spent[0] in 0.002..0.02 && spent[0] == spent[1]) { "$spent beads spent" }
				redstone(false)
			}
			if (tick == 270) {
				// (As it went by the Earth, and with that round the Sun: some 13 200 of it.)
				val going = speed() * light
				CreateAstronautics.LOGGER.info("Warp: let down, it's going {} blocks a second round the Sun", going)
				assertTrue(frame.warp == null && going in 12_000.0..15_000.0) { "Let down, it's going $going blocks a second" }
				// Just short of a face of the star's cell, looking at it.
				val cell = requireNotNull(galaxy.spaceCells.cell(galaxy.home.id))
				val face = cell.faces.maxBy { it.normal[2] }
				val on = DoubleArray(3) { k -> face.corners.sumOf { it[k] } / face.corners.size }
				val at = SpaceDimensions.toBlocks(galaxy, cell, DoubleArray(3) { on[it] - 1e-5 * face.normal[it] })
				LocalFrames.reparent(server, frame, SpaceDimensions.key(galaxy, galaxy.home.id), doubleArrayOf(at.x, at.y, at.z), DoubleArray(3))
				redstone(true)
			}
			if (tick == 420) {
				val going = requireNotNull(frame.warp) { "Not at warp" }
				CreateAstronautics.LOGGER.info("Warp: between the stars at {}, {} times as far, {} times light's speed, in {}", going.factor, going.medium, speed(), frame.parent.location())
				assertTrue(going.medium > 200.0 && SpaceDimensions.cellOf(frame.parent).let { it != null && it != galaxy.home.id }) { "In ${frame.parent.location()}, a warp ${going.medium} times as far" }
				// Now at the Earth, from rest, its warp coming up again.
				frame.warp = null
				LocalFrames.reparent(server, frame, key, doubleArrayOf(0.0, 0.0, -100.0 * radius / grid), DoubleArray(3))
			}
			if (tick < 480) return@onEachTick
			frame.at(LocalFrames.now(server), r, v)
			val orbit = OrbitState(r, v, SphereFrames.gm(earth) / (grid * grid * grid))
			for (x in -4..4) for (z in -4..4) inside.setChunkForced(x, z, false)
			LocalFrames.remove(server, frame.id)
			CreateAstronautics.LOGGER.info("Warp: stopped {} to {} radii from the Earth's middle", orbit.periapsis * grid / radius, orbit.apoapsis * grid / radius)
			assertTrue(frame.warp == null && frame.parent == key && orbit.periapsis * grid > 1.1 * radius && orbit.apoapsis * grid < 1.2 * radius) { "Run at the Earth, it's ${orbit.periapsis * grid / radius} to ${orbit.apoapsis * grid / radius} radii from its middle" }
			succeed()
		}
	}
}
