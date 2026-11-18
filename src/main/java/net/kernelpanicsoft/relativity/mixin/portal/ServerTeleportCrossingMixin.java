package net.kernelpanicsoft.relativity.mixin.portal;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.kernelpanicsoft.relativity.portal.WormholeCrossing;
import net.kernelpanicsoft.relativity.portal.WormholePortal;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.teleportation.ServerTeleportationManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Immersive Portals' server: whether something went through a portal, and where it comes out (a player the client moved,
 * anything else it moves itself). Through a wormhole mouth: judged by the entity's centre and to the wormhole's own exit
 * (WormholePortal.crossing), as on the client (TeleportCrossingMixin).
 */
@Mixin(value = ServerTeleportationManager.class, remap = false)
public abstract class ServerTeleportCrossingMixin {
	@WrapOperation(method = "shouldEntityTeleport", at = @At(value = "INVOKE", target = "Lqouteall/imm_ptl/core/portal/Portal;isMovedThroughPortal(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)Z"))
	private static boolean create_relativity$byCentre(Portal portal, Vec3 from, Vec3 to, Operation<Boolean> original, @Local(argsOnly = true) Entity entity) {
		if (!(portal instanceof WormholePortal)) return original.call(portal, from, to);
		double offset = WormholeCrossing.eyeOffset(entity);
		return original.call(portal, from.subtract(0.0, offset, 0.0), to.subtract(0.0, offset, 0.0));
	}

	@WrapOperation(method = "onPlayerTeleportedInClient", at = @At(value = "INVOKE", target = "Lqouteall/imm_ptl/core/portal/Portal;transformPoint(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;"))
	private Vec3 create_relativity$playerExit(Portal portal, Vec3 eye, Operation<Vec3> original, @Local(argsOnly = true) ServerPlayer player) {
		return portal instanceof WormholePortal wormhole ? wormhole.crossing(eye, WormholeCrossing.eyeOffset(player)) : original.call(portal, eye);
	}

	/**
	 * (Where it crossed, by Immersive Portals: on its eye's path, or its eye last tick. Through a wormhole, its eye now
	 * instead: its centre just inside the mouth, so it comes out just outside the twin.)
	 */
	@WrapOperation(method = "getRegularEntityTeleportedEyePos", at = @At(value = "INVOKE", target = "Lqouteall/imm_ptl/core/portal/Portal;transformPoint(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;"))
	private static Vec3 create_relativity$entityExit(Portal portal, Vec3 crossed, Operation<Vec3> original, @Local(argsOnly = true) Entity entity) {
		return portal instanceof WormholePortal wormhole ? wormhole.crossing(entity.getEyePosition(), WormholeCrossing.eyeOffset(entity)) : original.call(portal, crossed);
	}
}
