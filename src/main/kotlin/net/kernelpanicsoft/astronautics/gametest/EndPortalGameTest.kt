package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.physics.galaxy.StarId
import net.kernelpanicsoft.astronautics.world.EndPortals
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.EntityType
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.GameType
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.EndPortalBlock
import net.minecraft.world.level.block.EndPortalFrameBlock
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3

/** Strongholds' portals (EndPortals). */
@Suppress("unused")
class EndPortalGameTest {
	/** A frame filled with its last eye: the game's portal opens in it, and every block of it leads to one place on one world of another star's, on dry ground. */
	@GameTest(template = SMALL, batch = "astronautics_end_portal", timeoutTicks = 200)
	fun GameTestHelper.aPortalLeadsToAStar() {
		// (High over the test, clear of all else.)
		val middle = absolutePos(BlockPos(1, 60, 1))
		for (side in Direction.Plane.HORIZONTAL) for (k in -1..1) {
			val at = middle.relative(side, 2).relative(side.clockWise, k)
			val last = side == Direction.NORTH && k == 0
			level.setBlock(at, Blocks.END_PORTAL_FRAME.defaultBlockState().setValue(EndPortalFrameBlock.FACING, side.opposite).setValue(EndPortalFrameBlock.HAS_EYE, !last), 3)
		}
		val at = middle.relative(Direction.NORTH, 2)
		val player = makeMockPlayer(GameType.CREATIVE)
		Items.ENDER_EYE.useOn(UseOnContext(level, player, InteractionHand.MAIN_HAND, ItemStack(Items.ENDER_EYE), BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false)))
		val blocks = (-1..1).flatMap { x -> (-1..1).map { z -> middle.offset(x, 0, z) } }
		assertTrue(blocks.all { level.getBlockState(it).`is`(Blocks.END_PORTAL) }) { "the portal's ${blocks.map { level.getBlockState(it) }}" }
		val pig = EntityType.PIG.create(level)!!
		val ways = blocks.map { (Blocks.END_PORTAL as EndPortalBlock).getPortalDestination(level, pig, it)!! }
		val to = ways.first()
		assertTrue(ways.all { it.newLevel() === to.newLevel() && it.pos() == to.pos() }) { "to ${ways.map { it.newLevel().dimension().location() to it.pos() }}" }
		val (star, body) = PlanetSurfaces.bodyOf(level.server, to.newLevel().dimension())!!
		CreateAstronautics.LOGGER.info("End portal test: to {}, class {}, of {}, at {}", body.name, body.planetClass.letter, StarId.format(star), to.pos())
		assertTrue(star != StarId.HOME && to.newLevel().dimension() != Level.END) { "to ${to.newLevel().dimension().location()}" }
		val feet = BlockPos.containing(to.pos())
		assertTrue(!to.newLevel().getBlockState(feet.below()).isAir && to.newLevel().getBlockState(feet).fluidState.isEmpty) { "on ${to.newLevel().getBlockState(feet.below())}" }
		// (Others elsewhere.)
		val others = (1L..6L).mapNotNull { EndPortals.world(level.server, it) }
		assertTrue(others.size == 6 && others.map { it.first.id }.toSet().size > 3) { "six portals lead to ${others.map { StarId.format(it.first.id) }}" }
		for (block in blocks) level.setBlock(block, Blocks.AIR.defaultBlockState(), 2)
		succeed()
	}
}
