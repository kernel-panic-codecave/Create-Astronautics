package net.kernelpanicsoft.astronautics.mixin.portal;

import net.kernelpanicsoft.astronautics.space.SurfacePortals;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.chunk_loading.ChunkLoader;
import qouteall.imm_ptl.core.chunk_loading.ChunkVisibility;

import java.util.function.Consumer;

/**
 * What Immersive Portals sends a player through each portal it's near is worked out from the portal's transform at
 * the player: a planet's boundary's views are aimed for each viewer (SurfacePortals), so they're aimed for this player
 * first; and what's across them near the boundary is sent too (Immersive Portals' own, through a global portal, reaches
 * only a few chunks).
 */
@Mixin(value = ChunkVisibility.class, remap = false)
public class ChunkVisibilityMixin {
	@Inject(method = "foreachBaseChunkLoaders", at = @At("HEAD"))
	private static void astronautics$aimForPlayer(ServerPlayer player, Consumer<ChunkLoader> func, CallbackInfo ci) {
		SurfacePortals.aimFor(player);
	}

	/** (And what's across them near the boundary, sent out to the player's own distance.) */
	@Inject(method = "foreachBaseChunkLoaders", at = @At("TAIL"))
	private static void astronautics$acrossTheBoundary(ServerPlayer player, Consumer<ChunkLoader> func, CallbackInfo ci) {
		SurfacePortals.loaders(player, func);
	}
}
