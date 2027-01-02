package net.kernelpanicsoft.astronautics.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour
import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.api.physics.constraint.FixedConstraintConfiguration
import dev.ryanhcode.sable.api.physics.constraint.FixedConstraintHandle
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.content.flight.Flight
import net.kernelpanicsoft.astronautics.content.gravity.GravityGeneratorBlockEntity
import net.kernelpanicsoft.astronautics.content.gravity.GravitySetting
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3
import org.joml.Quaterniond
import org.joml.Vector3d
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max

/**
 * A ship with its own gravity, for tests: a deck nine blocks a side with a wall along its south edge, a generator ([main]) on a motor in the deck's middle, and a
 * weaker one ([aside]) on the east edge, whose pull's east. Places aboard are from its deck's north-west corner, its top one up.
 */
internal class GravityShip(private val level: ServerLevel, private val origin: BlockPos) {
	val ship: ServerSubLevel

	init {
		val all = ArrayList<BlockPos>()
		fun put(x: Int, y: Int, z: Int, state: BlockState) = origin.offset(x, y, z).let { level.setBlock(it, state, Block.UPDATE_ALL); all += it }
		fun motor(x: Int, y: Int, z: Int, way: Direction) {
			put(x, y, z, AllBlocks.CREATIVE_MOTOR.get().defaultBlockState().setValue(DirectionalKineticBlock.FACING, way))
			(level.getBlockEntity(origin.offset(x, y, z)) as SmartBlockEntity).getBehaviour(ScrollValueBehaviour.TYPE)!!.setValue(64)
		}
		fun generator(x: Int, y: Int, z: Int, up: Direction) = put(x, y, z, AstronauticsBlocks.GRAVITY_GENERATOR.get().defaultBlockState().setValue(DirectionalKineticBlock.FACING, up))
		for (x in 0..8) for (z in 0..8) if (x != 4 || z != 4) put(x, 0, z, (if (x % 8 == 0 && z % 4 == 0) Blocks.SEA_LANTERN else if ((x + z) % 2 == 0) Blocks.SMOOTH_STONE else Blocks.POLISHED_ANDESITE).defaultBlockState())
		for (x in 0..8) for (y in 1..3) put(x, y, 8, (if (y == 2 && x % 3 == 1) Blocks.SEA_LANTERN else Blocks.IRON_BLOCK).defaultBlockState())
		put(9, 0, 4, Blocks.IRON_BLOCK.defaultBlockState())
		motor(4, 0, 4, Direction.UP); generator(4, 1, 4, Direction.UP)
		motor(9, 1, 4, Direction.WEST); generator(8, 1, 4, Direction.WEST)
		ship = SubLevelAssemblyHelper.assembleBlocks(level, origin.offset(4, 0, 4), all, BoundingBox3i(origin, origin.offset(9, 3, 8)))
	}

	private fun generators() = Flight.loaded(level).mapNotNull { level.getBlockEntity(it) as? GravityGeneratorBlockEntity }.filter { Sable.HELPER.getContaining(it) === ship }
	val main: GravityGeneratorBlockEntity get() = generators().single { it.up == Direction.UP }
	val aside: GravityGeneratorBlockEntity get() = generators().single { it.up == Direction.WEST }

	/** The deck's corner, in the ship's plot. */
	private val corner: BlockPos by lazy { main.blockPos.offset(-4, -1, -4) }

	/** Where a place aboard is in its level, and back. */
	fun out(x: Double, y: Double, z: Double): Vec3 = ship.logicalPose().transformPosition(Vec3(corner.x + x, corner.y + y, corner.z + z))
	fun aboard(at: Vec3): Vec3 = ship.logicalPose().transformPositionInverse(at).subtract(corner.x.toDouble(), corner.y.toDouble(), corner.z.toDouble())
	fun block(x: Int, y: Int, z: Int): BlockPos = corner.offset(x, y, z)

	/** Turned to [turn], about where it is or at [at], and still. */
	fun turn(turn: Quaterniond, at: Vector3d = Vector3d(ship.logicalPose().position())) {
		val handle = RigidBodyHandle.of(ship) ?: return
		handle.teleport(at, turn)
		handle.addLinearAndAngularVelocity(handle.getLinearVelocity(Vector3d()).negate(), handle.getAngularVelocity(Vector3d()).negate())
	}

	private var held: FixedConstraintHandle? = null

