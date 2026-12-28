package net.kernelpanicsoft.astronautics.mixin.world;

import net.kernelpanicsoft.astronautics.world.EndPortals;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.EndPortalBlock;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** End portals lead where EndPortals has them (but the End's own, home from it). */
@Mixin(EndPortalBlock.class)
public class EndPortalBlockMixin {
	@Inject(method = "getPortalDestination", at = @At("HEAD"), cancellable = true)
	private void astronautics$elsewhere(ServerLevel level, Entity entity, BlockPos pos, CallbackInfoReturnable<DimensionTransition> cir) {
		if (!EndPortals.vanilla(level)) cir.setReturnValue(EndPortals.destination(level, entity, pos));
	}
}
