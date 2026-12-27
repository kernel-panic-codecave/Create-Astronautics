package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.world.DynamicDimensions
import net.kernelpanicsoft.astronautics.world.AstronauticsDimensions
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.Registries
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.resources.ResourceKey
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.portal.DimensionTransition
import net.minecraft.world.phys.Vec3
import qouteall.q_misc_util.dimension.DimIntIdMap
import java.nio.file.Files

/** Dimensions made and removed at runtime (DynamicDimensions). */
@Suppress("unused")
class DynamicDimensionGameTest {
	/**
	 * A throat dimension made: a level of the throat type, empty, that holds blocks set in it and takes an entity moved
	 * there; removed (files too) at the end of the tick: the level gone, the entity back in the overworld, its folder deleted.
	 */
	@GameTest(template = MEDIUM, batch = "astronautics_dimensions", timeoutTicks = 60)
	fun GameTestHelper.madeAndRemoved() {
		val server = level.server
		val key = DynamicDimensions.key(CreateAstronautics.id("gametest_throat"))
		var tick = 0
		var stand: ArmorStand? = null
		onEachTick {
			tick++
			when (tick) {
				2 -> {
					val made = DynamicDimensions.getOrCreate(server, key) { DynamicDimensions.voidStem(server, AstronauticsDimensions.THROAT) }
					assertTrue(server.getLevel(key) === made, "the server doesn't have the new level")
					assertTrue(made.dimensionTypeRegistration().`is`(AstronauticsDimensions.THROAT), "the level isn't of the throat type")
					assertTrue(key in DynamicDimensions.list(server), "the dimension isn't listed")
					val at = BlockPos(0, 64, 0)
					assertTrue(made.getBlockState(at).isAir, "the new level isn't empty")
					made.setBlockAndUpdate(at, Blocks.STONE.defaultBlockState())
					assertTrue(made.getBlockState(at).`is`(Blocks.STONE), "a block set in the new level didn't stay")
					val s = EntityType.ARMOR_STAND.create(level)!!
					s.setPos(absoluteVec(Vec3(2.5, 2.0, 2.5)))
					s.isNoGravity = true
					level.addFreshEntity(s)
					stand = s.changeDimension(DimensionTransition(made, Vec3(0.5, 65.0, 0.5), Vec3.ZERO, 0f, 0f, DimensionTransition.DO_NOTHING)) as ArmorStand?
					assertTrue(stand?.level() === made, "the entity didn't move to the new level")
				}
				4 -> {
					assertTrue(server.getLevel(key)!!.getBlockState(BlockPos(0, 64, 0)).`is`(Blocks.STONE), "the block is gone a tick later")
					assertTrue(DynamicDimensions.remove(server, key, delete = true), "the dimension couldn't be removed")
					assertTrue(server.getLevel(key) != null, "removed before the end of the tick")
				}
				6 -> {
					assertTrue(server.getLevel(key) == null, "the level is still loaded")
					assertTrue(key !in DynamicDimensions.list(server), "the dimension is still listed")
					assertTrue(!Files.exists(server.storageSource.getDimensionPath(key)), "its files weren't deleted")
					stand?.discard()
					succeed()
				}
			}
		}
	}

	/**
	 * Immersive Portals' dimension id table drops many levels at once and keeps the rest (DimIntIdMapMixin): its own
	 * walk removed from the map it walked, which broke on some layouts and stopped the server as dimensions went.
	 */
	@GameTest(template = MEDIUM, batch = "astronautics_dimensions", timeoutTicks = 20)
	fun GameTestHelper.dimensionIdsDropManyAtOnce() {
		val table = DimIntIdMap()
		val keys = (0 until 64).map { ResourceKey.create(Registries.DIMENSION, CreateAstronautics.id("id_test_$it")) }
		keys.forEachIndexed { i, key -> table.add(key, i + 1) }
		val kept = keys.filterIndexed { i, _ -> i % 7 == 0 }.toSet()
		val changed = table.removeUnused(kept)
		assertTrue(changed && table.dimIdSet == kept) { "the table kept ${table.dimIdSet.size} of ${kept.size}" }
		succeed()
	}
}
