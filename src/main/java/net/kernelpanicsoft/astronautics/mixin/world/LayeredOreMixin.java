package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.simibubi.create.infrastructure.worldgen.LayeredOreConfiguration;
import com.simibubi.create.infrastructure.worldgen.LayeredOreFeature;
import net.kernelpanicsoft.astronautics.world.Ores;
import net.kernelpanicsoft.astronautics.world.Strata;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import org.spongepowered.asm.mixin.Mixin;

/** Create's lumps in layers: into rock that's in layers as into stone (StrataRockMixin); and on a planet, of each as much as it's rich in what it bears (Ores). */
@Mixin(value = LayeredOreFeature.class, remap = false)
public class LayeredOreMixin {
	@WrapMethod(method = "place")
	private boolean astronautics$rich(FeaturePlaceContext<LayeredOreConfiguration> context, Operation<Boolean> original) {
		return Ores.layered(context, at -> Strata.ores(context.level().getLevel(), () -> original.call(at)));
	}
}
