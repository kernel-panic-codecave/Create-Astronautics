package net.kernelpanicsoft.relativity.client

import net.kernelpanicsoft.relativity.client.lens.VertexLens
import net.minecraft.commands.Commands
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent
import net.neoforged.neoforge.common.NeoForge

/**
 * The client's debug commands, under /relativitydebug: `ref` takes a reference shot of the view (physics-core's tracer,
 * per pixel: [ReferenceShot]); `wire` toggles the level drawn as wireframe ([VertexLens.wireframe]).
 */
object DebugCommands {
	fun init() {
		NeoForge.EVENT_BUS.addListener(RegisterClientCommandsEvent::class.java) { event ->
			event.dispatcher.register(
				Commands.literal("relativitydebug")
					.then(Commands.literal("ref").executes { ReferenceShot.start(); 1 })
					.then(Commands.literal("wire").executes {
						VertexLens.wireframe = !VertexLens.wireframe
						1
					}),
			)
		}
	}
}
