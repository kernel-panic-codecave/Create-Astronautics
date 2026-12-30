package net.kernelpanicsoft.astronautics.mixin.compat.aeronautics;

import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;
import java.util.Map;

/** Aeronautics' levitite crystallizing in each level, which keeps every level it's ever been asked of ({@code LeftWorlds} lets go of them). */
@Mixin(targets = "dev.eriksonn.aeronautics.api.levitite_blend_crystallization.LevititeCrystallizerManager", remap = false)
public interface LevititeTickersAccessor {
	@Accessor("tickers")
	static Map<LevelAccessor, List<?>> astronautics$tickers() { throw new AssertionError(); }
}
