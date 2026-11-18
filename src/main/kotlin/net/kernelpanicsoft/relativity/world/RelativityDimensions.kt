package net.kernelpanicsoft.relativity.world

import net.kernelpanicsoft.relativity.CreateRelativity
import net.minecraft.core.registries.Registries
import net.minecraft.data.worldgen.BootstrapContext
import net.minecraft.resources.ResourceKey
import net.minecraft.tags.BlockTags
import net.minecraft.util.valueproviders.ConstantInt
import net.minecraft.world.level.dimension.BuiltinDimensionTypes
import net.minecraft.world.level.dimension.DimensionType
import java.util.OptionalLong

/**
 * The mod's dimension types (written by datagen: RelativityDatagen). Dimensions of them are made at runtime
 * (DynamicDimensions), none in the datapack.
 */
object RelativityDimensions {
	/**
	 * A wormhole's throat (a dimension between two mouths, made at runtime). Its clock is the overworld's (no fixed time: world time is
	 * shared, so no time difference builds between the mouths); its sky the overworld's; not natural (no beds, compasses
	 * and clocks spin), no monsters spawned.
	 */
	val THROAT: ResourceKey<DimensionType> = ResourceKey.create(Registries.DIMENSION_TYPE, CreateRelativity.id("throat"))

	fun bootstrap(context: BootstrapContext<DimensionType>) {
		context.register(THROAT, DimensionType(
			OptionalLong.empty(), true, false, false, false, 1.0, false, false,
			-64, 384, 384, BlockTags.INFINIBURN_OVERWORLD, BuiltinDimensionTypes.OVERWORLD_EFFECTS, 0.0f,
			DimensionType.MonsterSettings(false, false, ConstantInt.of(0), 0),
		))
	}
}
