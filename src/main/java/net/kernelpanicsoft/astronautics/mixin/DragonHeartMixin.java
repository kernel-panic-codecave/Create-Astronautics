package net.kernelpanicsoft.astronautics.mixin;

import net.kernelpanicsoft.astronautics.world.DragonHearts;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The dragon, killed (each time it is), leaves its heart by the portal that opens. */
@Mixin(EndDragonFight.class)
public abstract class DragonHeartMixin {
	@Shadow @Final private ServerLevel level;
	@Shadow private BlockPos portalLocation;

	@Inject(method = "setDragonKilled", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/dimension/end/EndDragonFight;spawnExitPortal(Z)V", shift = At.Shift.AFTER))
	private void astronautics$leaveHeart(EnderDragon dragon, CallbackInfo ci) {
		if (portalLocation != null) DragonHearts.INSTANCE.leave(level, portalLocation);
	}
}
