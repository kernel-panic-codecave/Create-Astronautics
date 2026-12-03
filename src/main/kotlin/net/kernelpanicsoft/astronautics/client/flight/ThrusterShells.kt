package net.kernelpanicsoft.astronautics.client.flight

import foundry.veil.api.flare.data.model.FlareBakedQuad
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexFormat
import foundry.veil.api.client.render.vertex.VertexArray
import foundry.veil.api.flare.model.BakedShell
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.packs.resources.ResourceManager
import net.minecraft.server.packs.resources.SimplePreparableReloadListener
import net.minecraft.util.profiling.ProfilerFiller
import org.joml.Vector3f
import org.lwjgl.opengl.GL15
import org.lwjgl.opengl.GL43
import org.lwjgl.opengl.GL45
import org.lwjgl.system.MemoryUtil
import java.lang.reflect.Field

/**
 * Thrusters' Flare shells from low-poly OBJ files (`assets/<ns>/flare/obj/<model>/<part>.obj`, by
 * src/main/models/flare/thruster_obj.py; Flare reads only its own box-element shells): each part's shell, by
 * `<ns>:<model>/<part>`, the id its templates name (FlareThrusterAssets), given them as shell overrides
 * (ThrusterRenderer). Each face flat-shaded (its normal from its corners: they're low-poly), quads as they are, other
 * polygons as fans of triangles (each a quad with a corner twice: Flare draws quads).
 */
object ThrusterShells : SimplePreparableReloadListener<Map<ResourceLocation, List<FloatArray>>>() {
	@Volatile
	var shells: Map<ResourceLocation, BakedShell> = emptyMap()
		private set

	private const val ROOT = "flare/obj"

	override fun prepare(resources: ResourceManager, profiler: ProfilerFiller): Map<ResourceLocation, List<FloatArray>> {
		val result = HashMap<ResourceLocation, List<FloatArray>>()
		for ((location, resource) in resources.listResources(ROOT) { it.path.endsWith(".obj") }) {
			val id = ResourceLocation.fromNamespaceAndPath(location.namespace, location.path.removePrefix("$ROOT/").removeSuffix(".obj"))
			try {
				result[id] = resource.openAsReader().use { quads(it.readLines()) }
			} catch (e: Exception) {
				CreateAstronautics.LOGGER.error("Couldn't read thruster shell {}", location, e)
			}
		}
		return result
	}

	override fun apply(prepared: Map<ResourceLocation, List<FloatArray>>, resources: ResourceManager, profiler: ProfilerFiller) {
		val old = shells
		shells = prepared.mapValues { (_, quads) -> ObjShell(quads.map(::FlareBakedQuad)) }
		old.values.forEach { it.free() }
		CreateAstronautics.LOGGER.info("Loaded {} thruster shells", shells.size)
	}

	/**
	 * A shell drawn from its own index buffer (two triangles a quad), not the game's shared one for quads: Flare's
	 * vertex arrays keep that one, of 16-bit indices, and Veil's binding of another didn't reach the array (all came
	 * out bound to the shared buffer), so they drew scrambled or not at all. Made and attached by name (direct state
	 * access), whatever's bound; Veil's link to the shared buffer cleared so it never puts it back. The vertices too:
	 * buffers bound through the game's state cache here (out of step with GL's, something binding round it) got the
	 * data meant for others.
	 */
	private class ObjShell(private val quads: List<FlareBakedQuad>) : BakedShell {
		private var array: VertexArray? = null
		private var indexBuffer = 0

		override fun getQuads(): Collection<FlareBakedQuad> = quads

