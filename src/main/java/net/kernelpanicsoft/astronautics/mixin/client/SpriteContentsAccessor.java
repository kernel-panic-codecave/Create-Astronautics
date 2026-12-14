package net.kernelpanicsoft.astronautics.mixin.client;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.SpriteContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(SpriteContents.class)
public interface SpriteContentsAccessor {
	/** A sprite's own pixels (its first frame at the top), for the voxel LOD's baking of block faces (LodModels). */
	@Accessor("originalImage")
	NativeImage astronautics$image();
}
