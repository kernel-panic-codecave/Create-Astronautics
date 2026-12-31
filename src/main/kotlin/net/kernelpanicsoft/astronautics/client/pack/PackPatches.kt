package net.kernelpanicsoft.astronautics.client.pack

import com.google.common.collect.ImmutableList
import com.google.gson.Gson
import com.google.gson.JsonParseException
import net.irisshaders.iris.Iris
import net.irisshaders.iris.helpers.StringPair
import net.minecraft.client.Minecraft
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.packs.resources.ResourceManager
import net.minecraft.server.packs.resources.ResourceManagerReloadListener
import net.neoforged.fml.loading.LoadingModList
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent
import org.slf4j.LoggerFactory
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

/**
 * Shader packs patched as Iris loads them (docs/space.md: the patcher), in memory: a pack's own files, and the player's
 * settings for it, are left as they are. Each pack's patch is data (assets/<namespace>/shader_patches), any mod's or resource pack's, told by what's in the pack. An edit
 * has to match just as often as it says, or the whole patch is left out; if the pack won't compile with it, it's loaded without.
 */
object PackPatches {
	/** (Its own: Iris loads its pack before there are mods, too soon for the mod's.) */
	private val LOGGER = LoggerFactory.getLogger("Astronautics shader packs")

	/** (Every part of it has a default, so Gson makes it by its constructor, [times] 1.) One change to [file]: [find] made [put] ([times] over; with [maybe], or not there at all, as only some of the pack's versions have it), or [end] put after all of it. [put] and [end] may be "@name", a file by the patch's, or "@namespace:path", any of the assets. */
	class Edit(val file: String = "", val find: String? = null, val put: String? = null, val times: Int = 1, val end: String? = null, val maybe: Boolean = false)

	/** A pack's patch: it's for one whose [file] has [has] in it; [files] are put beside its own (by their place in it, "@name" as in [Edit]). */
	class Patch(val name: String?, val file: String?, val has: String?, val edits: List<Edit>?, val files: Map<String, String>?)

	/** What a pack was loaded with, to be loaded once more: its [root], the player's [settings], Iris's [defines], and if it's a [zip]. */
	class Again(val root: Path, val settings: Map<String, String>, val defines: ImmutableList<StringPair>, val zip: Boolean)

	/** Where patches are, in any namespace's assets: a folder each, its patch.json and the files that puts in. */
	private const val PLACE = "shader_patches"

	/** One patch's folder, by name, and what reads a file: "name" its own, "namespace:path" any of the assets. */
	internal class Folder(val name: ResourceLocation, private val any: (ResourceLocation) -> String?) {
		fun read(file: String): String? = any(if (':' in file) ResourceLocation.parse(file) else name.withPath { "$PLACE/$it/$file" })
	}

	/** The game's resources, its resource packs' over the mods' own; none till they've first been loaded, which Iris doesn't wait for. */
	private var resources: ResourceManager? = null

	/** Every patch there is, a resource pack's instead of a mod's of the same name. */
	private fun folders(): List<Folder> {
		val from = resources ?: return inMods()
		return from.listResources(PLACE) { it.path.endsWith("/patch.json") }.keys.sorted()
			.map { at -> Folder(at.withPath { it.removePrefix("$PLACE/").removeSuffix("/patch.json") }) { asked -> from.getResource(asked).map { found -> found.openAsReader().use { it.readText() } }.orElse(null) } }
	}

	/** The mods' own, out of their files, before the game has its resources. */
	private fun inMods(): List<Folder> {
		val files = LoadingModList.get().modFiles.map { it.file }
		fun read(asked: ResourceLocation): String? = files.firstNotNullOfOrNull { text(it.findResource("assets", asked.namespace), asked.path) }
		fun inside(place: Path): List<Path> = if (Files.isDirectory(place)) Files.list(place).use { it.toList() } else emptyList()
		return files.flatMap { inside(it.findResource("assets")) }
			.flatMap { own -> inside(own.resolve(PLACE)).filter { Files.isRegularFile(it.resolve("patch.json")) }.map { own.fileName.toString().removeSuffix("/") to it.fileName.toString().removeSuffix("/") } }
			.map { (own, name) -> ResourceLocation.fromNamespaceAndPath(own, name) }.distinct().sorted().map { Folder(it, ::read) }
	}

	/** The game's resources loaded, or loaded again ([RegisterClientReloadListenersEvent]): if they've another patch for the pack in use than it was loaded with, it's loaded once more. */
	fun registerReload(event: RegisterClientReloadListenersEvent) {
		event.registerReloadListener(ResourceManagerReloadListener { manager ->
			resources = manager
			val root = root ?: return@ResourceManagerReloadListener
			if (!on || find(root)?.files.orEmpty() == asked) return@ResourceManagerReloadListener
			refused.remove(root)
			Minecraft.getInstance().tell { Iris.reload() }
		})
	}

