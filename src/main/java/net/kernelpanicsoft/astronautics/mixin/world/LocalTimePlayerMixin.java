package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.datafixers.util.Either;
import net.kernelpanicsoft.astronautics.space.LocalTime;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;

/** A player's own tick (its connection's, not its level's) and its lying down go by the time where it is (LocalTime). */
@Mixin(ServerPlayer.class)
public abstract class LocalTimePlayerMixin {
	@WrapMethod(method = "doTick")
	private void astronautics$ownPlace(Operation<Void> original) {
		ServerPlayer self = (ServerPlayer) (Object) this;
		LocalTime.Place before = LocalTime.enter(self.level(), self.getX(), self.getY(), self.getZ());
		try {
			original.call();
		} finally {
			LocalTime.leave(before);
		}
	}

	@WrapMethod(method = "startSleepInBed")
	private Either<Player.BedSleepingProblem, Unit> astronautics$bedPlace(BlockPos bed, Operation<Either<Player.BedSleepingProblem, Unit>> original) {
		LocalTime.Place before = LocalTime.enter(((ServerPlayer) (Object) this).level(), bed.getX() + 0.5, bed.getY() + 0.5, bed.getZ() + 0.5);
		try {
			return original.call(bed);
		} finally {
			LocalTime.leave(before);
		}
	}
}
