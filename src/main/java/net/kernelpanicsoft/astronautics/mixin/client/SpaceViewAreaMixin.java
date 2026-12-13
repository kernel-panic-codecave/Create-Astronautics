package net.kernelpanicsoft.astronautics.mixin.client;

import net.kernelpanicsoft.astronautics.space.SpaceDimensions;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.render.ImmPtlViewArea;

/**
 * Space has no blocks of its own (nothing's placed in it: ships are Sable's, drawn from their plots), so a space level's
 * view has no sections: none made, none looked for, none drawn. Immersive Portals otherwise makes a whole grid of them
 * round the camera wherever it comes, and through a scaled portal (a sphere of influence's edge, 849 : 1) the camera
 * there comes somewhere new nearly every frame. A ship's sections are still marked for redrawing (Aeronautics routes
 * them to it).
 */
@Mixin(value = ImmPtlViewArea.class, remap = false)
public abstract class SpaceViewAreaMixin extends ViewArea {
	@Unique
	private Boolean astronautics$space;

	@Unique
	private net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection[] astronautics$none;

	private SpaceViewAreaMixin(SectionRenderDispatcher dispatcher, Level level, int radius, LevelRenderer renderer) {
		super(dispatcher, level, radius, renderer);
	}

	@Unique
	private boolean astronautics$isSpace() {
		if (astronautics$space == null) astronautics$space = SpaceDimensions.isSpace(level);
		return astronautics$space;
	}

	@Inject(method = "repositionCamera", at = @At("HEAD"), cancellable = true)
	private void astronautics$noneToPlace(double x, double z, CallbackInfo ci) {
		if (!astronautics$isSpace()) return;
		if (astronautics$none == null) astronautics$none = new SectionRenderDispatcher.RenderSection[sectionGridSizeX * sectionGridSizeY * sectionGridSizeZ];
		sections = astronautics$none;
		ci.cancel();
	}

	@Inject(method = "getRenderSectionAt", at = @At("HEAD"), cancellable = true)
	private void astronautics$noneAt(BlockPos pos, CallbackInfoReturnable<SectionRenderDispatcher.RenderSection> cir) {
		if (astronautics$isSpace()) cir.setReturnValue(null);
	}

	@Inject(method = "rawFetch", at = @At("HEAD"), cancellable = true)
	private void astronautics$noneToFetch(int cx, int cy, int cz, long mark, CallbackInfoReturnable<SectionRenderDispatcher.RenderSection> cir) {
		if (astronautics$isSpace()) cir.setReturnValue(null);
	}

	// (Past Aeronautics' routing of a ship's section to it: anything else marked in space has nothing to redraw.)
	@Inject(method = "setDirty", at = @At(value = "INVOKE",
		target = "Lqouteall/imm_ptl/core/render/ImmPtlViewArea;provideBuiltChunkByChunkPos(III)Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;"),
		cancellable = true)
	private void astronautics$noneToMark(int cx, int cy, int cz, boolean important, CallbackInfo ci) {
		if (astronautics$isSpace()) ci.cancel();
	}
}