	/** Whether packs are patched at all (tests: to see one without). */
	@Volatile
	var on = true

	/** The files changed or added in the pack being loaded, or loaded last, by their places in it ("/lib/common.glsl"); and whose patch that is. */
	private var changed: Map<String, String> = emptyMap()

	@Volatile
	var patched: String? = null
		private set

	/** Packs that wouldn't compile patched, this run of the game. */
	private val refused = HashSet<Path>()
	private var root: Path? = null

	/** What the patch for the pack in use makes of it, whether or not it would compile: what was asked for. */
	private var asked: Map<String, String> = emptyMap()

	/** A pack about to be loaded from [root] (its shaders folder): what's to be changed of it worked out. */
	@JvmStatic
	fun begin(root: Path) {
		this.root = root
		changed = emptyMap()
		patched = null
		if (!on) return
		val found = find(root)
		asked = found?.files.orEmpty()
		if (found == null || root in refused) return
		changed = found.files
		patched = found.name
		LOGGER.info("Shader pack {}: patched for {}, {} files", root.toUri(), found.name, found.files.size)
	}

	private class Found(val name: String, val files: Map<String, String>)

	/** The patch for the pack at [root], made of it: null if there's none, or it doesn't fit. */
	private fun find(root: Path): Found? {
		// (A pack that's been closed since, another chosen: nothing to patch.)
		if (!root.fileSystem.isOpen) return null
		for (folder in folders()) {
			val patch = read(folder) ?: continue
			val own = text(root, patch.file!!) ?: continue
			if (patch.has!! !in own) continue
			when (val made = apply(patch, folder) { text(root, it) }) {
				is Made.Whole -> return Found(patch.name!!, made.files)
				is Made.Not -> LOGGER.warn("Shader pack {}: left as it is, its patch for {} doesn't fit it: {}", root.toUri(), patch.name, made.why)
			}
			return null
		}
		return null
	}

	/** The file at [path] of the pack being loaded as it's changed, or null if it isn't. */
	@JvmStatic
	fun file(path: Path): String? {
		if (changed.isEmpty()) return null
		val root = root ?: return null
		if (path.fileSystem != root.fileSystem || !path.startsWith(root)) return null
		return changed["/" + root.relativize(path).toString().replace('\\', '/')]
	}

	/** The pack in use wouldn't compile: true if that's with a patch, which it's not to have again, so worth loading once more. */
	@JvmStatic
	fun refuse(why: Exception): Boolean {
		val name = patched ?: return false
		refused.add(root ?: return false)
		LOGGER.error("Shader pack {} won't compile with its patch for {}: loaded without", root?.toUri(), name, why)
		return true
	}

	/** What came of a patch: every file it changes, or why it can't be used. */
	sealed interface Made {
		class Whole(val files: Map<String, String>) : Made
		class Not(val why: String) : Made
	}

	/** [patch] (its own files in [folder]) made of the pack whose files [own] gives. */
	internal fun apply(patch: Patch, folder: Folder, own: (String) -> String?): Made {
		val files = HashMap<String, String>()
		fun said(text: String): String? = if (text.startsWith("@")) folder.read(text.substring(1)) else text
		for (edit in patch.edits.orEmpty()) {
			val was = files[edit.file] ?: own(edit.file) ?: return Made.Not("no ${edit.file}")
			var now = was
			if (edit.find != null) {
				val found = was.split(edit.find).size - 1
				if (found == 0 && edit.maybe) continue
				if (found != edit.times) return Made.Not("${edit.file} has \"${edit.find}\" $found times, not ${edit.times}")
				now = now.replace(edit.find, said(edit.put ?: "") ?: return Made.Not("no ${edit.put} of its own"))
			}
			if (edit.end != null) now += "\n" + (said(edit.end) ?: return Made.Not("no ${edit.end} of its own")) + "\n"
			files[edit.file] = now
		}
		for ((place, text) in patch.files.orEmpty()) {
			if (own(place) != null) return Made.Not("$place is there already")
			files[place] = said(text) ?: return Made.Not("no $text of its own")
		}
		return Made.Whole(files)
	}

	/** The patch in [folder], or null, and said why, if it can't be read. */
	internal fun read(folder: Folder): Patch? = try {
		folder.read("patch.json")?.let { Gson().fromJson(it, Patch::class.java) }?.takeIf { it.name != null && it.file != null && it.has != null && it.edits != null }
			?: null.also { LOGGER.warn("The shader pack patch {} isn't whole: it wants a name, file, has and edits", folder.name) }
	} catch (wrong: JsonParseException) {
		LOGGER.warn("The shader pack patch {} can't be read", folder.name, wrong)
		null
	}

	/** (With one kind of line's end, whatever the pack was written on: patches are found the same in all.) */
	private fun text(root: Path, file: String): String? = try {
		Files.readString(root.resolve(file.removePrefix("/"))).replace("\r\n", "\n")
	} catch (none: IOException) {
		null
	}
}
