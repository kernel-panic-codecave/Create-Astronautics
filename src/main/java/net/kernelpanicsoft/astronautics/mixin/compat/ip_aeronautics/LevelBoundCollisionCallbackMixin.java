package net.kernelpanicsoft.astronautics.mixin.compat.ip_aeronautics;

import dev.ryanhcode.sable.api.physics.callback.BlockSubLevelCollisionCallback;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.compat.sable_physics.LevelBoundCollisionCallback;

import java.lang.ref.WeakReference;

/**
 * A block's collision callback, as Immersive Portals ties it to its level, doesn't keep that level. Sable's native physics holds
 * each callback till the game's closed, and by it every world ever left, whole: some 80 MB each.
 */
@Mixin(value = LevelBoundCollisionCallback.class, remap = false)
public abstract class LevelBoundCollisionCallbackMixin {
	@Shadow @Final @Mutable private ServerLevel level;
	@Unique private WeakReference<ServerLevel> astronautics$level;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void astronautics$letGo(BlockSubLevelCollisionCallback delegate, ServerLevel level, CallbackInfo ci) {
		astronautics$level = new WeakReference<>(level);
		this.level = null;
	}

	/** Its level's physics; none once the level's gone (the callback then goes by the one it was called in). */
	@Redirect(method = "system", at = @At(value = "INVOKE",
		target = "Ldev/ryanhcode/sable/sublevel/system/SubLevelPhysicsSystem;get(Lnet/minecraft/world/level/Level;)Ldev/ryanhcode/sable/sublevel/system/SubLevelPhysicsSystem;"))
	private SubLevelPhysicsSystem astronautics$system(Level gone) {
		ServerLevel level = astronautics$level.get();
		return level == null ? null : SubLevelPhysicsSystem.get(level);
	}
}
