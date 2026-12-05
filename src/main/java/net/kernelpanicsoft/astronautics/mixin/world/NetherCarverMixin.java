package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.carver.CarverConfiguration;
import net.minecraft.world.level.levelgen.carver.WorldCarver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Carvers can't eat my lava sea: replacing {@code minecraft:lava} would punch air pockets and leave floating source
 * blocks in Vulkan's surface lava. The lava sea stays intact; only solids are carved.
 */
@Mixin(WorldCarver.class)
public class NetherCarverMixin {
	@ModifyReturnValue(method = "canReplaceBlock", at = @At("RETURN"))
	private boolean create_astronautics$keepLava(boolean original, CarverConfiguration config, BlockState state) {
		return original && !state.is(Blocks.LAVA);
	}
}
