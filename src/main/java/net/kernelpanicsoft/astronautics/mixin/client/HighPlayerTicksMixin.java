package net.kernelpanicsoft.astronautics.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.kernelpanicsoft.astronautics.space.PlanetGravity;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The client moves its own player only over a chunk it has: high over a planet's ground (PlanetGravity.isHigh) nothing's
 * loaded under it (HighPlayerChunksMixin), and nothing's there to meet, so it moves on regardless.
 */
@Mixin(LocalPlayer.class)
public class HighPlayerTicksMixin {
	@WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;hasChunkAt(II)Z"))
	private boolean astronautics$movesHigh(Level level, int x, int z, Operation<Boolean> original) {
		LocalPlayer self = (LocalPlayer) (Object) this;
		return original.call(level, x, z) || PlanetGravity.isHigh(level, self.getY());
	}
}
