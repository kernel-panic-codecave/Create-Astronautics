package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.kernelpanicsoft.astronautics.space.LocalTime;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;

/** What spawns in a chunk goes by the night there (LocalTime). */
@Mixin(NaturalSpawner.class)
public abstract class NaturalSpawnerMixin {
	@WrapMethod(method = "spawnForChunk")
	private static void astronautics$spawnPlace(ServerLevel level, LevelChunk chunk, NaturalSpawner.SpawnState state, boolean friendlies, boolean monsters,
		boolean persistent, Operation<Void> original) {
		LocalTime.Place before = LocalTime.enter(level, chunk.getPos().getMiddleBlockX(), 0.0, chunk.getPos().getMiddleBlockZ());
		try {
			original.call(level, chunk, state, friendlies, monsters, persistent);
		} finally {
			LocalTime.leave(before);
		}
	}
}
