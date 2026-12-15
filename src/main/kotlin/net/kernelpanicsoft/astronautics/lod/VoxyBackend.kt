package net.kernelpanicsoft.astronautics.lod

import net.kernelpanicsoft.astronautics.CreateAstronautics
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.util.lmdb.LMDB.*
import org.lwjgl.util.lmdb.MDBEnvInfo
import org.lwjgl.util.lmdb.MDBVal
import org.rocksdb.ColumnFamilyDescriptor
import org.rocksdb.ColumnFamilyHandle
import org.rocksdb.ColumnFamilyOptions
import org.rocksdb.CompressionType
import org.rocksdb.DBOptions
import org.rocksdb.RocksDB
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * Where a store's kept: sections (stored bytes, by name) and the id table (by tagged id), as Voxy keeps them in each of
 * its two databases. One at a time: every call's made under the backend's lock.
 */
sealed interface VoxyBackend : AutoCloseable {
	fun get(id: Long): ByteArray?
	fun put(id: Long, value: ByteArray)
	/** Sections (name, stored bytes) written together: one transaction. */
	fun putAll(sections: List<Pair<Long, ByteArray>>)
	fun mappings(): List<Pair<Int, ByteArray>>
	fun putMapping(key: Int, value: ByteArray)
	fun flush()

	/**
	 * LMDB, Voxy's way: an environment in [dir] (its data.mdb and lock.mdb), two databases of integer keys (in the
	 * machine's order), world_sections and id_mapping; each write its own transaction, the map grown 32 MiB when full.
	 */
	class Lmdb(dir: Path) : VoxyBackend {
		private val env: Long
		private val sections: Int
		private val ids: Int
		private var mapSize: Long

		init {
			loadNatives()
			Files.createDirectories(dir)
			MemoryStack.stackPush().use { stack ->
				val p = stack.mallocPointer(1)
				ok(mdb_env_create(p), "create")
				env = p.get(0)
				try {
					ok(mdb_env_set_maxdbs(env, 2), "set its databases")
					ok(mdb_env_open(env, dir.toAbsolutePath().toString(), 0, 0b110_110_100), "open $dir")
					val info = MDBEnvInfo.malloc(stack)
					ok(mdb_env_info(env, info), "read its size")
					mapSize = maxOf(info.me_mapsize(), GROWTH)
					ok(mdb_env_set_mapsize(env, mapSize), "size it")
					val txn = stack.mallocPointer(1)
					ok(mdb_txn_begin(env, MemoryUtil.NULL, 0, txn), "begin")
					val dbi = stack.mallocInt(1)
					ok(mdb_dbi_open(txn.get(0), "world_sections", MDB_CREATE or MDB_INTEGERKEY, dbi), "open world_sections")
					sections = dbi.get(0)
					ok(mdb_dbi_open(txn.get(0), "id_mapping", MDB_CREATE or MDB_INTEGERKEY, dbi), "open id_mapping")
					ids = dbi.get(0)
					ok(mdb_txn_commit(txn.get(0)), "commit")
				} catch (e: Throwable) {
					mdb_env_close(env)
					throw e
				}
			}
		}

		/** Whether it's been closed: from then on, nothing's read (null) and nothing's written (its memory's gone). */
		@Volatile
		private var closed = false

		@Synchronized
		override fun get(id: Long): ByteArray? = if (closed) null else MemoryStack.stackPush().use { stack ->
			val key = MDBVal.malloc(stack).mv_data(stack.malloc(8).order(ByteOrder.nativeOrder()).putLong(0, id))
			val data = MDBVal.malloc(stack)
			val txn = stack.mallocPointer(1)
			ok(mdb_txn_begin(env, MemoryUtil.NULL, MDB_RDONLY, txn), "begin a read")
			try {
				val r = mdb_get(txn.get(0), sections, key, data)
				if (r == MDB_NOTFOUND) return null
				ok(r, "read a section")
				val out = data.mv_data() ?: return null
				ByteArray(out.remaining()).also { out.get(it) }
			} finally {
				mdb_txn_abort(txn.get(0))
			}
		}

