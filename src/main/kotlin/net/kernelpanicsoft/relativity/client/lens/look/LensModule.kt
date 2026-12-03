package net.kernelpanicsoft.relativity.client.lens.look

import net.kernelpanicsoft.relativity.client.lens.capture.LensCaptures
import net.kernelpanicsoft.relativity.spacetime.FieldSource
import net.kernelpanicsoft.relativity.spacetime.SourceKind
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.Vec3
import org.joml.Vector3dc

/**
 * One kind's part of the stylized lens (StylizedLens): how a source of its kind ([kind]) bends, captures, shows or
 * lights what's seen, answered for that source alone; the pass adds up what every source answers (their turns added,
 * the nearest capture or view, their light in front of it). A module is its GLSL [solver] (a file defining
 * `void <name>_solve(int at, int globals, inout LensRay ray)`, `at` its source's record and `globals` its globals in
 * the lens's data, read by `lensData`), what it packs of each source ([pack]) and of the frame ([packGlobals]), and any
 * GLSL of its own ahead of its solver ([prelude]: tables, say). A mod adds a kind's look by registering one
 * ([LensModules]); nothing in the pass is written per kind.
 */
abstract class LensModule<D : Any>(val kind: SourceKind<D>) {
	/** Its solver's file (assets/<namespace>/lens_modules/<path>.glsl): kinds alike may share one. */
	abstract val solver: ResourceLocation

	/** How many floats of the frame's it packs ([packGlobals]), ahead of its sources. */
	open val globals: Int = 0

	/** Most of its sources drawn at once: the nearest. */
	open val most: Int = 16

	/** GLSL of its own, ahead of its solver (constants, tables); the same text from two modules is put in once. */
	open val prelude: String = ""

	/**
	 * Textures of its own (tables too big for constants), by sampler name: each made when first asked for (a GL
	 * texture id); its [prelude] declares their samplers.
	 */
	open val textures: Map<String, () -> Int> = emptyMap()

	/** Its [globals] floats for this frame. */
	open fun packGlobals(context: LensContext, out: LensPacker) {}

	/**
	 * [data]'s record into [out], if it's to be drawn (in reach, not too faint): what's drawn of it ([Shown]); null if
	 * nothing (what it's put is then dropped).
	 */
	abstract fun pack(data: D, context: LensContext, out: LensPacker): Shown?

	/**
	 * A source to be drawn: how far it is (the nearest [most] are), and where what's round it is worth having
	 * ([capture], from the camera: light bent off the screen near it is read from there; the nearest such is taken).
	 * [placed]: told where its record went in the data, once it's drawn (nearest first), and given the data to fill in
	 * what depends on that.
	 */
	class Shown(val distance: Double, val capture: Vec3? = null, val placed: ((Int, LensPacker) -> Unit)? = null)
}

/** What a module packs with: the camera, its level, the wormholes seen through this frame. */
class LensContext(val camera: Vec3, val level: ClientLevel, val views: List<LensCaptures.View>) {
	/** The render distance (blocks). */
	val reach: Double = Minecraft.getInstance().options.renderDistance().get() * 16.0

	/** [position] from the camera. */
	fun relative(position: Vector3dc): Vec3 = Vec3(position.x() - camera.x, position.y() - camera.y, position.z() - camera.z)

	fun relative(position: Vec3): Vec3 = position.subtract(camera)
}

/** Floats packed for the lens (its data texture), grown as they're put. */
class LensPacker {
	var data = FloatArray(1024)
		private set
	var size = 0
		private set

	fun put(value: Float): LensPacker {
		if (size == data.size) data = data.copyOf(data.size * 2)
		data[size++] = value
		return this
	}

	fun put(value: Double): LensPacker = put(value.toFloat())

	fun put(value: Int): LensPacker = put(value.toFloat())

	fun put(v: Vec3): LensPacker = put(v.x).put(v.y).put(v.z)

	fun put(v: Vector3dc): LensPacker = put(v.x()).put(v.y()).put(v.z())

	fun put(values: FloatArray): LensPacker {
		for (v in values) put(v)
		return this
	}

	/** Sets [index] (already put) to [value]. */
	fun set(index: Int, value: Float) {
		data[index] = value
	}

	fun cut(to: Int) {
		size = to
	}

	fun clear() {
		size = 0
	}
}

/**
 * The registered modules (by kind), and the lens's data and GLSL made from them. The data ([pack]): for each module in
 * turn, where its records' index is and how many (two floats each), then each module's globals, then each module's
 * index and records. The GLSL ([include], Veil's `create_relativity:lens_modules`): each prelude and solver once, and
 * `lensSolveAll`, which has every source of every module answer for the line of sight.
 */
object LensModules {
	private val modules = LinkedHashMap<SourceKind<*>, LensModule<*>>()

