package net.kernelpanicsoft.astronautics.mixin;

import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData;
import net.kernelpanicsoft.astronautics.space.GiantAir;
import net.kernelpanicsoft.astronautics.space.PlanetGravity;
import net.kernelpanicsoft.astronautics.space.SpaceDimensions;
import net.kernelpanicsoft.astronautics.throat.Throats;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Space (a cell's, a star system's, a sphere of influence's, a frame's dimension: SpaceDimensions; and a wormhole's throat's, Throats) has no down and no
 * air: Sable's gravity there is nothing, for ships and all Sable reckons with it (the physics pipeline's, a ship's own
 * step, floating blocks), and so are its air pressure and its drag (a ship coasts; thrust is what it is in vacuum).
 * Every read of them goes through here; its per-dimension data (datapack JSON, by dimension key) can't name space's,
 * made as they're reached.
 * On a planet's surface, its gravity's the planet's own (PlanetGravity: Earth's real, less with height), its orbit's
 * lift as a ship goes round it PlanetOrbitForces'; its air its own, up to its orbit boundary.
 * (Curved spacetime's pull, black holes' and the rest, is SableSpacetimeForces', not this.)
 */
@Mixin(value = DimensionPhysicsData.class, remap = false)
public class SpaceGravityMixin {
	@Inject(method = "getGravity(Lnet/minecraft/world/level/Level;Lorg/joml/Vector3dc;Lorg/joml/Vector3d;)Lorg/joml/Vector3d;",
		at = @At("HEAD"), cancellable = true)
	private static void astronautics$noneInSpace(Level level, Vector3dc pos, Vector3d dest, CallbackInfoReturnable<Vector3d> cir) {
		if (SpaceDimensions.isSpace(level) || Throats.isThroat(level)) {
			cir.setReturnValue(dest.zero());
			return;
		}
		// (On a planet's surface, its own pull: GM / r², less with height.)
		PlanetGravity.Planet planet = PlanetGravity.of(level);
		if (planet != null) cir.setReturnValue(dest.set(0.0, -planet.gravity(pos.y()), 0.0));
	}

	@Inject(method = "getAirPressure", at = @At("HEAD"), cancellable = true)
	private static void astronautics$noAirInSpace(Level level, Vector3dc pos, CallbackInfoReturnable<Double> cir) {
		if (SpaceDimensions.isSpace(level)) {
			// (Nor any air, but a giant's, in a frame that's gone down into it.)
			cir.setReturnValue(GiantAir.pressure(level, pos));
			return;
		}
		if (Throats.isThroat(level)) {
			cir.setReturnValue(0.0);
			return;
		}
		// (On a planet's surface, its own air: its class's at its sea, thinning to nothing by its orbit boundary.)
		PlanetGravity.Planet planet = PlanetGravity.of(level);
		if (planet != null) cir.setReturnValue(planet.pressure(pos.y()));
	}

	@Inject(method = "getUniversalDrag", at = @At("HEAD"), cancellable = true)
	private static void astronautics$noDragInSpace(ServerLevel level, CallbackInfoReturnable<Double> cir) {
		if (SpaceDimensions.isSpace(level) || Throats.isThroat(level)) cir.setReturnValue(0.0);
	}
}
