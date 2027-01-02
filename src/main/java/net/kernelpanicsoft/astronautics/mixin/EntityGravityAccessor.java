package net.kernelpanicsoft.astronautics.mixin;

import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** What an entity falls by a tick on Earth, whatever it's in (ShipGravity). */
@Mixin(Entity.class)
public interface EntityGravityAccessor {
	@Invoker("getDefaultGravity")
	double astronautics$usualGravity();
}
