package net.kernelpanicsoft.astronautics.client.lens.look

import net.kernelpanicsoft.astronautics.client.lens.capture.LensCaptures
import net.kernelpanicsoft.astronautics.spacetime.FieldSource
import net.kernelpanicsoft.astronautics.spacetime.SourceKind
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.Vec3
import org.joml.Vector3dc
import org.joml.Vector4fc

/**
 * One kind's part of the lens (Lens): how a source of its kind ([kind]) bends, captures, shows or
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

	/**
	 * Whether it's solved in a stage of its own, ahead of the pass (lens_apart.fsh), which only takes up its answer (lens_core's lensApart): for one that
	 * follows light a long way. In among all the others, every step of it costs over ten times what it does alone (a shader that big keeps what it's
	 * working on in memory, not registers). What it may answer: a bend, a view, a look, glow; not light in front (lensEmit), nor light sent
	 * on; and it's asked only of light from the eye, not of what another source has sent on.
	 */
	open val apart: Boolean = false

	/** How many floats of the frame's it packs ([packGlobals]), ahead of its sources. */
	open val globals: Int = 0

	/** Most of its sources drawn at once: the nearest. */
	open val most: Int = 16

	/** GLSL of its own, ahead of its solver (constants, tables); the same text from two modules is put in once. */
	open val prelude: String = ""

	/**
	 * A GLSL file both its solver and its table's code use (assets/<namespace>/lens_common/<path>.glsl), put in ahead
	 * of them in each (after its [prelude]).
	 */
	open val common: ResourceLocation? = null

	/**
	 * Textures of its own (tables too big for constants), by sampler name: each made when first asked for (a GL
	 * texture id); its [prelude] declares their samplers.
	 */
	open val textures: Map<String, () -> Int> = emptyMap()

	/** The same, for those that are solid (GL_TEXTURE_3D). */
	open val volumes: Map<String, () -> Int> = emptyMap()

	/** Uniforms of its own, arrays of float4s, by name (read in a loop far sooner than any texture); its [prelude] declares them. */
	open val vectors: Map<String, () -> Array<out Vector4fc>> = emptyMap()

	/**
	 * Its table, if it has one ([LensTable]): worked out once a frame for each of its nearest sources that ask
	 * ([Shown.tabled]), in the lens's tables stage, not at every pixel.
	 */
	open val table: LensTable? = null

	/** Its [globals] floats for this frame. */
	open fun packGlobals(context: LensContext, out: LensPacker) {}

	/**
	 * [data]'s record into [out], if it's to be drawn (in reach, not too faint): what's drawn of it ([Shown]); null if
	 * nothing (what it's put is then dropped).
	 */
	abstract fun pack(data: D, context: LensContext, out: LensPacker): Shown?

	/**
	 * A source to be drawn: how far it is (the nearest [most] are), and where what's round it is worth having
	 * ([capture], from the camera: light bent off the screen near it is read from there; the nearest such is taken);
	 * whether it wants its module's table worked out for it ([tabled]: the nearest [LensTable.most] that do get it).
	 */
	class Shown(val distance: Double, val capture: Vec3? = null, val tabled: Boolean = false)
}

/**
 * A module's table: [cols] by [rows] places for each of its [most] nearest sources that ask, six float4s a place,
 * worked out once a frame in the lens's tables stage (which sees the frame, colour and depth) by its table's GLSL (the
 * file assets/<namespace>/lens_tables/<path>.glsl defining `void <name>_table(int at, int globals, ivec2 cell, inout
 * vec4 t0, ..., inout vec4 t5)`: `at` the source's record, `globals` its module's, `cell` its place in the source's own
 * table). Each
 * source tabled has its slot (0 to [most] − 1) put in its record at [slotAt] (−1 if it hasn't one; the module puts a
 * float there for it). Its pass reads it by `lensTable(k, texel)`, at `<NAME>_TABLE_Y + slot * rows`.
 */
class LensTable(val source: ResourceLocation, val cols: Int, val rows: Int, val most: Int, val slotAt: Int)

/** What a module packs with: the camera, its level, the wormholes seen through this frame, and what's known of holes out in space (SkyLenses), by their ids. */
class LensContext(val camera: Vec3, val level: ClientLevel, val views: List<LensCaptures.View>, val sky: Map<String, SkyLenses.Hole> = emptyMap()) {
	/** The render distance (blocks). */
	val reach: Double = LensCaptures.reach(level)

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
 * turn, where its records' index is, how many, and where its tabled sources' list is ([HEADER] floats each), then
 * each module's globals, then each module's index and records (and tabled list). The GLSL ([include], Veil's `astronautics:lens_modules`): each prelude and solver once, and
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
		var next = HEADER * modules.size
		for ((i, module) in modules.values.withIndex()) {
			at[i] = next
			next += module.globals
		}
		return at
	}

