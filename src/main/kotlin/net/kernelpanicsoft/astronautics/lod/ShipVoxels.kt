package net.kernelpanicsoft.astronautics.lod

import net.kernelpanicsoft.astronautics.lod.LodFormat.SIZE
import net.kernelpanicsoft.astronautics.lod.LodFormat.VOLUME
import net.minecraft.core.SectionPos

/**
 * A ship's voxels, coarser and coarser: sections of [SIZE]³ (LodFormat's) by their place ([SectionPos.asLong], in sections of
 * their level). A ship's seen from every side, so unlike the ground's ([LodFormat.mip], made to be seen from above) a coarser
 * voxel's made of its eight alike whichever way they lie, all of it filled.
 */
object ShipVoxels {
	/**
	 * What [eight] voxels are as one: the block most of them are, of as many the most opaque ([opacity]). Something if any of
	 * them is, so a wall or a mast a block thick never goes.
	 */
	fun mip(eight: LongArray, opacity: (Int) -> Int): Long {
		var best = 0L
		var bestCount = 0
		var bestOpacity = -1
		for (v in eight) {
			val block = LodFormat.block(v)
			if (block == 0) continue
			val count = eight.count { LodFormat.block(it) == block }
			if (count < bestCount) continue
			val by = opacity(block)
			if (count > bestCount || by > bestOpacity) { best = v; bestCount = count; bestOpacity = by }
		}
		return if (bestCount == 0) eight[0] else best
	}

	/** [sections] a level coarser; [air] what's where there's no section. */
	fun coarser(sections: Map<Long, LongArray>, air: Long, opacity: (Int) -> Int): Map<Long, LongArray> {
		val out = HashMap<Long, LongArray>()
		val eight = LongArray(8)
		val half = SIZE / 2
		for ((key, voxels) in sections) {
			val x = SectionPos.x(key); val y = SectionPos.y(key); val z = SectionPos.z(key)
			val up = out.getOrPut(SectionPos.asLong(x shr 1, y shr 1, z shr 1)) { LongArray(VOLUME) { air } }
			val ox = (x and 1) * half; val oy = (y and 1) * half; val oz = (z and 1) * half
			for (vy in 0 until half) for (vz in 0 until half) for (vx in 0 until half) {
				for (n in 0 until 8) eight[n] = voxels[LodFormat.index(2 * vx + (n shr 2), 2 * vy + ((n shr 1) and 1), 2 * vz + (n and 1))]
				up[LodFormat.index(ox + vx, oy + vy, oz + vz)] = mip(eight, opacity)
			}
		}
		return out
	}
}