		@Synchronized
		override fun put(id: Long, value: ByteArray) = if (closed) Unit else MemoryStack.stackPush().use { stack ->
			write(sections, stack.malloc(8).order(ByteOrder.nativeOrder()).putLong(0, id), value)
		}

		@Synchronized
		override fun putMapping(key: Int, value: ByteArray) = if (closed) Unit else MemoryStack.stackPush().use { stack ->
			write(ids, stack.malloc(4).order(ByteOrder.nativeOrder()).putInt(0, key), value)
		}

		@Synchronized
		override fun putAll(sections: List<Pair<Long, ByteArray>>) {
			if (closed || sections.isEmpty()) return
			while (true) {
				MemoryStack.stackPush().use { stack ->
					val txn = stack.mallocPointer(1)
					ok(mdb_txn_begin(env, MemoryUtil.NULL, 0, txn), "begin a write")
					val key = MDBVal.malloc(stack)
					val v = MDBVal.malloc(stack)
					val keyBytes = stack.malloc(8).order(ByteOrder.nativeOrder())
					var full = false
					for ((id, value) in sections) {
						val data = MemoryUtil.memAlloc(value.size).put(value).flip()
						try {
							key.mv_data(keyBytes.putLong(0, id))
							v.mv_data(data)
							val r = mdb_put(txn.get(0), this.sections, key, v, 0)
							if (r == MDB_MAP_FULL) { full = true; break }
							if (r != MDB_SUCCESS) { mdb_txn_abort(txn.get(0)); ok(r, "write") }
						} finally {
							MemoryUtil.memFree(data)
						}
					}
					if (full) {
						mdb_txn_abort(txn.get(0))
						mapSize += maxOf(GROWTH, sections.sumOf { it.second.size.toLong() } * 2)
						ok(mdb_env_set_mapsize(env, mapSize), "grow it")
						return@use
					}
					val c = mdb_txn_commit(txn.get(0))
					if (c == MDB_MAP_FULL) { mapSize += GROWTH; ok(mdb_env_set_mapsize(env, mapSize), "grow it"); return@use }
					ok(c, "commit a write")
					return
				}
			}
		}

		/** [value] under [keyBytes] in [dbi] (the map grown and tried again while it's full). */
		private fun write(dbi: Int, keyBytes: ByteBuffer, value: ByteArray) {
			val data = MemoryUtil.memAlloc(value.size).put(value).flip()
			try {
				MemoryStack.stackPush().use { stack ->
					val key = MDBVal.malloc(stack).mv_data(keyBytes)
					val v = MDBVal.malloc(stack)
					val txn = stack.mallocPointer(1)
					while (true) {
						v.mv_data(data)
						ok(mdb_txn_begin(env, MemoryUtil.NULL, 0, txn), "begin a write")
						val r = mdb_put(txn.get(0), dbi, key, v, 0)
						if (r == MDB_MAP_FULL) {
							mdb_txn_abort(txn.get(0))
							mapSize += GROWTH
							ok(mdb_env_set_mapsize(env, mapSize), "grow it")
							continue
						}
						if (r != MDB_SUCCESS) { mdb_txn_abort(txn.get(0)); ok(r, "write") }
						val c = mdb_txn_commit(txn.get(0))
						if (c == MDB_MAP_FULL) { mapSize += GROWTH; ok(mdb_env_set_mapsize(env, mapSize), "grow it"); continue }
						ok(c, "commit a write")
						return
					}
				}
			} finally {
				MemoryUtil.memFree(data)
			}
		}

