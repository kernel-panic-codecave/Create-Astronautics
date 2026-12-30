package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.client.lod.LodMesher
import net.kernelpanicsoft.astronautics.lod.LodFormat
import net.kernelpanicsoft.astronautics.lod.LodFormat.SIZE
import net.kernelpanicsoft.astronautics.lod.ShipVoxels
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import net.kernelpanicsoft.astronautics.space.FarShips
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.core.SectionPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper

/** Far ships' voxels (ShipVoxels) and the mesher's faces on every side of them. */
@Suppress("unused")
class FarShipGameTest {
	private fun mesh(voxels: LongArray) = LodMesher.mesh(voxels, { LodMesher.Kind.OPAQUE }, { _, _ -> -1 }, 0, 16, 0, { _, _ -> -1 }, { _, _ -> -1 }) { _, _, _ -> LodFormat.OPEN_AIR }

	/** How much there is of each face (down, up, north, south, west, east) in [mesh], in voxels' sides. */
	private fun sides(mesh: LodMesher.Mesh): List<Int> {
		val out = IntArray(6)
		for (q in mesh.quads) out[(q and 7).toInt()] += (((q shr 3) and 15).toInt() + 1) * (((q shr 7) and 15).toInt() + 1)
		return out.toList()
	}

	/** A hollow box has its inside's faces as well as its outside's, as many looking each way; a level coarser it's hollow still, and as wide whichever side it's seen from. */
	@GameTest(template = SMALL, batch = "far_ship_voxels", timeoutTicks = 20)
	fun GameTestHelper.hollowsAreMeshed() {
		val voxels = LongArray(LodFormat.VOLUME) { LodFormat.OPEN_AIR }
		for (y in 4..15) for (z in 4..15) for (x in 4..15)
			if (listOf(x, y, z).any { it == 4 || it == 15 }) voxels[LodFormat.index(x, y, z)] = LodFormat.voxel(1, 0, 15, 0)
		val fine = sides(mesh(voxels))
		assertTrue(fine.all { it == 12 * 12 + 10 * 10 }) { "a hollow box's faces: $fine, not ${12 * 12 + 10 * 10} each way" }
		val coarse = ShipVoxels.coarser(mapOf(SectionPos.asLong(0, 0, 0) to voxels), LodFormat.OPEN_AIR) { 15 }
		val half = sides(mesh(coarse.values.single()))
		assertTrue(half.all { it == 6 * 6 + 4 * 4 }) { "half as fine: $half, not ${6 * 6 + 4 * 4} each way" }
		succeed()
	}

	/** A wall a block thick, whichever way it faces, and a mast, are still there four levels on; ships reach past their middle both ways. */
	@GameTest(template = SMALL, batch = "far_ship_voxels", timeoutTicks = 20)
	fun GameTestHelper.thinThingsStay() {
		for (axis in 0..2) {
			val voxels = LongArray(LodFormat.VOLUME) { LodFormat.OPEN_AIR }
			val p = IntArray(3)
			for (a in 0 until SIZE) for (b in 0 until SIZE) { LodMesher.place(axis, 13, a, b, p); voxels[LodFormat.index(p[0], p[1], p[2])] = LodFormat.voxel(1, 0, 15, 0) }
			var level: Map<Long, LongArray> = mapOf(SectionPos.asLong(-1, -1, -1) to voxels)
			repeat(4) { level = ShipVoxels.coarser(level, LodFormat.OPEN_AIR) { 15 } }
			val there = level[SectionPos.asLong(-1, -1, -1)]?.count { LodFormat.block(it) == 1 }
			assertTrue(there == 4) { "a wall across axis $axis is $there voxels of 16 blocks, not 4" }
		}
		succeed()
	}

	/** A ship known of is still, with its blocks, once the world's been saved and read again. */
	@GameTest(template = SMALL, batch = "far_ship_kept", timeoutTicks = 300)
	fun GameTestHelper.farShipsAreKept() {
		val at = absolutePos(BlockPos(3, 3, 3))
		val blocks = (0..2).map { at.offset(it, 0, 0) }
		for ((n, pos) in blocks.withIndex()) level.setBlock(pos, if (n == 0) Blocks.RED_CONCRETE.defaultBlockState() else Blocks.STONE.defaultBlockState(), 2)
		val before = LocalFrames.ships(level).mapTo(HashSet()) { it.uniqueId }
		SubLevelAssemblyHelper.assembleBlocks(level, at, blocks, BoundingBox3i(at, at.offset(2, 0, 0)))
		val ship = LocalFrames.ships(level).single { it.uniqueId !in before }
		succeedWhen {
			val known = FarShips.data(level.server).known[level.dimension()]?.by?.get(ship.uniqueId)
			assertTrue(known?.bytes != null) { "its blocks aren't known yet" }
			val again = FarShips.Data.load(FarShips.data(level.server).save(CompoundTag(), level.registryAccess()), level.registryAccess()).known[level.dimension()]?.by?.get(ship.uniqueId)
			assertTrue(again != null && again.at == known!!.at && again.turn == known.turn && again.about == known.about && again.size == known.size) { "kept as $again" }
			val names = ArrayList<Block>()
			FarShips.read(again!!.bytes!!) { _, _, _, states -> states.mapNotNullTo(names) { state -> state.block.takeIf { !state.isAir } } }
			assertTrue(names.count { it == Blocks.RED_CONCRETE } == 1 && names.count { it == Blocks.STONE } == 2) { "its blocks kept as $names" }
		}
	}
}
