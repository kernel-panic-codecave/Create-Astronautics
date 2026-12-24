package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.kernelpanicsoft.astronautics.space.LocalTime;
import net.kernelpanicsoft.astronautics.space.Weather;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** How hard it rains and thunders on a planet: at the place that's asking ({@link Weather}). All the game asks of the weather comes by these. */
@Mixin(Level.class)
public abstract class WeatherMixin {
	@ModifyReturnValue(method = "getRainLevel", at = @At("RETURN"))
	private float astronautics$localRain(float own) {
		return Weather.rain((Level) (Object) this, own);
	}

	@ModifyReturnValue(method = "getThunderLevel", at = @At("RETURN"))
	private float astronautics$localThunder(float own) {
		return Weather.thunder((Level) (Object) this, own);
	}

	/** Asked of a place: that one's, whoever asks. */
	@WrapMethod(method = "isRainingAt")
	private boolean astronautics$rainThere(BlockPos pos, Operation<Boolean> original) {
		LocalTime.Place before = LocalTime.enter((Level) (Object) this, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
		try {
			return original.call(pos);
		} finally {
			LocalTime.leave(before);
		}
	}
}
