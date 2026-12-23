package net.kernelpanicsoft.astronautics.mixin.world;

import net.kernelpanicsoft.astronautics.world.PlanetTagged;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.kernelpanicsoft.astronautics.world.PlanetNoise;
import net.minecraft.world.level.levelgen.DensityFunction;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** What's interpolated (the terrain), asked for outside a chunk: a planet's blended as a whole across its edges (PlanetNoise.across). */
@Mixin(targets = "net.minecraft.world.level.levelgen.DensityFunctions$Marker")
public abstract class DensityMarkerMixin implements PlanetTagged {
	@Unique
	@Nullable
	private Object astronautics$planet;

	@Override
	@Nullable
	public Object astronautics$planet() {
		return astronautics$planet;
	}

	@Override
	public void astronautics$setPlanet(@Nullable Object planet) {
		astronautics$planet = planet;
	}

	@ModifyReturnValue(method = "compute", at = @At("RETURN"))
	private double astronautics$seamless(double value, DensityFunction.FunctionContext context) {
		return astronautics$planet == null ? value : PlanetNoise.across((DensityFunction) (Object) this, astronautics$planet, value, context);
	}

	@WrapOperation(method = "fillArray", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/levelgen/DensityFunction;fillArray([DLnet/minecraft/world/level/levelgen/DensityFunction$ContextProvider;)V"))
	private void astronautics$seamlessEach(DensityFunction wrapped, double[] array, DensityFunction.ContextProvider provider, Operation<Void> original) {
		if (astronautics$planet == null) original.call(wrapped, array, provider);
		else provider.fillAllDirectly(array, (DensityFunction) (Object) this);
	}
}
