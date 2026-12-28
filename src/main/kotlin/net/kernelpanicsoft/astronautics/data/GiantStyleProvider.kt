package net.kernelpanicsoft.astronautics.data

import com.mojang.serialization.JsonOps
import dev.architectury.platform.Mod
import net.kernelpanicsoft.archie.data.IADataProvider
import net.kernelpanicsoft.astronautics.physics.galaxy.GiantStyle
import net.kernelpanicsoft.astronautics.world.GiantStyleFiles
import net.minecraft.data.CachedOutput
import net.minecraft.data.DataProvider
import net.minecraft.data.PackOutput
import java.util.concurrent.CompletableFuture

/** Datagen for the game's own giants' styles ([GiantStyle.ALL]), a file each (`data/astronautics/astronautics/giant_style/`), as [GiantStyleFiles] reads them. */
class GiantStyleProvider(override val output: PackOutput, override val mod: Mod, override val exitOnError: Boolean) : IADataProvider {
	override fun run(cache: CachedOutput): CompletableFuture<*> {
		val folder = output.getOutputFolder(PackOutput.Target.DATA_PACK).resolve(mod.modId)
			.resolve(GiantStyleFiles.KEY.location().namespace).resolve(GiantStyleFiles.KEY.location().path)
		return CompletableFuture.allOf(*GiantStyle.ALL.map { style ->
			DataProvider.saveStable(cache, GiantStyleFiles.CODEC.encodeStart(JsonOps.INSTANCE, style).orThrow, folder.resolve("${style.id.substringAfter(':')}.json"))
		}.toTypedArray())
	}

	override fun getName(): String = format("Giant Styles")
}
