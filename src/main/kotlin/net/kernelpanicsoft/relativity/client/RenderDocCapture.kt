package net.kernelpanicsoft.relativity.client

import net.kernelpanicsoft.relativity.CreateRelativity
import org.lwjgl.system.JNI
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.linux.DynamicLinkLoader
import java.io.File

/**
 * Debug: RenderDoc frame captures from inside the game, through its in-application API, when the client runs with
 * RenderDoc loaded (`./gradlew runGametestClient -Drelativity.renderdoc`: build.gradle.kts preloads librenderdoc.so).
 * [capture] captures the next frame to a file; the overlay's masked off, so screenshots stay as they'd be. Linux only.
 * The captures are read by scripts run in qrenderdoc (tools/renderdoc: pixel history, post-stage triangles).
 */
object RenderDocCapture {
	// (RENDERDOC_API_1_6_0, renderdoc_app.h: the table's entries in order.)
	private const val VERSION_1_6_0 = 10600
	private const val MASK_OVERLAY_BITS = 8
	private const val SET_CAPTURE_FILE_PATH_TEMPLATE = 11
	private const val TRIGGER_CAPTURE = 15

	private var table = 0L

	/** Whether RenderDoc is loaded in this process (and its API found). */
	val available: Boolean by lazy {
		runCatching {
			// (Already loaded, by LD_PRELOAD: RTLD_NOW | RTLD_NOLOAD.)
			val handle = DynamicLinkLoader.dlopen("librenderdoc.so", 2 or 4)
			if (handle == 0L) return@runCatching false
			val getApi = DynamicLinkLoader.dlsym(handle, "RENDERDOC_GetAPI")
			if (getApi == 0L) return@runCatching false
			MemoryStack.stackPush().use { stack ->
				val out = stack.mallocPointer(1)
				if (JNI.callPI(VERSION_1_6_0, MemoryUtil.memAddress(out), getApi) != 1) return@runCatching false
				table = out.get(0)
			}
			JNI.callV(0, 0, entry(MASK_OVERLAY_BITS))
			CreateRelativity.LOGGER.info("RenderDoc loaded: frame captures available")
			true
		}.getOrElse {
			CreateRelativity.LOGGER.warn("RenderDoc's API not found: {}", it.toString())
			false
		}
	}

	private fun entry(index: Int): Long = MemoryUtil.memGetAddress(table + index.toLong() * Long.SIZE_BYTES)

	/**
	 * Captures the next frame (render thread), to [path] plus RenderDoc's `_frame<N>.rdc`; false without RenderDoc.
	 * [latest] finds it after.
	 */
	fun capture(path: File): Boolean {
		if (!available) return false
		path.parentFile.mkdirs()
		MemoryStack.stackPush().use { stack ->
			JNI.callPV(MemoryUtil.memAddress(stack.UTF8(path.absolutePath)), entry(SET_CAPTURE_FILE_PATH_TEMPLATE))
		}
		JNI.callV(entry(TRIGGER_CAPTURE))
		return true
	}

	/** The newest capture written for [path] ([capture]'s), null if none. */
	fun latest(path: File): File? =
		path.parentFile.listFiles { f -> f.name.startsWith(path.name) && f.name.endsWith(".rdc") }?.maxByOrNull { it.lastModified() }
}
