package net.kernelpanicsoft.astronautics.mixin;

import dev.ryanhcode.sable.sublevel.plot.ServerLevelPlot;
import net.kernelpanicsoft.astronautics.space.FarShips;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A ship's blocks changed: those who see it from afar are told ({@link FarShips}). */
@Mixin(ServerLevelPlot.class)
public class PlotChangeMixin {
	@Inject(method = "onBlockChange", at = @At("TAIL"))
	private void astronautics$changed(BlockPos pos, BlockState state, CallbackInfo ci) {
		FarShips.changed(((ServerLevelPlot) (Object) this).getSubLevel());
	}
}
