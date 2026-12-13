package net.kernelpanicsoft.astronautics.mixin.client;

import net.kernelpanicsoft.astronautics.space.SpaceDimensions;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Vanilla draws a thing inside the build height only where its chunk section's compiled (what's there drawn: nothing
 * shows before the ground under it). Space has no sections (SpaceViewAreaMixin): nothing's placed there to wait for, so
 * everywhere in it counts as compiled, and what's in it (players, things, mobs) is drawn.
 */
@Mixin(LevelRenderer.class)
public class SpaceEntitiesMixin {
	@Shadow
	private ClientLevel level;

	@Inject(method = "isSectionCompiled", at = @At("HEAD"), cancellable = true)
	private void astronautics$allCompiledInSpace(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		if (level != null && SpaceDimensions.isSpace(level)) cir.setReturnValue(true);
	}
}
