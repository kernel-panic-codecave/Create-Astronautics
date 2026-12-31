package net.kernelpanicsoft.astronautics.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlock
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity
import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.content.flight.ThrusterBlockEntity
import net.kernelpanicsoft.astronautics.content.synchrotron.Synchrotron
import net.kernelpanicsoft.astronautics.content.synchrotron.SynchrotronCavityBlock
import net.kernelpanicsoft.astronautics.content.synchrotron.SynchrotronChamberBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.AABB
import kotlin.math.hypot

/** The synchrotron: its ring's shape at any size, laid from what's carried, driven, fed, and taken down whole. */
@Suppress("unused")
class SynchrotronGameTest {
	/** Every ring's whole, block to block, even all round, its cavities' places among its blocks and its pieces of about a length. */
	@GameTest(template = SMALL, batch = "astronautics_synchrotron")
	fun GameTestHelper.ringsAreWhole() {
		val chamber = BlockPos(7, 70, -3)
		for (radius in Synchrotron.LEAST..Synchrotron.MOST) for (towards in Direction.Plane.HORIZONTAL) {
			val cells = Synchrotron.cells(chamber, towards, radius)
			val middle = chamber.relative(towards, radius)
			val seen = hashSetOf(chamber)
			val next = ArrayDeque(seen)
			while (next.isNotEmpty()) {
				val at = next.removeFirst()
				for (side in Direction.Plane.HORIZONTAL) at.relative(side).let { if (it in cells && seen.add(it)) next += it }
			}
			assertTrue(seen.size == cells.size + 1 && cells.all { hypot((it.x - middle.x).toDouble(), (it.z - middle.z).toDouble()) in radius - 1.0..radius + 1.0 }) { "$radius $towards: ${seen.size} of ${cells.size + 1} joined" }
			assertTrue(Synchrotron.quarters(chamber, towards, radius).all { it in cells }) { "$radius $towards: a cavity's place isn't in the ring" }
			assertTrue(Synchrotron.reach(chamber, chamber.relative(towards, 2 * radius).above()) == towards to radius) { "$radius $towards: laid otherwise" }
		}
		succeed()
	}

