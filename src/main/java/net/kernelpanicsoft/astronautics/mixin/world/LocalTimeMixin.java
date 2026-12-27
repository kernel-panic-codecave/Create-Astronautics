package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.kernelpanicsoft.astronautics.space.LocalTime;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.dimension.DimensionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Consumer;

/** A level asked its time answers with that of the place asking (LocalTime): each creature and machine's own as it ticks. */
@Mixin(Level.class)
public abstract class LocalTimeMixin implements LevelAccessor {
	/** The Sun's angle, from the place's own sky, not by way of whole ticks of a day (the interface's, given a body here). */
	@Override
	public float getTimeOfDay(float partialTick) {
		return LocalTime.angle((Level) (Object) this, partialTick, dimensionType().timeOfDay(dayTime()));
	}

	/** Its moon's phase, from where that is; and how bright it is by that (the interface's, given bodies here). */
	@Override
	public int getMoonPhase() {
		return LocalTime.moonPhase((Level) (Object) this, dimensionType().moonPhase(dayTime()));
	}

	@Override
	public float getMoonBrightness() {
		return DimensionType.MOON_BRIGHTNESS_PER_PHASE[getMoonPhase()];
	}

	@ModifyReturnValue(method = "getDayTime", at = @At("RETURN"))
	private long astronautics$localDayTime(long time) {
		return LocalTime.dayTime((Level) (Object) this, time);
	}

	@ModifyExpressionValue(
		method = {"isDay", "getSkyDarken"},
		at = @At(value = "FIELD", target = "Lnet/minecraft/world/level/Level;skyDarken:I")
	)
	private int astronautics$localSkyDarken(int own) {
		return LocalTime.skyDarken((Level) (Object) this, own);
	}

	@WrapMethod(method = "guardEntityTick")
	private <T extends Entity> void astronautics$entityPlace(Consumer<T> tick, T entity, Operation<Void> original) {
		LocalTime.Place before = LocalTime.enter((Level) (Object) this, entity.getX(), entity.getY(), entity.getZ());
		try {
			original.call(tick, entity);
		} finally {
			LocalTime.leave(before);
		}
	}

	@WrapOperation(
		method = "tickBlockEntities",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/entity/TickingBlockEntity;tick()V")
	)
	private void astronautics$blockEntityPlace(TickingBlockEntity ticker, Operation<Void> original) {
		BlockPos pos = ticker.getPos();
		LocalTime.Place before = LocalTime.enter((Level) (Object) this, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
		try {
			original.call(ticker);
		} finally {
			LocalTime.leave(before);
		}
	}
}
