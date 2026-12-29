package net.kernelpanicsoft.astronautics.content

import net.minecraft.core.BlockPos
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.tags.FluidTags
import net.minecraft.util.RandomSource
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState

/** Where hot water and gas come up out of the ground: steam over it, off the water it's under if it's under some (up to [DEEPEST] blocks). */
class ThermalVentBlock(properties: Properties) : Block(properties) {
	override fun animateTick(state: BlockState, level: Level, pos: BlockPos, random: RandomSource) {
		// (The game asks this of a block only now and then: so a few at once, all about it.)
		repeat(1 + random.nextInt(4)) {
			val at = pos.offset(random.nextInt(5) - 2, 1, random.nextInt(5) - 2).mutable()
			var deep = 0
			while (deep < DEEPEST && level.getFluidState(at).`is`(FluidTags.WATER)) { at.move(0, 1, 0); deep++ }
			// (Dry: only from the vent itself.)
			if (deep == 0) at.set(pos.x, pos.y + 1, pos.z)
			if (!level.getBlockState(at).isAir) return@repeat
			level.addAlwaysVisibleParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, true, at.x + random.nextDouble(), at.y + 0.05, at.z + random.nextDouble(),
				(random.nextDouble() - 0.5) * 0.01, 0.03 + 0.03 * random.nextDouble(), (random.nextDouble() - 0.5) * 0.01)
		}
	}

	private companion object {
		const val DEEPEST = 32
	}
}
