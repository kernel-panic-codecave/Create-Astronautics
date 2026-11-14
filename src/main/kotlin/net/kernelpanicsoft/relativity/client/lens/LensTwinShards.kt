package net.kernelpanicsoft.relativity.client.lens

import com.mojang.blaze3d.vertex.VertexFormat
import foundry.veil.api.client.registry.RenderTypeShardRegistry
import net.minecraft.client.renderer.RenderStateShard
import net.minecraft.client.renderer.RenderType
import java.util.function.Predicate

/**
 * Registers LensTwins' shards with Veil (RenderTypeShardRegistry), on the render types with a shader drawn as
 * triangles. (A composite render type and its shader state are reached through the access transformer:
 * META-INF/accesstransformer.cfg.)
 */
object LensTwinShards {
	/** [tessellated] on those drawn as plain triangles (quads and lines are), [plain] on those drawn as strips or fans. */
	@JvmStatic
	fun register(tessellated: RenderStateShard, plain: RenderStateShard) {
		RenderTypeShardRegistry.addGenericShard(Predicate { type -> hasShader(type) && plainTriangles(type.mode()) }, tessellated)
		RenderTypeShardRegistry.addGenericShard(Predicate { type -> hasShader(type) && triangles(type.mode()) && !plainTriangles(type.mode()) }, plain)
	}

	private fun hasShader(type: RenderType.CompositeRenderType): Boolean = type.state().shaderState.shader.isPresent

	/** Whether [mode] draws triangles (a geometry stage takes it): all but true lines and points. */
	private fun triangles(mode: VertexFormat.Mode): Boolean =
		mode != VertexFormat.Mode.DEBUG_LINES && mode != VertexFormat.Mode.DEBUG_LINE_STRIP

	/** Whether [mode] draws plain triangles (patches of three). Quads and lines are drawn as such. */
	private fun plainTriangles(mode: VertexFormat.Mode): Boolean =
		mode == VertexFormat.Mode.QUADS || mode == VertexFormat.Mode.TRIANGLES || mode == VertexFormat.Mode.LINES
}