	private var include: String? = null

	/** Floats each module has in the data's header: where its records' index is, how many, where its tabled list is. */
	private const val HEADER = 3

	/** The tables' atlas (lens_tables in pinwheel/post/lens.json; lens_core's LENS_TABLES_*), in float4s. */
	const val TABLES_WIDTH = 512
	const val TABLES_HEIGHT = 1024

	/** Where each module's table starts in the atlas (its row), its sources' tables stacked: -1 for none. */
	private val tableY: IntArray by lazy {
		var next = 0
		IntArray(modules.size) { i ->
			val table = modules.values.elementAt(i).table ?: return@IntArray -1
			check(table.cols <= TABLES_WIDTH) { "${table.source}'s table is ${table.cols} wide, the atlas $TABLES_WIDTH" }
			next.also { next += table.rows * table.most }
		}.also { check(next <= TABLES_HEIGHT) { "the lens's tables need $next rows, the atlas has $TABLES_HEIGHT" } }
	}

	/** Each module's name in GLSL (its solver's file's). */
	private fun name(module: LensModule<*>) = module.solver.path.substringAfterLast('/')

	/** Where each table sits, for the modules' GLSL: <NAME>_TABLE_Y, _COLS, _ROWS. */
	private fun tableDefines(): String = buildString {
		// (And where each module's globals start in the data: <NAME>_GLOBALS.)
		for ((name, at) in modules.values.map { name(it).uppercase() }.zip(globalsAt().toList()).distinctBy { it.first }) append("#define ${name}_GLOBALS $at\n")
		for ((i, module) in modules.values.withIndex()) {
			val table = module.table ?: continue
			val name = name(module).uppercase()
			append("#define ${name}_TABLE_Y ${tableY[i]}\n#define ${name}_TABLE_COLS ${table.cols}\n#define ${name}_TABLE_ROWS ${table.rows}\n")
		}
	}

	private var tablesInclude: String? = null

	/**
	 * The tables' GLSL (Veil's `astronautics:lens_tables`, for lens_tables.fsh): the core, the modules' preludes
	 * and tables' GLSL, and `lensTablesAll`, which has the cell's module work out its source's table there.
	 */
	fun tablesInclude(read: (ResourceLocation) -> String): String = tablesInclude ?: run {
		// ([read] takes a file's whole path, assets/<namespace>/<path>.)
		// (Light's closed forms, kerr.glsl, here once: a module's each including it, its structs are defined twice.)
		val text = StringBuilder("#include astronautics:lens_core\n#include astronautics:kerr\n")
		text.append(tableDefines())
		val preludes = LinkedHashSet<String>()
		val sources = LinkedHashMap<ResourceLocation, String>()
		val commons = LinkedHashMap<ResourceLocation, String>()
		for (module in modules.values) {
			val table = module.table ?: continue
			if (module.prelude.isNotBlank()) preludes += module.prelude
			module.common?.let { c -> commons.getOrPut(c) { read(under("lens_common", c)) } }
			sources.getOrPut(table.source) { read(under("lens_tables", table.source)) }
		}
		preludes.forEach { text.append(it).append('\n') }
		commons.values.forEach { text.append(it).append('\n') }
		sources.values.forEach { text.append(it).append('\n') }
		val globals = globalsAt()
		text.append("void lensTablesAll(ivec2 cell, inout vec4 t0, inout vec4 t1, inout vec4 t2, inout vec4 t3, inout vec4 t4, inout vec4 t5) {\n")
		for ((i, module) in modules.values.withIndex()) {
			val table = module.table ?: continue
			val name = name(module)
			val y = tableY[i]
			text.append("    if (cell.x < ${table.cols} && cell.y >= $y && cell.y < ${y + table.rows * table.most}) {\n")
			text.append("        int slot$i = (cell.y - $y) / ${table.rows};\n")
			text.append("        int at$i = int(lensData(int(lensData(${HEADER * i + 2})) + slot$i));\n")
			text.append("        if (at$i >= 0) ${name}_table(at$i, ${globals[i]}, ivec2(cell.x, cell.y - $y - slot$i * ${table.rows}), t0, t1, t2, t3, t4, t5);\n")
			text.append("        return;\n")
			text.append("    }\n")
		}
		text.append("}\n")
		text.toString().also { tablesInclude = it }
	}

