package net.kernelpanicsoft.astronautics.mixin.world;

import net.kernelpanicsoft.astronautics.CreateAstronautics;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelHeightAccessor;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

/**
 * A world closing never waits forever on a chunk whose making's owed but will never come: one let go of while it was
 * being made (its tickets gone mid-way: a player gone high over the ground, HighPlayerChunksMixin; a view that slid on)
 * can be left with generation tasks counted on it that never finish, and vanilla saves a chunk only once none are, so
 * the world would never close. As the server stops, such a chunk (past loaded, nothing holding it) is saved as it
 * stands, part-made: it's made on from there when it's next wanted. Only then, and logged.
 *
 * One let go of and then held again (still being made) keeps the world from closing too: its unloading, asked for
 * before, asks itself again till the chunk's ready, and a closing server does nothing else till no unloading's left: not
 * let go of what holds it, nor make it. That unloading's of no use any more (the chunk isn't to be unloaded): said to be
 * ready, it ends without a thing saved, and the chunk's closing goes on as any other's.
 */
@Mixin(ChunkHolder.class)
public abstract class StuckChunkSaveMixin {
	@Shadow
	private CompletableFuture<?> saveSync;

	@Shadow
	@Final
	private LevelHeightAccessor levelHeightAccessor;

	/** The levels a part-made chunk's been saved in as they closed (one warning each). */
	@Unique
	private static final java.util.Set<ServerLevel> astronautics$warned = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

	@Inject(method = "isReadyForSaving", at = @At("RETURN"), cancellable = true)
	private void astronautics$saveStuck(CallbackInfoReturnable<Boolean> cir) {
		if (cir.getReturnValueZ()) return;
		if (!(levelHeightAccessor instanceof ServerLevel level) || level.getServer().isRunning()) return;
		ChunkHolder self = (ChunkHolder) (Object) this;
		if (!saveSync.isDone()) return;
		if (self.getTicketLevel() <= ChunkLevel.MAX_LEVEL) {
			cir.setReturnValue(true);
			return;
		}
		boolean first;
		synchronized (astronautics$warned) { first = astronautics$warned.add(level); }
		if (first) CreateAstronautics.INSTANCE.getLOGGER().warn("Closing: chunks in {} saved as they stand, their making never to come (the first {}, {}, {} tasks)",
			level.dimension().location(), self.getPos(), self.getLatestStatus(), self.getGenerationRefCount());
		cir.setReturnValue(true);
	}
}
