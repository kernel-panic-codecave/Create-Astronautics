package net.kernelpanicsoft.astronautics.mixin.client;

import net.kernelpanicsoft.astronautics.client.flight.FlightClient;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** While the local player flies a ship from its cockpit, the mouse turns the ship, not them, unless they hold free look (FlightClient). */
@Mixin(Entity.class)
public abstract class EntityTurnMixin {
	@Inject(method = "turn", at = @At("HEAD"), cancellable = true)
	private void create_astronautics$flyShip(double yRot, double xRot, CallbackInfo ci) {
		if ((Object) this == Minecraft.getInstance().player && FlightClient.steering()) {
			FlightClient.mouse(yRot, xRot);
			ci.cancel();
		}
	}
}
