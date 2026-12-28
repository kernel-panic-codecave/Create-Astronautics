package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.kernelpanicsoft.astronautics.world.Strata;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.TagMatchTest;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** A layer's rock taken for stone by ore that's being put in it (StrataOreMixin), there only: tags are every world's. */
@Mixin(TagMatchTest.class)
public class StrataRockMixin {
	@Shadow
	@Final
	private TagKey<Block> tag;

	@ModifyReturnValue(method = "test", at = @At("RETURN"))
	private boolean astronautics$strata(boolean matches, BlockState state, RandomSource random) {
		return matches || tag == BlockTags.STONE_ORE_REPLACEABLES && !state.is(BlockTags.DEEPSLATE_ORE_REPLACEABLES) && Strata.takesOre(state);
	}
}