		override fun getVertexArray(): VertexArray = array ?: VertexArray.create().also { created ->
			val builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK)
			for (quad in quads) quad.putBakedQuadInto(builder)
			// (The layout by Veil; the data written into the array's own buffer by name after, as the indices are: Veil's
			// upload through the bound buffer landed elsewhere, the buffer left holding nothing of it.)
			val mesh = builder.buildOrThrow()
			val source = mesh.vertexBuffer()
			val vertices = MemoryUtil.memAlloc(source.remaining())
			MemoryUtil.memCopy(source, vertices)
			created.upload(mesh, VertexArray.DrawUsage.STATIC)
			try {
				val binding = GL45.glGetVertexArrayIndexedi(created.id, 0, GL43.GL_VERTEX_ATTRIB_BINDING)
				GL45.glNamedBufferData(GL45.glGetVertexArrayIndexedi(created.id, binding, GL43.GL_VERTEX_BINDING_BUFFER), vertices, GL15.GL_STATIC_DRAW)
			} finally {
				MemoryUtil.memFree(vertices)
			}
			val indices = MemoryUtil.memAlloc(quads.size * 6 * Int.SIZE_BYTES)
			try {
				for (q in quads.indices) for (corner in intArrayOf(0, 1, 2, 2, 3, 0)) indices.putInt(q * 4 + corner)
				indices.flip()
				indexBuffer = GL45.glCreateBuffers()
				GL45.glNamedBufferData(indexBuffer, indices, GL15.GL_STATIC_DRAW)
			} finally {
				MemoryUtil.memFree(indices)
			}
			GL45.glVertexArrayElementBuffer(created.id, indexBuffer)
			SHARED_INDICES.set(created, null)
			created.setIndexCount(quads.size * 6, VertexArray.IndexType.INT)
			array = created
		}

		override fun free() {
			array?.free()
			array = null
			if (indexBuffer != 0) GL15.glDeleteBuffers(indexBuffer)
			indexBuffer = 0
		}

		private companion object {
			/** VertexArray's link to the game's shared index buffer (re-bound when its index type changes). */
			val SHARED_INDICES: Field = VertexArray::class.java.getDeclaredField("indexBuffer").apply { isAccessible = true }
		}
	}

	/** An OBJ's faces as Flare quads' vertex data (per corner: position, normal, uv). */
	private fun quads(lines: List<String>): List<FloatArray> {
		val positions = ArrayList<Vector3f>()
		val uvs = ArrayList<FloatArray>()
		val quads = ArrayList<FloatArray>()
		for (line in lines) {
			val parts = line.trim().split(Regex("\\s+"))
			when (parts[0]) {
				"v" -> positions += Vector3f(parts[1].toFloat(), parts[2].toFloat(), parts[3].toFloat())
				"vt" -> uvs += floatArrayOf(parts[1].toFloat(), parts.getOrNull(2)?.toFloat() ?: 0f)
				"f" -> {
					val corners = parts.drop(1).map { corner ->
						val index = corner.split('/')
						fun at(i: Int, size: Int) = index.getOrNull(i)?.takeIf { it.isNotEmpty() }?.toInt()?.let { if (it < 0) size + it else it - 1 }
						Pair(at(0, positions.size)!!, at(1, uvs.size))
					}
					if (corners.size == 4) quads += quad(corners, positions, uvs)
					else for (k in 1 until corners.size - 1) quads += quad(listOf(corners[0], corners[k], corners[k + 1], corners[k + 1]), positions, uvs)
				}
			}
		}
		return quads
	}

	private fun quad(corners: List<Pair<Int, Int?>>, positions: List<Vector3f>, uvs: List<FloatArray>): FloatArray {
		val p = corners.map { positions[it.first] }
		// (The face's normal: across its diagonals, so a quad with a corner twice still has one.)
		val normal = Vector3f(p[2]).sub(p[0]).cross(Vector3f(p[3]).sub(p[1]))
		if (normal.lengthSquared() < 1e-12f) normal.set(Vector3f(p[1]).sub(p[0]).cross(Vector3f(p[2]).sub(p[0])))
		normal.normalize()
		val data = FloatArray(32)
		for ((i, corner) in corners.withIndex()) {
			val uv = corner.second?.let { uvs[it] } ?: floatArrayOf(0f, 0f)
			val v = positions[corner.first]
			floatArrayOf(v.x, v.y, v.z, normal.x, normal.y, normal.z, uv[0], uv[1]).copyInto(data, i * 8)
		}
		return data
	}
}
