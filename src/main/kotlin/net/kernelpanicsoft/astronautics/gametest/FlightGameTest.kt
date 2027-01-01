package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.content.flight.AntigravityDriveBlockEntity
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity
import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock
import com.simibubi.create.AllBlocks
import net.kernelpanicsoft.astronautics.time.LocalClocks
import net.kernelpanicsoft.astronautics.content.flight.ThrusterKind
import net.kernelpanicsoft.astronautics.content.flight.ImpulseDrive
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import net.minecraft.server.MinecraftServer
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData
import net.kernelpanicsoft.astronautics.physics.galaxy.Transfers
import net.kernelpanicsoft.astronautics.physics.galaxy.Conic
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.Falling
import net.kernelpanicsoft.astronautics.content.flight.plan.Voyages
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.level.GameType
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.item.ItemStack
import net.minecraft.world.InteractionHand
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason
import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.content.flight.Gimbals
import net.kernelpanicsoft.astronautics.content.flight.ShipThruster
import net.kernelpanicsoft.astronautics.content.flight.ThrusterBlock
import net.kernelpanicsoft.astronautics.content.flight.ThrusterBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.ShipParts
import net.kernelpanicsoft.astronautics.content.flight.Flight
import net.kernelpanicsoft.astronautics.content.flight.FlightMark
import net.kernelpanicsoft.astronautics.content.flight.GyroscopeBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.ImpulseEngineBlock
import net.kernelpanicsoft.astronautics.content.flight.MultiblockMain
import net.kernelpanicsoft.astronautics.content.flight.PilotInput
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlChannel
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlChannels
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlModuleItem
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlModules
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlPanelBlock
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlPanelBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.panel.PanelSlot
import net.kernelpanicsoft.astronautics.content.flight.panel.ShipPanels
import com.mojang.authlib.GameProfile
import com.simibubi.create.AllItems
import net.neoforged.neoforge.common.util.FakePlayerFactory
import java.util.UUID
import net.kernelpanicsoft.astronautics.content.warp.WarpCoreBlockEntity
import net.kernelpanicsoft.astronautics.content.warp.WarpDrive
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.block.DirectionalBlock
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.StairsShape
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.item.Items
import org.joml.Quaterniond
import org.joml.Vector3d
import kotlin.math.PI
import kotlin.math.abs
import org.joml.Vector3f
import kotlin.math.max
import kotlin.math.floor
import net.kernelpanicsoft.astronautics.content.flight.plan.Arrivals
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputerBlock
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputerBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputers
import net.kernelpanicsoft.astronautics.physics.galaxy.Burn
import net.kernelpanicsoft.astronautics.physics.galaxy.Trajectory
import net.kernelpanicsoft.astronautics.physics.galaxy.OrbitState
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.ShipMotion
import net.kernelpanicsoft.astronautics.space.TimeWarp
import net.kernelpanicsoft.astronautics.content.survey.SatelliteBlockEntity
import net.kernelpanicsoft.astronautics.map.Constellations
import net.kernelpanicsoft.astronautics.map.Satellites
import net.kernelpanicsoft.astronautics.physics.galaxy.Constellation
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.Grid
import kotlin.math.pow
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Ships flown from their control panels (FlightPhysics): a stone platform with a hydrogen thruster at its back pushing it
 * forward, a gyroscope and a panel facing north, flown by its settings and by hands as its pilot's would be. And the panels
 * themselves: their corners, slots and modules, and one ship's all set as one.
 */
