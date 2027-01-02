package net.kernelpanicsoft.astronautics.mixin.gravity;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.kernelpanicsoft.astronautics.content.gravity.ShipGravity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** A player standing on a ship's deck that isn't level (ShipGravity): whether it has room to stand up, where it stops short of an edge, sneaking, and what it touches, as its body is. */
@Mixin(value = Player.class, priority = 900)
public abstract class ShipStanceMixin {
	@Shadow
	protected abstract boolean isStayingOnGroundSurface();

	@WrapMethod(method = "canPlayerFitWithinBlocksAndEntitiesWhen")
	private boolean astronautics$fits(Pose pose, Operation<Boolean> original) {
		Boolean fits = ShipGravity.fits((Player) (Object) this, pose);
		return fits != null ? fits : original.call(pose);
	}

	/** (Round Sable's own, which looks for an edge along the level's axes.) */
	@WrapMethod(method = "maybeBackOffFromEdge")
	private Vec3 astronautics$backOff(Vec3 step, MoverType type, Operation<Vec3> original) {
		Player self = (Player) (Object) this;
		if (type != MoverType.SELF && type != MoverType.PLAYER || self.getAbilities().flying || !this.isStayingOnGroundSurface() || self.fallDistance > self.maxUpStep()) return original.call(step, type);
		Vec3 back = ShipGravity.backOff(self, step);
		return back != null ? back : original.call(step, type);
	}

	@ModifyArg(method = "aiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"), index = 1)
	private AABB astronautics$touches(AABB box) {
		AABB body = ShipGravity.box((Entity) (Object) this);
		return body == null ? box : body.inflate(1.0);
	}
}
