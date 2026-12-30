package net.kernelpanicsoft.astronautics.world;

import net.kernelpanicsoft.astronautics.physics.land.Land;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.DensityFunction;
import org.jetbrains.annotations.Nullable;

/**
 * The Realistic land's rivers ([PlanetLand]): their water ([fluid]), each at its own height, from its bed up, and its volcanoes' lava; and round
 * it a shell of rock no cave or ravine opens (they ask here too), so none drains. The rest is [inner]'s.
 */
public final class RiverAquifer implements Aquifer {
	/** How thick the rock under a river's bed is (blocks). */
	private static final int SHELL = 6;

	private final Aquifer inner;
	private final PlanetLand land;
	private final BlockState fluid;
	private final int sea;
	private boolean ours;

	public RiverAquifer(Aquifer inner, PlanetLand land, BlockState fluid, int sea) {
		this.inner = inner;
		this.land = land;
		this.fluid = fluid;
		this.sea = sea;
	}

	@Override
	public @Nullable BlockState computeSubstance(DensityFunction.FunctionContext context, double substance) {
		ours = true;
		if (substance > 0.0) return null;
		PlanetLand.Column column = land.column(context.blockX(), context.blockZ());
		int y = context.blockY();
		Land.Fire fire = column.getFire();
		boolean lava = fire != null && fire.getLava() != Land.NONE;
		// (Out of the ground: the river, the sea, or air. The game's own, not told how deep a valley is, might put a cave's pool there.)
		if (y >= column.getHeight()) return lava && y < fire.getLava() ? Blocks.LAVA.defaultBlockState() : y < column.getWater() || y < sea ? fluid : Blocks.AIR.defaultBlockState();
		// (The sea under ice afloat.)
		Land.Sheet ice = column.getIce();
		if (ice != null && y >= ice.getGround()) return y < ice.getFrom() && y < sea ? fluid : null;
		// (A cavern's own water, level all through it; and none of it out through what's under its lakes, nor any in from what else is hollow by it.)
		Land.Cave cave = land.cave(context.blockX(), context.blockZ());
		boolean by = false;
		if (cave != null) {
			if (y >= cave.getFloor() && y < cave.getRoof()) return y < cave.getLevel() ? fluid : Blocks.AIR.defaultBlockState();
			by = y >= cave.getFloor() - SHELL && y < cave.getRoof() + SHELL;
			// (Nor out of the cave a stream runs in, by any side of it.)
			if (by && (cave.getStream() || y < cave.getFloor() && cave.getFloor() < cave.getLevel())) return null;
		}
		if (lava || column.getWater() != Land.NONE) {
			if (y >= column.getHeight() - SHELL) return null;
		} else if (column.getBank() != Land.NONE && y <= column.getBank() && y >= column.getBank() - 2 * SHELL) return null;
		ours = false;
		BlockState other = inner.computeSubstance(context, substance);
		if (by && other != null && !other.getFluidState().isEmpty()) { ours = true; return null; }
		return other;
	}

	@Override
	public boolean shouldScheduleFluidUpdate() {
		return !ours && inner.shouldScheduleFluidUpdate();
	}
}
