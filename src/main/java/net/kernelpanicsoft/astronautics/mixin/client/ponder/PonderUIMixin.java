package net.kernelpanicsoft.astronautics.mixin.client.ponder;

import net.createmod.ponder.foundation.ui.PonderUI;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Ponder's screen: not a pause screen while client GameTests hold the client. */
@Mixin(value = PonderUI.class, remap = false)
public abstract class PonderUIMixin {
	/**
	 * Not a pause screen while client GameTests hold the client (ClientTestInput.locked): paused, the game stops ticking
	 * and the test harness, which waits on its ticks, can't reach the client while Ponder is open.
	 */
	@Inject(method = "isPauseScreen", at = @At("HEAD"), cancellable = true)
	private void create_astronautics$notPausedInTests(CallbackInfoReturnable<Boolean> cir) {
		if (net.kernelpanicsoft.astronautics.gametest.ClientTestInput.locked) cir.setReturnValue(false);
	}
}
