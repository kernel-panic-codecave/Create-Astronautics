package net.kernelpanicsoft.astronautics.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.sublevel.system.ticket.PhysicsChunkTicketManager;
import net.kernelpanicsoft.astronautics.space.PlanetGravity;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Sable puts a ship away once the chunk under it isn't loaded. High over a planet's ground (PlanetGravity.isHigh:
 * over its build height, nothing there to meet), a ship wholly up there is kept whatever's under it: no player loads
 * the ground there (HighPlayerChunksMixin), and a ship going up, coming down or round at orbital speed would be put away
 * at once.
 */
@Mixin(value = PhysicsChunkTicketManager.class, remap = false)
public class HighShipChunksMixin {
	@WrapOperation(method = "update", at = @At(value = "INVOKE",
		target = "Ldev/ryanhcode/sable/sublevel/system/ticket/PhysicsChunkTicketManager;isChunkLoadedEnough(Lnet/minecraft/server/level/ServerLevel;II)Z"))
	private boolean astronautics$keptHigh(ServerLevel level, int x, int z, Operation<Boolean> original, @Local(ordinal = 0) BoundingBox3d box) {
		if (PlanetGravity.isHigh(level, box.minY())) return true;
		return original.call(level, x, z);
	}
}
