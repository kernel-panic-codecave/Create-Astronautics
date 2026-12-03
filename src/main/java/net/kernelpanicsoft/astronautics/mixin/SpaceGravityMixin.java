package net.kernelpanicsoft.astronautics.mixin;

import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData;
import net.kernelpanicsoft.astronautics.space.SpaceDimensions;
import net.minecraft.world.level.Level;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Space (a cell's or a star system's dimension: SpaceDimensions) has no down: Sable's gravity there is nothing, for
 * ships and all Sable reckons with it (the physics pipeline's, a ship's own step, floating blocks). Every read of it goes
 * through here; its per-dimension data (datapack JSON, by dimension key) can't name space's, made as they're reached.
 * (Curved spacetime's pull, black holes' and the rest, is SableSpacetimeForces', not this.)
 */
@Mixin(value = DimensionPhysicsData.class, remap = false)
public class SpaceGravityMixin {
	@Inject(method = "getGravity(Lnet/minecraft/world/level/Level;Lorg/joml/Vector3dc;Lorg/joml/Vector3d;)Lorg/joml/Vector3d;",
		at = @At("HEAD"), cancellable = true)
	private static void create_astronautics$noneInSpace(Level level, Vector3dc pos, Vector3d dest, CallbackInfoReturnable<Vector3d> cir) {
		if (SpaceDimensions.isSpace(level)) cir.setReturnValue(dest.zero());
	}
}
