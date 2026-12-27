package net.kernelpanicsoft.astronautics.lod

import net.kernelpanicsoft.astronautics.CreateAstronautics
import org.lwjgl.system.Configuration
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.util.lmdb.LMDB.*
import org.lwjgl.util.lmdb.MDBEnvInfo
import org.lwjgl.util.lmdb.MDBVal
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.IntBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * A level's voxel LOD kept on disk, our own way: an LMDB environment in [dir] (its data.mdb and lock.mdb) of three
 * databases: `sections` (by [LodFormat.sectionId], each as [LodFormat.serialize] writes it, zstd-compressed), `ids`
 * ([LodMapper]'s entries, by tagged id) and `meta` (by name: the [format][LodFormat.VERSION] it's written in, and the
 * biome seed of the world it's of). Integer keys in the machine's order; the map grown as it fills.
 *
 * One at a time: every call's made under its lock. Closed, nothing's read (null) and nothing's written.
 */
class LodStore private constructor(val dir: Path) : AutoCloseable {
	private val env: Long
	private val sections: Int
	private val ids: Int
	private val meta: Int
	private var mapSize: Long

	init {
		loadNatives()
		Files.createDirectories(dir)
		MemoryStack.stackPush().use { stack ->
			val p = stack.mallocPointer(1)
			ok(mdb_env_create(p), "create")
			env = p.get(0)
			try {
				ok(mdb_env_set_maxdbs(env, 3), "set its databases")
				ok(mdb_env_open(env, dir.toAbsolutePath().toString(), 0, 0b110_110_100), "open $dir")
				val info = MDBEnvInfo.malloc(stack)
				ok(mdb_env_info(env, info), "read its size")
				mapSize = maxOf(info.me_mapsize(), GROWTH)
				ok(mdb_env_set_mapsize(env, mapSize), "size it")
				val txn = stack.mallocPointer(1)
				ok(mdb_txn_begin(env, MemoryUtil.NULL, 0, txn), "begin")
				val dbi = stack.mallocInt(1)
				ok(mdb_dbi_open(txn.get(0), "sections", MDB_CREATE or MDB_INTEGERKEY, dbi), "open sections")
				sections = dbi.get(0)
				ok(mdb_dbi_open(txn.get(0), "ids", MDB_CREATE or MDB_INTEGERKEY, dbi), "open ids")
				ids = dbi.get(0)
				ok(mdb_dbi_open(txn.get(0), "meta", MDB_CREATE, dbi), "open meta")
				meta = dbi.get(0)
				ok(mdb_txn_commit(txn.get(0)), "commit")
			} catch (e: Throwable) {
				mdb_env_close(env)
				throw e
			}
		}
	}

	/** Its id table, kept up as entries are added. */
	val mapper = LodMapper { key, value -> putId(key, value) }.also { it.load(ids()) }

	@Volatile
	private var closed = false

	/** Section [id] as kept (null if it isn't, it's unreadable, or it's another's: made again). */
	fun read(id: Long): LodFormat.Read? {
		val stored = get(sections, long(id)) ?: return null
		val read = runCatching { LodFormat.deserialize(LodFormat.decompress(stored)) }.getOrNull()
		if (read == null || read.id != id) {
			CreateAstronautics.LOGGER.warn("Voxel LOD: section {} unreadable in {}, made again", id.toULong().toString(16), dir)
			return null
		}
		return read
	}

	fun write(id: Long, childMask: Int, voxels: LongArray) = writeAll(listOf(Triple(id, childMask, voxels)))

	/** Sections (name, child mask, voxels) written together: one transaction. */
	fun writeAll(sections: List<Triple<Long, Int, LongArray>>) =
		putAll(this.sections, sections.map { (id, mask, voxels) -> long(id) to LodFormat.compress(LodFormat.serialize(id, mask, voxels)) })

	@Synchronized
	fun flush() { if (!closed) mdb_env_sync(env, true) }

	@Synchronized
	override fun close() {
		if (closed) return
		closed = true
		mdb_env_sync(env, true)
		mdb_env_close(env)
	}

	// --- Underneath ---

	private fun long(v: Long) = ByteBuffer.allocate(8).order(ByteOrder.nativeOrder()).putLong(0, v).array()
	private fun int(v: Int) = ByteBuffer.allocate(4).order(ByteOrder.nativeOrder()).putInt(0, v).array()

	private fun putId(key: Int, value: ByteArray) = putAll(ids, listOf(int(key) to value))

	/** The meta entry [name] (null if there's none). */
	private fun metaOf(name: String): ByteArray? = get(meta, name.toByteArray())

	private fun putMeta(name: String, value: ByteArray) = putAll(meta, listOf(name.toByteArray() to value))

	@Synchronized
	private fun get(dbi: Int, keyBytes: ByteArray): ByteArray? = if (closed) null else MemoryStack.stackPush().use { stack ->
		val key = MDBVal.malloc(stack).mv_data(stack.bytes(*keyBytes))
		val data = MDBVal.malloc(stack)
		val txn = stack.mallocPointer(1)
		ok(mdb_txn_begin(env, MemoryUtil.NULL, MDB_RDONLY, txn), "begin a read")
		try {
			val r = mdb_get(txn.get(0), dbi, key, data)
			if (r == MDB_NOTFOUND) return null
			ok(r, "read")
			val out = data.mv_data() ?: return null
			ByteArray(out.remaining()).also { out.get(it) }
		} finally {
			mdb_txn_abort(txn.get(0))
		}
	}

	/** [entries] (key bytes, value) into [dbi] in one transaction (the map grown and it tried again while it's full). */
	@Synchronized
	private fun putAll(dbi: Int, entries: List<Pair<ByteArray, ByteArray>>) {
		if (closed || entries.isEmpty()) return
		while (true) {
			MemoryStack.stackPush().use { stack ->
				val txn = stack.mallocPointer(1)
				ok(mdb_txn_begin(env, MemoryUtil.NULL, 0, txn), "begin a write")
				val key = MDBVal.malloc(stack)
				val v = MDBVal.malloc(stack)
				var full = false
				for ((k, value) in entries) {
					val keyData = MemoryUtil.memAlloc(k.size).put(k).flip()
					val data = MemoryUtil.memAlloc(value.size).put(value).flip()
					try {
						key.mv_data(keyData)
						v.mv_data(data)
						val r = mdb_put(txn.get(0), dbi, key, v, 0)
						if (r == MDB_MAP_FULL) { full = true; break }
						if (r != MDB_SUCCESS) { mdb_txn_abort(txn.get(0)); ok(r, "write") }
					} finally {
						MemoryUtil.memFree(keyData)
						MemoryUtil.memFree(data)
					}
				}
				val c = if (full) { mdb_txn_abort(txn.get(0)); MDB_MAP_FULL } else mdb_txn_commit(txn.get(0))
				if (c == MDB_MAP_FULL) {
					mapSize += maxOf(GROWTH, entries.sumOf { it.second.size.toLong() } * 2)
					ok(mdb_env_set_mapsize(env, mapSize), "grow it")
					return@use
				}
				ok(c, "commit a write")
				return
			}
		}
	}

	/** Every entry of the id table (tagged id, value). */
	@Synchronized
	private fun ids(): List<Pair<Int, ByteArray>> = if (closed) emptyList() else MemoryStack.stackPush().use { stack ->
		val out = ArrayList<Pair<Int, ByteArray>>()
		val txn = stack.mallocPointer(1)
		ok(mdb_txn_begin(env, MemoryUtil.NULL, MDB_RDONLY, txn), "begin a read")
		try {
			val cursor = stack.mallocPointer(1)
			ok(mdb_cursor_open(txn.get(0), ids, cursor), "open a cursor")
			val key = MDBVal.malloc(stack)
			val data = MDBVal.malloc(stack)
			while (mdb_cursor_get(cursor.get(0), key, data, MDB_NEXT) == MDB_SUCCESS) {
				val k = key.mv_data()!!.order(ByteOrder.nativeOrder()).getInt(0)
				val d = data.mv_data()!!
				out += k to ByteArray(d.remaining()).also { d.get(it) }
			}
			mdb_cursor_close(cursor.get(0))
		} finally {
			mdb_txn_abort(txn.get(0))
		}
		out
	}

	/** Everything in it emptied (its sections, ids and meta). */
	@Synchronized
	private fun clear() {
		if (closed) return
		MemoryStack.stackPush().use { stack ->
			val txn = stack.mallocPointer(1)
			ok(mdb_txn_begin(env, MemoryUtil.NULL, 0, txn), "begin a write")
			for (dbi in intArrayOf(sections, ids, meta)) ok(mdb_drop(txn.get(0), dbi, false), "empty it")
			ok(mdb_txn_commit(txn.get(0)), "commit emptying it")
		}
	}

	companion object {
		private const val GROWTH = 32L shl 20

		/**
		 * The store in [dir], opened (made if it isn't) for the world of biome seed [seed]: null if it's written in a
		 * format newer than ours (left be). One of another seed is emptied first if [cache] (a server's world, kept on
		 * the client: the server's world's been replaced, and what's kept of the old one's no use), else kept as it is
		 * (a world's own: its seed doesn't change).
		 */
		fun open(dir: Path, seed: Long, cache: Boolean): LodStore? {
			val store = LodStore(dir)
			try {
				val format = store.metaOf("format")?.let { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).int }
				if (format != null && format > LodFormat.VERSION) {
					CreateAstronautics.LOGGER.warn("Voxel LOD: {} is in format {}, newer than ours ({}); kept in memory only", dir, format, LodFormat.VERSION)
					store.close()
					return null
				}
				val was = store.metaOf("seed")?.let { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).long }
				if (cache && was != null && was != seed) {
					CreateAstronautics.LOGGER.info("Voxel LOD: {} was of another world (seed {}); emptied", dir, was)
					store.clear()
					store.mapper.load(emptyList())
				}
				if (format == null || was == null || was != seed) {
					store.putMeta("format", ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(0, LodFormat.VERSION).array())
					store.putMeta("seed", ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(0, seed).array())
				}
				return store
			} catch (e: Throwable) {
				store.close()
				throw e
			}
		}

		private fun ok(r: Int, what: String) {
			if (r != MDB_SUCCESS) error("LMDB couldn't $what: ${mdb_strerror(r)} ($r)")
		}

		@Volatile
		private var natives = false

		/**
		 * LMDB's library for this machine loaded: from our jar (natives/lmdb/<os>/<arch>/) into a folder, LWJGL's
		 * library path pointed there while LMDB's bindings load (where LWJGL looks once its own classpath hasn't got
		 * it), then put back. (Not in LWJGL's own layout in our jar: that package may be another mod's natives jar's.)
		 */
		@Synchronized
		private fun loadNatives() {
			if (natives) return
			val os = System.getProperty("os.name").lowercase().let {
				when {
					it.startsWith("windows") -> "windows"
					it.startsWith("mac") -> "macos"
					else -> "linux"
				}
			}
			val arch = if (System.getProperty("os.arch").let { it == "aarch64" || it == "arm64" }) "arm64" else "x64"
			val name = when (os) { "windows" -> "lwjgl_lmdb.dll"; "macos" -> "liblwjgl_lmdb.dylib"; else -> "liblwjgl_lmdb.so" }
			val dir = Files.createDirectories(Path.of(System.getProperty("java.io.tmpdir"), "astronautics-natives", "lmdb-3.3.3-$os-$arch"))
			val file = dir.resolve(name)
			if (!Files.exists(file)) {
				val from = LodStore::class.java.getResourceAsStream("/natives/lmdb/$os/$arch/$name")
					?: error("no LMDB library here for $os $arch")
				val part = Files.createTempFile(dir, name, ".part")
				from.use { Files.copy(it, part, StandardCopyOption.REPLACE_EXISTING) }
				Files.move(part, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
			}
			val path = Configuration.LIBRARY_PATH
			val was = path.get()
			path.set(if (was.isNullOrEmpty()) dir.toString() else dir.toString() + File.pathSeparator + was)
			try {
				mdb_version(null as IntBuffer?, null, null)
			} finally {
				path.set(was)
			}
			natives = true
		}
	}
}
