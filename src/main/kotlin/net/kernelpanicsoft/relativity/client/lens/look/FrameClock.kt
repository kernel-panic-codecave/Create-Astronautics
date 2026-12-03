package net.kernelpanicsoft.relativity.client.lens.look

import foundry.veil.forge.event.ForgeVeilPostProcessingEvent
import net.neoforged.neoforge.client.event.RenderFrameEvent
import net.neoforged.neoforge.common.NeoForge
import org.lwjgl.opengl.GL15
import org.lwjgl.opengl.GL33

/** How long frames take: the time between each frame's end and the next's, the last [KEPT] of them (tests: the lens's cost). */
object FrameClock {
	private const val KEPT = 1024

	private val intervals = LongArray(KEPT)
	private var count = 0L
	private var last = 0L

	fun init() {
		NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Post::class.java) {
			val now = System.nanoTime()
			if (last != 0L) intervals[(count++ % KEPT).toInt()] = now - last
			last = now
		}
		NeoForge.EVENT_BUS.addListener(ForgeVeilPostProcessingEvent.Pre::class.java) { if (it.name == StylizedLens.PIPELINE) passStart() }
		NeoForge.EVENT_BUS.addListener(ForgeVeilPostProcessingEvent.Post::class.java) { if (it.name == StylizedLens.PIPELINE) passEnd() }
	}

	// The lens pass's own time on the GPU: timestamps either side of it, read back a few frames on (when they're in).
	private const val QUERIES = 8
	private var queries: IntArray? = null
	private var written = 0
	private var read = 0
	private val passTimes = DoubleArray(KEPT)
	private var passCount = 0L

	private fun passStart() {
		val q = queries ?: IntArray(2 * QUERIES).also { GL15.glGenQueries(it); queries = it }
		// (Full: the oldest not in yet; it's dropped.)
		if (written - read >= QUERIES) read = written - QUERIES + 1
		GL33.glQueryCounter(q[2 * (written % QUERIES)], GL33.GL_TIMESTAMP)
	}

	private fun passEnd() {
		val q = queries ?: return
		GL33.glQueryCounter(q[2 * (written % QUERIES) + 1], GL33.GL_TIMESTAMP)
		written++
		while (read < written) {
			val end = q[2 * (read % QUERIES) + 1]
			if (GL15.glGetQueryObjecti(end, GL15.GL_QUERY_RESULT_AVAILABLE) == 0) break
			val t0 = GL33.glGetQueryObjecti64(q[2 * (read % QUERIES)], GL15.GL_QUERY_RESULT)
			val t1 = GL33.glGetQueryObjecti64(end, GL15.GL_QUERY_RESULT)
			passTimes[(passCount++ % KEPT).toInt()] = (t1 - t0) / 1e6
			read++
		}
	}

	/** Lens passes timed so far. */
	val passes: Long get() = passCount

	/** The mean time (ms, on the GPU) of the lens passes since [since] (a [passes] count). */
	fun passSince(since: Long): Double {
		val n = minOf(passCount - since, KEPT.toLong()).toInt()
		if (n <= 0) return 0.0
		return (0 until n).sumOf { passTimes[((passCount - n + it) % KEPT).toInt()] } / n
	}

	/** Frames counted so far. */
	val frames: Long get() = count

	/** The mean and the 95th percentile (ms) of the frames since [since] (a [frames] count; at most [KEPT] back). */
	fun since(since: Long): Pair<Double, Double> {
		val n = minOf(count - since, KEPT.toLong()).toInt()
		if (n <= 0) return 0.0 to 0.0
		val taken = LongArray(n) { intervals[((count - n + it) % KEPT).toInt()] }
		taken.sort()
		return taken.average() / 1e6 to taken[(0.95 * (n - 1)).toInt()] / 1e6
	}
}
