package net.kernelpanicsoft.astronautics.mixin.world;

import net.kernelpanicsoft.astronautics.world.Vulkan;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

/**
 * Skip surface-life Nether features in the augmented Nether, and on worlds made as it is. {@link PlacedFeature#feature()} is the <b>configured</b>
 * feature, so match its key (not the placed name): big fungus trees are {@code minecraft:huge_fungus}, small mushrooms
 * are {@code minecraft:brown_mushroom}/{@code minecraft:red_mushroom}, etc. Nothing here can sustain life, least of
 * all submerged in lava.
 */
@Mixin(PlacedFeature.class)
public class NetherFeatureMixin {
	private static final Set<String> BAN = Set.of(
		"huge_fungus", "crimson_fungi", "warped_fungi",
		"crimson_forest_vegetation", "warped_forest_vegetation",
		"brown_mushroom", "red_mushroom", "brown_mushroom_normal", "red_mushroom_normal",
		"warped_nylium_vegetation", "crimson_nylium_vegetation");

	@Inject(method = "placeWithBiomeCheck", at = @At("HEAD"), cancellable = true)
	private void astronautics$skipNetherSurfaceLife(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		if (!Vulkan.is(level.getLevel())) return;
		PlacedFeature self = (PlacedFeature) (Object) this;
		// The feature it places (a configured feature key), not the placed feature's own name.
		var key = self.feature().unwrapKey().orElse(null);
		String path = key != null ? key.location().getPath() : "";
		if (pos.getY() >= 64 && BAN.contains(path)) {
			cir.setReturnValue(false);
		}
	}
}
