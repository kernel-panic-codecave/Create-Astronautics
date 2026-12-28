package net.kernelpanicsoft.astronautics.world

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.physics.land.Land
import net.minecraft.core.registries.Registries
import net.minecraft.tags.TagKey
import net.minecraft.world.level.block.Block
import java.util.Optional

/**
 * What a planet style's worlds have for rock in the Realistic world type ([Strata]), by tag: [rocks] in layers, [seams], thin
 * ones here and there among them, and, down under the land's [base] rock if it has one, what everything else was laid on;
 * how [thick] its layers are over Earth's, and how they [lie].
 */
data class Geology(val rocks: TagKey<Block> = tag("strata"), val seams: TagKey<Block>? = tag("strata_seams"), val base: TagKey<Block>? = null, val thick: Double = 1.0, val lie: Land.Beds = Land.Beds()) {
	companion object {
		/** Earth's, and any world's whose style doesn't say. */
		val EARTH = Geology()

		fun tag(name: String): TagKey<Block> = TagKey.create(Registries.BLOCK, CreateAstronautics.id(name))

		private val TAG: Codec<TagKey<Block>> = TagKey.hashedCodec(Registries.BLOCK)
		private val MUCH: Codec<Double> = Codec.doubleRange(0.0, 4.0)

		val CODEC: Codec<Geology> = RecordCodecBuilder.create { instance ->
			instance.group(
				TAG.fieldOf("rocks").forGetter { it.rocks },
				TAG.optionalFieldOf("seams").forGetter { Optional.ofNullable(it.seams) },
				TAG.optionalFieldOf("base").forGetter { Optional.ofNullable(it.base) },
				Codec.doubleRange(0.25, 8.0).optionalFieldOf("thick", 1.0).forGetter { it.thick },
				MUCH.optionalFieldOf("tilt", 1.0).forGetter { it.lie.tilt },
				MUCH.optionalFieldOf("fold", 1.0).forGetter { it.lie.fold },
				MUCH.optionalFieldOf("crumple", 1.0).forGetter { it.lie.crumple },
				MUCH.optionalFieldOf("broken", 0.0).forGetter { it.lie.broken },
			).apply(instance) { rocks, seams, base, thick, tilt, fold, crumple, broken ->
				Geology(rocks, seams.orElse(null), base.orElse(null), thick, Land.Beds(tilt, fold, crumple, broken))
			}
		}
	}
}
