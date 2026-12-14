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
 */
@Mixin(ChunkHolder.class)
public abstract class StuckChunkSaveMixin {
	@Shadow
	private CompletableFuture<?> saveSync;

	@Shadow
	@Final
	private LevelHeightAccessor levelHeightAccessor;

	@Unique
	private boolean astronautics$warned;

	@Inject(method = "isReadyForSaving", at = @At("RETURN"), cancellable = true)
	private void astronautics$saveStuck(CallbackInfoReturnable<Boolean> cir) {
		if (cir.getReturnValueZ()) return;
		if (!(levelHeightAccessor instanceof ServerLevel level) || level.getServer().isRunning()) return;
		ChunkHolder self = (ChunkHolder) (Object) this;
		if (self.getTicketLevel() <= ChunkLevel.MAX_LEVEL || !saveSync.isDone()) return;
		if (!astronautics$warned) {
			astronautics$warned = true;
			CreateAstronautics.INSTANCE.getLOGGER().warn("Closing: chunk {} in {} saved part-made ({}), its making ({} tasks) never to come",
				self.getPos(), level.dimension().location(), self.getLatestStatus(), self.getGenerationRefCount());
		}
		cir.setReturnValue(true);
	}
}
