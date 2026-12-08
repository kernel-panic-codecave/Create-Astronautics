package net.kernelpanicsoft.astronautics.mixin.compat.ip_aeronautics;

import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.q_misc_util.dimension.DimIntIdMap;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Immersive Portals' dimension id table drops the levels gone by removing them from its map while it walks the map's
 * keys, which a fastutil open hash map doesn't allow (removing moves later entries back over the walk): depending on
 * where they sit, the walk breaks and the server stops, as a dynamic dimension (a planet, a throat) is removed. Here the
 * ones gone are found first, then removed.
 */
@Mixin(value = DimIntIdMap.class, remap = false)
public abstract class DimIntIdMapMixin {
	@Shadow @Final Object2IntOpenHashMap<ResourceKey<Level>> toIntegerId;

	@Shadow public abstract boolean remove(ResourceKey<Level> key);

	@Inject(method = "removeUnused", at = @At("HEAD"), cancellable = true)
	private void create_astronautics$removeUnusedSafely(Set<ResourceKey<Level>> used, CallbackInfoReturnable<Boolean> cir) {
		List<ResourceKey<Level>> gone = new ArrayList<>();
		for (ResourceKey<Level> key : toIntegerId.keySet()) if (!used.contains(key)) gone.add(key);
		boolean changed = false;
		for (ResourceKey<Level> key : gone) changed |= remove(key);
		cir.setReturnValue(changed);
	}
}