		@Synchronized
		override fun mappings(): List<Pair<Int, ByteArray>> = if (closed) emptyList() else MemoryStack.stackPush().use { stack ->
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

		@Synchronized
		override fun flush() { if (!closed) mdb_env_sync(env, true) }

		@Synchronized
		override fun close() {
			if (closed) return
			closed = true
			mdb_env_sync(env, true)
			mdb_env_close(env)
		}

		companion object {
			private const val GROWTH = 32L shl 20

			private fun ok(r: Int, what: String) {
				if (r != MDB_SUCCESS) error("LMDB couldn't $what: ${mdb_strerror(r)} ($r)")
			}

			@Volatile
			private var natives = false

			/**
			 * LMDB's library for this machine loaded: from our jar (natives/lmdb/<os>/<arch>/) into a folder, LWJGL's
			 * library path pointed there while LMDB's bindings load (where LWJGL looks once its own classpath hasn't got
			 * it), then put back. (Not in LWJGL's own layout in our jar: that's another's natives jar's package, Voxy's.)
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
					val from = VoxyBackend::class.java.getResourceAsStream("/natives/lmdb/$os/$arch/$name")
						?: error("no LMDB library here for $os $arch")
					val part = Files.createTempFile(dir, name, ".part")
					from.use { Files.copy(it, part, StandardCopyOption.REPLACE_EXISTING) }
					Files.move(part, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
				}
				val path = org.lwjgl.system.Configuration.LIBRARY_PATH
				val was = path.get()
				path.set(if (was.isNullOrEmpty()) dir.toString() else dir.toString() + java.io.File.pathSeparator + was)
				try {
					mdb_version(null as java.nio.IntBuffer?, null, null)
				} finally {
					path.set(was)
				}
				natives = true
			}
		}
	}

	/**
	 * RocksDB, Voxy's way: a database in [dir] of three column families (default, unused; world_sections; id_mappings),
	 * its keys big-endian. (Only these three: RocksDB won't open one with families its opener doesn't name.)
	 */
	class Rocks(dir: Path) : VoxyBackend {
		private val options: DBOptions
		private val families: List<ColumnFamilyOptions>
		private val handles = ArrayList<ColumnFamilyHandle>()
		private val db: RocksDB

		init {
			RocksDB.loadLibrary()
			Files.createDirectories(dir)
			options = DBOptions().setCreateIfMissing(true).setCreateMissingColumnFamilies(true)
			val plain = ColumnFamilyOptions().setCompressionType(CompressionType.NO_COMPRESSION)
			val small = ColumnFamilyOptions().optimizeForSmallDb().setCompressionType(CompressionType.ZSTD_COMPRESSION)
			val other = ColumnFamilyOptions().optimizeForSmallDb().setCompressionType(CompressionType.ZSTD_COMPRESSION)
			families = listOf(other, plain, small)
			db = RocksDB.open(options, dir.toAbsolutePath().toString(), listOf(
				ColumnFamilyDescriptor(RocksDB.DEFAULT_COLUMN_FAMILY, other),
				ColumnFamilyDescriptor("world_sections".toByteArray(), plain),
				ColumnFamilyDescriptor("id_mappings".toByteArray(), small),
			), handles)
		}

		private fun key(id: Long) = ByteBuffer.allocate(8).putLong(id).array()

		/** Whether it's been closed: from then on, nothing's read (null) and nothing's written. */
		@Volatile
		private var closed = false

		@Synchronized
		override fun get(id: Long): ByteArray? = if (closed) null else db.get(handles[1], key(id))

		@Synchronized
		override fun put(id: Long, value: ByteArray) { if (!closed) db.put(handles[1], key(id), value) }

		@Synchronized
		override fun putMapping(key: Int, value: ByteArray) { if (!closed) db.put(handles[2], ByteBuffer.allocate(4).putInt(key).array(), value) }

		@Synchronized
		override fun putAll(sections: List<Pair<Long, ByteArray>>) {
			if (closed) return
			org.rocksdb.WriteBatch().use { batch ->
				for ((id, value) in sections) batch.put(handles[1], key(id), value)
				org.rocksdb.WriteOptions().use { db.write(it, batch) }
			}
		}

		@Synchronized
		override fun mappings(): List<Pair<Int, ByteArray>> {
			if (closed) return emptyList()
			val out = ArrayList<Pair<Int, ByteArray>>()
			db.newIterator(handles[2]).use { it.seekToFirst(); while (it.isValid) { out += ByteBuffer.wrap(it.key()).getInt() to it.value(); it.next() } }
			return out
		}

		@Synchronized
		override fun flush() { if (!closed) db.flushWal(true) }

		@Synchronized
		override fun close() {
			if (closed) return
			closed = true
			runCatching { db.flushWal(true) }.onFailure { CreateAstronautics.LOGGER.warn("Voxel LOD: RocksDB's log not flushed", it) }
			handles.forEach { it.close() }
			db.close()
			families.forEach { it.close() }
			options.close()
		}
	}
}
