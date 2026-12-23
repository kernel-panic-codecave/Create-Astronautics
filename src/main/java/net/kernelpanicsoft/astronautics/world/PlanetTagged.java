package net.kernelpanicsoft.astronautics.world;

import org.jetbrains.annotations.Nullable;

/** Something of worldgen's that knows the planet it's for (PlanetNoise: a noise, a climate sampler, what's interpolated); null off one. */
public interface PlanetTagged {
	@Nullable
	Object astronautics$planet();

	void astronautics$setPlanet(@Nullable Object planet);

	/** Another of a noise, sharing all it's made of, to be tagged otherwise. */
	default Object astronautics$another() {
		throw new UnsupportedOperationException();
	}
}
