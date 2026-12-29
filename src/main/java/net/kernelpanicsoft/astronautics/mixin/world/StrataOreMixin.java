package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.kernelpanicsoft.astronautics.world.Ores;
import net.kernelpanicsoft.astronautics.world.Strata;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.OreFeature;
import net.minecraft.world.level.levelgen.feature.configurations.OreConfiguration;
import org.spongepowered.asm.mixin.Mixin;

/** Ore put in ground whose rock's in layers goes into them as into stone (StrataRockMixin): there's as much of it as anywhere; and on a planet, as much as it's rich in it (Ores). */
@Mixin(OreFeature.class)
public class StrataOreMixin {
	@WrapMethod(method = "place")
	private boolean astronautics$inStrata(FeaturePlaceContext<OreConfiguration> context, Operation<Boolean> original) {
		return Ores.place(context, at -> Strata.ores(context.level().getLevel(), () -> original.call(at)));
	}
}