	/** Held where it is against any pull, upright or ([over]) upside down. */
	fun hold(over: Boolean) {
		held?.remove()
		val turn = if (over) Quaterniond().rotateZ(PI) else Quaterniond()
		val middle = Vector3d(main.blockPos.x + 0.5, main.blockPos.y + 0.5, main.blockPos.z + 0.5)
		val about = Vector3d(ship.logicalPose().position())
		val off = Quaterniond(turn).mul(Quaterniond(ship.logicalPose().orientation()).conjugate()).transform(ship.logicalPose().transformPosition(Vector3d(middle)).sub(about))
		turn(turn, Vector3d(about))
		val at = off.add(about)
		held = SubLevelContainer.getContainer(level)!!.physicsSystem().pipeline.addConstraint(ship, null, FixedConstraintConfiguration(middle, at, turn))
	}

	companion object {
		/** A frame of its own far from anything that pulls, in home's cell. */
		fun nowhere(server: MinecraftServer): Pair<LocalFrames.Frame, ServerLevel> {
			val galaxy = GalaxyWorld.of(server)
			val (frame, level) = LocalFrames.make(server, SpaceDimensions.key(galaxy, galaxy.home.id), doubleArrayOf(0.0, 2000.0, 0.0), DoubleArray(3))
			for (x in -2..2) for (z in -2..2) level.setChunkForced(x, z, true)
			return frame to level
		}
	}
}

/** Ships' own gravity (ShipGravity): what's in a generator's field falls its way, as hard as it's set, whatever way up the ship is and whatever else pulls there. */
@Suppress("unused")
class GravityGameTest {
	private fun item(level: ServerLevel, at: Vec3): ItemEntity = ItemEntity(level, at.x, at.y, at.z, ItemStack(Items.IRON_INGOT), 0.0, 0.0, 0.0).also { it.setPickUpDelay(32767); it.moveTo(at.x, at.y - it.eyeHeight, at.z); level.addFreshEntity(it) }

	/** How high [entity]'s feet are over the deck, hung from its eyes. */
	private fun GravityShip.over(entity: Entity): Double = aboard(entity.eyePosition).y - entity.eyeHeight - 1.0

	@GameTest(template = SMALL, batch = "astronautics_gravity_space", timeoutTicks = 400)
	fun GameTestHelper.decksPullInSpace() {
		val server = level.server
		val (frame, inside) = GravityShip.nowhere(server)
		lateinit var it: GravityShip
		lateinit var ingot: ItemEntity
		lateinit var pig: Entity
		lateinit var light: ItemEntity
		lateinit var drifting: ItemEntity
		var speed = Vec3.ZERO
		var full = 0.0
		var from = Vec3.ZERO
		val turn = Quaterniond().rotateYXZ(0.6, 0.4, 2.5)
		var tick = 0
		onEachTick {
			when (++tick) {
				2 -> it = GravityShip(inside, BlockPos(0, 60, 0))
				20 -> {
					it.aside.setting[GravitySetting.STRENGTH] = 32
					it.turn(turn)
				}
				30 -> {
					val load = it.main.calculateStressApplied()
					assertTrue(it.main.running && it.aside.running && it.main.field() != null) { "the generators aren't running (${it.main.speed}, ${it.aside.speed})" }
					assertTrue(abs(load - 2.048f * 16f) < 0.01f && it.aside.calculateStressApplied() == load / 2f) { "a field of 2048 blocks at 1 g loads its shaft by $load, one half as strong ${it.aside.calculateStressApplied()}" }
					ingot = item(inside, it.out(2.5, 4.0, 2.5))
					pig = EntityType.PIG.create(inside)!!.also { p -> val at = it.out(2.5, 3.5, 6.0); p.moveTo(at.x, at.y - p.eyeHeight, at.z); inside.addFreshEntity(p) }
				}
				40 -> full = 4.0 - it.aboard(ingot.eyePosition).y
				100 -> {
					val (i, p) = it.over(ingot) to it.over(pig)
					CreateAstronautics.LOGGER.info("Ship gravity: upside down in space, an ingot {} over the deck at {}, a pig {} at {}, still to {}; {} down in ten ticks", i, it.aboard(ingot.eyePosition), p, it.aboard(pig.eyePosition), ingot.deltaMovement, full)
					assertTrue(full > 1.5) { "an ingot fell $full in ten ticks" }
					assertTrue(abs(i) < 0.15 && abs(p) < 0.15) { "the ingot's $i over the deck, the pig $p" }
					from = it.aboard(pig.eyePosition)
					it.main.setting[GravitySetting.STRENGTH] = 40
					light = item(inside, it.out(2.5, 4.0, 1.5))
				}
				110 -> {
					val fell = 4.0 - it.aboard(light.eyePosition).y
					CreateAstronautics.LOGGER.info("Ship gravity: at 40/64 g, {} down in ten ticks", fell)
					assertTrue(abs(fell / full - 0.625) < 0.06) { "at 40/64 g it fell $fell, where at 1 g it fell $full" }
				}
				150 -> {
					val now = it.aboard(pig.eyePosition)
					assertTrue(now.distanceTo(from) < 0.1) { "the pig, its ship upside down, walked from $from to $now" }
					// (Switched off: the other field's all there is, and it's east.)
					inside.setBlock(it.block(4, 2, 4), Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL)
					from = it.aboard(ingot.eyePosition)
				}
				156 -> {
					val by = it.aboard(ingot.eyePosition).subtract(from)
					assertTrue(!it.main.running && by.x > 0.2 && abs(by.y) < 0.1) { "with only the field to the east, an ingot went $by" }
				}
				160 -> {
					inside.setBlock(it.block(9, 1, 4), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)
					drifting = item(inside, it.out(6.5, 4.0, 3.5)).also { d -> d.deltaMovement = Vec3(0.02, 0.03, 0.01) }
				}
				165 -> speed = drifting.deltaMovement
				200 -> {
					CreateAstronautics.LOGGER.info("Ship gravity: with none, an ingot going {} goes {}", speed, drifting.deltaMovement)
					assertTrue(!it.aside.running && drifting.deltaMovement.distanceTo(speed) < 1e-3 && speed.distanceTo(Vec3(0.02, 0.03, 0.01)) < 5e-3) { "with no field an ingot going $speed goes ${drifting.deltaMovement}" }
					LocalFrames.remove(server, frame.id)
					succeed()
				}
			}
		}
	}

