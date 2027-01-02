package net.kernelpanicsoft.astronautics.mixin.client;

import com.simibubi.create.content.trains.station.AbstractStationScreen;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** StationLine: which station a station's screen is of. */
@Mixin(value = AbstractStationScreen.class, remap = false)
public interface StationScreenAccessor {
	@Accessor
	StationBlockEntity getBlockEntity();
}
