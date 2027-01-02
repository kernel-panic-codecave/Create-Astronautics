package net.kernelpanicsoft.astronautics.mixin;

import net.kernelpanicsoft.astronautics.content.gravity.ShipGravity;
import net.kernelpanicsoft.astronautics.space.SpaceDimensions;
import net.kernelpanicsoft.astronautics.throat.Throats;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Space has no air (SpaceGravityMixin, for Sable's ships): a living thing there keeps its speed too. Vanilla's air
 * drag on one moving (its speed kept 0.91 across and 0.98 up and down a tick, gliding too) is none in space: falling
 * toward a planet in its sphere of influence, it speeds up as its pull says, not to a terminal speed of a block or two
 * a second, nor stuck still where its pull's weak ([astronautics$noSpeedTooSlow]). (Standing on something (a ship's deck), the block's own friction's still there; the air's share of it,
 * 0.91, is gone: a little slipperier.)
 * In a ship's own gravity (ShipGravity) there is, as on a planet: its decks are walked, and fallen to, as the ground is.
 * Nor is there any in a wormhole's throat, or what's adrift in a ship there would fall behind it (a player's own motion there is as it was).
 */
@Mixin(LivingEntity.class)
public abstract class SpaceDragMixin {
	@Unique
	private boolean astronautics$airless() {
		LivingEntity self = (LivingEntity) (Object) this;
		return (SpaceDimensions.isSpace(self.level()) || Throats.isThroat(self.level()) && !(self instanceof Player)) && !ShipGravity.holds(self);
	}

	@ModifyConstant(method = "travel", constant = @Constant(floatValue = 0.91F))
	private float astronautics$noAirAcross(float kept) {
		return astronautics$airless() ? 1.0F : kept;
	}

	@ModifyConstant(method = "travel", constant = @Constant(doubleValue = 0.9800000190734863))
	private double astronautics$noAirUpAndDown(double kept) {
		return astronautics$airless() ? 1.0 : kept;
	}

	/**
	 * (Nor is a slow speed rounded away: vanilla sets each way's speed under 0.003 blocks a tick to none, each tick, and
	 * a planet's pull high over it (Earth's, over its shell: 0.002 blocks a tick, each tick) never builds past that from
	 * still.)
	 */
	@ModifyConstant(method = "aiStep", constant = @Constant(doubleValue = 0.003))
	private double astronautics$noSpeedTooSlow(double least) {
		return SpaceDimensions.isSpace(((LivingEntity) (Object) this).level()) ? 0.0 : least;
	}
}
