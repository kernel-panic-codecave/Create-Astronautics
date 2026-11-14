package net.kernelpanicsoft.relativity.data

import net.createmod.ponder.foundation.PonderIndex
import net.kernelpanicsoft.archie.data.ADataGenerator
import net.kernelpanicsoft.archie.data.ADatagenEventObject
import net.kernelpanicsoft.relativity.CreateRelativity
import net.kernelpanicsoft.relativity.data.RelativityLang.english

/**
 * Datagen (`./gradlew runDatagen`, Archie's): the language file, src/main/generated/assets/create_relativity/lang/en_us.json,
 * every entry from code: the mod's own text (RelativityLang) and the Ponder scenes' (their titles and lines, as the
 * scenes register them: RelativityPonderPlugin).
 */
internal object RelativityDatagen : ADatagenEventObject(CreateRelativity.MOD) {
	override fun ADataGenerator.handler() {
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
