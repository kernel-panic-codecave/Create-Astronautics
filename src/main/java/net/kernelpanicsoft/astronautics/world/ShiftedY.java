package net.kernelpanicsoft.astronautics.world;

import com.mojang.serialization.MapCodec;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.blending.Blender;

/**
 * A density function wrapping another, evaluated with its block Y shifted by {@link #shift}: everything inside reads
 * {@code blockY + shift}, so overworld terrain functions ({@code minecraft:overworld/*}, {@code slide},
 * {@code minecraft:overworld/depth}) can be recentered above the Nether's crust without touching their internals.
 */
public record ShiftedY(DensityFunction inner, int shift) implements DensityFunction {
	@Override
	public double compute(FunctionContext context) {
		return inner.compute(new ShiftedContext(context, shift));
	}

	@Override
	public void fillArray(double[] array, ContextProvider contextProvider) {
		contextProvider.fillAllDirectly(array, this);
	}

	@Override
	public DensityFunction mapAll(Visitor visitor) {
		return visitor.apply(new ShiftedY(inner.mapAll(visitor), shift));
	}

	@Override
	public double minValue() { return inner.minValue(); }

	@Override
	public double maxValue() { return inner.maxValue(); }

	@Override
	public KeyDispatchDataCodec<? extends DensityFunction> codec() { return KeyDispatchDataCodec.of(MapCodec.unit(this)); }

	private record ShiftedContext(FunctionContext context, int shift) implements FunctionContext {
		@Override public int blockX() { return context.blockX(); }
		@Override public int blockY() { return context.blockY() + shift; }
		@Override public int blockZ() { return context.blockZ(); }
		@Override public Blender getBlender() { return context.getBlender(); }
	}
}