	/** Laid by a player from the magnets and cavities they carry; turned and fed, its beam comes up and it makes a bead; one block of it broken, it's all dropped. */
	@GameTest(template = SMALL, batch = "astronautics_synchrotron_runs", timeoutTicks = 3000)
	fun GameTestHelper.laidFedAndTakenDown() {
		val chamber = absolutePos(BlockPos(1, 60, 1))
		val radius = 32
		val player = makeMockPlayer(GameType.SURVIVAL)
		val items = AABB(chamber).inflate(4.0 * radius)
		// (It goes far out of the test's own chunks.)
		val chunks = ChunkPos.rangeClosed(ChunkPos(chamber.offset(-16, 0, -radius - 16)), ChunkPos(chamber.offset(2 * radius + 16, 0, radius + 16))).toList()
		for (at in chunks) level.setChunkForced(at.x, at.z, true)
		level.setBlock(chamber, AstronauticsBlocks.SYNCHROTRON_CHAMBER.get().defaultBlockState(), Block.UPDATE_ALL)
		val magnets = Synchrotron.pieces(radius) - 4
		assertTrue(Synchrotron.lay(level, player, chamber, Direction.EAST, radius) != null) { "laid of nothing" }
		player.inventory.add(ItemStack(AstronauticsBlocks.SYNCHROTRON_CAVITY_ITEM.get(), 2))
		var left = magnets + 6
		while (left > 0) minOf(left, 64).let { player.inventory.add(ItemStack(AstronauticsBlocks.SYNCHROTRON_MAGNET.get(), it)); left -= it }
		Synchrotron.lay(level, player, chamber, Direction.EAST, radius)?.let { fail(it.string) }
		val entity = level.getBlockEntity(chamber) as SynchrotronChamberBlockEntity
		fun carries(item: Item) = player.inventory.countItem(item)
		assertTrue(carries(AstronauticsBlocks.SYNCHROTRON_MAGNET.get()) == 5 && carries(AstronauticsBlocks.SYNCHROTRON_CAVITY_ITEM.get()) == 0) { "${carries(AstronauticsBlocks.SYNCHROTRON_MAGNET.get())} magnets left over" }
		// (The third cavity after: a magnet back.)
		player.inventory.add(ItemStack(AstronauticsBlocks.SYNCHROTRON_CAVITY_ITEM.get()))
		val last = entity.quarters().single { level.getBlockState(it).block !is SynchrotronCavityBlock }
		Synchrotron.add(level, player, last)?.let { fail(it.string) }
		assertTrue(entity.cavities().size == 3 && carries(AstronauticsBlocks.SYNCHROTRON_MAGNET.get()) == 6) { "${entity.cavities().size} cavities in it" }
		for (at in entity.quarters()) {
			level.setBlock(at.above(), AllBlocks.CREATIVE_MOTOR.defaultState.setValue(CreativeMotorBlock.FACING, Direction.DOWN), Block.UPDATE_ALL)
			(level.getBlockEntity(at.above()) as CreativeMotorBlockEntity).generatedSpeed.setValue(256)
		}
		val over = entity.piped.insertItem(SynchrotronChamberBlockEntity.METAL, ItemStack(Items.IRON_BLOCK, 5), false)
		assertTrue(over.isEmpty && entity.piped.insertItem(SynchrotronChamberBlockEntity.METAL, ItemStack(Items.DIRT), true).count == 1) { "it isn't fed as it's to be" }
		var tick = 0
		onEachTick {
			tick++
			if (tick == 200) CreateAstronautics.LOGGER.info("Synchrotron: turned {}, its beam {}, fed {}", entity.power, entity.beam, entity.fed)
			if (tick == 200) assertTrue(entity.power == 1f && entity.beam in 0.4f..0.55f) { "turned ${entity.power}, its beam's ${entity.beam} up" }
			val beads = entity.items.getStackInSlot(SynchrotronChamberBlockEntity.BEADS)
			if (beads.isEmpty || tick < 210) return@onEachTick
			CreateAstronautics.LOGGER.info("Synchrotron: a bead after {} ticks, {} worth of metal over", tick, entity.fed)
			// (Ten seconds' worth as the beam came up, and the rest of thirty.)
			assertTrue(tick in 760..860 && beads.item === AstronauticsBlocks.DEGENERATE_MATTER.get()) { "a bead after $tick ticks" }
			for (at in entity.quarters()) level.setBlock(at.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)
			level.destroyBlock(entity.quarters()[0], true)
			val dropped = level.getEntitiesOfClass(ItemEntity::class.java, items)
			fun count(item: Item) = dropped.filter { it.item.item === item }.sumOf { it.item.count }
			val standing = Synchrotron.cells(chamber, Direction.EAST, radius).count { !level.getBlockState(it).isAir }
			val counts = count(AstronauticsBlocks.SYNCHROTRON_MAGNET.get()) to count(AstronauticsBlocks.SYNCHROTRON_CAVITY_ITEM.get())
			dropped.forEach { it.discard() }
			level.setBlock(chamber, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)
			level.getEntitiesOfClass(ItemEntity::class.java, items).forEach { it.discard() }
			for (at in chunks) level.setChunkForced(at.x, at.z, false)
			assertTrue(entity.radius == 0 && standing == 0 && counts == magnets to 3) { "broken, $standing blocks stand, $counts dropped of $magnets and 3" }
			succeed()
		}
	}

	/** An impulse engine takes beads till it's full, and only beads; no other thruster takes any. */
	@GameTest(template = SMALL, batch = "astronautics_synchrotron")
	fun GameTestHelper.enginesTakeBeads() {
		val at = BlockPos(1, 2, 1)
		setBlock(at, AstronauticsBlocks.IMPULSE_ENGINE.get().defaultBlockState())
		val engine = getBlockEntity<ThrusterBlockEntity>(at)
		val into = engine.fuelled!!
		val left = into.insertItem(0, ItemStack(AstronauticsBlocks.DEGENERATE_MATTER.get(), 6), false)
		assertTrue(left.count == 2 && engine.fuel == 4.0 && into.insertItem(0, ItemStack(Items.IRON_INGOT), true).count == 1) { "${left.count} of 6 left over, ${engine.fuel} in it" }
		assertTrue(engine.burn(0.5) == 0.5 && into.insertItem(0, ItemStack(AstronauticsBlocks.DEGENERATE_MATTER.get()), true).count == 1 && engine.burn(9.0) == 3.5 && engine.fuel == 0.0) { "${engine.fuel} left in it" }
		setBlock(at, AstronauticsBlocks.RCS_JET.get().defaultBlockState())
		assertTrue(getBlockEntity<ThrusterBlockEntity>(at).fuelled == null) { "a jet takes beads" }
		succeed()
	}
}
