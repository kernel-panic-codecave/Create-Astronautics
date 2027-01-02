package net.kernelpanicsoft.astronautics.mixin.gravity;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.kernelpanicsoft.astronautics.content.gravity.ShipGravity;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.sounds.SoundEvent;
import org.spongepowered.asm.mixin.Mixin;

/** (A player with an orientation of its own, as Sable has it, plays no sounds of its own: the client's told them for nobody. In a ship's gravity it's told them as ever.) */
@Mixin(LocalPlayer.class)
public abstract class ShipStepSoundMixin {
	@WrapMethod(method = "playSound")
	private void astronautics$heard(SoundEvent sound, float volume, float pitch, Operation<Void> original) {
		LocalPlayer self = (LocalPlayer) (Object) this;
		if (ShipGravity.holds(self)) self.level().playLocalSound(self.getX(), self.getY(), self.getZ(), sound, self.getSoundSource(), volume, pitch, false);
		else original.call(sound, volume, pitch);
	}
}
