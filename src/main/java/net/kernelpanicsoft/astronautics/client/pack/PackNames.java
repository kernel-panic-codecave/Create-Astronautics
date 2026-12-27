package net.kernelpanicsoft.astronautics.client.pack;

import net.irisshaders.iris.gl.state.ValueUpdateNotifier;
import net.irisshaders.iris.gl.uniform.DynamicLocationalUniformHolder;
import net.irisshaders.iris.gl.uniform.LocationalUniformHolder;
import net.irisshaders.iris.gl.uniform.Uniform;
import net.irisshaders.iris.gl.uniform.UniformHolder;
import net.irisshaders.iris.gl.uniform.UniformType;
import net.irisshaders.iris.gl.uniform.UniformUpdateFrequency;

import java.util.HashMap;
import java.util.Map;
import java.util.OptionalInt;

/** Told every uniform Iris has, as a program is: only their names and kinds kept, to declare them by ({@link PackFar}). */
public final class PackNames implements DynamicLocationalUniformHolder {
	public final Map<String, UniformType> kinds = new HashMap<>();

	@Override
	public OptionalInt location(String name, UniformType type) {
		kinds.put(name, type);
		return OptionalInt.empty();
	}

	@Override
	public UniformHolder externallyManagedUniform(String name, UniformType type) {
		kinds.put(name, type);
		return this;
	}

	@Override
	public LocationalUniformHolder addUniform(UniformUpdateFrequency frequency, Uniform uniform) {
		return this;
	}

	@Override
	public DynamicLocationalUniformHolder addDynamicUniform(Uniform uniform, ValueUpdateNotifier notifier) {
		return this;
	}
}
