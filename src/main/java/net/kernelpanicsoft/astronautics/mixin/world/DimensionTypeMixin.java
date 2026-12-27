package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.kernelpanicsoft.astronautics.space.LocalTime;
import net.minecraft.world.level.dimension.DimensionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The moon's phase worked out from a level's day time, as some mods do rather than ask the level: the level's own (LocalTime.moonPhase). */
@Mixin(DimensionType.class)
public abstract class DimensionTypeMixin {
	@ModifyReturnValue(method = "moonPhase", at = @At("RETURN"))
	private int astronautics$moonPhase(int own, long time) {
		return LocalTime.moonPhase(time, own);
	}
}
