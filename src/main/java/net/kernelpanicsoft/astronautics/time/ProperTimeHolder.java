package net.kernelpanicsoft.astronautics.time;

import org.jetbrains.annotations.Nullable;

/** Mixed into BlockEntity: its local proper-time clock, kept on the block entity so render threads can read it lock-free. */
public interface ProperTimeHolder {
	@Nullable LocalTime astronautics$getLocalTime();

	void astronautics$setLocalTime(@Nullable LocalTime time);

	/** Game time the client last checked whether this block entity needs a clock (render workers can't check). */
	long astronautics$getCheckedAt();

	void astronautics$setCheckedAt(long time);
}
