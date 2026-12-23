package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.kernelpanicsoft.astronautics.space.LocalTime;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.commands.TimeCommand;
import org.spongepowered.asm.mixin.Mixin;

/** /time on a planet turns it on to that hour where it's asked (LocalTime.set); other levels' day as the game sets it, too. */
@Mixin(TimeCommand.class)
public abstract class TimeCommandMixin {
	@WrapMethod(method = "setTime")
	private static int astronautics$turnTo(CommandSourceStack source, int time, Operation<Integer> original) {
		LocalTime.set(source.getLevel(), source.getPosition().x, source.getPosition().z, time);
		return original.call(source, time);
	}

	@WrapMethod(method = "addTime")
	private static int astronautics$turnOn(CommandSourceStack source, int time, Operation<Integer> original) {
		LocalTime.Time now = LocalTime.INSTANCE.at(source.getLevel(), source.getPosition().x, source.getPosition().z, 0f);
		if (now != null) LocalTime.set(source.getLevel(), source.getPosition().x, source.getPosition().z, now.getTicks() + time);
		return original.call(source, time);
	}
}
