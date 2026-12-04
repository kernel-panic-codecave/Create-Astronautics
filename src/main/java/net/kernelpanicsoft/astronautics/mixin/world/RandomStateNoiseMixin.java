package net.kernelpanicsoft.astronautics.mixin.world;

import net.kernelpanicsoft.astronautics.world.PlanetSurfaces;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A planet's noises, known as its own as they're made (the surface's are sampled seamlessly: PlanetSurfaces.surfaceNoise). */
@Mixin(RandomState.class)
public class RandomStateNoiseMixin {
	@Inject(method = "getOrCreateNoise", at = @At("RETURN"))
	private void create_astronautics$planetNoise(ResourceKey<NormalNoise.NoiseParameters> key, CallbackInfoReturnable<NormalNoise> cir) {
		PlanetSurfaces.noiseMade((RandomState) (Object) this, cir.getReturnValue());
	}
}
