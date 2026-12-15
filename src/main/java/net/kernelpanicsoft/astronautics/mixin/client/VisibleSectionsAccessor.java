package net.kernelpanicsoft.astronautics.mixin.client;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LevelRenderer.class)
public interface VisibleSectionsAccessor {
	/** The sections the game's drawing this frame: where the voxel LOD leaves the chunks to it (VoxelLod's chunk mask). */
	@Accessor("visibleSections")
	ObjectArrayList<SectionRenderDispatcher.RenderSection> astronautics$visibleSections();
}
