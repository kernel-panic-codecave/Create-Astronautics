package net.kernelpanicsoft.astronautics.mixin;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.concurrent.locks.LockSupport;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.util.RandomSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Where gametests run: vanilla's random spot (up to 15 million blocks out) unless {@code -Dastronautics.gametestAt=x,z}
 * names one, to test a place on purpose (the world border's corner, say: everything must hold up there).
 */
@Mixin(GameTestServer.class)
abstract class GameTestServerMixin {
	@WrapOperation(method = "startTests", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/RandomSource;nextIntBetweenInclusive(II)I"))
	private int relativity$at(RandomSource random, int min, int max, Operation<Integer> original, @Share("axis") LocalIntRef axis) {
		String at = System.getProperty("astronautics.gametestAt");
		int which = axis.get();
		axis.set(which + 1);
		if (at == null) return original.call(random, min, max);
		String[] xz = at.split(",");
		return Integer.parseInt(xz[Math.min(which, xz.length - 1)].trim());
	}

	/**
	 * While a level's chunks are being made, ticks go no faster than the game's twenty a second: a gametest server's go
	 * as fast as they can, and on a slow or busy machine a test waiting on a chunk runs out of them before it's made.
	 * With {@code -Dastronautics.testRate=100}, that many a second (long flights, with little to wait for).
	 */
	@Inject(method = "waitUntilNextTick", at = @At("TAIL"))
	private void astronautics$chunksKeepUp(CallbackInfo ci) {
		MinecraftServer server = (MinecraftServer) (Object) this;
		long until = System.nanoTime() + 1_000_000_000L / Integer.getInteger("astronautics.testRate", 20);
		while (System.nanoTime() < until) {
			boolean making = false;
			for (ServerLevel level : server.getAllLevels()) making |= level.getChunkSource().chunkMap.hasWork();
			if (!making) return;
			LockSupport.parkNanos(1_000_000L);
			while (server.pollTask()) Thread.onSpinWait();
		}
	}
}