@Suppress("unused")
class FlightGameTest {
	/**
	 * A ship like [buildShip]'s, built in [level] round [origin] (its stone platform's corner): with [rcs], RCS
	 * blocks on its sides, top and bottom too, pushing each way along each of its axes.
	 */
	internal fun buildShipIn(level: ServerLevel, origin: BlockPos, rcs: Boolean, vararg more: BlockPos, engine: Block = AstronauticsBlocks.HYDROGEN_THRUSTER.get()): ServerSubLevel {
		val placed = HashMap<BlockPos, BlockState>()
		fun at(x: Int, y: Int, z: Int) = origin.offset(x, y, z)
		fun thruster(nozzle: Direction) = engine.defaultBlockState().setValue(DirectionalBlock.FACING, nozzle)
		fun jet(off: Direction) = AstronauticsBlocks.RCS_JET.get().defaultBlockState().setValue(DirectionalBlock.FACING, off)
		for (x in 0..2) for (z in 0..2) placed[at(x, 0, z)] = Blocks.STONE.defaultBlockState()
		placed[at(1, 0, 3)] = thruster(Direction.SOUTH)
		placed[at(0, 1, 1)] = AstronauticsBlocks.GYROSCOPE.get().defaultBlockState()
		placed[at(1, 1, 1)] = AstronauticsBlocks.CONTROL_PANEL.get().defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.NORTH)
		if (rcs) {
			placed[at(2, 1, 0)] = jet(Direction.NORTH); placed[at(2, 1, 2)] = jet(Direction.SOUTH)
			placed[at(0, 1, 0)] = jet(Direction.WEST); placed[at(2, 1, 1)] = jet(Direction.EAST)
			placed[at(0, 1, 2)] = jet(Direction.UP); placed[at(1, -1, 1)] = jet(Direction.DOWN)
		}
		for ((pos, state) in placed) level.setBlock(pos, state, Block.UPDATE_ALL)
		val all = (placed.keys + more).toMutableList()
		for ((pos, state) in placed) (state.block as? MultiblockMain)?.let { main ->
			main.build(level, pos, state)
			all += main.spaces(pos, state)
		}
		val min = BlockPos(all.minOf { it.x }, all.minOf { it.y }, all.minOf { it.z })
		val max = BlockPos(all.maxOf { it.x }, all.maxOf { it.y }, all.maxOf { it.z })
		return SubLevelAssemblyHelper.assembleBlocks(level, at(1, 0, 1), all, BoundingBox3i(min, max))
	}

	/** A compact antigravity drive on a motor turning it as fast as can be, on the platform of a ship to be built round [origin]; and [ballast] blocks a side under it. */
	private fun drive(level: ServerLevel, origin: BlockPos, ballast: Int = 0): Array<BlockPos> {
		val motor = origin.offset(1, 1, 2)
		val drive = motor.above()
		level.setBlock(motor, AllBlocks.CREATIVE_MOTOR.get().defaultBlockState().setValue(DirectionalKineticBlock.FACING, Direction.UP), Block.UPDATE_ALL)
		(level.getBlockEntity(motor) as SmartBlockEntity).getBehaviour(ScrollValueBehaviour.TYPE)!!.setValue(256)
		level.setBlock(drive, AstronauticsBlocks.COMPACT_ANTIGRAVITY_DRIVE.get().defaultBlockState(), Block.UPDATE_ALL)
		val under = (0 until ballast).flatMap { x -> (0 until ballast).map { z -> origin.offset(1 + x - ballast / 2, -1, 1 + z - ballast / 2) } }
		for (at in under) level.setBlock(at, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL)
		return (under + motor + drive).toTypedArray()
	}

	/** A ship at [origin] with an engine, a gyroscope, an antigravity drive that lifts it and a computer to fly it (TripsGameTest). */
	internal fun hoverer(level: ServerLevel, origin: BlockPos): ServerSubLevel {
		val computer = origin.offset(2, 1, 1)
		level.setBlock(computer, AstronauticsBlocks.FLIGHT_COMPUTER.get().defaultBlockState().setValue(FlightComputerBlock.PROGRAM, 1), Block.UPDATE_ALL)
		return buildShipIn(level, origin, false, computer, *drive(level, origin))
	}

	private fun GameTestHelper.buildShip(gyroscope: Boolean = true): ServerSubLevel {
		keepChunksLoaded()
		val level = level as ServerLevel
		val placed = HashMap<BlockPos, BlockState>()
		// (In the middle of the template, well above it: its 10 tall box is closed on top, and a ship resting there
		// holds still sideways by friction.)
		fun at(x: Int, y: Int, z: Int) = BlockPos(x + 8, y + 6, z + 8)
		fun thruster(nozzle: Direction) = AstronauticsBlocks.HYDROGEN_THRUSTER.get().defaultBlockState().setValue(DirectionalBlock.FACING, nozzle)
		for (x in 0..2) for (z in 0..2) placed[at(x, 12, z)] = Blocks.STONE.defaultBlockState()
		placed[at(1, 12, 3)] = thruster(Direction.SOUTH)
		if (gyroscope) placed[at(0, 13, 1)] = AstronauticsBlocks.GYROSCOPE.get().defaultBlockState()
		placed[at(1, 13, 1)] = AstronauticsBlocks.CONTROL_PANEL.get().defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.NORTH)
		for ((pos, state) in placed) setBlock(pos, state)
		val absolute = placed.keys.map(::absolutePos).toMutableList()
		// (Thrusters fill their footprints, as placing them would.)
		for ((pos, state) in placed) (state.block as? MultiblockMain)?.let { main ->
			main.build(level, absolutePos(pos), state)
			absolute += main.spaces(absolutePos(pos), state)
		}
		val min = BlockPos(absolute.minOf { it.x }, absolute.minOf { it.y }, absolute.minOf { it.z })
		val max = BlockPos(absolute.maxOf { it.x }, absolute.maxOf { it.y }, absolute.maxOf { it.z })
		val ship = SubLevelAssemblyHelper.assembleBlocks(level, absolutePos(at(1, 12, 1)), absolute, BoundingBox3i(min, max))
		return ship
	}

	private fun GameTestHelper.remove(ship: ServerSubLevel) {
		if (!ship.isRemoved) SubLevelContainer.getContainer(level as ServerLevel)?.removeSubLevel(ship, SubLevelRemovalReason.REMOVED)
	}

	private fun handle(ship: ServerSubLevel) = requireNotNull(RigidBodyHandle.of(ship)) { "Ship has no physics body" }

	/** Sets [ship]'s controls, as its panel would. */
	private fun set(level: ServerLevel, ship: ServerSubLevel, vararg settings: Pair<ControlChannel, Float>) {
		val panel = Flight.loaded(level).first { PilotInput.shipAt(level, it) == ship.uniqueId && level.getBlockEntity(it) is ControlPanelBlockEntity }
		for ((channel, value) in settings) ShipPanels.set(level, panel, channel, value)
	}

	private val throttle get() = ControlChannels.THROTTLE.get()
	private val rcsJets get() = ControlChannels.RCS.get()
	private val dampeners get() = ControlChannels.DAMPENERS.get()

	/** Flies [ship], set as [settings], with [input] (its panel's frame) each tick for [ticks], then [check]. */
	private fun GameTestHelper.fly(ship: ServerSubLevel, input: PilotInput, ticks: Int, vararg settings: Pair<ControlChannel, Float>, check: () -> Unit) {
		var tick = 0
		onEachTick {
			tick++
			// (Its panel's known the tick after it's put together.)
			if (tick == 2) set(level as ServerLevel, ship, *settings)
			Flight.setControls(ship.uniqueId, PilotInput.toShip(Direction.NORTH, input, level.gameTime))
			if (tick == ticks) {
				try {
					check()
					succeed()
				} finally {
					remove(ship)
				}
			}
		}
	}

	/** A large thruster fills its 3 x 3 x 3; breaking any of it breaks all of it, and a full space refuses it. */
	@GameTest(template = MEDIUM, batch = "astronautics_flight_multiblock", timeoutTicks = 40)
	fun GameTestHelper.largeThrusterIsOneBlock() {
		val level = level as ServerLevel
		val block = AstronauticsBlocks.LARGE_HYDROGEN_THRUSTER.get()
		val state = block.defaultBlockState().setValue(DirectionalBlock.FACING, Direction.EAST)
		val main = absolutePos(BlockPos(4, 4, 4))
		assertTrue(block.fits(level, main, state)) { "Large thruster doesn't fit in open air" }
		level.setBlock(main, state, Block.UPDATE_ALL)
		block.build(level, main, state)
		val spaces = block.spaces(main, state)
		assertTrue(spaces.size == 26) { "Large thruster fills ${spaces.size} spaces besides its own" }
		assertTrue(spaces.all { level.getBlockState(it).`is`(AstronauticsBlocks.BOUNDING.get()) }) { "Large thruster's spaces aren't all bounding blocks" }
		level.setBlock(main.above(3), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL)
		assertTrue(!block.fits(level, main.above(2), state)) { "Large thruster fits overlapping stone" }
		// (A small thruster's nozzle space: taken, but passable, as Space Engineers' overhang.)
		val small = AstronauticsBlocks.HYDROGEN_THRUSTER.get()
		val smallState = small.defaultBlockState().setValue(DirectionalBlock.FACING, Direction.UP)
		val smallAt = absolutePos(BlockPos(12, 2, 12))
		level.setBlock(smallAt, smallState, Block.UPDATE_ALL)
		small.build(level, smallAt, smallState)
		val nozzle = small.spaces(smallAt, smallState).single()
		assertTrue(level.getBlockState(nozzle).`is`(AstronauticsBlocks.BOUNDING.get())) { "Small thruster's nozzle space isn't taken" }
		assertTrue(level.getBlockState(nozzle).getCollisionShape(level, nozzle).isEmpty) { "Small thruster's nozzle space collides" }
		assertTrue(!level.getBlockState(smallAt).getCollisionShape(level, smallAt).isEmpty) { "Small thruster's casing doesn't collide" }
		// (A small turbine fills both its spaces: both solid.)
		val turbine = AstronauticsBlocks.ATMOSPHERIC_THRUSTER.get()
		val turbineAt = absolutePos(BlockPos(15, 2, 12))
		level.setBlock(turbineAt, turbine.defaultBlockState().setValue(DirectionalBlock.FACING, Direction.UP), Block.UPDATE_ALL)
		turbine.build(level, turbineAt, level.getBlockState(turbineAt))
		val duct = turbine.spaces(turbineAt, level.getBlockState(turbineAt)).single()
		assertTrue(!level.getBlockState(duct).getCollisionShape(level, duct).isEmpty) { "Small turbine's second space doesn't collide" }
		level.destroyBlock(spaces.first { it.y == main.y + 1 }, false)
		assertTrue(level.getBlockState(main).isAir) { "Breaking a large thruster's space left its main block" }
		assertTrue(spaces.all { level.getBlockState(it).isAir }) { "Breaking a large thruster's space left others standing" }
		succeed()
	}

	/** An RCS block stands on whichever face it's put on, its four nozzles along it, each firing alone and pushing its own way. */
	@GameTest(template = MEDIUM, batch = "astronautics_flight_rcs", timeoutTicks = 40)
	fun GameTestHelper.rcsPushesFourWays() {
		val level = level as ServerLevel
		val middle = BlockPos(8, 8, 8)
		setBlock(middle, Blocks.STONE)
		val player = makeMockPlayer(GameType.CREATIVE)
		for (face in Direction.entries) {
			val stack = ItemStack(AstronauticsBlocks.RCS_JET_ITEM.get())
			player.setItemInHand(InteractionHand.MAIN_HAND, stack)
			val at = absolutePos(middle)
			val hit = BlockHitResult(Vec3.atCenterOf(at).relative(face, 0.5), face, at, false)
			stack.useOn(UseOnContext(level, player, InteractionHand.MAIN_HAND, stack, hit))
			val jet = level.getBlockEntity(at.relative(face)) as? ThrusterBlockEntity
			assertTrue(jet != null && jet.blockState.getValue(DirectionalBlock.FACING) == face) { "An RCS block put on a block's $face stands ${jet?.blockState}" }
			val nozzles = ShipParts().also(jet!!::addTo).thrusters
			val ways = nozzles.map { Direction.getNearest(it.direction.x, it.direction.y, it.direction.z) }
			assertTrue(ways.toSet() == Direction.entries.filter { it.axis != face.axis }.toSet() && ways.size == 4) { "On a block's $face it pushes $ways" }
			nozzles[2].entity.fire(0.5)
			assertTrue((0..3).map(jet::throttle) == listOf(0.0, 0.0, 0.5, 0.0)) { "One nozzle fired: ${(0..3).map(jet::throttle)}" }
			assertTrue(jet.nozzleDirection(2) == ways[2].opposite) { "Its nozzle points ${jet.nozzleDirection(2)}, pushing ${ways[2]}" }
		}
		succeed()
	}

	/** A large thruster used on a block's top: it sits on it (main block two up, its 3 x 3 x 3 all filled), not refused. */
	@GameTest(template = MEDIUM, batch = "astronautics_flight_place", timeoutTicks = 40)
	fun GameTestHelper.largeThrusterPlacesAgainstWhatsClicked() {
		val level = level as ServerLevel
		val ground = BlockPos(10, 2, 10)
		setBlock(ground, Blocks.STONE)
		val player = makeMockPlayer(GameType.CREATIVE)
		val stack = ItemStack(AstronauticsBlocks.LARGE_HYDROGEN_THRUSTER_ITEM.get())
		player.setItemInHand(InteractionHand.MAIN_HAND, stack)
		val at = absolutePos(ground)
		val hit = BlockHitResult(Vec3.atCenterOf(at).add(0.0, 0.5, 0.0), Direction.UP, at, false)
		val result = stack.useOn(UseOnContext(level, player, InteractionHand.MAIN_HAND, stack, hit))
		val main = at.above(2)
		assertTrue(result.consumesAction()) { "Using a large thruster on a block's top did nothing ($result)" }
		assertTrue(level.getBlockState(main).`is`(AstronauticsBlocks.LARGE_HYDROGEN_THRUSTER.get())) { "Large thruster isn't two above what was clicked: ${level.getBlockState(main)}" }
		val block = AstronauticsBlocks.LARGE_HYDROGEN_THRUSTER.get()
		assertTrue(block.spaces(main, level.getBlockState(main)).all { level.getBlockState(it).`is`(AstronauticsBlocks.BOUNDING.get()) }) { "Placed large thruster's spaces aren't all filled" }
		succeed()
	}

	/** A block used on a gyroscope styles it (taken in); used again sneaking, empty handed, it's given back. */
	@GameTest(template = MEDIUM, batch = "astronautics_flight_copycat", timeoutTicks = 40)
	fun GameTestHelper.partsStyleAsOtherBlocks() {
		val level = level as ServerLevel
		val at = absolutePos(BlockPos(10, 2, 10))
		level.setBlock(at, AstronauticsBlocks.GYROSCOPE.get().defaultBlockState(), Block.UPDATE_ALL)
		val player = makeMockPlayer(GameType.SURVIVAL)
		val bricks = ItemStack(Blocks.BRICKS, 2)
		player.setItemInHand(InteractionHand.MAIN_HAND, bricks)
		val hit = BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false)
		level.getBlockState(at).useItemOn(bricks, level, player, InteractionHand.MAIN_HAND, hit)
		val part = level.getBlockEntity(at) as GyroscopeBlockEntity
		assertTrue(part.material == Blocks.BRICKS.defaultBlockState()) { "Gyroscope styled as ${part.material}, not bricks" }
		assertTrue(bricks.count == 1) { "Styling took ${2 - bricks.count} bricks, not one" }
		// (The brick left over stowed, the hand emptied to take it back.)
		player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY)
		player.inventory.placeItemBackInInventory(bricks)
		player.isShiftKeyDown = true
		level.getBlockState(at).useItemOn(ItemStack.EMPTY, level, player, InteractionHand.MAIN_HAND, hit)
		assertTrue(part.material == null) { "Gyroscope still styled as ${part.material}" }
		assertTrue(player.inventory.countItem(Items.BRICKS) == 2) { "The brick wasn't given back (${player.inventory.countItem(Items.BRICKS)} held)" }
		succeed()
	}

	/** A ship yawed: its gyroscope gives its turn about the ship's upright axis, more than about the others, and says which way. */
	@GameTest(template = MEDIUM, batch = "astronautics_flight_wheels", timeoutTicks = 60)
	fun GameTestHelper.gyroscopeSaysWhichAxisItTurns() {
		clearHoles()
		val ship = buildShip()
		var most = Vector3f()
		var tick = 0
		onEachTick {
			val level = level as ServerLevel
			Flight.setControls(ship.uniqueId, PilotInput.toShip(Direction.NORTH, PilotInput(Vector3d(), Vector3d(0.0, 1.0, 0.0)), level.gameTime))
			val wheel = Flight.loaded(level).filter { ship.plot.contains(Vec3.atCenterOf(it)) }.firstNotNullOfOrNull { level.getBlockEntity(it) as? GyroscopeBlockEntity }
			if (wheel != null && abs(wheel.effort.y()) > abs(most.y)) most = Vector3f(wheel.effort)
			if (++tick == 30) {
				remove(ship)
				// (Nose right is clockwise from above: about down.)
				assertTrue(most.y < -0.1f) { "A ship yawed right had its gyroscope give $most" }
				assertTrue(abs(most.y) > 2f * max(abs(most.x), abs(most.z))) { "A ship yawed had its gyroscope give more about other axes: $most" }
				succeed()
			}
		}
	}

	/**
	 * Dampeners on, no input, and no RCS jets: it doesn't hold itself up. The dampeners fire the RCS jets alone (a fine
	 * hold, for docking and landing); a ship's main thrust is its pilot's, so it falls.
	 */
	@GameTest(template = MEDIUM, batch = "astronautics_flight_hover", timeoutTicks = 120)
	fun GameTestHelper.dampenersDontHoverOnMainThrusters() {
		clearHoles()
		val ship = buildShip()
		val start = ship.logicalPose().transformPosition(Vector3d(ship.massTracker.centerOfMass ?: Vector3d()))
		fly(ship, PilotInput(Vector3d(), Vector3d()), 60, dampeners to 1f) {
			val now = ship.logicalPose().transformPosition(Vector3d(ship.massTracker.centerOfMass ?: Vector3d()))
			assertTrue(now.y - start.y < -1.0) { "A ship with no RCS jets held itself up on its dampeners (moved ${now.y - start.y} blocks)" }
		}
	}

	/** Switched on, an antigravity drive holds its ship up with nothing else; its pilot raises and lowers it; not turned, or off, it falls. */
	@GameTest(template = MEDIUM, batch = "astronautics_flight_antigravity", timeoutTicks = 400)
	fun GameTestHelper.antigravityCarriesItsShip() {
		clearHoles()
		keepChunksLoaded()
		val level = level as ServerLevel
		val origin = absolutePos(BlockPos(8, 24, 8))
		val ship = buildShipIn(level, origin, false, *drive(level, origin))
		val on = ControlChannels.ANTIGRAVITY.get()
		fun drive() = Flight.loaded(level).firstNotNullOf { at -> (level.getBlockEntity(at) as? AntigravityDriveBlockEntity)?.takeIf { PilotInput.shipAt(level, at) == ship.uniqueId } }
		fun rising() = handle(ship).getLinearVelocity(Vector3d()).y
		fun high() = ship.logicalPose().position().y()
		var tick = 0
		var held = 0.0
		var steady = 0
		var was = 0.0
		onEachTick {
			// (From 20 on once it's held, and still: it hangs where it was built till its chunks are ready, then falls while its shaft's coming up to speed.)
			if (tick == 20 && steady < 10) steady = if (abs(drive().speed) == 256f && drive().effort > 0.1f && abs(high() - was) < 0.0015) steady + 1 else 0
			was = high()
			if (tick < 20 || steady >= 10) tick++
			val up = if (tick in 101..140) 1.0 else if (tick in 141..180) -1.0 else 0.0
			if (tick == 3) set(level, ship, on to 1f)
			Flight.setControls(ship.uniqueId, PilotInput.toShip(Direction.NORTH, PilotInput(Vector3d(0.0, up, 0.0), Vector3d()), level.gameTime))
			try {
				when (tick) {
					80 -> held = high()
					100 -> {
						assertTrue(abs(high() - held) < 0.01) { "it's not held: it went ${high() - held} blocks, at ${rising()}" }
						val share = ship.massTracker.mass * 11.0 / drive().lift
						assertTrue(abs(drive().effort - share) < 0.15 * share) { "its drive's at ${drive().effort} of what it can, with $share to carry" }
					}
					140 -> assertTrue(rising() in 6.5..8.5) { "raised at ${rising()}" }
					180 -> { assertTrue(rising() in -8.5..-6.5) { "lowered at ${rising()}" }; set(level, ship, on to 0f) }
					200 -> { assertTrue(rising() < -12.0) { "switched off, it's going ${rising()}" }; assertTrue(drive().effort == 0f) { "switched off, its drive's at ${drive().effort}" }; remove(ship); succeed() }
				}
			} catch (e: Throwable) { remove(ship); throw e }
		}
	}

	/** An antigravity drive fills its three by three by two on the shaft it's put on, takes its turning, and goes whole. */
	@GameTest(template = MEDIUM, batch = "astronautics_flight_antigravity_block", timeoutTicks = 60)
	fun GameTestHelper.antigravityDriveIsOneBlock() {
		val shaft = BlockPos(8, 2, 8)
		setBlock(shaft, AllBlocks.CREATIVE_MOTOR.get().defaultBlockState().setValue(DirectionalKineticBlock.FACING, Direction.UP))
		val at = absolutePos(shaft)
		hand().also { player ->
			val stack = ItemStack(AstronauticsBlocks.ANTIGRAVITY_DRIVE_ITEM.get())
			player.setItemInHand(InteractionHand.MAIN_HAND, stack)
			stack.useOn(UseOnContext(level, player, InteractionHand.MAIN_HAND, stack, BlockHitResult(Vec3(at.x + 0.5, at.y + 1.0, at.z + 0.5), Direction.UP, at, false)))
		}
		val main = shaft.above()
		val state = getBlockState(main)
		assertTrue(state.block === AstronauticsBlocks.ANTIGRAVITY_DRIVE.get() && state.getValue(DirectionalKineticBlock.FACING) == Direction.UP) { "there's $state on the shaft" }
		val all = (-1..1).flatMap { x -> (-1..1).flatMap { z -> (0..1).map { y -> main.offset(x, y, z) } } }
		assertTrue(all.filter { it != main }.all { getBlockState(it).block === AstronauticsBlocks.BOUNDING.get() }) { "it isn't three by three by two" }
		runAfterDelay(20) {
			val drive = level.getBlockEntity(absolutePos(main)) as AntigravityDriveBlockEntity
			assertTrue(abs(drive.speed) == 16f && abs(drive.lift - AstronauticsConfig.Server.Flight.antigravityLift / 16) < 1e-6) { "turned at ${drive.speed} it lifts ${drive.lift}" }
			level.destroyBlock(absolutePos(all.last()), false)
			assertTrue(all.all { getBlockState(it).isAir }) { "some of it's left" }
			succeed()
		}
	}

	/**
	 * Dampeners and SAS on, in space (home's cell: no gravity), a ship with an RCS jet pushing each way along each of
	 * its axes kicked sideways and spun: its RCS jets take out its drift, its gyroscopes its spin, as for docking.
	 */
	@GameTest(template = MEDIUM, batch = "astronautics_flight_hold", timeoutTicks = 260)
	fun GameTestHelper.dampenersTakeOutDriftInSpace() {
		val server = level.server
		val made = ArrayList<ResourceKey<Level>>()
		val forced = ArrayList<ChunkPos>()
		lateinit var cell: ServerLevel
		lateinit var ship: ServerSubLevel
		var heading: Quaterniond? = null
		var tick = 0
		onEachTick {
			tick++
			if (tick == 1) clearHomeSystem(server)
			if (tick == 3) {
				val galaxy = GalaxyWorld.of(server)
				cell = SpaceDimensions.level(server, galaxy, galaxy.home.id)
				made += cell.dimension()
				val x0 = floor(2.0 * SystemDimensions.boundary(galaxy.system(galaxy.home))).toInt()
				for (x in (x0 shr 4) - 1..(x0 shr 4) + 1) for (z in -1..1) { cell.setChunkForced(x, z, true); forced += ChunkPos(x, z) }
				ship = buildShipIn(cell, BlockPos(x0, 64, 0), rcs = true)
			}
			if (tick < 3) return@onEachTick
			if (tick == 5) set(cell, ship, dampeners to 1f)
			Flight.setControls(ship.uniqueId, PilotInput.toShip(Direction.NORTH, PilotInput(Vector3d(), Vector3d()), cell.gameTime))
			if (tick == 20) {
				heading = Quaterniond(ship.logicalPose().orientation())
				handle(ship).addLinearAndAngularVelocity(Vector3d(1.5, 0.0, -1.0), Vector3d(0.0, 0.3, 0.0))
			}
			if (tick == 180) {
				val v = handle(ship).getLinearVelocity(Vector3d())
				val turned = Quaterniond(heading!!).conjugate().mul(ship.logicalPose().orientation()).angle()
				for (c in forced) cell.setChunkForced(c.x, c.z, false)
				removeAll(server, made)
				assertTrue(v.length() < 0.2) { "Kicked ship in space still drifts at $v" }
				assertTrue(turned < 0.05) { "Kicked ship in space ended turned $turned rad from its heading" }
				succeed()
			}
		}
	}

	/**
	 * An iron block slid at 4 blocks a second along a stone floor: friction slows it (logged, to set one physics build
	 * against another: Sable's f32 and an f64 one), at a plausible rate.
	 */
	@GameTest(template = MEDIUM, batch = "astronautics_flight_slide", timeoutTicks = 120)
	fun GameTestHelper.slidingBlockSlowsDown() {
		clearHoles()
		keepChunksLoaded()
		val level = level as ServerLevel
		// (Its floor and the air over it its own: whatever the ground round the template is (water, as a world's shape
		// changes), kept out.)
		for (x in 1..15) for (z in 6..10) {
			setBlock(BlockPos(x, 2, z), Blocks.STONE.defaultBlockState())
			for (y in 3..7) setBlock(BlockPos(x, y, z), Blocks.AIR.defaultBlockState())
		}
		setBlock(BlockPos(2, 3, 8), Blocks.IRON_BLOCK.defaultBlockState())
		val at = absolutePos(BlockPos(2, 3, 8))
		val block = SubLevelAssemblyHelper.assembleBlocks(level, at, listOf(at), BoundingBox3i(at, at))
		var tick = 0
		var startTick = -1
		onEachTick {
			tick++
			if (tick == 10) handle(block).addLinearAndAngularVelocity(Vector3d(4.0, 0.0, 0.0), Vector3d())
			if (tick == 12) startTick = tick
			val v = handle(block).getLinearVelocity(Vector3d())
			if (startTick > 0 && tick > startTick && (v.x < 1.0 || tick == startTick + 80)) {
				val seconds = (tick - startTick) / 20.0
				val slowing = (4.0 - v.x) / (seconds + 0.1)
				CreateAstronautics.LOGGER.info("Sliding block: {} b/s after {} s, slowing about {} b/s² (physics library {})",
					v.x, seconds, slowing, System.getProperty("astronautics.physicsLibrary.loaded") ?: "Immersive Portals' own")
				remove(block)
				assertTrue(slowing in 0.5..40.0) { "A block slid on stone slowed at $slowing b/s² (now $v)" }
				succeed()
			}
		}
	}

	/** SAS on, dampeners off, spun: it turns back to its heading (friction alone would leave it turned). */
	@GameTest(template = MEDIUM, batch = "astronautics_flight_sas", timeoutTicks = 200)
	fun GameTestHelper.sasHoldsHeading() {
		clearHoles()
		val ship = buildShip()
		var heading: Quaterniond? = null
		var tick = 0
		onEachTick {
			tick++
			Flight.setControls(ship.uniqueId, PilotInput.toShip(Direction.NORTH, PilotInput(Vector3d(), Vector3d()), level.gameTime))
			if (tick == 1) handle(ship).teleport(Vector3d(ship.logicalPose().position()).add(0.0, 80.0, 0.0), Quaterniond(ship.logicalPose().orientation()))
			if (tick == 20) {
				heading = Quaterniond(ship.logicalPose().orientation())
				handle(ship).addLinearAndAngularVelocity(Vector3d(), Vector3d(0.0, 0.6, 0.0))
			}
			// (Soon enough not to be down on the ground yet, which would hold it as it is.)
			if (tick == 70) {
				try {
					val turned = Quaterniond(heading!!).conjugate().mul(ship.logicalPose().orientation()).angle()
					assertTrue(turned < 0.05) { "Spun ship on SAS ended turned $turned rad from its heading" }
					succeed()
				} finally {
					remove(ship)
				}
			}
		}
	}

	/** The throttle open: it speeds up along its panel's forward (north, −z), the way its engine pushes. */
	@GameTest(template = MEDIUM, batch = "astronautics_flight_forward", timeoutTicks = 120)
	fun GameTestHelper.fliesForward() {
		clearHoles()
		val ship = buildShip()
		// (Read before it can come down on the template: nothing holds it up (its dampeners fire RCS jets, and it has
		// none), so gravity has it falling meanwhile.)
		fly(ship, PilotInput(Vector3d(), Vector3d()), 15, throttle to 1f) {
			val v = handle(ship).getLinearVelocity(Vector3d())
			assertTrue(v.z < -1.0) { "Ship flying forward (north) has velocity $v" }
		}
	}

	/**
	 * Turned a quarter left (its nose west) before flying forward: it goes its own forward, west, not the world's north
	 * (forces are in the ship's frame).
	 */
	@GameTest(template = MEDIUM, batch = "astronautics_flight_turned", timeoutTicks = 120)
	fun GameTestHelper.fliesItsOwnForwardWhenTurned() {
		clearHoles()
		val ship = buildShip()
		val turn = Quaterniond().rotateY(PI / 2)
		handle(ship).teleport(Vector3d(ship.logicalPose().position()), turn)
		// (Read before it can come down on the template, its fall taken off: nothing holds it up (no RCS jets for its
		// dampeners), so gravity has it falling meanwhile.)
		val ticks = 15
		fly(ship, PilotInput(Vector3d(), Vector3d()), ticks, throttle to 1f) {
			val v = handle(ship).getLinearVelocity(Vector3d())
			val centre = ship.logicalPose().transformPosition(Vector3d(ship.massTracker.centerOfMass ?: Vector3d()))
			val gained = Vector3d(v).sub(DimensionPhysicsData.getGravity(level, centre, Vector3d()).mul(ticks / 20.0))
			val forward = ship.logicalPose().transformNormal(Vector3d(0.0, 0.0, -1.0))
			val along = gained.dot(forward)
			val across = Vector3d(gained).sub(Vector3d(forward).mul(along))
			assertTrue(along > 1.0 && across.length() < 0.3 * along) { "Turned ship flying forward ($forward) has velocity $v, $gained with its fall taken off" }
		}
	}

	/** Tilted (nose up, right wing down) and yawing right: it turns about its own up, not the world's. */
	@GameTest(template = MEDIUM, batch = "astronautics_flight_tilted_turn", timeoutTicks = 120)
	fun GameTestHelper.turnsAboutItsOwnUpWhenTilted() {
		clearHoles()
		val ship = buildShip()
		handle(ship).teleport(Vector3d(ship.logicalPose().position()), Quaterniond().rotateX(0.5).rotateZ(-0.4))
		fly(ship, PilotInput(Vector3d(), Vector3d(0.0, 1.0, 0.0)), 30) {
			val spin = handle(ship).getAngularVelocity(Vector3d())
			val up = ship.logicalPose().transformNormal(Vector3d(0.0, 1.0, 0.0))
			val about = spin.dot(up)
			assertTrue(about < -0.2 && Vector3d(spin).sub(Vector3d(up).mul(about)).length() < 0.3 * -about) { "Tilted ship yawing right (up $up) spins at $spin" }
		}
	}

	/**
	 * Tilted a little nose up or down, flying forward (dampeners off, SAS holding its tilt): its thrust carries it along its
	 * own forward, and gravity pulls it as it would anything (Newton's: nothing holds it up). So what it's gained, its
	 * fall taken off, is along its forward.
	 */
	private fun GameTestHelper.fliesForwardTilted(pitch: Double) {
		clearHoles()
		val ship = buildShip()
		handle(ship).teleport(Vector3d(ship.logicalPose().position()), Quaterniond().rotateX(pitch))
		val ticks = 15
		fly(ship, PilotInput(Vector3d(), Vector3d()), ticks, throttle to 1f) {
			val v = handle(ship).getLinearVelocity(Vector3d())
			val centre = ship.logicalPose().transformPosition(Vector3d(ship.massTracker.centerOfMass ?: Vector3d()))
			val fall = DimensionPhysicsData.getGravity(level, centre, Vector3d()).mul(ticks / 20.0)
			val gained = Vector3d(v).sub(fall)
			val forward = ship.logicalPose().transformNormal(Vector3d(0.0, 0.0, -1.0))
			val along = gained.dot(forward)
			val across = Vector3d(gained).sub(Vector3d(forward).mul(along))
			assertTrue(along > 3.0 && across.length() < 0.2 * along) { "Ship tilted $pitch flying forward ($forward) has velocity $v, $gained with its fall ($fall) taken off" }
		}
	}

	@GameTest(template = MEDIUM, batch = "astronautics_flight_nose_up", timeoutTicks = 120)
	fun GameTestHelper.fliesForwardNoseUp() = fliesForwardTilted(0.25)

	@GameTest(template = MEDIUM, batch = "astronautics_flight_nose_down", timeoutTicks = 120)
	fun GameTestHelper.fliesForwardNoseDown() = fliesForwardTilted(-0.25)

	/** Yaw right: it turns clockwise seen from above (spin about y negative). */
	@GameTest(template = MEDIUM, batch = "astronautics_flight_turn", timeoutTicks = 120)
	fun GameTestHelper.turnsRight() {
		clearHoles()
		val ship = buildShip()
		fly(ship, PilotInput(Vector3d(), Vector3d(0.0, 1.0, 0.0)), 30) {
			val spin = handle(ship).getAngularVelocity(Vector3d())
			assertTrue(spin.y < -0.2) { "Ship yawing right spins at $spin" }
		}
	}

	/** SAS holding a mark: going east, it turns its nose (north to begin with) there for prograde, back for retrograde, and up for radial out. */
	@GameTest(template = MEDIUM, batch = "astronautics_flight_marks", timeoutTicks = 420)
	fun GameTestHelper.sasHoldsMarks() {
		clearHoles()
		val ship = buildShip()
		val level = level as ServerLevel
		val marks = listOf(FlightMark.PROGRADE to Vector3d(1.0, 0.0, 0.0), FlightMark.RETROGRADE to Vector3d(-1.0, 0.0, 0.0), FlightMark.RADIAL_OUT to Vector3d(0.0, 1.0, 0.0))
		val each = 120
		var tick = 0
		onEachTick {
			// (Kept going east, slowly, neither falling nor pushed.)
			handle(ship).addLinearAndAngularVelocity(Vector3d(1.0, 0.0, 0.0).sub(handle(ship).getLinearVelocity(Vector3d())), Vector3d())
			if (tick > 0 && tick % each == 0) {
				val (mark, way) = marks[tick / each - 1]
				val nose = ship.logicalPose().transformNormal(Vector3d(0.0, 0.0, -1.0))
				val spin = handle(ship).getAngularVelocity(Vector3d()).length()
				val last = tick / each == marks.size
				if (nose.dot(way) < 0.995 || spin > 0.05 || last) remove(ship)
				assertTrue(nose.dot(way) >= 0.995 && spin <= 0.05) { "Held to $mark ($way), its nose is $nose, spinning at $spin" }
				if (last) { succeed(); return@onEachTick }
			}
			if (tick % each == 2) set(level, ship, ControlChannels.SAS_MODE.get() to marks[tick / each].first.mode.toFloat())
			tick++
		}
	}

	/**
	 * A ship in orbit flies its plan: its computer, the program in it and the autopilot on, turns it from where it's pointing to a burn that
	 * raises and tilts its orbit, burns, and stops; and it's then on the orbit the plan had, its plan done with, its engines off.
	 */
	@GameTest(template = MEDIUM, batch = "astronautics_flight_plan", timeoutTicks = 1400)
	fun GameTestHelper.computerFliesItsPlan() {
		val server = level.server
		lateinit var frame: LocalFrames.Frame
		lateinit var inside: ServerLevel
		val forced = ArrayList<ChunkPos>()
		var ship: ServerSubLevel? = null
		var wanted: Trajectory.Arc? = null
		var tick = 0
		var done = 0
		fun computer() = Flight.loaded(inside).firstNotNullOf { inside.getBlockEntity(it) as? FlightComputerBlockEntity }
		fun going() = ShipMotion.of(inside, ship!!, handle(ship!!).getLinearVelocity(Vector3d()))!!
		fun finish() {
			for (c in forced) inside.setChunkForced(c.x, c.z, false)
			LocalFrames.remove(server, frame.id)
		}
		onEachTick {
			tick++
			if (tick == 2) {
				val galaxy = GalaxyWorld.of(server)
				val play = SystemDimensions.play(galaxy.system(galaxy.home))
				val earth = play.bodies.single { it.body?.overworld == true }
				val key = SphereFrames.mapKey(galaxy.home.id, earth.path)
				// (A circle over the equator, three of its radii out: its map's blocks.)
				val k = SphereFrames.SYSTEM_GRID / Grid.scale(galaxy, key)
				val r = 3.0 * earth.radius
				LocalFrames.make(server, key, doubleArrayOf(r * k, 0.0, 0.0), doubleArrayOf(0.0, 0.0, -sqrt(earth.gm / r) * k)).let { (f, l) -> frame = f; inside = l }
				// (Room for how far it gets, burning.)
				for (x in -4..8) for (z in -26..4) { inside.setChunkForced(x, z, true); forced += ChunkPos(x, z) }
				val origin = BlockPos(0, 64, 0)
				inside.setBlock(origin.offset(2, 1, 1), AstronauticsBlocks.FLIGHT_COMPUTER.get().defaultBlockState().setValue(FlightComputerBlock.PROGRAM, FlightComputerBlock.MOST), Block.UPDATE_ALL)
				ship = buildShipIn(inside, origin, false, origin.offset(2, 1, 1))
			}
			if (tick == 12) {
				val at = going()
				val metre = 1.0 / SphereFrames.SYSTEM_GRID
				val burn = Burn(at.t + 25.0, prograde = 60.0 * metre, normal = -40.0 * metre, radial = 15.0 * metre)
				wanted = Trajectory(at.play, at.body, at.r, at.v, at.t, listOf(burn)).arcs[1]
				set(inside, ship!!, ControlChannels.AUTOPILOT.get() to 1f)
				FlightComputers.edit(inside, computer().blockPos, at.star, listOf(burn))
			}
			if (tick < 20 || done < 0) return@onEachTick
			if (tick % 40 == 0) CreateAstronautics.LOGGER.info("Flight plan: tick {}, {}", tick, computer().guide?.let { "burning ${it.burning}, ${it.left} left, lasts ${it.lasts}, way ${it.way}" })
			if (computer().plan.burns.isEmpty()) done++
			if (done < 20 && tick < 1300) return@onEachTick
			val at = going()
			val then = OrbitState(at.r, at.v, at.body.gm)
			val aim = wanted!!.conic
			val told = "burnt $done, energy ${then.a / (1 / aim.alpha)} of the plan's, e ${then.e} for ${aim.eccentricity}, tilt ${then.inclination}"
			val tilt = DoubleArray(3).let { r -> val v = DoubleArray(3); aim.at(at.t, r, v); OrbitState(r, v, at.body.gm).inclination }
			val throttled = ShipPanels.of(inside, Flight.loaded(inside).first { inside.getBlockEntity(it) is ControlPanelBlockEntity })[throttle]
			CreateAstronautics.LOGGER.info("Flight plan: {} for {}, throttle {}", told, tilt, throttled)
			finish()
			val over = done
			done = -1
			assertTrue(over >= 20, "it hasn't flown its plan")
			assertTrue(throttled == 0f, "its burn done, its throttle's $throttled")
			assertTrue(abs(then.a * aim.alpha - 1.0) < 0.002 && abs(then.e - aim.eccentricity) < 0.002 && abs(then.inclination - tilt) < 0.002, told)
			succeed()
		}
	}

	/**
	 * Time warp: a ship drifting in its frame, on its way out of Earth's pull, goes the way planned for it, slowed as it crosses into the
	 * Sun's, the planets along with it for those aboard, and the clock's as it was; its engine lit, or a burn it's to fly come up to, it stops.
	 */
	@GameTest(template = MEDIUM, batch = "astronautics_time_warp", timeoutTicks = 2400)
	fun GameTestHelper.warpFollowsItsPath() {
		val server = level.server
		lateinit var frame: LocalFrames.Frame
		lateinit var inside: ServerLevel
		lateinit var path: Trajectory
		val forced = ArrayList<ChunkPos>()
		var ship: ServerSubLevel? = null
		var tick = 0
		var stage = 0
		var fastest = 0.0
		var since = 0
		var stopped = 0
		var from = 0.0
		fun going() = ShipMotion.of(inside, ship!!, handle(ship!!).getLinearVelocity(Vector3d()))!!
		fun finish() {
			TimeWarp.stop(server, frame, TimeWarp.Held.NONE)
			for (c in forced) inside.setChunkForced(c.x, c.z, false)
			LocalFrames.remove(server, frame.id)
		}
		onEachTick {
			tick++
			if (tick > 2) fastest = maxOf(fastest, frame.pace)
			if (tick == 2) {
				val galaxy = GalaxyWorld.of(server)
				val play = SystemDimensions.play(galaxy.system(galaxy.home))
				val earth = play.bodies.single { it.body?.overworld == true }
				val key = SphereFrames.mapKey(galaxy.home.id, earth.path)
				val k = SphereFrames.SYSTEM_GRID / Grid.scale(galaxy, key)
				// (Off north, over its moon's way, faster than Earth lets go of.)
				val r = 4.0 * earth.radius
				LocalFrames.make(server, key, doubleArrayOf(0.0, r * k, 0.0), doubleArrayOf(0.2 * sqrt(earth.gm / r) * k, 6.0 * sqrt(earth.gm / r) * k, 0.0)).let { (f, l) -> frame = f; inside = l }
				for (x in -4..4) for (z in -4..4) { inside.setChunkForced(x, z, true); forced += ChunkPos(x, z) }
				val origin = BlockPos(0, 64, 0)
				inside.setBlock(origin.offset(2, 1, 1), AstronauticsBlocks.FLIGHT_COMPUTER.get().defaultBlockState().setValue(FlightComputerBlock.PROGRAM, FlightComputerBlock.MOST), Block.UPDATE_ALL)
				ship = buildShipIn(inside, origin, false, origin.offset(2, 1, 1))
			}
			if (tick == 12) handle(ship!!).addLinearAndAngularVelocity(Vector3d(6.0, 2.0, 0.0), Vector3d())
			if (tick < 14) return@onEachTick
			val at = going()
			val own = at.t
			val clock = SpaceClock.now(server)
			if (stage == 0) {
				path = Trajectory(at.play, at.body, at.r, at.v, at.t)
				from = clock
				assertTrue(path.arcs[0].end == Trajectory.End.OUT, "it's on its way out: ${path.arcs[0].end}")
				assertTrue(TimeWarp.ask(server, frame, 1000.0), "coasting, it's not let run")
				stage = 1
			}
			if (stage == 1) {
				val out = path.arcs[1]
				if (own < out.from + 0.5 * (out.from - path.arcs[0].from) && tick < 1600) return@onEachTick
				val arc = path.arcAt(own)
				val aim = DoubleArray(3).also { arc.conic.at(own, it, null) }
				val off = sqrt((0..2).sumOf { (at.r[it] - aim[it]).pow(2) })
				val gone = sqrt((0..2).sumOf { (at.r[it] - DoubleArray(3).also { a -> arc.conic.at(arc.from, a, null) }[it]).pow(2) })
				CreateAstronautics.LOGGER.info("Time warp: tick {}, round {} for {}, {} off after {} (in its blocks), {} s on, at most {} times", tick, at.body.name, arc.body.name, off, gone, own - path.arcs[0].from, fastest)
				val passed = clock - from
				val right = at.body === arc.body && off < 0.01 * gone && fastest > 900.0 && abs(passed - (tick - 14) / 20.0) < 1.0
				if (!right) finish()
				assertTrue(abs(passed - (tick - 14) / 20.0) < 1.0, "$passed s went by for everyone in ${tick - 14} ticks")
				assertTrue(at.body === arc.body, "it's round ${at.body.name}, and should be round ${arc.body.name}")
				assertTrue(off < 0.01 * gone, "it's $off from where it'd have been, $gone on")
				assertTrue(fastest > 900.0, "it was never faster than $fastest")
				// (Its engine lit.)
				set(inside, ship!!, throttle to 0.2f, ControlChannels.ENGINES.get() to 1f)
				stage = 2; since = tick
			}
			if (stage == 2 && tick == since + 10) {
				val asked = TimeWarp.asked(frame)
				set(inside, ship!!, throttle to 0f, ControlChannels.AUTOPILOT.get() to 1f)
				val computer = Flight.loaded(inside).first { inside.getBlockEntity(it) is FlightComputerBlockEntity }
				FlightComputers.edit(inside, computer, at.star, listOf(Burn(own + 20_000.0, prograde = 5.0 / SphereFrames.SYSTEM_GRID)))
				if (asked > 1.0 || frame.pace > 1.0) finish()
				assertTrue(asked <= 1.0 && frame.pace == 1.0, "its engine burning, it still runs")
			}
			if (stage == 2 && tick == since + 40) { val let = TimeWarp.ask(server, frame, 1000.0); stage = 3; since = tick; if (!let) { finish(); fail("coasting to a burn, it's not let run") } }
			// (A few ticks after: its guide's worked out again by play time.)
			if (stage == 3 && TimeWarp.asked(frame) > 1.0) stopped = tick
			if (stage == 3 && tick > since + 5 && (tick > stopped + 3 || tick > since + 700)) {
				val left = FlightComputers.guide(ship!!.uniqueId)?.let { it.from - own }
				CreateAstronautics.LOGGER.info("Time warp: stopped in {} ticks, {} s before its burn", tick - since, left)
				finish()
				assertTrue(left != null && left in FlightComputers.TURNS - 5.0..FlightComputers.TURNS + 1.0, "stopped $left s before its burn")
				stage = 4
				succeed()
			}
		}
	}

	/** Run fast round Earth with nothing planned and stopped, those aboard are back at everyone's time a few seconds after, on the orbit they were on. */
	@GameTest(template = MEDIUM, batch = "astronautics_time_warp_back", timeoutTicks = 900)
	fun GameTestHelper.warpGoesBackToEveryonesTime() {
		val server = level.server
		lateinit var frame: LocalFrames.Frame
		lateinit var inside: ServerLevel
		val forced = ArrayList<ChunkPos>()
		var ship: ServerSubLevel? = null
		var tick = 0
		var ahead = 0.0
		var most = 0.0
		lateinit var before: OrbitState
		fun going() = ShipMotion.of(inside, ship!!, handle(ship!!).getLinearVelocity(Vector3d()))!!
		fun orbit() = going().let { OrbitState(it.r, it.v, it.body.gm) }
		onEachTick {
			tick++
			if (tick == 2) {
				val galaxy = GalaxyWorld.of(server)
				val earth = SystemDimensions.play(galaxy.system(galaxy.home)).bodies.single { it.body?.overworld == true }
				val key = SphereFrames.mapKey(galaxy.home.id, earth.path)
				val k = SphereFrames.SYSTEM_GRID / Grid.scale(galaxy, key)
				val r = 5.0 * earth.radius
				LocalFrames.make(server, key, doubleArrayOf(r * k, 0.0, 0.0), doubleArrayOf(0.0, 0.0, -1.05 * sqrt(earth.gm / r) * k)).let { (f, l) -> frame = f; inside = l }
				for (x in -4..4) for (z in -4..4) { inside.setChunkForced(x, z, true); forced += ChunkPos(x, z) }
				ship = buildShipIn(inside, BlockPos(0, 64, 0), false)
			}
			if (tick < 20) return@onEachTick
			val now = SpaceClock.now(server)
			if (tick == 20) { before = orbit(); assertTrue(TimeWarp.ask(server, frame, 500.0), "coasting, it's not let run") }
			if (tick == 200) { ahead = frame.own(now) - now; TimeWarp.stop(server, frame, TimeWarp.Held.NONE) }
			if (tick > 212) most = maxOf(most, abs(frame.own(now) - now))
			if (tick != 330) return@onEachTick
			val after = orbit()
			val there = SpaceClock.seconds(inside)
			CreateAstronautics.LOGGER.info("Time warp: {} s ahead, {} as it went back, {} after; a {} for {}, e {} for {}", ahead, most, there - now, after.a, before.a, after.e, before.e)
			val left = frame.ahead
			for (c in forced) inside.setChunkForced(c.x, c.z, false)
			LocalFrames.remove(server, frame.id)
			assertTrue(ahead > 1000.0, "it only got $ahead s ahead")
			assertTrue(most > 0.0 && left == 0.0 && there == now, "it's $left s ahead still")
			assertTrue(abs(after.a / before.a - 1.0) < 1e-3 && abs(after.e - before.e) < 1e-3, "its orbit's not as it was")
			succeed()
		}
	}

	/**
	 * A ship round Earth, its orbit as [start] has it (from Earth's middle, with how far ahead of everyone's time it is), sent to a circle [high] times
	 * [goal]'s radius out, or to another ship ([other]: its orbit): its computer flies it there, run fast whenever it may be. With a [warp] drive aboard,
	 * at that; or if it's [far], to the first world of the nearest star with any.
	 */
	private fun GameTestHelper.sentTo(goal: String, high: Double, longest: Int, other: ((PlayBody, Double) -> Falling)? = null, impulse: Boolean = false, warp: Boolean = false, far: Boolean = false, start: (PlaySystem, PlayBody, Double) -> Falling) {
		val server = level.server
		lateinit var frame: LocalFrames.Frame
		lateinit var inside: ServerLevel
		lateinit var to: PlayBody
		var star = 0L
		val forced = HashSet<ChunkPos>()
		var ship: ServerSubLevel? = null
		var tick = 0
		var over = false
		var was = ""
		var beside: Pair<LocalFrames.Frame, ServerLevel>? = null
		var met: ServerSubLevel? = null
		// (Null between stars.)
		fun going() = ShipMotion.of(inside, ship!!, handle(ship!!).getLinearVelocity(Vector3d()))
		// (Burning it goes on past what's loaded round where it was: that goes with it.)
		fun load() {
			val at = ChunkPos(BlockPos.containing(ship!!.logicalPose().position().let { Vec3(it.x(), it.y(), it.z()) }))
			val near = (-3..3).flatMap { x -> (-3..3).map { z -> ChunkPos(at.x + x, at.z + z) } }.toSet()
			for (c in near) if (forced.add(c)) inside.setChunkForced(c.x, c.z, true)
			for (c in forced.filter { it !in near && it.getChessboardDistance(at) > 5 && it.getChessboardDistance(ChunkPos(0, 0)) > 4 }) { forced.remove(c); inside.setChunkForced(c.x, c.z, false) }
		}
		onEachTick {
			tick++
			if (over) return@onEachTick
			if (tick == 2) {
				val galaxy = GalaxyWorld.of(server)
				val play = SystemDimensions.play(galaxy.system(galaxy.home))
				val earth = play.bodies.single { it.body?.overworld == true }
				star = galaxy.home.id
				if (far) {
					val home = galaxy.position(galaxy.home, 0.0)
					val near = galaxy.near(home[0], home[1], home[2], 20.0).filter { it.id != galaxy.home.id }.sortedBy { s -> galaxy.position(s, 0.0).let { p -> (0..2).sumOf { (p[it] - home[it]).pow(2) } } }
					val (at, world) = near.firstNotNullOf { s -> SystemDimensions.play(galaxy.system(s)).bodies.firstOrNull { it.star < 0 && it.parent?.let { p -> p.star >= 0 } != false }?.let { s to it } }
					star = at.id
					to = world
					CreateAstronautics.LOGGER.info("To {} of {}, {} light years off", world.name, galaxy.fullName(at), galaxy.position(at, 0.0).let { p -> sqrt((0..2).sumOf { (p[it] - home[it]).pow(2) }) })
				} else to = play.bodies.single { it.name == goal }
				val key = SphereFrames.mapKey(galaxy.home.id, earth.path)
				val k = SphereFrames.SYSTEM_GRID / Grid.scale(galaxy, key)
				val now = SpaceClock.now(server)
				val from = start(play, earth, now)
				LocalFrames.make(server, key, DoubleArray(3) { from.r[it] * k }, DoubleArray(3) { from.v[it] * k }).let { (f, l) -> frame = f; inside = l }
				for (x in -4..4) for (z in -4..4) { inside.setChunkForced(x, z, true); forced += ChunkPos(x, z) }
				val origin = BlockPos(0, 64, 0)
				inside.setBlock(origin.offset(2, 1, 1), AstronauticsBlocks.FLIGHT_COMPUTER.get().defaultBlockState().setValue(FlightComputerBlock.PROGRAM, FlightComputerBlock.MOST), Block.UPDATE_ALL)
				val engine = origin.offset(0, 0, 3)
				if (impulse) {
					inside.setBlock(engine, AstronauticsBlocks.IMPULSE_ENGINE.get().defaultBlockState().setValue(DirectionalBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL)
					(inside.getBlockEntity(engine) as ThrusterBlockEntity).fuelled!!.insertItem(0, ItemStack(AstronauticsBlocks.DEGENERATE_MATTER.get(), 4), false)
				}
				val more = ArrayList<BlockPos>()
				if (impulse) more += engine
				if (warp) {
					// (Hung under it, one tier's: facing the other way than its thruster pushes, so it's turned to that.)
					val core = origin.offset(1, -3, 1)
					inside.setBlock(core, AstronauticsBlocks.WARP_CORE.get().defaultBlockState().setValue(BlockStateProperties.FACING, Direction.SOUTH), Block.UPDATE_ALL)
					val coils = WarpDrive.coils(core, Direction.Axis.Y, 1)
					for (pos in coils) inside.setBlock(pos, AstronauticsBlocks.WARP_COIL.get().defaultBlockState(), Block.UPDATE_ALL)
					inside.setBlock(origin.offset(1, -1, 1), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL)
					more += coils + core + origin.offset(1, -1, 1)
				}
				ship = buildShipIn(inside, origin, false, origin.offset(2, 1, 1), *more.toTypedArray())
				if (other != null) {
					val there = LocalFrames.make(server, key, DoubleArray(3) { from.r[it] * -k }, DoubleArray(3) { from.v[it] * -k }).also { beside = it }.second
					for (x in -4..4) for (z in -4..4) there.setChunkForced(x, z, true)
					met = buildShipIn(there, origin, false)
				}
			}
			if (tick == 10) {
				// (On its orbit from here on; and told at once, before it's looked at whether its journey's done.)
				val galaxy = GalaxyWorld.of(server)
				val play = SystemDimensions.play(galaxy.system(galaxy.home))
				val k = SphereFrames.SYSTEM_GRID / Grid.scale(galaxy, frame.parent)
				val now = SpaceClock.now(server)
				val from = start(play, play.bodies.single { it.body?.overworld == true }, now)
				frame.fall = Conic(DoubleArray(3) { from.r[it] * k }, DoubleArray(3) { from.v[it] * k }, frame.fall.gm, now)
				frame.ahead = from.t - now
				frame.since = now
				val at = Flight.loaded(inside).first { inside.getBlockEntity(it) is FlightComputerBlockEntity }
				beside?.let { (f, _) ->
					val on = other!!(play.bodies.single { it.body?.overworld == true }, now)
					f.fall = Conic(DoubleArray(3) { on.r[it] * k }, DoubleArray(3) { on.v[it] * k }, f.fall.gm, now)
				}
				if (impulse) set(inside, ship!!, ControlChannels.IMPULSE.get() to 1f)
				if (warp) (WarpDrive.loaded(inside).firstNotNullOf { inside.getBlockEntity(it) as? WarpCoreBlockEntity }).let {
					it.setting.value = 90
					it.fill()
					if (!far) set(inside, ship!!, ControlChannels.WARP.get() to 1f)
					CreateAstronautics.LOGGER.info("To {}: at warp {} at the most", to.name, it.reach)
				}
				if (met != null) FlightComputers.meet(inside, at, met!!.uniqueId)?.let { fail(it.string) }
				else FlightComputers.go(inside, at, star, to.path, high * to.radius)?.let { fail(it.string) }
			}
			if (tick < 14) return@onEachTick
			load()
			val computer = Flight.loaded(inside).firstNotNullOf { inside.getBlockEntity(it) as? FlightComputerBlockEntity }
			val plan = computer.plan
			val at = going()
			if (at == null) {
				if (tick % 200 == 0) CreateAstronautics.LOGGER.info("To {}: tick {}, between stars at {}, {} blocks to go, there in {} s", to.name, tick, frame.warp?.let { "${it.factor} x ${it.medium}" }, computer.guide?.left, computer.guide?.lasts)
				assertTrue(plan.goal != null && tick < longest, "it's between the stars after $tick ticks, going to ${plan.goal}")
				return@onEachTick
			}
			val left = FlightComputers.left(ship!!.uniqueId)
			val told = "round ${at.body.name}, ${plan.burns.size} burns, ${computer.guide?.burning}"
			if (told != was || tick % 200 == 0) {
				val orbit = OrbitState(at.r, at.v, at.body.gm)
				CreateAstronautics.LOGGER.info("To {}: tick {}, {}; first {} m/s in {} s, pace {}, {} to {} radii, arrives in {}, thrown {}", goal, tick, told, plan.burns.firstOrNull()?.let { it.size * SphereFrames.SYSTEM_GRID }, left, frame.pace,
					orbit.periapsis / at.body.radius, orbit.apoapsis / at.body.radius, plan.goal?.arrives?.let { it - at.t }, computer.guide?.left)
				was = told
			}
			if (plan.goal != null && tick < longest) {
				if (TimeWarp.asked(frame) <= 1.0 && !Voyages.finding(ship!!.uniqueId) && (left == null || left > 5.0)) TimeWarp.ask(server, frame, 1000.0)
				return@onEachTick
			}
			over = true
			val orbit = OrbitState(at.r, at.v, at.body.gm)
			val there = "round ${at.body.name}, ${orbit.periapsis / to.radius} to ${orbit.apoapsis / to.radius} of its radii for $high, after $tick ticks"
			CreateAstronautics.LOGGER.info("To {}: {}", goal, there)
			for (c in forced) inside.setChunkForced(c.x, c.z, false)
			val by = met?.let { Voyages.motion(server, it.uniqueId) }
			LocalFrames.remove(server, frame.id)
			beside?.let { (f, l) -> for (x in -4..4) for (z in -4..4) l.setChunkForced(x, z, false); LocalFrames.remove(server, f.id) }
			if (by != null) {
				val off = sqrt((0..2).sumOf { (by.r[it] - at.r[it]).pow(2) }) * SphereFrames.SYSTEM_GRID
				val past = sqrt((0..2).sumOf { (by.v[it] - at.v[it]).pow(2) }) * SphereFrames.SYSTEM_GRID
				CreateAstronautics.LOGGER.info("To {}: {} blocks from the ship, going {} by it", goal, off, past)
				assertTrue(off < 600.0 && past < 1.0, "it's $off from the ship going $past by it, after $tick ticks")
				succeed()
				return@onEachTick
			}
			assertTrue(at.star == star && at.body.path == to.path && abs(orbit.periapsis / to.radius / high - 1.0) < 0.03 && abs(orbit.apoapsis / to.radius / high - 1.0) < 0.03, "it's $there")
			succeed()
		}
	}

	/** [test], if it's asked for: these take minutes, and `-Dastronautics.flightOnly=landsOnTheMoon,…` runs only those (`-Dastronautics.testRate=100`: at so many ticks a second). */
	private fun GameTestHelper.asked(name: String, test: () -> Unit) {
		val only = System.getProperty("astronautics.flightOnly")?.split(',')
		if (only != null && name !in only) return succeed()
		System.getProperty("astronautics.testRate")?.toFloatOrNull()?.let { level.server.tickRateManager().setTickRate(it) }
		test()
	}

	/** Whichever level [id]'s ship is in now, with it. */
	private fun find(server: MinecraftServer, id: UUID): Pair<ServerLevel, ServerSubLevel>? = server.allLevels.toList().firstNotNullOfOrNull { l ->
		LocalFrames.ships(l).firstOrNull { it.uniqueId == id && !it.isRemoved }?.let { l to it }
	}

	/** What's round [ship] kept loaded as it goes, wherever it goes, and [forced] let go of. */
	private fun keep(forced: HashMap<ServerLevel, HashSet<ChunkPos>>, level: ServerLevel, ship: ServerSubLevel) {
		val at = ChunkPos(BlockPos.containing(ship.logicalPose().position().let { Vec3(it.x(), it.y(), it.z()) }))
		// (High over a planet it needs nothing round it; but with nobody there and nothing loaded, the level itself would stand still.)
		if (PlanetGravity.isHigh(level, ship.logicalPose().position().y())) {
			if (level.forcedChunks.isEmpty()) { level.setChunkForced(at.x, at.z, true); forced.getOrPut(level) { HashSet() } += at }
			return
		}
		val near = (-2..2).flatMap { x -> (-2..2).map { z -> ChunkPos(at.x + x, at.z + z) } }.toSet()
		val kept = forced.getOrPut(level) { HashSet() }
		for (c in near) if (kept.add(c)) level.setChunkForced(c.x, c.z, true)
		for (c in kept.filter { it !in near && it.getChessboardDistance(at) > 5 && it.getChessboardDistance(ChunkPos(0, 0)) > 4 }) { kept.remove(c); level.setChunkForced(c.x, c.z, false) }
	}

	/** The same of a ship with an ion engine, hardly any good in thick air, and an antigravity drive to carry it. */
	@GameTest(template = MEDIUM, batch = "astronautics_go_up_carried", timeoutTicks = 40_000)
	fun GameTestHelper.takesOffCarried() = asked("takesOffCarried") { up(null, carried = true) }

	/** Off the ground on Earth and up into orbit: the autopilot flies it all, through the top of the air's level and round. */
	@GameTest(template = MEDIUM, batch = "astronautics_go_up", timeoutTicks = 40_000)
	fun GameTestHelper.takesOffToOrbit() = asked("takesOffToOrbit") { up(null) }

	/** A burn planned on the ground, and then up: in orbit it's flown, as far round as it was planned. */
	@GameTest(template = MEDIUM, batch = "astronautics_go_up_planned", timeoutTicks = 40_000)
	fun GameTestHelper.fliesWhatWasPlannedOnTheGround() = asked("fliesWhatWasPlannedOnTheGround") { up(400.0) }

	/** Sent up from the ground on Earth; with a burn planned there for [then] seconds after it's up, only as far as for that. */
	private fun GameTestHelper.up(then: Double?, carried: Boolean = false) {
		val server = level.server
		val overworld = server.overworld()
		val galaxy = GalaxyWorld.of(server)
		val earth = SystemDimensions.play(galaxy.system(galaxy.home)).bodies.single { it.body?.overworld == true }
		val forced = HashMap<ServerLevel, HashSet<ChunkPos>>()
		val high = 1.1
		val low = if (then == null) high else Voyages.low(earth) / earth.radius
		// (From the lowest circle's height to that.)
		val faster = sqrt(earth.gm * (2.0 / low - 2.0 / (low + high)) / earth.radius) - sqrt(earth.gm / low / earth.radius)
		var planned: Falling? = null
		var id: UUID? = null
		var tick = 0
		var over = false
		onEachTick {
			tick++
			if (over) return@onEachTick
			if (tick == 2) {
				val origin = absolutePos(BlockPos(8, 80, 8))
				overworld.setBlock(origin.offset(2, 1, 1), AstronauticsBlocks.FLIGHT_COMPUTER.get().defaultBlockState().setValue(FlightComputerBlock.PROGRAM, FlightComputerBlock.MOST), Block.UPDATE_ALL)
				id = (if (carried) buildShipIn(overworld, origin, false, origin.offset(2, 1, 1), *drive(overworld, origin), engine = AstronauticsBlocks.ION_THRUSTER.get()) else buildShipIn(overworld, origin, false, origin.offset(2, 1, 1))).uniqueId
			}
			if (tick < 5) return@onEachTick
			val (inside, ship) = find(server, id!!) ?: return@onEachTick
			keep(forced, inside, ship)
			val at = Flight.loaded(inside).firstOrNull { inside.getBlockEntity(it) is FlightComputerBlockEntity && PilotInput.shipAt(inside, it) == id } ?: return@onEachTick
			if (tick == 5 && then != null) {
				FlightComputers.edit(inside, at, galaxy.home.id, listOf(Burn(then, faster)), true)
				planned = Voyages.motion(server, id!!, true)!!.let { Arrivals.lifted(earth, it.r, it.t).after(then) }
			}
			if (tick == 8 && then != null) FlightComputers.up(inside, at)?.let { fail(it.string) }
			if (tick < 10 && then != null) return@onEachTick
			// (Its drive up to speed first: without that it's too weak to go.)
			val sets = if (carried) 60 else 5
			if (tick < sets) return@onEachTick
			if (tick == sets) FlightComputers.go(inside, at, galaxy.home.id, earth.path, high * earth.radius)?.let { fail(it.string) }
			val computer = inside.getBlockEntity(at) as FlightComputerBlockEntity
			val going = Voyages.motion(server, id!!, true) ?: return@onEachTick
			val orbit = OrbitState(going.r, going.v, going.body.gm)
			val far = sqrt(going.r.sumOf { it * it }) / going.body.radius
			if (tick % 200 == 0) CreateAstronautics.LOGGER.info("Up: tick {} in {}, {} radii out, {} to {}, going {}; {} burns, {} s left, {}", tick, inside.dimension().location(), far, orbit.periapsis / earth.radius, orbit.apoapsis / earth.radius,
				handle(ship).getLinearVelocity(Vector3d()), computer.plan.burns.size, FlightComputers.left(id!!), computer.guide?.burning)
			if (!computer.plan.empty && tick < 39_900) {
				assertTrue(then == null || computer.plan.burns.isNotEmpty(), "what was planned is gone after $tick ticks")
				val frame = LocalFrames.frame(server, inside.dimension())
				val left = FlightComputers.left(id!!)
				if (frame != null && computer.guide?.burning != true && TimeWarp.asked(frame) <= 1.0 && !Voyages.finding(id!!) && (left == null || left > 5.0)) TimeWarp.ask(server, frame, 1000.0)
				return@onEachTick
			}
			over = true
			for ((l, kept) in forced) for (c in kept) l.setChunkForced(c.x, c.z, false)
			LocalFrames.frame(server, inside.dimension())?.let { LocalFrames.remove(server, it.id) }
			assertTrue(LocalFrames.ships(overworld).none { it.uniqueId == id } && abs(orbit.periapsis / earth.radius / low - 1.0) < 0.03 && abs(orbit.apoapsis / earth.radius / high - 1.0) < 0.03,
				"it's in ${inside.dimension().location()}, ${orbit.periapsis / earth.radius} to ${orbit.apoapsis / earth.radius} radii, after $tick ticks")
			planned?.let { plan ->
				val conic = Conic(going.r, going.v, going.body.gm, going.t)
				val nearest = DoubleArray(3).also { conic.at(conic.periapsisAt, it, null) }
				fun length(a: DoubleArray) = sqrt(a.sumOf { it * it })
				val apart = length(DoubleArray(3) { nearest[it] / length(nearest) - plan.r[it] / length(plan.r) })
				CreateAstronautics.LOGGER.info("Up: what was planned on the ground was flown {} round from there", apart)
				assertTrue(apart < 0.1, "it was flown $apart round from where it was planned")
			}
			succeed()
		}
	}

	/** Impulse engines side by side are one deck: each goes on into the next, one put on its end is laid as it is; not into ones that point elsewhere. */
	@GameTest(template = MEDIUM, batch = "astronautics_flight")
	fun GameTestHelper.impulseDecksJoin() {
		val block = AstronauticsBlocks.IMPULSE_ENGINE.get()
		val one = block.defaultBlockState().setValue(ImpulseEngineBlock.FACING, Direction.SOUTH)
		val row = (3..5).map { BlockPos(it, 2, 3) }
		for (pos in row) setBlock(pos, ImpulseEngineBlock.laid(one, Direction.Axis.X))
		// (One put over another that's laid level, as it's put there by hand: the one that was there turns to it.)
		val stack = listOf(BlockPos(8, 2, 3), BlockPos(8, 3, 3))
		setBlock(stack[0], ImpulseEngineBlock.laid(one, Direction.Axis.X))
		setBlock(stack[1], ImpulseEngineBlock.laid(one, Direction.Axis.Y))
		val other = BlockPos(6, 2, 3)
		setBlock(other, one.setValue(ImpulseEngineBlock.FACING, Direction.EAST))
		runAfterDelay(2) {
			fun ends(pos: BlockPos) = getBlockState(pos).let { s -> (if (s.getValue(ImpulseEngineBlock.LEFT)) 1 else 0) + (if (s.getValue(ImpulseEngineBlock.RIGHT)) 1 else 0) }
			assertTrue(row.map(::ends) == listOf(1, 2, 1) && ends(other) == 0, "in a row they go on at ${row.map(::ends)} ends, one pointing elsewhere at ${ends(other)}")
			assertTrue(stack.map(::ends) == listOf(1, 1), "one over another they go on at ${stack.map(::ends)} ends")
			succeed()
		}
	}

	/**
	 * Switched to impulse in space, an impulse engine pushes the ship's frame with it at rest in it, by momentum and so never to light's speed, its clocks
	 * running slower as it goes; and run at the Earth, it's stopped short and in orbit round it.
	 */
	@GameTest(template = MEDIUM, batch = "astronautics_impulse", timeoutTicks = 300)
	fun GameTestHelper.impulseNearsLight() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val earth = SystemDimensions.play(galaxy.system(galaxy.home)).bodies.single { it.body?.overworld == true }
		val key = SphereFrames.mapKey(galaxy.home.id, earth.path)
		val grid = Grid.scale(galaxy, key)
		val radius = SphereFrames.trueRadius(earth)
		val light = SystemDimensions.LIGHT
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		var made: Pair<LocalFrames.Frame, ServerLevel>? = null
		lateinit var ship: ServerSubLevel
		var pull = 0.0
		var tick = 0
		var began = 0.0
		onEachTick {
			tick++
			if (tick == 2) {
				made = LocalFrames.make(server, key, doubleArrayOf(20.0 * radius / grid, 0.0, 0.0), DoubleArray(3))
				val inside = made!!.second
				for (x in -4..4) for (z in -4..4) inside.setChunkForced(x, z, true)
				val origin = BlockPos(0, 64, 0)
				inside.setBlock(origin.offset(0, 0, 3), AstronauticsBlocks.IMPULSE_ENGINE.get().defaultBlockState().setValue(DirectionalBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL)
				(inside.getBlockEntity(origin.offset(0, 0, 3)) as ThrusterBlockEntity).fuelled!!.insertItem(0, ItemStack(AstronauticsBlocks.DEGENERATE_MATTER.get(), 4), false)
				ship = buildShipIn(inside, origin, false, origin.offset(0, 0, 3))
			}
			val (frame, inside) = made ?: return@onEachTick
			if (tick == 20) {
				pull = ThrusterKind.IMPULSE.thrust / ship.massTracker.mass
				set(inside, ship, throttle to 1f, ControlChannels.IMPULSE.get() to 1f)
			}
			if (tick == 40) { frame.at(LocalFrames.now(server), r, v); began = -v[2] * grid / light }
			if (tick == 60) {
				frame.at(LocalFrames.now(server), r, v)
				val beta = -v[2] * grid / light
				val by = (beta - began) * light / ImpulseDrive.hardest(pull)
				val still = handle(ship).getLinearVelocity(Vector3d()).length()
				CreateAstronautics.LOGGER.info("Impulse: {} m/s2 as a thruster; {} of light after 40 ticks, {} s' worth of its push in the last 20, the ship going {} in its frame", pull, beta, by, still)
				assertTrue(abs(by - 1.0) < 0.06 && still < 0.5, "pushed $by seconds' worth in one, the ship going $still in its frame")
				// (At nine tenths of light: as much again is worth far less.)
				LocalFrames.turn(frame, doubleArrayOf(20.0 * radius / grid, 0.0, 0.0), doubleArrayOf(0.0, 0.0, -0.9 * light / grid), LocalFrames.now(server))
				LocalFrames.changed(server)
			}
			if (tick == 66) {
				frame.at(LocalFrames.now(server), r, v)
				val beta = sqrt(v.sumOf { it * it }) * grid / light
				val slowed = ImpulseDrive.slowed(inside)
				val burnt = 4.0 - Flight.loaded(inside).sumOf { (inside.getBlockEntity(it) as? ThrusterBlockEntity)?.fuel ?: 0.0 }
				CreateAstronautics.LOGGER.info("Impulse: {} beads burnt, the ship {} heavy", burnt, ship.massTracker.mass)
				// (40 ticks' push and then 6 more.)
				assertTrue(burnt > 0.0 && abs(burnt / ImpulseDrive.beads(ship.massTracker.mass, ImpulseDrive.hardest(pull) * 46 * 0.05 / light) - 1.0) < 0.1, "$burnt beads burnt")
				val clock = LocalClocks.rateAt(inside, Flight.loaded(inside).first { PilotInput.shipAt(inside, it) == ship.uniqueId })
				CreateAstronautics.LOGGER.info("Impulse: {} of light, time {} as fast, its parts' {}", beta, slowed, clock)
				assertTrue(beta > 0.9 && beta < 0.95 && abs(slowed - sqrt(1.0 - beta * beta)) < 1e-6 && abs(clock - slowed) < 0.01, "at $beta of light its time goes $slowed as fast, its parts' $clock")
				set(inside, ship, throttle to 0f)
				LocalFrames.turn(frame, doubleArrayOf(4.0 * light * 0.05 / grid, 0.3 * radius / grid, 0.0), doubleArrayOf(-0.9 * light / grid, 0.0, 0.0), LocalFrames.now(server))
				LocalFrames.changed(server)
			}
			if (tick < 76) return@onEachTick
			frame.at(LocalFrames.now(server), r, v)
			val orbit = OrbitState(r, v, SphereFrames.gm(earth) / (grid * grid * grid))
			for (x in -4..4) for (z in -4..4) inside.setChunkForced(x, z, false)
			LocalFrames.remove(server, frame.id)
			CreateAstronautics.LOGGER.info("Impulse: stopped {} to {} radii from the Earth's middle", orbit.periapsis * grid / radius, orbit.apoapsis * grid / radius)
			assertTrue(frame.parent == key && orbit.periapsis * grid > 1.1 * radius && orbit.apoapsis * grid < 1.2 * radius, "run at the Earth, it's ${orbit.periapsis * grid / radius} to ${orbit.apoapsis * grid / radius} radii from its middle")
			succeed()
		}
	}

	/** Down from orbit round the Moon onto a place on its ground: turned to pass over it, braked, let down, and standing there. */
	@GameTest(template = MEDIUM, batch = "astronautics_go_down", timeoutTicks = 20_000)
	fun GameTestHelper.landsOnTheMoon() = asked("landsOnTheMoon") { down(null) }

	/** The same of one too heavy for its engine to hold up even there, with an antigravity drive to carry it. */
	@GameTest(template = MEDIUM, batch = "astronautics_go_down_carried", timeoutTicks = 60_000)
	fun GameTestHelper.landsCarried() = asked("landsCarried") { down(null, carried = true) }

	/** Over the Moon's ground but some way aside of its place, as [landsOnTheMoon] ends: let down there, with nothing loaded under it but by itself. */
	@GameTest(template = MEDIUM, batch = "astronautics_let_down", timeoutTicks = 4000)
	fun GameTestHelper.letDownOnTheMoon() = asked("letDownOnTheMoon") { down(2000.0) }

	/** From orbit round the Moon, or [high] blocks over its ground, onto it: just there with GPS over it, as from over its ground it has; without, some way off. With nothing but itself to keep it going. */
	private fun GameTestHelper.down(high: Double?, carried: Boolean = false) {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val play = SystemDimensions.play(galaxy.system(galaxy.home))
		val moon = play.bodies.single { it.name == "Moon" }
		val forced = HashMap<ServerLevel, HashSet<ChunkPos>>()
		var gps = emptyList<Pair<Long, UUID>>()
		// (A little off its orbit's plane, a quarter of the way round.)
		var site = doubleArrayOf(0.3, 0.25, 1.0).let { s -> val l = sqrt(s.sumOf { it * it }); List(3) { s[it] / l } }
		var id: UUID? = null
		var tick = 0
		var over = false
		onEachTick {
			tick++
			if (over) return@onEachTick
			if (tick == 2 && high != null) {
				val inside = PlanetSurfaces.surface(server, galaxy.home.id, moon.body!!)!!
				// (Only somewhere else there kept loaded, so that the level goes on.)
				inside.setChunkForced(0, 0, true); forced.getOrPut(inside) { HashSet() } += ChunkPos(0, 0)
				val origin = BlockPos(1000, 200, 1000)
				ChunkPos(origin).let { at -> for (x in -1..1) for (z in -1..1) inside.getChunk(at.x + x, at.z + z) }
				inside.setBlock(origin.offset(2, 1, 1), AstronauticsBlocks.FLIGHT_COMPUTER.get().defaultBlockState().setValue(FlightComputerBlock.PROGRAM, FlightComputerBlock.MOST), Block.UPDATE_ALL)
				val ship = buildShipIn(inside, origin, false, origin.offset(2, 1, 1))
				id = ship.uniqueId
				handle(ship).teleport(Vector3d(ship.logicalPose().position()).add(0.0, high - 200.0, 0.0), Quaterniond(ship.logicalPose().orientation()))
			} else if (tick == 2) {
				val key = SphereFrames.mapKey(galaxy.home.id, moon.path)
				val k = SphereFrames.SYSTEM_GRID / Grid.scale(galaxy, key)
				val from = circle(moon, 1.1, SpaceClock.now(server))
				val inside = LocalFrames.make(server, key, DoubleArray(3) { from.r[it] * k }, DoubleArray(3) { from.v[it] * k }).second
				for (x in -3..3) for (z in -3..3) { inside.setChunkForced(x, z, true); forced.getOrPut(inside) { HashSet() } += ChunkPos(x, z) }
				val origin = BlockPos(0, 64, 0)
				inside.setBlock(origin.offset(2, 1, 1), AstronauticsBlocks.FLIGHT_COMPUTER.get().defaultBlockState().setValue(FlightComputerBlock.PROGRAM, FlightComputerBlock.MOST), Block.UPDATE_ALL)
				id = (if (carried) buildShipIn(inside, origin, false, origin.offset(2, 1, 1), *drive(inside, origin, 7), engine = AstronauticsBlocks.ION_THRUSTER.get()).also {
					val weight = it.massTracker.mass * SphereFrames.gm(moon) / SphereFrames.trueRadius(moon).pow(2)
					assertTrue(weight > ThrusterKind.ION.thrust, "its engine's enough for it: it weighs $weight")
				} else buildShipIn(inside, origin, false, origin.offset(2, 1, 1))).uniqueId
			}
			if (tick < 10) return@onEachTick
			val (inside, ship) = find(server, id!!) ?: return@onEachTick
			val at = Flight.loaded(inside).firstOrNull { inside.getBlockEntity(it) is FlightComputerBlockEntity && PilotInput.shipAt(inside, it) == id } ?: return@onEachTick
			if (tick == 10 && high != null) Voyages.motion(server, id!!, true)!!.let { m ->
				// (150 blocks aside, by the middle's angle.)
				val far = sqrt(m.r.sumOf { it * it })
				val aside = 150.0 / SphereFrames.trueRadius(moon)
				val way = GlobeChart.toPlanet(DoubleArray(3) { m.r[it] / far }, SphereFrames.spin(m.play, m.body, m.t))
				site = doubleArrayOf(way[0] - 0.6 * aside, way[1] + 0.8 * aside, way[2]).let { s -> val l = sqrt(s.sumOf { it * it }); List(3) { s[it] / l } }
			}
			if (tick == 10) {
				if (high != null) gps = GpsCover.over(server, moon, site.toDoubleArray()) { it.access = Satellites.Access.EVERYONE }
				FlightComputers.go(inside, at, galaxy.home.id, moon.path, moon.radius, site)?.let { fail(it.string) }
			}
			// (On its own from here: nobody by, and nothing else keeping its level going.)
			if (tick == 10 && high == null) { for ((l, kept) in forced) for (c in kept) l.setChunkForced(c.x, c.z, false); forced.clear() }
			val computer = inside.getBlockEntity(at) as FlightComputerBlockEntity
			val going = Voyages.motion(server, id!!, true) ?: return@onEachTick
			val far = sqrt(going.r.sumOf { it * it })
			val way = DoubleArray(3).also { GlobeChart.toLevel(site.toDoubleArray(), SphereFrames.spin(going.play, going.body, going.t), it) }
			val off = sqrt((0..2).sumOf { (going.r[it] / far - way[it]).pow(2) }) * SphereFrames.trueRadius(moon)
			val speed = handle(ship).getLinearVelocity(Vector3d())
			if (tick % 200 == 0) CreateAstronautics.LOGGER.info("Down: tick {} in {}, {} radii out, {} blocks off, at {} going {}; {} burns, {} s left, {}; to push {} off straight up, its nose {} off that", tick, inside.dimension().location(), far / moon.radius, off, ship.logicalPose().position(), speed,
				computer.plan.burns.size, FlightComputers.left(id!!), computer.guide?.burning, FlightComputers.steering(id!!, inside.gameTime)?.let { acos(it.way.y.coerceIn(-1.0, 1.0)) },
				FlightComputers.steering(id!!, inside.gameTime)?.let { acos(ship.logicalPose().transformNormal(Vector3d(it.nose)).dot(it.way).coerceIn(-1.0, 1.0)) })
			if (computer.plan.goal != null && tick < (if (high != null) 3_900 else if (carried) 59_900 else 19_900)) {
				val frame = LocalFrames.frame(server, inside.dimension())
				val left = FlightComputers.left(id!!)
				if (frame != null && computer.guide?.burning != true && TimeWarp.asked(frame) <= 1.0 && !Voyages.finding(id!!) && (left == null || left > 5.0)) TimeWarp.ask(server, frame, 1000.0)
				return@onEachTick
			}
			over = true
			val planet = PlanetGravity.of(inside)
			val stands = "in ${inside.dimension().location()}, $off blocks off its place, going ${speed.length()}, after $tick ticks"
			CreateAstronautics.LOGGER.info("Down: {}", stands)
			SubLevelContainer.getContainer(inside)!!.removeSubLevel(ship, SubLevelRemovalReason.REMOVED)
			for ((l, kept) in forced) for (c in kept) l.setChunkForced(c.x, c.z, false)
			GpsCover.drop(server, gps)
			assertTrue(planet?.body?.path == moon.path && (if (high != null) off < 40.0 else off in 110.0..340.0) && speed.length() < 1.0, stands)
			succeed()
		}
	}

	/** A GPS satellite sent from low orbit to a place of a constellation's, nobody with it: it goes there, is the constellation's, and from then on is as long going round as its place is. */
	@GameTest(template = MEDIUM, batch = "astronautics_go_to_place", timeoutTicks = 20_000)
	fun GameTestHelper.fillsItsPlace() = asked("fillsItsPlace") {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val earth = SystemDimensions.play(galaxy.system(galaxy.home)).bodies.single { it.body?.overworld == true }
		val key = SphereFrames.mapKey(galaxy.home.id, earth.path)
		val k = SphereFrames.SYSTEM_GRID / Grid.scale(galaxy, key)
		val owner = hand()
		val plan = Constellations.Plan(UUID.randomUUID(), Satellites.Kind.GPS, galaxy.home.id, earth.path, SpaceClock.now(server), Constellation(3, 3, 1, 0.3, 1.25 * earth.radius), Satellites.Access.EVERYONE, emptyList())
		lateinit var frame: LocalFrames.Frame
		lateinit var inside: ServerLevel
		var id: UUID? = null
		var tick = 0
		var there = 0
		var over = false
		onEachTick {
			tick++
			if (over) return@onEachTick
			if (tick == 2) {
				Constellations.put(server, plan, owner.uuid, owner.scoreboardName)
				val from = circle(earth, 1.1, SpaceClock.now(server))
				LocalFrames.make(server, key, DoubleArray(3) { from.r[it] * k }, DoubleArray(3) { from.v[it] * k }).let { (f, l) -> frame = f; inside = l }
				for (x in -3..3) for (z in -3..3) inside.setChunkForced(x, z, true)
				val origin = BlockPos(0, 64, 0)
				inside.setBlock(origin.offset(2, 1, 1), AstronauticsBlocks.FLIGHT_COMPUTER.get().defaultBlockState().setValue(FlightComputerBlock.PROGRAM, FlightComputerBlock.MOST), Block.UPDATE_ALL)
				inside.setBlock(origin.offset(2, 1, 0), AstronauticsBlocks.GPS_TRANSMITTER.get().defaultBlockState(), Block.UPDATE_ALL)
				(inside.getBlockEntity(origin.offset(2, 1, 0)) as SatelliteBlockEntity).own(owner)
				id = buildShipIn(inside, origin, false, origin.offset(2, 1, 1), origin.offset(2, 1, 0)).uniqueId
			}
			if (tick < 10) return@onEachTick
			// (There, it's let be, and put away.)
			val at = if (there > 0) BlockPos.ZERO else Flight.loaded(inside).firstOrNull { inside.getBlockEntity(it) is FlightComputerBlockEntity } ?: return@onEachTick assertTrue(tick < 200 || over, "put away on its way, at tick $tick")
			if (tick == 10) FlightComputers.meet(inside, at, Constellations.place(plan.id, 1))?.let { fail(it.string) }
			if (tick == 10) for (x in -3..3) for (z in -3..3) inside.setChunkForced(x, z, false)
			val computer = inside.getBlockEntity(at) as? FlightComputerBlockEntity
			if (tick % 400 == 0) CreateAstronautics.LOGGER.info("To its place: tick {}, {} burns, pace {}, {}", tick, computer?.plan?.burns?.size, frame.pace, computer?.plan?.goal)
			if (computer?.plan?.goal != null && tick < 19_000) {
				val left = FlightComputers.left(id!!)
				if (TimeWarp.asked(frame) <= 1.0 && !Voyages.finding(id!!) && !Voyages.holds(id!!) && (left == null || left > 5.0)) TimeWarp.ask(server, frame, 1000.0)
				return@onEachTick
			}
			// (Kept there: once what it ran ahead by is let go of.)
			val r = DoubleArray(3); val v = DoubleArray(3)
			frame.at(SpaceClock.now(server), r, v)
			val to = Constellations.place(server, Constellations.place(plan.id, 1))!!
			// (The ship: it needn't be in the middle of its frame.)
			val ship = Voyages.motion(server, id!!) ?: return@onEachTick
			val off = sqrt((0..2).sumOf { (ship.r[it] - to.r[it]).pow(2) }) * SphereFrames.SYSTEM_GRID
			if (there % 200 == 0) CreateAstronautics.LOGGER.info("To its place: {} blocks off, {} ticks after it came, {} blocks from its frame's middle", off, there, sqrt((0..2).sumOf { (r[it] / k - ship.r[it]).pow(2) }) * SphereFrames.SYSTEM_GRID)
			if (there++ < 1600) return@onEachTick
			over = true
			val a = 1.0 / (2.0 / sqrt(r.sumOf { it * it }) - v.sumOf { it * it } / frame.fall.gm) / k
			val satellite = Satellites.data(server).satellites.values.firstOrNull { it.ship == id }
			val stands = "$off blocks off its place, its orbit ${a / plan.radius} as big, ${if (satellite?.plan == plan.id) "" else "not "}the constellation's and for ${satellite?.access}, after $tick ticks"
			CreateAstronautics.LOGGER.info("To its place: {}", stands)
			Constellations.forget(server, plan.id)
			LocalFrames.remove(server, frame.id)
			assertTrue(off < 2000.0 && abs(a / plan.radius - 1.0) < 1e-8 && satellite?.plan == plan.id && satellite.access == Satellites.Access.EVERYONE, stands)
			succeed()
		}
	}

	/** A circle over [body]'s equator, [high] of its radii out, at [t]. */
	private fun circle(body: PlayBody, high: Double, t: Double) = (high * body.radius).let { r -> Falling(body, doubleArrayOf(r, 0.0, 0.0), doubleArrayOf(0.0, 0.0, -sqrt(body.gm / r)), t) }

	/** Sent to a higher orbit, it raises it at both ends. */
	@GameTest(template = MEDIUM, batch = "astronautics_go_higher", timeoutTicks = 3000)
	fun GameTestHelper.goesToAHigherOrbit() = asked("goesToAHigherOrbit") { sentTo("Earth", 1.3, 2900) { _, earth, t -> circle(earth, 1.1, t) } }

	/** Nearly at the Moon, a little off its way there: put right, slowed as it passes, and into orbit round it. */
	@GameTest(template = MEDIUM, batch = "astronautics_go_to_moon", timeoutTicks = 6000)
	fun GameTestHelper.arrivesAtTheMoon() = asked("arrivesAtTheMoon") { sentTo("Moon", 1.2, 5900) { play, earth, t ->
		val moon = play.bodies.single { it.name == "Moon" }
		val from = circle(earth, 1.1, t)
		val route = Transfers(play).go(from, moon, 1.2 * moon.radius, 10.0)!!
		val coast = Trajectory(play, earth, from.r, from.v, t, route.burns.take(1)).arcs[1]
		val at = coast.to - 0.05 * (coast.to - coast.from)
		val r = DoubleArray(3); val v = DoubleArray(3)
		coast.conic.at(at, r, v)
		Falling(earth, r, DoubleArray(3) { v[it] * 1.002 }, at)
	} }

	/** To the Moon at impulse, from behind the Earth: aside till it's clear of that, there in some minutes, and round it. */
	@GameTest(template = MEDIUM, batch = "astronautics_dash_to_moon", timeoutTicks = 14_000)
	fun GameTestHelper.dashesToTheMoon() = asked("dashesToTheMoon") { sentTo("Moon", 1.2, 13_900, impulse = true, start = ::behind) }

	/** The same at warp, its switch on: round the Earth, and out of it on its circle there. */
	@GameTest(template = MEDIUM, batch = "astronautics_warp_to_moon", timeoutTicks = 8000)
	fun GameTestHelper.warpsToTheMoon() = asked("warpsToTheMoon") { sentTo("Moon", 1.2, 7900, warp = true, start = ::behind) }

	/** From round the Earth to a world of another star's, and into orbit round it. */
	@GameTest(template = MEDIUM, batch = "astronautics_warp_to_star", timeoutTicks = 24_000)
	fun GameTestHelper.warpsToAnotherStar() = asked("warpsToAnotherStar") { sentTo("another star's", 1.2, 23_900, warp = true, far = true) { _, earth, t -> circle(earth, 1.1, t) } }

	/** Round the [earth], just where that hides the Moon. */
	private fun behind(play: PlaySystem, earth: PlayBody, t: Double): Falling {
		val moon = DoubleArray(3).also { play.position(play.bodies.single { it.name == "Moon" }, t, it) }
		val at = DoubleArray(3).also { play.position(earth, t, it) }
		val away = Vector3d(at[0] - moon[0], at[1] - moon[1], at[2] - moon[2]).normalize()
		val r = 1.1 * earth.radius; val v = sqrt(earth.gm / r)
		val along = Vector3d(away).cross(0.0, 1.0, 0.0).normalize()
		return Falling(earth, doubleArrayOf(away.x * r, away.y * r, away.z * r), doubleArrayOf(along.x * v, along.y * v, along.z * v), t)
	}

	/** To Mars at impulse: near light's speed on the way (several minutes: only when asked for by name). */
	@GameTest(template = MEDIUM, batch = "astronautics_dash_to_mars", timeoutTicks = 40_000)
	fun GameTestHelper.dashesToMars() = if (System.getProperty("astronautics.flightOnly")?.contains("dashesToMars") == true) sentTo("Mars", 1.2, 39_900, impulse = true) { _, earth, t -> circle(earth, 1.1, t) } else succeed()

	/** To another ship in orbit, a third of the way round ahead, higher and tilted: up to it and stopped by it. */
	@GameTest(template = MEDIUM, batch = "astronautics_go_to_ship", timeoutTicks = 12_000)
	fun GameTestHelper.meetsAnotherShip() = asked("meetsAnotherShip") { sentTo("Earth", 1.2, 11_900, { earth, t ->
		val r = 1.2 * earth.radius; val v = sqrt(earth.gm / r); val a = 2.0
		Falling(earth, doubleArrayOf(r * cos(a), 0.05 * r * sin(a), -r * sin(a)), doubleArrayOf(-v * sin(a), 0.05 * v * cos(a), -v * cos(a)), t)
	}) { _, earth, t -> circle(earth, 1.1, t) } }

	/** The whole way from low orbit to [astronautics.goTo] (some minutes and more: only when asked for). */
	@GameTest(template = MEDIUM, batch = "astronautics_go_far", timeoutTicks = 100_000)
	fun GameTestHelper.goesAllTheWay() {
		val goal = System.getProperty("astronautics.goTo") ?: return succeed()
		sentTo(goal, 1.1, 99_000) { _, earth, t -> circle(earth, 1.05, t) }
	}

	/** Two ships by each other in one frame: the one to be run fast is given its own, where it was and going as it did; the other's left where it is. */
	@GameTest(template = MEDIUM, batch = "astronautics_time_warp_alone", timeoutTicks = 200)
	fun GameTestHelper.warpTakesOneShip() {
		val server = level.server
		lateinit var frame: LocalFrames.Frame
		lateinit var inside: ServerLevel
		val forced = ArrayList<ChunkPos>()
		val ships = ArrayList<ServerSubLevel>()
		var tick = 0
		onEachTick {
			tick++
			if (tick == 2) {
				val galaxy = GalaxyWorld.of(server)
				val earth = SystemDimensions.play(galaxy.system(galaxy.home)).bodies.single { it.body?.overworld == true }
				val key = SphereFrames.mapKey(galaxy.home.id, earth.path)
				val k = SphereFrames.SYSTEM_GRID / Grid.scale(galaxy, key)
				val r = 5.0 * earth.radius
				LocalFrames.make(server, key, doubleArrayOf(r * k, 0.0, 0.0), doubleArrayOf(0.0, 0.0, -sqrt(earth.gm / r) * k)).let { (f, l) -> frame = f; inside = l }
				for (x in -4..4) for (z in -4..4) { inside.setChunkForced(x, z, true); forced += ChunkPos(x, z) }
				ships += buildShipIn(inside, BlockPos(-20, 64, 0), false)
				ships += buildShipIn(inside, BlockPos(20, 64, 0), false)
			}
			if (tick != 30) return@onEachTick
			val before = ShipMotion.of(inside, ships[0], handle(ships[0]).getLinearVelocity(Vector3d()))!!
			val id = ships[0].uniqueId
			val made = LocalFrames.alone(server, frame, inside, ships[0])
			val there = made?.let { server.getLevel(it.key) }
			val moved = there?.let { LocalFrames.ships(it).singleOrNull() }
			val after = moved?.let { ShipMotion.of(there, it, handle(it).getLinearVelocity(Vector3d())) }
			val left = LocalFrames.ships(inside).map { it.uniqueId }
			for (c in forced) inside.setChunkForced(c.x, c.z, false)
			made?.let { LocalFrames.remove(server, it.id) }
			if (made !== frame) LocalFrames.remove(server, frame.id)
			assertTrue(made != null && made !== frame && moved?.uniqueId == id, "it's not been given a frame of its own")
			assertTrue(left == listOf(ships[1].uniqueId), "left behind: $left")
			val off = sqrt((0..2).sumOf { (after!!.r[it] - before.r[it]).pow(2) }) * SphereFrames.SYSTEM_GRID
			assertTrue(off < 2.0, "it's $off blocks from where it was")
			succeed()
		}
	}

	/** The engines switched off, or its engine cut: the throttle open pushes nothing. */
	@GameTest(template = MEDIUM, batch = "astronautics_flight_engines_off", timeoutTicks = 120)
	fun GameTestHelper.enginesOffPushNothing() {
		clearHoles()
		val ship = buildShip()
		fly(ship, PilotInput(Vector3d(), Vector3d()), 15, throttle to 1f, ControlChannels.ENGINES.get() to 0f) {
			val v = handle(ship).getLinearVelocity(Vector3d())
			assertTrue(abs(v.z) < 0.2) { "Ship with its engines off flew forward: $v" }
		}
	}

	/** The RCS jets move it the way its pilot wants, once they're switched on; and the main engine takes no part. */
	@GameTest(template = MEDIUM, batch = "astronautics_flight_jets", timeoutTicks = 200)
	fun GameTestHelper.jetsMoveItSideways() {
		clearHoles()
		keepChunksLoaded()
		val level = level as ServerLevel
		val ship = buildShipIn(level, absolutePos(BlockPos(8, 18, 8)), rcs = true)
		var off = 0.0
		var tick = 0
		onEachTick {
			tick++
			Flight.setControls(ship.uniqueId, PilotInput.toShip(Direction.NORTH, PilotInput(Vector3d(1.0, 0.0, 0.0), Vector3d()), level.gameTime))
			if (tick == 8) { off = handle(ship).getLinearVelocity(Vector3d()).x; set(level, ship, rcsJets to 1f) }
			if (tick == 16) {
				val v = handle(ship).getLinearVelocity(Vector3d())
				remove(ship)
				assertTrue(abs(off) < 0.05) { "Jets switched off moved the ship at $off" }
				assertTrue(v.x > off + 0.1 && abs(v.z) < 0.3) { "Jets to the right moved the ship at $v" }
				succeed()
			}
		}
	}

	// --- Panels ---

	private fun GameTestHelper.panel(at: BlockPos, facing: Direction): BlockPos {
		// (As placed by hand: its corners worked out, its settings those by it.)
		val block = AstronauticsBlocks.CONTROL_PANEL.get()
		val pos = absolutePos(at)
		level.setBlock(pos, Block.updateFromNeighbourShapes(block.defaultBlockState().setValue(ControlPanelBlock.FACING, facing), level, pos), Block.UPDATE_ALL)
		block.setPlacedBy(level, pos, level.getBlockState(pos), null, ItemStack.EMPTY)
		return pos
	}

	/** Someone to work the panels. */
	private fun GameTestHelper.hand(): ServerPlayer = FakePlayerFactory.get(level as ServerLevel, GameProfile(UUID.randomUUID(), "Hand"))

	/** [stack] used on the panel at [pos], ([x], [z]) across its block (0 to 1), from above. */
	private fun GameTestHelper.use(player: ServerPlayer, stack: ItemStack, pos: BlockPos, x: Double, z: Double) {
		player.setItemInHand(InteractionHand.MAIN_HAND, stack)
		val hit = BlockHitResult(Vec3(pos.x + x, pos.y + 0.75, pos.z + z), Direction.UP, pos, false)
		level.getBlockState(pos).useItemOn(stack, level, player, InteractionHand.MAIN_HAND, hit)
	}

	private fun GameTestHelper.panelAt(pos: BlockPos) = level.getBlockEntity(pos) as ControlPanelBlockEntity

	private fun item(module: String) = ItemStack(ControlModules.items.first { it.id.path == "module_$module" }.get())

	/** Panels round whoever sits there turn their corners inward, each with a slot more, its middle for small modules only; an outer corner has one. A wide one goes across two panels as well as on one. */
	@GameTest(template = MEDIUM, batch = "astronautics_flight_panel_corners", timeoutTicks = 40)
	fun GameTestHelper.panelsTurnCorners() {
		// (A U open to the south: whoever sits in it looks north; at each side a panel to their left, looked at west, and right, east.)
		val left = panel(BlockPos(8, 2, 9), Direction.WEST)
		val right = panel(BlockPos(10, 2, 9), Direction.EAST)
		val ahead = panel(BlockPos(9, 2, 8), Direction.NORTH)
		val cornerLeft = panel(BlockPos(8, 2, 8), Direction.NORTH)
		val cornerRight = panel(BlockPos(10, 2, 8), Direction.NORTH)
		fun shape(pos: BlockPos) = level.getBlockState(pos).getValue(ControlPanelBlock.SHAPE)
		assertTrue(shape(cornerLeft) == StairsShape.INNER_LEFT) { "The left corner's ${shape(cornerLeft)}" }
		assertTrue(shape(cornerRight) == StairsShape.INNER_RIGHT) { "The right corner's ${shape(cornerRight)}" }
		for (pos in listOf(left, right, ahead)) assertTrue(shape(pos) == StairsShape.STRAIGHT) { "A panel in the U's ${shape(pos)}" }
		// (An outer corner: the one ahead of it faces across.)
		val outer = panel(BlockPos(14, 2, 9), Direction.NORTH)
		panel(BlockPos(14, 2, 8), Direction.WEST)
		assertTrue(shape(outer) == StairsShape.OUTER_LEFT) { "The outer corner's ${shape(outer)}" }

		val player = hand()
		// (A wide one never goes on a corner's middle.)
		use(player, item("yoke"), cornerLeft, 0.2, 0.2)
		assertTrue(panelAt(cornerLeft).modules.isEmpty() && panelAt(ahead).modules.isEmpty()) { "A yoke went on a corner's middle" }
		// (On a corner's arm it goes across to the next panel: the one ahead's, its left half on the corner. Used on either half it's the same one.)
		use(player, item("yoke"), cornerLeft, 0.8, 0.2)
		assertTrue(panelAt(cornerLeft).modules.singleOrNull()?.slot == PanelSlot.FAR_RIGHT) { "The yoke across two panels: ${panelAt(cornerLeft).modules.map { it.slot }}" }
		assertTrue(panelAt(ahead).on(PanelSlot.FAR_LEFT)?.panel === panelAt(cornerLeft)) { "The panel ahead doesn't know half a yoke's on it" }
		use(player, item("gauge"), ahead, 0.2, 0.2)
		assertTrue(panelAt(ahead).modules.isEmpty()) { "A gauge went where half a yoke is" }
		use(player, AllItems.WRENCH.asStack(), ahead, 0.2, 0.2)
		assertTrue(panelAt(cornerLeft).modules.isEmpty()) { "The wrench on the yoke's other half left it on" }
		// (On a side arm of a corner, across to the panel at the side.)
		use(player, item("yoke"), cornerLeft, 0.2, 0.8)
		assertTrue(panelAt(left).modules.singleOrNull()?.slot == PanelSlot.FAR_RIGHT && panelAt(cornerLeft).on(PanelSlot.NEAR_LEFT) != null) { "No yoke across the side arm: ${panelAt(left).modules.map { it.slot }}" }
		use(player, AllItems.WRENCH.asStack(), cornerLeft, 0.2, 0.8)
		// (A straight panel with one stays straight; its half goes with either panel.)
		val wide = panel(BlockPos(4, 2, 8), Direction.NORTH)
		use(player, item("yoke"), wide, 0.4, 0.2)
		panel(BlockPos(4, 2, 9), Direction.WEST)
		assertTrue(panelAt(wide).flies && shape(wide) == StairsShape.STRAIGHT) { "A panel with a yoke on it bent: ${shape(wide)}" }
		val one = panel(BlockPos(4, 2, 13), Direction.NORTH)
		val two = panel(BlockPos(5, 2, 13), Direction.NORTH)
		use(player, item("yoke"), two, 0.1, 0.2)
		assertTrue(panelAt(one).modules.singleOrNull()?.slot == PanelSlot.FAR_RIGHT) { "Used by the seam, the yoke isn't across it" }
		level.destroyBlock(two, false)
		assertTrue(panelAt(one).modules.isEmpty()) { "Half a yoke hangs where its other panel was" }
		// (All three of a corner's take a small one.)
		for ((x, z) in listOf(0.2 to 0.2, 0.8 to 0.2, 0.8 to 0.8)) use(player, item("gauge"), cornerRight, x, z)
		assertTrue(panelAt(cornerRight).modules.map { it.slot }.toSet() == setOf(PanelSlot.FAR_LEFT, PanelSlot.FAR_RIGHT, PanelSlot.NEAR_RIGHT)) { "The corner took ${panelAt(cornerRight).modules.map { it.slot }}" }
		for ((x, z) in listOf(0.2 to 0.2, 0.8 to 0.2, 0.8 to 0.8)) use(player, AllItems.WRENCH.asStack(), cornerRight, x, z)
		// (The left corner's nearer slot, on its left: there only as it turns.)
		use(player, item("gauge"), cornerLeft, 0.2, 0.8)
		assertTrue(panelAt(cornerLeft).on(PanelSlot.NEAR_LEFT) != null) { "No gauge on the corner's near slot" }
		use(player, item("gauge"), cornerLeft, 0.8, 0.8)
		assertTrue(panelAt(cornerLeft).modules.size == 1) { "A gauge went where the panel has no slot" }
		// (With it there, the panel keeps its corner when the one that made it goes; the other corner straightens.)
		level.destroyBlock(left, false); level.destroyBlock(right, false)
		assertTrue(shape(cornerLeft) == StairsShape.INNER_LEFT) { "The corner straightened under its gauge: ${shape(cornerLeft)}" }
		assertTrue(shape(cornerRight) == StairsShape.STRAIGHT) { "The bare corner didn't straighten: ${shape(cornerRight)}" }
		player.discard()
		succeed()
	}

	/** Modules go on the slots they're used on, two for a wide one; a wrench takes them off; breaking the panel drops them. */
	@GameTest(template = MEDIUM, batch = "astronautics_flight_panel_modules", timeoutTicks = 60)
	fun GameTestHelper.panelsTakeModules() {
		// (Facing east: far is east, left is north.)
		val pos = panel(BlockPos(9, 2, 9), Direction.EAST)
		val player = hand()
		player.setGameMode(GameType.SURVIVAL)
		use(player, item("throttle"), pos, 0.75, 0.25)
		assertTrue(panelAt(pos).on(PanelSlot.FAR_LEFT)?.fitted?.module === ControlModules.THROTTLE.get()) { "No lever on the far left: ${panelAt(pos).modules.map { it.id to it.slot }}" }
		assertTrue(player.mainHandItem.isEmpty) { "The lever's still in hand" }
		use(player, item("yoke"), pos, 0.75, 0.75)
		assertTrue(panelAt(pos).modules.size == 1) { "A yoke went where only one slot's free" }
		use(player, AllItems.WRENCH.asStack(), pos, 0.75, 0.25)
		assertTrue(panelAt(pos).modules.isEmpty()) { "The wrench left the lever on" }
		assertTrue(player.inventory.items.any { (it.item as? ControlModuleItem)?.module === ControlModules.THROTTLE.get() }) { "The lever wasn't given back" }
		use(player, item("yoke"), pos, 0.75, 0.75)
		assertTrue(panelAt(pos).flies) { "No yoke on two free slots" }
		level.destroyBlock(pos, true)
		assertItemEntityPresent(ControlModules.items.first { it.id.path == "module_yoke" }.get(), BlockPos(9, 2, 9), 2.0)
		player.discard()
		succeed()
	}

	/** Panels that touch are one: what's set on one's set on all, a new one's set as they are; and it's all there loaded again. */
	@GameTest(template = MEDIUM, batch = "astronautics_flight_panel_settings", timeoutTicks = 40)
	fun GameTestHelper.panelsAreSetAsOne() {
		val a = panel(BlockPos(8, 2, 9), Direction.NORTH)
		val b = panel(BlockPos(9, 2, 9), Direction.NORTH)
		val player = hand()
		use(player, item("throttle"), a, 0.25, 0.25)
		use(player, item("switches"), b, 0.25, 0.25)
		// (The far end of the lever's track is full; the near end nothing.)
		use(player, ItemStack.EMPTY, a, 0.25, 0.06)
		assertTrue(panelAt(b).settings[throttle] > 0.9f) { "The lever pushed on one panel left the other's throttle at ${panelAt(b).settings[throttle]}" }
		// (The second switch, far right of the bank: the jets.)
		use(player, ItemStack.EMPTY, b, 0.38, 0.12)
		assertTrue(panelAt(a).settings.on(rcsJets) && panelAt(a).settings.on(ControlChannels.SAS.get())) { "The switch thrown on one panel isn't on the other" }
		val c = panel(BlockPos(10, 2, 9), Direction.NORTH)
		assertTrue(panelAt(c).settings.same(panelAt(a).settings) && panelAt(c).settings.on(rcsJets)) { "A panel put by them isn't set as they are" }
		// (Sneaking, an empty hand puts a switch on the next thing; saved and loaded, it's as it was.)
		player.isShiftKeyDown = true
		use(player, ItemStack.EMPTY, b, 0.12, 0.12)
		val changed = panelAt(b).modules.single().channels
		assertTrue(changed[0] != ControlChannels.SAS.get().id) { "The first switch is still on SAS" }
		val copy = ControlPanelBlockEntity(b, level.getBlockState(b))
		copy.loadWithComponents(panelAt(b).saveWithFullMetadata(level.registryAccess()), level.registryAccess())
		assertTrue(copy.modules.single().channels == changed && copy.settings.same(panelAt(b).settings)) { "Loaded, the panel's ${copy.modules.map { it.channels }}, ${copy.settings.revision}" }
		player.discard()
		succeed()
	}

	/** A yoke across two panels stays so as they're made a ship, nothing falling off; and the one with only half of it doesn't bend. */
	@GameTest(template = MEDIUM, batch = "astronautics_flight_panel_ship", timeoutTicks = 60)
	fun GameTestHelper.wideModuleGoesAboard() {
		val level = level as ServerLevel
		val one = panel(BlockPos(8, 4, 8), Direction.NORTH)
		val two = panel(BlockPos(9, 4, 8), Direction.NORTH)
		val player = hand()
		use(player, item("yoke"), two, 0.1, 0.2)
		player.discard()
		// (Ahead of it one facing left: it would turn an outer corner, its only slot the bend's, under half the yoke.)
		val side = panel(BlockPos(9, 4, 7), Direction.WEST)
		val ship = SubLevelAssemblyHelper.assembleBlocks(level, one, listOf(side, two, one), BoundingBox3i(one.north(), two))
		runAfterDelay(10) {
			val aboard = Flight.loaded(level).mapNotNull { level.getBlockEntity(it) as? ControlPanelBlockEntity }
				.filter { PilotInput.shipAt(level, it.blockPos) == ship.uniqueId }
			assertTrue(aboard.size == 3) { "${aboard.size} panels aboard, not 3" }
			val has = aboard.singleOrNull { it.flies }
			assertTrue(has != null) { "The yoke isn't aboard" }
			val half = aboard.single { it.blockPos == has!!.blockPos.east() }
			assertTrue(half.on(PanelSlot.FAR_LEFT)?.panel === has) { "The yoke's other half isn't on the panel beside it" }
			assertTrue(half.blockState.getValue(ControlPanelBlock.SHAPE) == StairsShape.STRAIGHT) { "The panel with half a yoke bent" }
			remove(ship)
			succeed()
		}
	}

	/** The thrusters aboard [ship]. */
	private fun thrusters(ship: ServerSubLevel): List<ThrusterBlockEntity> {
		val container = SubLevelContainer.getContainer(ship.level) ?: return emptyList()
		return Flight.loaded(ship.level).filter { container.inBounds(it) && container.getPlot(ChunkPos(it))?.subLevel === ship }
			.mapNotNull { ship.level.getBlockEntity(it) as? ThrusterBlockEntity }
	}

	/** With no gyroscope and no RCS, yawing right under thrust: its engines tilt their nozzles, within their gimbals, and turn it. */
	@GameTest(template = MEDIUM, batch = "astronautics_flight_gimbal", timeoutTicks = 120)
	fun GameTestHelper.enginesTiltToTurn() {
		clearHoles()
		val ship = buildShip(gyroscope = false)
		var tilted = 0f
		onEachTick { tilted = maxOf(tilted, thrusters(ship).filter { it.throttle > 0.0 }.maxOfOrNull { it.tilt.length() } ?: 0f) }
		fly(ship, PilotInput(Vector3d(), Vector3d(0.0, 1.0, 0.0)), 15, throttle to 1f) {
			val spin = handle(ship).getAngularVelocity(Vector3d())
			assertTrue(tilted in 0.5f..5.05f) { "Its engines tilted $tilted degrees" }
			assertTrue(spin.dot(ship.logicalPose().transformNormal(Vector3d(0.0, 1.0, 0.0))) < -0.2) { "Yawing right on its gimbals it spins at $spin" }
		}
	}

	/** Gimbals alone: four engines in a square give the torque asked for about each axis, and no more tilt than theirs; one can't roll; an ion engine is fixed. */
	@GameTest(template = MEDIUM, batch = "astronautics_flight_gimbals", timeoutTicks = 40)
	fun GameTestHelper.gimbalsGiveWhatsAsked() {
		val level = level as ServerLevel
		fun engines(block: ThrusterBlock, vararg at: Pair<Int, Int>): List<ShipThruster> = at.map { (x, z) ->
			val pos = absolutePos(BlockPos(x, 4, z))
			level.setBlock(pos, block.defaultBlockState().setValue(DirectionalBlock.FACING, Direction.DOWN), Block.UPDATE_ALL)
			ShipParts().also((level.getBlockEntity(pos) as ThrusterBlockEntity)::addTo).thrusters.single()
		}
		/** What [engines], firing, give more of about [centre] for being asked for [torque]; and what's left of it. */
		fun steer(engines: List<ShipThruster>, centre: Vector3d, torque: Vector3d): Pair<Vector3d, Vector3d> {
			fun sum() = engines.fold(Vector3d()) { sum, t -> sum.add(Vector3d(t.at).sub(centre).cross(Vector3d(t.direction).mul(t.thrust))) }
			for (t in engines) t.direction.set(0.0, 1.0, 0.0)
			val before = sum()
			val rest = Vector3d(torque)
			Gimbals.steer(engines, DoubleArray(engines.size) { 1.0 }, centre, rest)
			val given = sum().sub(before)
			assertTrue(Vector3d(given).add(rest).distance(torque) < 1e-6 * torque.length() + 1e-6) { "Gave $given of $torque, but left $rest" }
			for (t in engines) assertTrue(t.direction.angle(Vector3d(0.0, 1.0, 0.0)) <= 5.001 * PI / 180) { "Tilted ${t.direction}" }
			return given to rest
		}
		val axes = listOf(Vector3d(1.0, 0.0, 0.0), Vector3d(0.0, 1.0, 0.0), Vector3d(0.0, 0.0, 1.0))
		val hydrogen = AstronauticsBlocks.HYDROGEN_THRUSTER.get()
		val four = engines(hydrogen, 4 to 4, 8 to 4, 4 to 8, 8 to 8)
		val above = four.fold(Vector3d()) { sum, t -> sum.add(t.at) }.div(4.0).add(0.0, 6.0, 0.0)
		val thrust = four[0].thrust
		for (axis in axes) for (way in listOf(1.0, -1.0)) {
			val small = Vector3d(axis).mul(way * 0.2 * thrust)
			val (given, _) = steer(four, above, small)
			assertTrue(given.distance(small) < 0.05 * small.length()) { "Asked for $small, four engines gave $given" }
			val (most, _) = steer(four, above, Vector3d(axis).mul(way * 1000.0 * thrust))
			assertTrue(most.dot(axis) * way > 0.8 * thrust && most.angle(Vector3d(axis).mul(way)) < 0.1) { "Asked for all they have about $axis ($way), four engines gave $most" }
		}
		steer(four, above, Vector3d(0.0, 0.0, 0.0))
		assertTrue(four.all { it.entity.thruster.tilt.length() == 0f }) { "Asked for nothing, they're tilted" }
		// (One, under the middle: it pitches and yaws its ship, and can't roll it.)
		val one = engines(hydrogen, 12 to 12)
		val over = Vector3d(one[0].at).add(0.0, 6.0, 0.0)
		assertTrue(steer(one, over, Vector3d(0.3 * thrust, 0.0, 0.0)).first.x > 0.28 * thrust) { "One engine doesn't turn its ship over" }
		assertTrue(steer(one, over, Vector3d(0.0, 0.3 * thrust, 0.0)).first.length() < 1e-3 * thrust) { "One engine, under the middle, rolls its ship" }
		val ion = engines(AstronauticsBlocks.ION_THRUSTER.get(), 15 to 4)
		assertTrue(steer(ion, Vector3d(ion[0].at).add(0.0, 6.0, 0.0), Vector3d(thrust, 0.0, 0.0)).first.length() == 0.0) { "An ion engine tilts" }
		succeed()
	}
}
