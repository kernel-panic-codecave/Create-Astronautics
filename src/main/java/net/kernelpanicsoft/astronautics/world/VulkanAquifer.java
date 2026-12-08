package net.kernelpanicsoft.astronautics.world;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.DensityFunction;
import org.jetbrains.annotations.Nullable;

/**
 * Vulkan's aquifer: below the crust, the vanilla Nether's ([lower]: none, its lava sea by level); above it, the
 * overworld's ([upper]: barriers, dry caves under land below the sea's level, pockets at their own levels), run as if
 * its sea were water and its water then made lava. (Vanilla's aquifer gives lava back at once wherever the global level
 * says lava, without its barriers or pockets: a lava sea run as lava would flood every cave beneath it.)
 */
public final class VulkanAquifer implements Aquifer {
	private final Aquifer lower;
	private final Aquifer upper;
	@Nullable private Aquifer last;

	public VulkanAquifer(Aquifer lower, Aquifer upper) {
		this.lower = lower;
		this.upper = upper;
	}

	/** The overworld-like aquifer's global level: the lava sea, as water (made lava again by [computeSubstance]). */
	public static final FluidPicker UPPER_FLUIDS = (x, y, z) -> new FluidStatus(Vulkan.SEA_LEVEL, Blocks.WATER.defaultBlockState());

	@Override
	public @Nullable BlockState computeSubstance(DensityFunction.FunctionContext context, double substance) {
		if (context.blockY() < Vulkan.CRUST_TOP) {
			last = lower;
			return lower.computeSubstance(context, substance);
		}
		last = upper;
		BlockState state = upper.computeSubstance(context, substance);
		return state != null && state.is(Blocks.WATER) ? Blocks.LAVA.defaultBlockState() : state;
	}

	@Override
	public boolean shouldScheduleFluidUpdate() {
		return last != null && last.shouldScheduleFluidUpdate();
	}
}
