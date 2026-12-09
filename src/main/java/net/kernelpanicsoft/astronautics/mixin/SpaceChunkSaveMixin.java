package net.kernelpanicsoft.astronautics.mixin;

import net.kernelpanicsoft.astronautics.space.SpaceDimensions;
import net.kernelpanicsoft.astronautics.world.DynamicDimensions;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Space cells' chunks are never saved outside Sable's plots (SpaceDimensions.keepsChunk): there's nothing in them (no
 * static blocks are placed in space), and flying through space would otherwise leave a trail of empty chunks on disk.
 * Nor are a dynamic dimension's as it's closed to be deleted (DynamicDimensions.deleting): closing waits for them all
 * to be written.
 */
@Mixin(ChunkMap.class)
public class SpaceChunkSaveMixin {
	@Shadow
	@Final
	ServerLevel level;

	@Inject(method = "save(Lnet/minecraft/world/level/chunk/ChunkAccess;)Z", at = @At("HEAD"), cancellable = true)
	private void relativity$skipEmptySpace(ChunkAccess chunk, CallbackInfoReturnable<Boolean> cir) {
		if (DynamicDimensions.deleting(level) || !SpaceDimensions.keepsChunk(level, chunk.getPos())) {
			chunk.setUnsaved(false);
			cir.setReturnValue(false);
		}
	}
}
