package net.kernelpanicsoft.relativity.data

import net.createmod.ponder.foundation.PonderIndex
import net.kernelpanicsoft.archie.data.ADataGenerator
import net.kernelpanicsoft.archie.data.ADatagenEventObject
import net.kernelpanicsoft.relativity.CreateRelativity
import net.kernelpanicsoft.relativity.data.RelativityLang.english
import net.kernelpanicsoft.relativity.world.RelativityDimensions
import net.minecraft.core.RegistrySetBuilder
import net.minecraft.core.registries.Registries
import net.neoforged.neoforge.common.data.DatapackBuiltinEntriesProvider

/**
 * Datagen (`./gradlew runDatagen`, Archie's), into src/main/generated: the language file, every entry from code (the
 * mod's own text, RelativityLang, and the Ponder scenes', as the scenes register them: RelativityPonderPlugin); the item
 * models; the datapack registries' entries (dimension types: RelativityDimensions).
 */
internal object RelativityDatagen : ADatagenEventObject(CreateRelativity.MOD) {
	override fun ADataGenerator.handler() {
		common {
			addProvider(isServer) { output, registries ->
				DatapackBuiltinEntriesProvider(
					output, registries,
					RegistrySetBuilder()
						.add(Registries.DIMENSION_TYPE, RelativityDimensions::bootstrap),
					setOf(CreateRelativity.MOD_ID),
				)
			}
		}
		client {
			itemModels {
				// (The Ponder index's black hole: a flat item.)
				withExistingParent("black_hole", "item/generated").texture("layer0", modLoc("item/black_hole"))
			}
			languages {
				english()
				// (The Ponder text: every scene compiled once, its lines registered under their keys. The plugin's added on
				// the client (RelativityClient), which datagen runs as.)
				PonderIndex.getLangAccess().provideLang(CreateRelativity.MOD_ID) { key, value -> add(key, value) }
			}
		}
	}
}
