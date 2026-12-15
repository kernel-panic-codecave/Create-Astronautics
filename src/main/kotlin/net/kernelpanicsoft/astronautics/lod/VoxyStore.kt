package net.kernelpanicsoft.astronautics.lod

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.kernelpanicsoft.astronautics.CreateAstronautics
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

/**
 * A level's LOD kept on disk where and as Voxy keeps it (so it opens it, installed later; and we its): under a base
 * folder (a world's `voxy/`, or `.voxy/saves/<server>/` for one played on a server), a folder a level
 * ([worldId]: its seed and name hashed), its database in `storage/`; which database and compression the base's
 * `config.json` says (made, LMDB and zstd, if there's none).
 *
 * Never opened while Voxy's loaded (it keeps its own, locked, and holds what's in it in memory): the caller's to see to.
 */
class VoxyStore private constructor(val backend: VoxyBackend, val codec: VoxyFormat.Codec, val dir: Path) : AutoCloseable {
	/** Its id table, kept up as entries are added. */
	val mapper = VoxyMapper { key, value -> backend.putMapping(key, value) }.also { it.load(backend.mappings()) }

	/** Section [id] as kept (null if it isn't, or it's not [id]'s: Voxy's rule, a section under another's name is dropped). */
	fun read(id: Long): VoxyFormat.Read? {
		val stored = backend.get(id) ?: return null
		val read = runCatching { VoxyFormat.deserialize(codec.decompress(stored)) }.getOrNull()
		if (read == null || read.id != id) {
			CreateAstronautics.LOGGER.warn("Voxel LOD: section {} unreadable in {}, made again", java.lang.Long.toHexString(id), dir)
			return null
		}
		return read
	}

	fun write(id: Long, childMask: Int, voxels: LongArray) = backend.put(id, codec.compress(VoxyFormat.serialize(id, childMask, voxels)))

	/** Sections (name, child mask, voxels) written together (one transaction). */
	fun writeAll(sections: List<Triple<Long, Int, LongArray>>) =
		backend.putAll(sections.map { (id, mask, voxels) -> id to codec.compress(VoxyFormat.serialize(id, mask, voxels)) })

	fun flush() = backend.flush()

	override fun close() = backend.close()

	companion object {
		/** The config a store's made with: Voxy's own way to keep one in LMDB, compressed with zstd. */
		private const val LMDB_CONFIG = """{
  "version": 1,
  "disabled": false,
  "sectionStorageConfig": {
    "TYPE": "Serializer",
    "storage": {
      "TYPE": "CompressionAdaptor",
      "compressor": {
        "TYPE": "ZSTD",
        "compressionLevel": 1
      },
      "delegate": {
        "TYPE": "LMDB"
      }
    }
  }
}"""

		/**
		 * The folder a level's kept in under its base: the first 16 bytes (hex) of a SHA-256 of its biome seed (the
		 * hashed one the client has) in decimal then its key as written (`ResourceKey[minecraft:dimension / <name>]`).
		 */
		fun worldId(biomeSeed: Long, dimensionKey: String): String {
			val hash = MessageDigest.getInstance("SHA-256").digest((biomeSeed.toString() + dimensionKey).toByteArray(Charsets.UTF_8))
			return hash.copyOf(16).joinToString("") { "%02x".format(it) }
		}

		/**
		 * The store for [worldId] under [base], opened (made if it isn't, with the base's config written if it's got
		 * none); null if its config asks for what we don't keep (anything but LMDB or RocksDB under one compressor).
		 */
		fun open(base: Path, worldId: String): VoxyStore? {
			val config = base.resolve("config.json")
			if (!Files.exists(config)) {
				Files.createDirectories(base)
				Files.writeString(config, LMDB_CONFIG)
			}
			val (codec, backend) = choice(runCatching { JsonParser.parseString(Files.readString(config)).asJsonObject }.getOrNull())
				?: run {
					CreateAstronautics.LOGGER.warn("Voxel LOD: {} asks for a store we don't keep; kept in memory only", config)
					return null
				}
			val dir = base.resolve(worldId).resolve("storage")
			return VoxyStore(if (backend == "LMDB") VoxyBackend.Lmdb(dir) else VoxyBackend.Rocks(dir), codec, dir)
		}

		/** What a config asks for: its compression and database (only Voxy's plain chain of serializer, compressor, database). */
		private fun choice(json: JsonObject?): Pair<VoxyFormat.Codec, String>? {
			// (As Voxy reads it: another version, or none, is its default, RocksDB under zstd.)
			if (json == null || json.get("version")?.asInt != 1 || json.get("sectionStorageConfig")?.isJsonObject != true)
				return VoxyFormat.Codec.ZSTD to "RocksDB"
			val serializer = json.getAsJsonObject("sectionStorageConfig")
			if (serializer.type() != "Serializer") return null
			val adaptor = serializer.getAsJsonObject("storage") ?: return null
			if (adaptor.type() != "CompressionAdaptor") return null
			val codec = when (adaptor.getAsJsonObject("compressor")?.type()) { "ZSTD" -> VoxyFormat.Codec.ZSTD; "LZ4" -> VoxyFormat.Codec.LZ4; else -> return null }
			val backend = adaptor.getAsJsonObject("delegate")?.type()?.takeIf { it == "LMDB" || it == "RocksDB" } ?: return null
			return codec to backend
		}

		private fun JsonObject.type(): String? = get("TYPE")?.takeIf { it.isJsonPrimitive }?.asString
	}
}
