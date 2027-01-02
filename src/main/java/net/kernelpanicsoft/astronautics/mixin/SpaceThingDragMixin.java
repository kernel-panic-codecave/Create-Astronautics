package net.kernelpanicsoft.astronautics.mixin;

import net.kernelpanicsoft.astronautics.content.gravity.ShipGravity;
import net.kernelpanicsoft.astronautics.space.SpaceDimensions;
import net.kernelpanicsoft.astronautics.throat.Throats;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Space has no air (SpaceDragMixin, for living things): what's thrown, shot or dropped there keeps its speed too.
 * Vanilla's air drag on an item, an experience orb, a falling block (its speed kept 0.98 a tick), an arrow or a thrown
 * thing (0.99) is none in space. (An item or an orb lying on something keeps the block's own friction, the air's share
 * of it gone. A fireball's left be: it drives itself, its 0.95 what holds its speed.)
 * Nor is there any in a wormhole's throat, or what's adrift in a ship there would fall behind it.
 */
@Mixin({ItemEntity.class, ExperienceOrb.class, FallingBlockEntity.class, AbstractArrow.class, ThrowableProjectile.class})
public abstract class SpaceThingDragMixin {
	@Unique
	private boolean astronautics$airless() {
		Entity self = (Entity) (Object) this;
		return (SpaceDimensions.isSpace(self.level()) || Throats.isThroat(self.level())) && !ShipGravity.holds(self);
	}

	@ModifyConstant(method = "tick", constant = {@Constant(floatValue = 0.98F), @Constant(floatValue = 0.99F)}, require = 0)
	private float astronautics$noAir(float kept) {
		return astronautics$airless() ? 1.0F : kept;
	}

	@ModifyConstant(method = "tick", constant = @Constant(doubleValue = 0.98), require = 0)
	private double astronautics$noAirUpAndDown(double kept) {
		return astronautics$airless() ? 1.0 : kept;
	}
}
