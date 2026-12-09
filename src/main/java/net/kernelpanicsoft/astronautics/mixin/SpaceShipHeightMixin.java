package net.kernelpanicsoft.astronautics.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.SableConfig;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.kernelpanicsoft.astronautics.space.SpaceDimensions;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Sable removes a ship whose box reaches past its configured heights (sub_level_remove_min and _max: −10 000 and
 * 100 000), which in a world with ground is a ship fallen out of it. In space y is only one of three ways, and a ship
 * on an orbit more than 10 000 across went with it: there, no height removes one (SpaceDimensions.isSpace).
 */
@Mixin(ServerSubLevel.class)
public abstract class SpaceShipHeightMixin {
	@WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/common/ModConfigSpec$DoubleValue;getAsDouble()D"))
	private double astronautics$noHeightInSpace(ModConfigSpec.DoubleValue value, Operation<Double> original) {
		if (SpaceDimensions.isSpace(((ServerSubLevel) (Object) this).getLevel())) {
			if (value == SableConfig.SUB_LEVEL_REMOVE_MIN) return Double.NEGATIVE_INFINITY;
			if (value == SableConfig.SUB_LEVEL_REMOVE_MAX) return Double.POSITIVE_INFINITY;
		}
		return original.call(value);
	}
}
