package net.kernelpanicsoft.astronautics.world;

import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;

/**
 * Raises a density function tree by {@link #shift} blocks: every Y gradient in it (vanilla's only source of height:
 * {@code slide}, {@code minecraft:overworld/depth}, {@code minecraft:y}) moved up, so the tree reads at {@code y} what it
 * read at {@code y - shift}. The tree itself, its caches and interpolation are kept as they were: the noise chunk still
 * evaluates it in its own cells (unlike evaluating it at a substituted position, which skips interpolation and leaves
 * the 2D caches' 4-block quarts as steps).
 */
public record RecenteredY(int shift) implements DensityFunction.Visitor {
	@Override
	public DensityFunction apply(DensityFunction function) {
		if (function instanceof DensityFunctions.YClampedGradient g)
			return DensityFunctions.yClampedGradient(g.fromY() + shift, g.toY() + shift, g.fromValue(), g.toValue());
		return function;
	}
}
