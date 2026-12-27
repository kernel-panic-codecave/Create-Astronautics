package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.astronautics.CreateAstronautics
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicBoolean

/**
 * What the client GameTests leave behind, put back. They run in the game directory the user plays in (run/), so:
 * - options.txt: Archie's harness sets its deterministic options and saves them; the user's are copied aside before
 *   any test runs and copied back when the test client exits (or, if it was killed, at the next test run's start);
 * - test worlds: named [WORLD_NAME] ([withTestWorld] deletes each after its test); any a killed run left are deleted
 *   at the next start.
 */
object ClientTestCleanup {
	/** The test worlds' name (their folders: "Astronautics Test", "Astronautics Test (1)"...). */
	const val WORLD_NAME = "Astronautics Test"

	private val OPTIONS = Path.of("options.txt")
	private val OPTIONS_BACKUP = Path.of("options.txt.before-gametests")
	/** Marks that there was no options.txt before the tests (so the tests' is removed afterwards). */
	private val OPTIONS_ABSENT = Path.of("options.txt.before-gametests.absent")
	private val SAVES = Path.of("saves")

	private val protecting = AtomicBoolean()

	/**
	 * Before the client tests (once a game, however often it's called): the user's options kept aside and put back at
	 * exit by one shutdown hook; a killed run's kept-aside options put back first; killed runs' test worlds removed.
	 */
	fun protect() {
		if (!protecting.compareAndSet(false, true)) return
		if (Files.exists(OPTIONS_BACKUP) || Files.exists(OPTIONS_ABSENT)) {
			// (Left by a run killed before it could put them back: they're still the user's, so keep them aside as they are.)
			CreateAstronautics.LOGGER.info("Client tests: a killed run's options were left aside; putting them back at exit")
		} else if (Files.exists(OPTIONS)) {
			Files.copy(OPTIONS, OPTIONS_BACKUP)
		} else {
			Files.createFile(OPTIONS_ABSENT)
		}
		Runtime.getRuntime().addShutdownHook(Thread({ restoreOptions() }, "Relativity client tests: restore options"))
		removeLeftoverWorlds()
	}

	/** The user's options back: written beside, then moved over in one step (never a moment without them). */
	private fun restoreOptions() {
		if (Files.exists(OPTIONS_BACKUP)) {
			val temporary = Path.of("options.txt.restoring")
			Files.copy(OPTIONS_BACKUP, temporary, StandardCopyOption.REPLACE_EXISTING)
			Files.move(temporary, OPTIONS, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
			Files.delete(OPTIONS_BACKUP)
		} else if (Files.exists(OPTIONS_ABSENT)) {
			Files.deleteIfExists(OPTIONS)
			Files.delete(OPTIONS_ABSENT)
		}
	}

	private fun removeLeftoverWorlds() {
		if (!Files.isDirectory(SAVES)) return
		val pattern = Regex("^${Regex.escape(WORLD_NAME)}( \\(\\d+\\))?$")
		Files.list(SAVES).use { saves ->
			for (save in saves.filter { Files.isDirectory(it) && pattern.matches(it.fileName.toString()) }) {
				save.toFile().deleteRecursively()
				CreateAstronautics.LOGGER.info("Client tests: removed a test world a killed run left, {}", save.fileName)
			}
		}
	}
}
