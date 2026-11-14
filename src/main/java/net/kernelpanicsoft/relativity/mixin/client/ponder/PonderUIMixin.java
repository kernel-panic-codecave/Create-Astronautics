package net.kernelpanicsoft.relativity.mixin.client.ponder;

import com.llamalad7.mixinextras.sugar.Local;
import net.createmod.ponder.foundation.PonderScene;
import net.createmod.ponder.foundation.ui.PonderUI;
import net.kernelpanicsoft.relativity.client.ponder.PonderLens;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A Ponder scene with a black hole drawn through the lens (PonderLens): from its world to its platform's shadow, drawn
 * with a perspective camera and lensed; others as Ponder draws them.
 */
@Mixin(value = PonderUI.class, remap = false)
public abstract class PonderUIMixin {
	@Inject(method = "renderScene", at = @At(value = "INVOKE", target = "Lnet/createmod/ponder/foundation/PonderScene;renderScene(Lnet/createmod/catnip/render/SuperRenderTypeBuffer;Lnet/minecraft/client/gui/GuiGraphics;F)V"))
	private void create_relativity$beginLensed(GuiGraphics graphics, int mouseX, int mouseY, int i, float partialTicks, CallbackInfo ci, @Local PonderScene scene) {
		PonderUI self = (PonderUI) (Object) this;
		PonderLens.begin(scene, graphics, self.width, self.height);
	}

	/** (After the scene and its platform's shadow: where Ponder next asks about its editing mode.) */
	@Inject(method = "renderScene", at = @At(value = "INVOKE", target = "Lnet/createmod/ponder/foundation/PonderIndex;editingModeActive()Z", ordinal = 0))
	private void create_relativity$endLensed(GuiGraphics graphics, int mouseX, int mouseY, int i, float partialTicks, CallbackInfo ci) {
		PonderLens.end();
	}

	/**
	 * Not a pause screen while client GameTests hold the client (ClientTestInput.locked): paused, the game stops ticking
	 * and the test harness, which waits on its ticks, can't reach the client while Ponder is open.
	 */
	@Inject(method = "isPauseScreen", at = @At("HEAD"), cancellable = true)
	private void create_relativity$notPausedInTests(CallbackInfoReturnable<Boolean> cir) {
		if (net.kernelpanicsoft.relativity.gametest.ClientTestInput.locked) cir.setReturnValue(false);
	}
}
