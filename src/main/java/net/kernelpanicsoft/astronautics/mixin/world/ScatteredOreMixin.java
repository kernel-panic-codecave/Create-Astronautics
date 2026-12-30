package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.kernelpanicsoft.astronautics.world.Ores;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.ScatteredOreFeature;
import net.minecraft.world.level.levelgen.feature.configurations.OreConfiguration;
import org.spongepowered.asm.mixin.Mixin;

/** Ancient debris: on a planet, as much as it's rich in it (Ores). */
@Mixin(ScatteredOreFeature.class)
public class ScatteredOreMixin {
	@WrapMethod(method = "place")
	private boolean astronautics$rich(FeaturePlaceContext<OreConfiguration> context, Operation<Boolean> original) {
		return Ores.place(context, original::call);
	}
}
