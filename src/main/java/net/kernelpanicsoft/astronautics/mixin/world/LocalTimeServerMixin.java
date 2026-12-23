package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.kernelpanicsoft.astronautics.space.LocalTime;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.Fluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A server's blocks and chunks each ticked at their own time of day (LocalTime). */
@Mixin(ServerLevel.class)
public abstract class LocalTimeServerMixin {
	/** On a planet nobody's sleep jumps the level to a morning: the space clock runs to theirs (SleepWarp). */
	@ModifyExpressionValue(
		method = "tick",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/server/players/SleepStatus;areEnoughSleeping(I)Z")
	)
	private boolean astronautics$noJumpToMorning(boolean enough) {
		return enough && !LocalTime.has((ServerLevel) (Object) this);
	}

	@WrapMethod(method = "tickChunk")
	private void astronautics$chunkPlace(LevelChunk chunk, int randomTickSpeed, Operation<Void> original) {
		LocalTime.Place before = LocalTime.enter((ServerLevel) (Object) this, chunk.getPos().getMiddleBlockX(), 0.0, chunk.getPos().getMiddleBlockZ());
		try {
			original.call(chunk, randomTickSpeed);
		} finally {
			LocalTime.leave(before);
		}
	}

	@WrapMethod(method = "tickBlock")
	private void astronautics$blockPlace(BlockPos pos, Block block, Operation<Void> original) {
		LocalTime.Place before = LocalTime.enter((ServerLevel) (Object) this, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
		try {
			original.call(pos, block);
		} finally {
			LocalTime.leave(before);
		}
	}

	@WrapMethod(method = "tickFluid")
	private void astronautics$fluidPlace(BlockPos pos, Fluid fluid, Operation<Void> original) {
		LocalTime.Place before = LocalTime.enter((ServerLevel) (Object) this, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
		try {
			original.call(pos, fluid);
		} finally {
			LocalTime.leave(before);
		}
	}
}
