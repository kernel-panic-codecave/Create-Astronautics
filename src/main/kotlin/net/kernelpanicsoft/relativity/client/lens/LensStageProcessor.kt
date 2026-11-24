package net.kernelpanicsoft.relativity.client.lens

import foundry.veil.api.client.render.shader.processor.ShaderImportProcessor
import foundry.veil.api.client.render.shader.processor.ShaderPreProcessor
import foundry.veil.platform.VeilEventPlatform
import io.github.ocelot.glslprocessor.api.node.GlslTree
import net.kernelpanicsoft.relativity.CreateRelativity
import net.minecraft.resources.ResourceLocation

/**
 * The lens's part in Veil's shader processing (added to its chain with VeilAddShaderPreProcessorsEvent, so it runs
 * wherever Veil processes shaders, with every other mod's processors): the lens's own stage sources
 * (StageFiles' ids, create_relativity:shaders/stages/...) get their `#include <namespace:path>` lines resolved, by
 * Veil's own include (resolved and de-duplicated as Veil does). Veil's chain for vanilla shaders, which the stages go
 * through, resolves includes only inside injections, not in the source itself: so each stage file declares what it
 * needs itself, as any Veil shader would. Everything else passes through untouched.
 */
object LensStageProcessor : ShaderPreProcessor {
	private const val INCLUDE = "#include "

	override fun modify(ctx: ShaderPreProcessor.Context, tree: GlslTree) {
		val name = ctx.name() ?: return
		if (name.namespace != CreateRelativity.MOD_ID || !name.path.startsWith("shaders/stages/") || !ctx.isSourceFile) return
		val directives = tree.directives
		val includes = directives.filter { it.startsWith(INCLUDE) }
		// (In reverse: each goes in at the top, so the first listed ends up first.)
		for (directive in includes.asReversed()) {
			val id = ShaderImportProcessor.sanitizeLocation(directive.removePrefix(INCLUDE).trim())
			ctx.include(tree, ResourceLocation.parse(id), ShaderPreProcessor.IncludeOverloadStrategy.SOURCE)
		}
		directives.removeAll(includes)
	}

	/** Adds it to Veil's chain (at mod construction). */
	fun register() {
		VeilEventPlatform.INSTANCE.onVeilAddShaderProcessors { _, registry -> registry.addPreprocessor(this, false) }
	}
}