	/** On a planet, upside down: its own pull, and not the planet's too. Upright, as on the ground. */
	@GameTest(template = SMALL, batch = "astronautics_gravity_ground", timeoutTicks = 300)
	fun GameTestHelper.decksPullOnAPlanet() {
		keepChunksLoaded(3)
		val inside = level as ServerLevel
		val origin = absolutePos(BlockPos(4, 60, 4))
		lateinit var it: GravityShip
		lateinit var ingot: ItemEntity
		lateinit var pig: Entity
		lateinit var out: ItemEntity
		var from = Vec3.ZERO
		var walked = 0.0
		var tick = 0
		onEachTick {
			when (++tick) {
				2 -> it = GravityShip(inside, origin)
				10 -> { it.hold(false); it.aside.setting[GravitySetting.STRENGTH] = 32 }
				20 -> {
					pig = EntityType.PIG.create(inside)!!.also { p -> val at = it.out(3.0, 2.0, 3.0); p.moveTo(at.x, at.y, at.z); inside.addFreshEntity(p) }
				}
				30 -> from = it.aboard(pig.eyePosition)
				50 -> {
					// (Before it's had time to walk off the edge.)
					CreateAstronautics.LOGGER.info("Ship gravity: upright on a planet, a pig's {} over the deck, {} from where it began", it.over(pig), walked)
					assertTrue(abs(it.over(pig)) < 0.1) { "the pig's ${it.over(pig)} over an upright deck" }
				}
				60 -> it.hold(true)
				125 -> {
					ingot = item(inside, it.out(2.5, 4.0, 2.5))
					pig.moveTo(it.out(3.0, 2.5, 3.0).let { at -> Vec3(at.x, at.y - pig.eyeHeight, at.z) })
					pig.deltaMovement = Vec3.ZERO
				}
				180 -> {
					val (i, p) = it.over(ingot) to it.over(pig)
					CreateAstronautics.LOGGER.info("Ship gravity: upside down on a planet, an ingot {} over the deck, a pig {}", i, p)
					assertTrue(abs(i) < 0.15 && abs(p) < 0.15) { "on a planet, upside down, an ingot's $i over the deck, a pig $p" }
					out = item(inside, it.out(2.5, 12.0, 2.5))
					from = out.position()
				}
				190 -> {
					val fell = out.position().subtract(from)
					assertTrue(fell.y < -1.0) { "out of the field, an ingot went $fell" }
					succeed()
				}
			}
			if (tick in 31..50) walked = max(walked, it.aboard(pig.eyePosition).subtract(from).horizontalDistance())
		}
	}
}
