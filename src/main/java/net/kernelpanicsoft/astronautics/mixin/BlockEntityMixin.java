package net.kernelpanicsoft.astronautics.mixin;

import net.kernelpanicsoft.astronautics.time.LocalTime;
import net.kernelpanicsoft.astronautics.time.ProperTimeHolder;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(BlockEntity.class)
public abstract class BlockEntityMixin implements ProperTimeHolder {
	@Unique private volatile @Nullable LocalTime create_astronautics$localTime;
	@Unique private volatile long create_astronautics$checkedAt = Long.MIN_VALUE;

	@Override
	public @Nullable LocalTime create_astronautics$getLocalTime() {
		return create_astronautics$localTime;
	}

	@Override
	public void create_astronautics$setLocalTime(@Nullable LocalTime time) {
		create_astronautics$localTime = time;
	}

	@Override
	public long create_astronautics$getCheckedAt() {
		return create_astronautics$checkedAt;
	}

	@Override
	public void create_astronautics$setCheckedAt(long time) {
		create_astronautics$checkedAt = time;
	}
}
