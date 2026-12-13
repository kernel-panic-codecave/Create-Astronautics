package net.kernelpanicsoft.astronautics.sable

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.neoforged.fml.ModList
import net.neoforged.fml.loading.FMLPaths
import java.nio.file.Files
import java.nio.file.Path

/**
 * Which physics library Immersive Portals loads (PhysicsLibraryMixin, from its IPPhysicsBackend.extract): its own build
 * of Sable's natives at f32, or ours of the same source at f64 (tools/ipa-rapier-f64), bundled in natives/ipa_rapier_f64/
 * for the version its BUILT-FOR names, so ships move past ±500 000 blocks. Ours unless Immersive Portals running is
 * another version (its JNI functions may differ), or `-Dastronautics.physicsLibrary` says otherwise: `stock`, its own;
 * a file, that file. (Read here, in our own class: a mixin's class names its target's, and so its target's jar.)
 */
object PhysicsLibrary {
	/** The system property naming the library of ours loaded, once one is (for whoever needs to know: the tests). */
	const val LOADED = "astronautics.physicsLibrary.loaded"

	private const val ASKED = "astronautics.physicsLibrary"
	private const val BUNDLED = "/natives/ipa_rapier_f64/"

	/** The library to load in place of Immersive Portals' [nativeName] (copied out of our jar), or null for its own. */
	@JvmStatic
	fun instead(nativeName: String): Path? {
		val asked = System.getProperty(ASKED)
		if (asked == "stock") {
			CreateAstronautics.LOGGER.info("Physics library: Immersive Portals' own (f32), as -D{}=stock asks", ASKED)
			return null
		}
		val file = if (!asked.isNullOrBlank()) named(asked, nativeName) else bundled(nativeName)
		if (file != null) System.setProperty(LOADED, file.toString())
		return file
	}

	private fun named(asked: String, nativeName: String): Path {
		val file = Path.of(asked).toAbsolutePath().normalize()
		check(Files.isRegularFile(file)) { "-D$ASKED: no library at $file" }
		CreateAstronautics.LOGGER.info("Physics library: {} in place of Immersive Portals' {}", file, nativeName)
		return file
	}

	private fun bundled(nativeName: String): Path? {
		val builtFor = resource("BUILT-FOR")?.toString(Charsets.UTF_8)?.trim()?.split(Regex("\\s+"))?.first()
			?: return null.also { CreateAstronautics.LOGGER.warn("Physics library: none of ours bundled: Immersive Portals' own (f32)") }
		val running = listOf("ip_aeronautics", "immersive_portals_revamped").firstNotNullOfOrNull { id ->
			ModList.get().getModContainerById(id).map { it.modInfo.version.toString() }.orElse(null)
		} ?: "?"
		if (builtFor != running) {
			CreateAstronautics.LOGGER.warn("Physics library: ours is built for Immersive Portals {}, {} is running: its own (f32; ships freeze past about ±500 000 blocks)", builtFor, running)
			return null
		}
		val bytes = resource(nativeName)
			?: return null.also { CreateAstronautics.LOGGER.warn("Physics library: none of ours for {}: Immersive Portals' own (f32)", nativeName) }
		val dir = FMLPaths.GAMEDIR.get().resolve(".astronautics").resolve("natives").normalize()
		Files.createDirectories(dir)
		val file = dir.resolve("f64-$nativeName")
		// (A library another game has loaded can't be replaced on Windows: kept when it's the same.)
		if (!Files.exists(file) || !Files.readAllBytes(file).contentEquals(bytes)) Files.write(file, bytes)
		CreateAstronautics.LOGGER.info("Physics library: ours at f64 ({}), for Immersive Portals {}", file, builtFor)
		return file
	}

	private fun resource(name: String): ByteArray? = PhysicsLibrary::class.java.getResourceAsStream(BUNDLED + name)?.use { it.readAllBytes() }
}
