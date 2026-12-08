package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.kernelpanicsoft.astronautics.world.DynamicDimensions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.border.WorldBorder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A player in a level with a border of its own (a planet's: DynamicDimensions.ownBorder) is sent that border, not the
 * overworld's, which vanilla sends whatever level it is (every other level's following the overworld's).
 */
@Mixin(PlayerList.class)
public class PlayerLevelBorderMixin {
	@ModifyExpressionValue(method = "sendLevelInfo", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/server/level/ServerLevel;getWorldBorder()Lnet/minecraft/world/level/border/WorldBorder;"))
	private WorldBorder create_astronautics$levelsOwnBorder(WorldBorder overworlds, @Local(argsOnly = true) ServerLevel level) {
		return DynamicDimensions.INSTANCE.getOwnBorder().contains(level.dimension()) ? level.getWorldBorder() : overworlds;
	}
}
