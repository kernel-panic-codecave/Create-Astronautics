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

	/**
	 * Space: a galaxy cell's dimension (made at runtime, SpaceDimensions). No sky light, its own sky (the stars round it and
	 * the galaxy's glow: SpaceSky, its effects' id), the overworld's
	 * clock (no time difference builds between cells); blocks only within the overworld's height (−64 to 320: a ship built
	 * there keeps its blocks' heights in its plot), but players, ships and the cell's faces reach millions of blocks above
	 * and below it (entities aren't held to the build height). (No taller: every chunk in view is a column of sections
	 * with their GL buffers, though space's own blocks are none; at a level's greatest height one view is over a million.)
	 */
	val SPACE: ResourceKey<DimensionType> = ResourceKey.create(Registries.DIMENSION_TYPE, CreateRelativity.id("space"))

	fun bootstrap(context: BootstrapContext<DimensionType>) {
		context.register(THROAT, DimensionType(
			OptionalLong.empty(), true, false, false, false, 1.0, false, false,
			-64, 384, 384, BlockTags.INFINIBURN_OVERWORLD, BuiltinDimensionTypes.OVERWORLD_EFFECTS, 0.0f,
			DimensionType.MonsterSettings(false, false, ConstantInt.of(0), 0),
		))
		context.register(SPACE, DimensionType(
			OptionalLong.empty(), false, false, false, false, 1.0, false, false,
			-64, 384, 384, BlockTags.INFINIBURN_OVERWORLD, CreateRelativity.id("space"), 0.0f,
			DimensionType.MonsterSettings(false, false, ConstantInt.of(0), 0),
		))
	}
}
