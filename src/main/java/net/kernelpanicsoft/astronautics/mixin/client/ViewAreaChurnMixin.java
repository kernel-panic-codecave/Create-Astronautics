package net.kernelpanicsoft.astronautics.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.multiplayer.ClientLevel;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.ducks.IEWorldRenderer;
import qouteall.imm_ptl.core.render.ImmPtlViewArea;
import qouteall.q_misc_util.my_util.MyTaskList;

/**
 * Immersive Portals' view area (a level's chunk sections, ImmPtlViewArea) keeps a preset (a whole view distance's grid
 * of sections, each with its GL buffers) for each chunk its camera has been in, dropped 20 s after it was last used
 * (looked at every ~10 s), and frees what no preset covers 5 s later, 100 sections a frame; and each chunk that arrives
 * gets its column. A camera that crosses chunks every frame (a fast ship, a warp) makes a new grid every frame, and the
 * server sends chunks as fast, quicker than that frees them: millions of GL buffers, past what Mesa's buffer ids keep
 * straight (Mesa 26's ids split past 0x400000, some 4 million; a crash as the window closes). With more than
 * {@link #MOST_PRESETS} presets, or more than {@link #MOST_SECTIONS} sections in every level's view areas together
 * (about ten buffers a section: a million, well short of it, names being handed out with gaps), a level's view area is
 * purged at once (as its camera moves, and each tick): presets unused for {@link #RECENT_SECONDS} s dropped (never the
 * camera's own), and what no preset left covers freed then and there. At ordinary speeds in ordinary dimensions there
 * are never that many, and nothing changes.
 */
@Mixin(value = ImmPtlViewArea.class, remap = false)
public abstract class ViewAreaChurnMixin {
	@Unique
	private static final int MOST_PRESETS = 8;

	@Unique
	private static final int MOST_SECTIONS = 100_000;

	@Unique
	private static final double RECENT_SECONDS = 0.25;

	@Shadow
	@Final
	private Long2ObjectOpenHashMap<?> presets;

	@Shadow
	private void purge() {}

	/** (Set while a purge for too many presets runs.) */
	@Unique
	private boolean create_astronautics$pressed;


	@Inject(method = "repositionCamera", at = @At("TAIL"))
	private void create_astronautics$purgeWhenCrowded(double x, double z, CallbackInfo ci) {
		create_astronautics$purgeIfCrowded();
	}

	/**
	 * (And each tick, before Immersive Portals' own look: a chunk arriving makes its column whatever the camera does, and
	 * in fast flight the server sends many.)
	 */
	@Inject(method = "tick", at = @At("HEAD"))
	private void create_astronautics$purgeWhenCrowdedEachTick(CallbackInfo ci) {
		create_astronautics$purgeIfCrowded();
	}

	@Unique
	private void create_astronautics$purgeIfCrowded() {
		if (create_astronautics$pressed) return;
		if (presets.size() <= MOST_PRESETS && create_astronautics$allSections() <= MOST_SECTIONS) return;
		create_astronautics$pressed = true;
		try {
			purge();
		} finally {
			create_astronautics$pressed = false;
		}
	}

	/** Sections in every client level's view area (Immersive Portals' own: one a level). */
	@Unique
	private static int create_astronautics$allSections() {
		int all = 0;
		for (ClientLevel level : ClientWorldLoader.getClientWorlds()) {
			if (((IEWorldRenderer) ClientWorldLoader.getWorldRenderer(level.dimension())).ip_getBuiltChunkStorage() instanceof ImmPtlViewArea area) {
				all += area.getManagedSectionNum();
			}
		}
		return all;
	}

	/** A preset's time unused before it's dropped (s): 20, or 3 short of memory; when crowded, RECENT_SECONDS. */
	@ModifyConstant(method = "purge", constant = {@Constant(doubleValue = 20.0), @Constant(doubleValue = 3.0)})
	private double create_astronautics$presetAge(double seconds) {
		return create_astronautics$pressed ? RECENT_SECONDS : seconds;
	}

	/** A column's time uncovered before it's freed (s): 5; when crowded, none. */
	@ModifyConstant(method = "purge", constant = @Constant(doubleValue = 5.0))
	private double create_astronautics$columnAge(double seconds) {
		return create_astronautics$pressed ? 0.0 : seconds;
	}

	/** Freed a hundred sections a frame; when crowded, all now. */
	@WrapOperation(method = "purge", at = @At(value = "INVOKE",
		target = "Lqouteall/q_misc_util/my_util/MyTaskList;addTask(Lqouteall/q_misc_util/my_util/MyTaskList$MyTask;)V"))
	private void create_astronautics$freeNow(MyTaskList list, MyTaskList.MyTask task, Operation<Void> original) {
		if (!create_astronautics$pressed) {
			original.call(list, task);
			return;
		}
		while (!task.runAndGetIsFinished()) {
			// (A hundred sections a call.)
		}
	}
}
