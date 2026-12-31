package net.kernelpanicsoft.astronautics.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlock
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity
import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.content.flight.ThrusterBlockEntity
import net.kernelpanicsoft.astronautics.content.synchrotron.Accelerator
import net.kernelpanicsoft.astronautics.content.synchrotron.AcceleratorChamberBlockEntity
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
import net.neoforged.neoforge.capabilities.Capabilities
import kotlin.math.PI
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

	/** Every accelerator's ring and frame's whole, its boosters' places in it, and its pieces of about a length. */
	@GameTest(template = SMALL, batch = "astronautics_synchrotron")
	fun GameTestHelper.acceleratorsAreWhole() {
		val chamber = BlockPos(7, 70, -3)
		for (radius in Accelerator.LEAST..Accelerator.MOST) for (towards in listOf(Direction.EAST, Direction.NORTH)) {
			val cells = Accelerator.cells(chamber, towards, radius)
			val seen = hashSetOf(chamber)
			val next = ArrayDeque(seen)
			while (next.isNotEmpty()) {
				val at = next.removeFirst()
				for (side in Direction.entries) at.relative(side).let { if (it in cells && seen.add(it)) next += it }
			}
			assertTrue(seen.size == cells.size + 1) { "$radius $towards: ${seen.size} of ${cells.size + 1} joined" }
			assertTrue(Accelerator.places(chamber, towards, radius).let { all -> all.size == 5 && all.toSet().size == 5 && all.all { it in cells } }) { "$radius $towards: a booster's place isn't in the ring" }
			assertTrue(2.0 * PI * radius / Accelerator.pieces(radius) in 2.7..4.0) { "$radius: pieces ${2.0 * PI * radius / Accelerator.pieces(radius)} long" }
		}
		succeed()
	}

	/** A synchrotron feeding an accelerator, that feeding a wider one, and that making exotic matter of beads; what feeds makes nothing; broken, it's all dropped. */
	@GameTest(template = SMALL, batch = "astronautics_accelerator_runs", timeoutTicks = 4000)
	fun GameTestHelper.beamsLedOnAndOn() {
		val at = absolutePos(BlockPos(1, 90, 1))
		val player = makeMockPlayer(GameType.SURVIVAL)
		val chunks = ChunkPos.rangeClosed(ChunkPos(at.offset(-16, 0, -64)), ChunkPos(at.offset(112, 0, 64))).toList()
		for (chunk in chunks) level.setChunkForced(chunk.x, chunk.z, true)
		fun chamber(pos: BlockPos, block: Block) = level.setBlock(pos, block.defaultBlockState(), Block.UPDATE_ALL)
		// (Its middle 48 on; the lesser one's 8 past that, and the synchrotron about the same as that.)
		val inner = at.offset(56 - 20, 0, 0)
		val first = at.offset(56 - 12, 0, 0)
		chamber(at, AstronauticsBlocks.ACCELERATOR_CHAMBER.get())
		chamber(inner, AstronauticsBlocks.ACCELERATOR_CHAMBER.get())
		chamber(first, AstronauticsBlocks.SYNCHROTRON_CHAMBER.get())
		assertTrue(Accelerator.lay(level, player, at, Direction.EAST, 48) != null) { "laid of nothing" }
		player.inventory.add(ItemStack(AstronauticsBlocks.ACCELERATOR_BOOSTER.get(), 4))
		var left = Accelerator.pieces(48) - 1 - 4
		while (left > 0) minOf(left, 64).let { player.inventory.add(ItemStack(AstronauticsBlocks.CONTAINMENT_RING.get(), it)); left -= it }
		Accelerator.lay(level, player, at, Direction.EAST, 48)?.let { fail(it.string) }
		Accelerator.build(level, inner, Direction.EAST, 20, 5)
		Synchrotron.build(level, first, Direction.EAST, 12, 3)
		val wide = level.getBlockEntity(at) as AcceleratorChamberBlockEntity
		val lesser = level.getBlockEntity(inner) as AcceleratorChamberBlockEntity
		val synchrotron = level.getBlockEntity(first) as SynchrotronChamberBlockEntity
		fun carries(item: Item) = player.inventory.countItem(item)
		assertTrue(wide.radius == 48 && wide.boosters == 4 && carries(AstronauticsBlocks.CONTAINMENT_RING.get()) == 0) { "laid ${wide.radius}, ${wide.boosters} boosters, ${carries(AstronauticsBlocks.CONTAINMENT_RING.get())} rings over" }
		player.inventory.add(ItemStack(AstronauticsBlocks.ACCELERATOR_BOOSTER.get()))
		Accelerator.add(level, player, wide.places()[4].above())?.let { fail(it.string) }
		assertTrue(wide.boosters == 5 && carries(AstronauticsBlocks.CONTAINMENT_RING.get()) == 1) { "${wide.boosters} boosters in it" }
		assertTrue(Accelerator.join(level, player, lesser, wide) != null && Accelerator.join(level, player, wide, lesser) != null) { "led of nothing, or into a lesser one" }
		player.inventory.add(ItemStack(AstronauticsBlocks.BEAM_LINE.get(), 64))
		Accelerator.join(level, player, lesser, wide)?.let { fail(it.string) }
		val lines = 64 - carries(AstronauticsBlocks.BEAM_LINE.get())
		Accelerator.join(level, player, synchrotron, lesser)?.let { fail(it.string) }
		assertTrue(Accelerator.ring(level, wide.places()[2]) === wide && Accelerator.ring(level, lesser.places()[2]) === lesser && Accelerator.ring(level, synchrotron.quarters()[1]) === synchrotron) { "their rings aren't told apart" }
		for (place in synchrotron.quarters()) {
			level.setBlock(place.above(), AllBlocks.CREATIVE_MOTOR.defaultState.setValue(CreativeMotorBlock.FACING, Direction.DOWN), Block.UPDATE_ALL)
			(level.getBlockEntity(place.above()) as CreativeMotorBlockEntity).generatedSpeed.setValue(256)
		}
		synchrotron.items.setStackInSlot(SynchrotronChamberBlockEntity.METAL, ItemStack(Items.IRON_BLOCK, 5))
		// (By its frame's floor, as a hopper on it would.)
		val piped = level.getCapability(Capabilities.ItemHandler.BLOCK, at.offset(1, 0, 1), Direction.UP)
		assertTrue(piped != null && level.getCapability(Capabilities.ItemHandler.BLOCK, wide.places()[2], Direction.UP) == null) { "its frame doesn't pipe, or its ring does" }
		assertTrue(piped!!.insertItem(AcceleratorChamberBlockEntity.PRESSED, ItemStack(AstronauticsBlocks.DEGENERATE_MATTER.get(), 5), false).isEmpty && piped.insertItem(AcceleratorChamberBlockEntity.METAL, ItemStack(Items.IRON_BLOCK, 3), false).isEmpty) { "it isn't fed as it's to be" }
		var tick = 0
		var full = 0
		var on = 0f
		onEachTick {
			tick++
			if (tick % 200 == 0) CreateAstronautics.LOGGER.info("Accelerator: the synchrotron's beam {}, the lesser's {} of {}, the wide one's {} of {}; exotic {}, {}", synchrotron.beam, lesser.beam, lesser.sentIn, wide.beam, wide.sentIn, wide.exotic, wide.progress)
			if (full == 0 && wide.beam > 0.999f && wide.exotic && wide.progress > 0f) { full = tick; on = wide.progress }
			if (full == 0 || tick < full + 200) return@onEachTick
			if (tick == full + 200) {
				val rate = (wide.progress - on) / 10f
				assertTrue(rate in 0.0118f..0.0132f) { "exotic matter $rate of the way each second" }
				assertTrue(synchrotron.feeds && lesser.feeds && !wide.feeds && synchrotron.progress == 0f) { "what feeds makes something of its own" }
				wide.progress = 0.99f
			}
			if (wide.items.getStackInSlot(AcceleratorChamberBlockEntity.EXOTIC).isEmpty) return@onEachTick
			CreateAstronautics.LOGGER.info("Accelerator: full after {} ticks, exotic matter after {}", full, tick)
			val over = wide.beads + wide.items.getStackInSlot(AcceleratorChamberBlockEntity.PRESSED).count
			assertTrue(over == 1 && piped.extractItem(AcceleratorChamberBlockEntity.EXOTIC, 1, false).item === AstronauticsBlocks.EXOTIC_MATTER.get()) { "$over beads over" }
			val items = AABB(at.offset(48, 0, 0)).inflate(64.0)
			val wanted = listOf(AstronauticsBlocks.CONTAINMENT_RING.get() to Accelerator.pieces(48) - 6, AstronauticsBlocks.ACCELERATOR_BOOSTER.get() to 5, AstronauticsBlocks.BEAM_LINE.get() to lines)
			level.destroyBlock(wide.places()[2].above(), true)
			val dropped = level.getEntitiesOfClass(ItemEntity::class.java, items)
			val counts = wanted.map { (item, _) -> item to dropped.filter { it.item.item === item }.sumOf { it.item.count } }
			val standing = Accelerator.cells(at, Direction.EAST, 48).count { !level.getBlockState(it).isAir }
			for (place in synchrotron.quarters()) level.setBlock(place.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)
			for (pos in listOf(at, inner, first)) level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)
			level.getEntitiesOfClass(ItemEntity::class.java, items).forEach { it.discard() }
			for (chunk in chunks) level.setChunkForced(chunk.x, chunk.z, false)
			assertTrue(wide.radius == 0 && lesser.radius == 0 && standing == 0 && counts == wanted) { "broken, $standing blocks stand, $counts dropped of $wanted" }
			succeed()
		}
	}
}
