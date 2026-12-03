package net.kernelpanicsoft.astronautics.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.util.RandomSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Where gametests run: vanilla's random spot (up to 15 million blocks out) unless {@code -Drelativity.gametestAt=x,z}
 * names one, to test a place on purpose (the world border's corner, say: everything must hold up there).
 */
@Mixin(GameTestServer.class)
abstract class GameTestServerMixin {
	@WrapOperation(method = "startTests", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/RandomSource;nextIntBetweenInclusive(II)I"))
	private int relativity$at(RandomSource random, int min, int max, Operation<Integer> original, @Share("axis") LocalIntRef axis) {
		String at = System.getProperty("relativity.gametestAt");
		int which = axis.get();
		axis.set(which + 1);
		if (at == null) return original.call(random, min, max);
		String[] xz = at.split(",");
		return Integer.parseInt(xz[Math.min(which, xz.length - 1)].trim());
	}
}