	/** [file]'s GLSL's whole path, in [folder]. */
	private fun under(folder: String, file: ResourceLocation) = ResourceLocation.fromNamespaceAndPath(file.namespace, "$folder/${file.path}.glsl")

	/** The modules' GLSL, made the first time it's asked for (the modules are settled then). */
	fun include(read: (ResourceLocation) -> String): String = include ?: run {
		// (The core first, as its own include: Veil puts includes ahead of what includes them, whatever the order
		// they're written in, so it's this one's to need.)
		// (Light's closed forms, kerr.glsl, here once: a module's each including it, its structs are defined twice.)
		val text = StringBuilder("#include astronautics:lens_core\n#include astronautics:kerr\n")
		text.append(tableDefines())
		val preludes = LinkedHashSet<String>()
		val solvers = LinkedHashMap<ResourceLocation, String>()
		val commons = LinkedHashMap<ResourceLocation, String>()
		for (module in modules.values) {
			if (module.apart) continue
			if (module.prelude.isNotBlank()) preludes += module.prelude
			module.common?.let { c -> commons.getOrPut(c) { read(under("lens_common", c)) } }
			solvers.getOrPut(module.solver) { read(under("lens_modules", module.solver)) }
		}
		preludes.forEach { text.append(it).append('\n') }
		commons.values.forEach { text.append(it).append('\n') }
		solvers.values.forEach { text.append(it).append('\n') }
		val globals = globalsAt()
		text.append("void lensSolveAll(inout LensRay ray) {\n")
		if (modules.values.any { it.apart }) text.append("    lensApart(ray);\n")
		for ((i, module) in modules.values.withIndex()) {
			if (module.apart) continue
			val name = module.solver.path.substringAfterLast('/')
			// (Each module's own names: Veil's printer flattens bare blocks.)
			text.append("    int table$i = int(lensData(${HEADER * i}));\n")
			text.append("    int count$i = int(lensData(${HEADER * i + 1}));\n")
			// (Not the source the light's just left: it's had its say on it.)
			text.append("    for (int k = 0; k < count$i; k++) {\n")
			text.append("        int at$i = int(lensData(table$i + k));\n")
			text.append("        if (at$i != ray.skip) ${name}_solve(at$i, ${globals[i]}, ray);\n")
			text.append("    }\n")
		}
		text.append("}\n")
		text.toString().also { include = it }
	}

	private var apartInclude: String? = null

	/**
	 * The GLSL of the modules solved ahead of the pass ([LensModule.apart]; Veil's `astronautics:lens_apart`, for lens_apart.fsh): the core, their preludes and
	 * solvers, and `lensApartAll`, which has every source of theirs answer for the line of sight.
	 */
	fun apartInclude(read: (ResourceLocation) -> String): String = apartInclude ?: run {
		val text = StringBuilder("#include astronautics:lens_core\n")
		text.append(tableDefines())
		val ones = modules.values.withIndex().filter { it.value.apart }
		for ((_, module) in ones) text.append(module.prelude).append('\n').append(read(under("lens_modules", module.solver))).append('\n')
		val globals = globalsAt()
		text.append("void lensApartAll(inout LensRay ray) {\n")
		for ((i, module) in ones) {
			text.append("    int table$i = int(lensData(${HEADER * i}));\n")
			text.append("    int count$i = int(lensData(${HEADER * i + 1}));\n")
			text.append("    for (int k = 0; k < count$i; k++) ${name(module)}_solve(int(lensData(table$i + k)), ${globals[i]}, ray);\n")
		}
		text.append("}\n")
		text.toString().also { apartInclude = it }
	}

	/** Whether any module has a table (the tables stage has anything to do). */
	val anyTables: Boolean get() = modules.values.any { it.table != null }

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
		repeat(HEADER * list.size) { out.put(0f) }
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
			out.set(HEADER * i, table.toFloat())
			out.set(HEADER * i + 1, drawn.size.toFloat())
			repeat(drawn.size) { out.put(0f) }
			val placedAt = IntArray(drawn.size)
			for ((k, record) in drawn.withIndex()) {
				placedAt[k] = out.size
				out.set(table + k, out.size.toFloat())
				out.put(record.second)
			}
			// Its tabled sources: the nearest that ask, each its slot (in its record), listed for the tables stage.
			module.table?.let { spec ->
				val list = out.size
				out.set(HEADER * i + 2, list.toFloat())
				repeat(spec.most) { out.put(-1f) }
				var slots = 0
				for ((k, record) in drawn.withIndex()) {
					if (!record.first.tabled || slots == spec.most) continue
					out.set(placedAt[k] + spec.slotAt, slots.toFloat())
					out.set(list + slots, placedAt[k].toFloat())
					slots++
				}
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
