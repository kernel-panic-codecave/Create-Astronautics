package net.kernelpanicsoft.astronautics.mixin.gravity;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.ryanhcode.sable.ActiveSableCompanion;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.entity_collision.SubLevelEntityCollision;
import dev.ryanhcode.sable.api.math.LevelReusedVectors;
import net.kernelpanicsoft.astronautics.content.gravity.ShipGravity;
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Sable's collision of an entity with ships, for one whose body's turned (ShipGravity.body: a player by its frame, what lies on a deck that isn't level by that): Sable
 * has it for any with an orientation of its own, hung from its eyes, which none has till it's given one. What's missing there:
 * a player's motion is along its own axes, not its level's; its feet are reckoned from where it is as if that were its eyes; and its box is square to its orientation, which
 * is square to the ship's already.
 */
@Mixin(value = SubLevelEntityCollision.class, remap = false)
public abstract class ShipBodyMixin {
	@WrapOperation(method = "collide", at = @At(value = "INVOKE", target = "Ldev/ryanhcode/sable/api/entity/EntitySubLevelUtil;getCustomEntityOrientation(Lnet/minecraft/world/entity/Entity;F)Lorg/joml/Quaterniondc;"))
	private static Quaterniondc astronautics$body(Entity entity, float part, Operation<Quaterniondc> original, @Share("turned") LocalRef<Boolean> turned, @Share("field") LocalRef<ShipGravity.Field> field) {
		// (The field it's in as it begins: it's moved about from here on, its feet put where it is.)
		if (turned.get() == null) field.set(ShipGravity.at(entity));
		Quaterniondc body = ShipGravity.body(entity, part, field.get());
		turned.set(body != null);
		return body != null ? body : original.call(entity, part);
	}

	@WrapOperation(method = "collide", at = @At(value = "INVOKE", target = "Ldev/ryanhcode/sable/sublevel/entity_collision/SubLevelEntityCollision;getHitBoxYaw(Ldev/ryanhcode/sable/companion/math/Pose3dc;)D"))
	private static double astronautics$square(Pose3dc pose, Operation<Double> original, @Share("turned") LocalRef<Boolean> turned) {
		return Boolean.TRUE.equals(turned.get()) ? 0.0 : original.call(pose);
	}

	/** Standing on the ship it's turned with, it's turned about its feet, not its eyes: else they'd slide along the deck as the ship turns. */
	@WrapOperation(method = "collide", at = @At(value = "INVOKE", target = "Ldev/ryanhcode/sable/sublevel/entity_collision/SubLevelEntityCollision;transformEntityBoundingBox(Lorg/joml/Quaterniondc;Lorg/joml/Quaterniond;Lorg/joml/Vector3d;)V"))
	private static void astronautics$onItsFeet(Quaterniondc body, Quaterniond box, Vector3d up, Operation<Void> original, @Local(argsOnly = true) Entity entity, @Local(argsOnly = true) LevelReusedVectors sink, @Share("field") LocalRef<ShipGravity.Field> field, @Share("up") LocalRef<Vector3d> was) {
		original.call(body, box, up);
		ShipGravity.Field held = field.get();
		if (held == null || Sable.HELPER.getTrackingSubLevel(entity) != held.getShip()) return;
		Vector3d from = was.get();
		if (from == null) {
			Quaterniondc began = ShipGravity.body(entity, 0.0F, held);
			from = began == null ? new Vector3d(up) : began.transform(new Vector3d(0.0, 1.0, 0.0));
		}
		sink.entityBoundsCenter.fma(entity.getEyeHeight(), up).fma(-entity.getEyeHeight(), from);
		was.set(new Vector3d(up));
	}

	/** (Its eyes, before and after, in its feet's place: what's between them is how it's been carried. Followed by its ship, it's been put at its feet; else it's where it was.) */
	@WrapOperation(method = "collide", at = @At(value = "INVOKE", ordinal = 0, target = "Ldev/ryanhcode/sable/ActiveSableCompanion;getFeetPos(Lnet/minecraft/world/entity/Entity;FLorg/joml/Quaterniondc;)Lorg/joml/Vector3d;"))
	private static Vector3d astronautics$eyesBefore(ActiveSableCompanion helper, Entity entity, float down, Quaterniondc body, Operation<Vector3d> original, @Share("place") LocalRef<Vec3> place) {
		place.set(entity.position());
		return body == null ? original.call(helper, entity, down, body) : astronautics$eyes(entity);
	}

	@WrapOperation(method = "collide", at = @At(value = "INVOKE", ordinal = 1, target = "Ldev/ryanhcode/sable/ActiveSableCompanion;getFeetPos(Lnet/minecraft/world/entity/Entity;FLorg/joml/Quaterniondc;)Lorg/joml/Vector3d;"))
	private static Vector3d astronautics$eyesAfter(ActiveSableCompanion helper, Entity entity, float down, Quaterniondc body, Operation<Vector3d> original, @Share("place") LocalRef<Vec3> place) {
		if (body == null) return original.call(helper, entity, down, body);
		Vec3 now = entity.position();
		if (now == place.get()) return astronautics$eyes(entity);
		return body.transform(new Vector3d(0.0, entity.getEyeHeight(), 0.0)).add(now.x, now.y, now.z);
	}

	private static Vector3d astronautics$eyes(Entity entity) {
		Vec3 eyes = entity.position().add(0.0, entity.getEyeHeight(), 0.0);
		return new Vector3d(eyes.x, eyes.y, eyes.z);
	}

	// (Against a wall: the first two reads, and the first write, are the server's, of its players.)
	@WrapOperation(method = "collide", at = @At(value = "INVOKE", ordinal = 2, target = "Lnet/minecraft/world/entity/Entity;getDeltaMovement()Lnet/minecraft/world/phys/Vec3;"))
	private static Vec3 astronautics$levels(Entity entity, Operation<Vec3> original) {
		return PlayerOrientation.toLevel(entity, original.call(entity));
	}

	@WrapOperation(method = "collide", at = @At(value = "INVOKE", ordinal = 1, target = "Lnet/minecraft/world/entity/Entity;setDeltaMovement(Lnet/minecraft/world/phys/Vec3;)V"))
	private static void astronautics$own(Entity entity, Vec3 motion, Operation<Void> original) {
		original.call(entity, PlayerOrientation.toOwn(entity, motion));
	}

	/**
	 * (A floor or a ceiling stops it along its own up, where vanilla stops it along its level's; and one over its head isn't ground, which Sable tells by which way it's
	 * going along its level's up.)
	 */
	@Inject(method = "collide", at = @At("RETURN"))
	private static void astronautics$stopped(CallbackInfoReturnable<SubLevelEntityCollision.CollisionInfo> cir, @Local(argsOnly = true) Entity entity, @Share("turned") LocalRef<Boolean> turned) {
		if (!Boolean.TRUE.equals(turned.get())) return;
		SubLevelEntityCollision.CollisionInfo info = cir.getReturnValue();
		if (!info.verticalCollision) return;
		Quaterniondc body = ShipGravity.body(entity, 1.0F);
		if (body == null) return;
		Vector3d up = body.transform(new Vector3d(0.0, 1.0, 0.0));
		Vec3 motion = PlayerOrientation.toLevel(entity, entity.getDeltaMovement());
		double rising = up.dot(motion.x, motion.y, motion.z);
		boolean ground = info.verticalCollisionBelow;
		if (!ground) info.verticalCollision = false;
		// (On a floor the other way up, what it's standing on has its say still: slime.)
		if (ground ? rising < 0.0 && up.y > -0.99 : rising > 0.0)
			entity.setDeltaMovement(PlayerOrientation.toOwn(entity, motion.subtract(up.x * rising, up.y * rising, up.z * rising)));
	}
}
