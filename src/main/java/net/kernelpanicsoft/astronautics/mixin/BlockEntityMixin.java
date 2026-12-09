package net.kernelpanicsoft.astronautics.mixin;

import net.kernelpanicsoft.astronautics.time.LocalTime;
import net.kernelpanicsoft.astronautics.time.ProperTimeHolder;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(BlockEntity.class)
public abstract class BlockEntityMixin implements ProperTimeHolder {
	@Unique private volatile @Nullable LocalTime astronautics$localTime;
	@Unique private volatile long astronautics$checkedAt = Long.MIN_VALUE;

	@Override
	public @Nullable LocalTime astronautics$getLocalTime() {
		return astronautics$localTime;
	}

	@Override
	public void astronautics$setLocalTime(@Nullable LocalTime time) {
		astronautics$localTime = time;
	}

	@Override
	public long astronautics$getCheckedAt() {
		return astronautics$checkedAt;
	}

	@Override
	public void astronautics$setCheckedAt(long time) {
		astronautics$checkedAt = time;
	}
}
