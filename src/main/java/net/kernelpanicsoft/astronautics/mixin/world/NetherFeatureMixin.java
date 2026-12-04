package net.kernelpanicsoft.astronautics.mixin.world;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Skip surface-life Nether features above the crust in the augmented Nether. */
@Mixin(PlacedFeature.class)
public class NetherFeatureMixin {
	private static final String[] BAN = {
		"crimson_fungi", "warped_fungi", "crimson_forest_vegetation", "warped_forest_vegetation",
		"brown_mushroom_normal", "red_mushroom_normal"
	};

	@Inject(method = "placeWithBiomeCheck", at = @At("HEAD"), cancellable = true)
	private void create_astronautics$skipNetherSurfaceLife(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		if (level.getLevel().dimension() != Level.NETHER) return;
		var self = (PlacedFeature)(Object)this;
		var key = self.feature().unwrapKey().orElse(null);
		if (key == null) return;
		String path = key.location().getPath();
		for (String b : BAN) {
			if (path.equals(b) && pos.getY() >= 64) {
				cir.setReturnValue(false);
				return;
			}
		}
	}
}
