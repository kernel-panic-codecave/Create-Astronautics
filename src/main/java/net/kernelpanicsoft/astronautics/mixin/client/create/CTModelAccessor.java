package net.kernelpanicsoft.astronautics.mixin.client.create;

import com.simibubi.create.foundation.block.connected.CTModel;
import com.simibubi.create.foundation.block.connected.ConnectedTextureBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = CTModel.class, remap = false)
public interface CTModelAccessor {
	/** How a block's textures join, for flight parts styled as it (JoinedStyle). */
	@Accessor("behaviour")
	ConnectedTextureBehaviour astronautics$behaviour();
}
