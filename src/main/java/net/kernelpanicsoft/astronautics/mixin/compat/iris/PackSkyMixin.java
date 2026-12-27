package net.kernelpanicsoft.astronautics.mixin.compat.iris;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import net.irisshaders.iris.api.v0.IrisApi;
import net.kernelpanicsoft.astronautics.client.pack.PackSun;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The game's own Sun and Moon, drawn for a shader pack, where the star is ({@link PackSun}). */
@Mixin(LevelRenderer.class)
public abstract class PackSkyMixin {
	/** (Its last turn, by the time of day: all of them together in its place, Iris's tilt too.) */
	@WrapOperation(method = "renderSky", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;mulPose(Lorg/joml/Quaternionf;)V", ordinal = 4))
	private void astronautics$toTheStar(PoseStack poses, Quaternionf turn, Operation<Void> original, @Local(argsOnly = true, ordinal = 0) Matrix4f view) {
		original.call(poses, turn);
		Vector3f way = IrisApi.getInstance().isShaderPackInUse() ? PackSun.way() : null;
		if (way != null) poses.last().pose().set(view).mul(new Matrix4f(PackSun.turned(way, 1)));
	}
}
