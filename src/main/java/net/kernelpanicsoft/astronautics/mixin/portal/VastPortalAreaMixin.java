package net.kernelpanicsoft.astronautics.mixin.portal;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import qouteall.imm_ptl.core.portal.animation.UnilateralPortalState;
import qouteall.imm_ptl.core.portal.shape.RectangularPortalShape;

/**
 * A portal's area (the stencil its view's drawn in, and what's asked whether it shows) is drawn at most 23 333 blocks
 * across and high, round the portal's middle. A planet's edge is millions long, and reaches from the ground to where
 * space begins: its middle's far overhead and far along from nearly anywhere at it, so none of it was drawn there. Of a
 * portal larger than that, the part drawn is the one nearest the camera, slid along its plane, within its bounds.
 */
@Mixin(value = RectangularPortalShape.class, remap = false)
public class VastPortalAreaMixin {
	/** The most of a portal Immersive Portals draws, either way (its own number, in renderViewAreaMesh). */
	@Unique
	private static final double astronautics$MOST = 23333.0;

	/** [middle]: the drawn part's middle, from the camera (as passed, the portal's own). */
	@ModifyVariable(method = "renderViewAreaMesh", at = @At("HEAD"), argsOnly = true, ordinal = 0)
	private Vec3 astronautics$nearCamera(Vec3 middle, @Local(argsOnly = true) UnilateralPortalState state) {
		return astronautics$slid(astronautics$slid(middle, middle, state.getAxisW(), state.width()), middle, state.getAxisH(), state.height());
	}

	/** [at] moved along [axis] toward the camera's place on the plane, as far as the portal's [size] that way leaves spare. */
	@Unique
	private static Vec3 astronautics$slid(Vec3 at, Vec3 middle, Vec3 axis, double size) {
		double spare = (size - astronautics$MOST) / 2.0;
		return spare <= 0.0 ? at : at.add(axis.scale(Mth.clamp(-middle.dot(axis), -spare, spare)));
	}
}
