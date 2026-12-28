package net.kernelpanicsoft.astronautics.data

import com.mojang.serialization.JsonOps
import dev.architectury.platform.Mod
import net.kernelpanicsoft.archie.data.IADataProvider
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass
import net.kernelpanicsoft.astronautics.world.PlanetClassFiles
import net.minecraft.data.CachedOutput
import net.minecraft.data.DataProvider
import net.minecraft.data.PackOutput
import java.util.concurrent.CompletableFuture

/** Datagen for the game's own planet classes ([PlanetClass.ALL]), a file each (`data/astronautics/astronautics/planet_class/`), as [PlanetClassFiles] reads them. */
class PlanetClassProvider(override val output: PackOutput, override val mod: Mod, override val exitOnError: Boolean) : IADataProvider {
	override fun run(cache: CachedOutput): CompletableFuture<*> {
		val folder = output.getOutputFolder(PackOutput.Target.DATA_PACK).resolve(mod.modId)
			.resolve(PlanetClassFiles.KEY.location().namespace).resolve(PlanetClassFiles.KEY.location().path)
		return CompletableFuture.allOf(*PlanetClass.ALL.map { planetClass ->
			DataProvider.saveStable(cache, PlanetClassFiles.CODEC.encodeStart(JsonOps.INSTANCE, planetClass).orThrow, folder.resolve("${planetClass.id.substringAfter(':')}.json"))
		}.toTypedArray())
	}

	override fun getName(): String = format("Planet Classes")
}
