package net.kernelpanicsoft.astronautics.mixin;

import net.kernelpanicsoft.astronautics.space.SpaceDimensions;
import net.kernelpanicsoft.astronautics.throat.Throats;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Space has no air (SpaceGravityMixin, for Sable's ships): a living thing there keeps its speed too. Vanilla's air
 * drag on one moving (its speed kept 0.91 across and 0.98 up and down a tick, gliding too) is none in space: falling
 * toward a planet in its sphere of influence, it speeds up as its pull says, not to a terminal speed of a block or two
 * a second, nor stuck still where its pull's weak ([astronautics$noSpeedTooSlow]). (Standing on something (a ship's deck), the block's own friction's still there; the air's share of it,
 * 0.91, is gone: a little slipperier.)
 * Nor is there any in a wormhole's throat, or what's adrift in a ship there would fall behind it (a player's own motion there is as it was).
 */
@Mixin(LivingEntity.class)
public abstract class SpaceDragMixin {
	@ModifyConstant(method = "travel", constant = @Constant(floatValue = 0.91F))
	private float astronautics$noAirAcross(float kept) {
		return (SpaceDimensions.isSpace(((LivingEntity) (Object) this).level()) || Throats.isThroat(((LivingEntity) (Object) this).level()) && !((Object) this instanceof Player)) ? 1.0F : kept;
	}

	@ModifyConstant(method = "travel", constant = @Constant(doubleValue = 0.9800000190734863))
	private double astronautics$noAirUpAndDown(double kept) {
		return (SpaceDimensions.isSpace(((LivingEntity) (Object) this).level()) || Throats.isThroat(((LivingEntity) (Object) this).level()) && !((Object) this instanceof Player)) ? 1.0 : kept;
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
