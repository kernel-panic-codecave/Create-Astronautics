package net.kernelpanicsoft.astronautics.mixin;

import net.kernelpanicsoft.astronautics.content.gravity.ShipGravity;
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation;
import net.kernelpanicsoft.astronautics.space.SpaceDimensions;
import net.kernelpanicsoft.astronautics.throat.ThroatSpace;
import net.kernelpanicsoft.astronautics.throat.Throats;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Inside a wormhole's throat (Throats): nothing falls; nor in space (SpaceDimensions.isSpace: a frame falls freely with
 * what's in it, and a pull there's the field's, SpacetimeField), but by a ship's own gravity (ShipGravity), in place of any other; and a step along the throat's sphere turns a thing round it as far
 * as it would in the throat itself (ThroatSpace.warp). A player's own client moves it, along its own axes and in a
 * throat round the throat itself (PlayerOrientation.ownStep); the server takes its place from there.
 */
@Mixin(Entity.class)
public abstract class EntityThroatMixin {
	@Shadow
	protected abstract double getDefaultGravity();

	@Inject(method = "getGravity", at = @At("HEAD"), cancellable = true)
	private void astronautics$noLevelFall(CallbackInfoReturnable<Double> cir) {
		Entity self = (Entity) (Object) this;
		if (self.isNoGravity()) return;
		double ship = ShipGravity.gravity(self, this.getDefaultGravity());
		if (!Double.isNaN(ship)) {
			cir.setReturnValue(ship);
			return;
		}
		if (Throats.isThroat(self.level()) || SpaceDimensions.isSpace(self.level())) cir.setReturnValue(0.0);
	}

	@ModifyVariable(method = "move", at = @At("HEAD"), argsOnly = true)
	private Vec3 astronautics$warpInThroat(Vec3 step, MoverType type) {
		Entity self = (Entity) (Object) this;
		if (self instanceof ServerPlayer) return step;
		// (A player's own moves are along its own axes, and in a throat go round the throat itself: PlayerOrientation.)
		if (self instanceof Player) return PlayerOrientation.ownStep(self, step, type);
		ThroatSpace space = Throats.space(self.level());
		// (Aboard a ship, straight across it: the ship's what goes round.)
		if (space == null || Throats.shipOf(self) != null) return step;
		return space.warp(self.position().add(0.0, self.getBbHeight() / 2.0, 0.0), step);
	}
}