	fun <D : Any> register(module: LensModule<D>) {
		check(include == null) { "the lens's modules are settled (its shader's made)" }
		modules[module.kind] = module
	}

	val all: List<LensModule<*>> get() = modules.values.toList()

	/** Where each module's globals start in the data (fixed: after the header, in order). */
	private fun globalsAt(): IntArray {
		val at = IntArray(modules.size)
		var next = 2 * modules.size
		for ((i, module) in modules.values.withIndex()) {
			at[i] = next
			next += module.globals
		}
		return at
	}

	private var include: String? = null

	/** The modules' GLSL, made the first time it's asked for (the modules are settled then). */
	fun include(read: (ResourceLocation) -> String): String = include ?: run {
		// (The core first, as its own include: Veil puts includes ahead of what includes them, whatever the order
		// they're written in, so it's this one's to need.)
		val text = StringBuilder("#include create_relativity:lens_core\n")
		val preludes = LinkedHashSet<String>()
		val solvers = LinkedHashMap<ResourceLocation, String>()
		for (module in modules.values) {
			if (module.prelude.isNotBlank()) preludes += module.prelude
			solvers.getOrPut(module.solver) { read(module.solver) }
		}
		preludes.forEach { text.append(it).append('\n') }
		solvers.values.forEach { text.append(it).append('\n') }
		val globals = globalsAt()
		text.append("void lensSolveAll(inout LensRay ray) {\n")
		for ((i, module) in modules.values.withIndex()) {
			val name = module.solver.path.substringAfterLast('/')
			// (Each module's own names: Veil's printer flattens bare blocks.)
			text.append("    int table$i = int(lensData(${2 * i}));\n")
			text.append("    int count$i = int(lensData(${2 * i + 1}));\n")
			// (Not the source the light's just left: it's had its say on it.)
			text.append("    for (int k = 0; k < count$i; k++) {\n")
			text.append("        int at$i = int(lensData(table$i + k));\n")
			text.append("        if (at$i != ray.skip) ${name}_solve(at$i, ${globals[i]}, ray);\n")
			text.append("    }\n")
		}
		text.append("}\n")
		text.toString().also { include = it }
	}

	/** What was drawn this frame: the nearest source's capture wanted (LensModule.Shown.capture), from the camera. */
	var capture: Vec3? = null
		private set

	/** Whether anything was packed last frame. */
	var isEmpty: Boolean = true
		private set

	/** The frame's data for [sources] (each kind's through its module; kinds with none aren't drawn) into [out]. */
	fun pack(sources: Iterable<FieldSource<*>>, context: LensContext, out: LensPacker) {
		out.clear()
		val list = modules.values.toList()
		repeat(2 * list.size) { out.put(0f) }
		for (module in list) packGlobals(module, context, out)
		val byKind = sources.groupBy { it.kind }
		var nearestCapture: Pair<Double, Vec3>? = null
		var any = false
		val scratch = LensPacker()
		for ((i, module) in list.withIndex()) {
			// Each source's record, kept with how far it is; the nearest [most].
			val records = ArrayList<Pair<LensModule.Shown, FloatArray>>()
			for (source in byKind[module.kind].orEmpty()) {
				scratch.clear()
				val shown = packOne(module, source, context, scratch) ?: continue
				records += shown to scratch.data.copyOf(scratch.size)
			}
			records.sortBy { it.first.distance }
			val drawn = records.take(module.most)
			for ((shown, _) in drawn) shown.capture?.let { c ->
				if (nearestCapture == null || shown.distance < nearestCapture!!.first) nearestCapture = shown.distance to c
			}
			val table = out.size
			out.set(2 * i, table.toFloat())
			out.set(2 * i + 1, drawn.size.toFloat())
			repeat(drawn.size) { out.put(0f) }
			for ((k, record) in drawn.withIndex()) {
				val at = out.size
				out.set(table + k, at.toFloat())
				out.put(record.second)
				record.first.placed?.invoke(at, out)
			}
			any = any || drawn.isNotEmpty()
		}
		capture = nearestCapture?.second
		isEmpty = !any
	}

	private fun <D : Any> packGlobals(module: LensModule<D>, context: LensContext, out: LensPacker) {
		val start = out.size
		module.packGlobals(context, out)
		check(out.size - start <= module.globals) { "${module.solver} packed ${out.size - start} globals, not ${module.globals}" }
		repeat(module.globals - (out.size - start)) { out.put(0f) }
	}

	@Suppress("UNCHECKED_CAST")
	private fun <D : Any> packOne(module: LensModule<D>, source: FieldSource<*>, context: LensContext, out: LensPacker): LensModule.Shown? =
		module.pack((source as FieldSource<D>).data, context, out)
}
