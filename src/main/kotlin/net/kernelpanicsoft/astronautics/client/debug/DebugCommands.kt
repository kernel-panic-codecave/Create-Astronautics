package net.kernelpanicsoft.astronautics.client.debug

import net.kernelpanicsoft.astronautics.client.galaxy.GalaxyMapScreen
import net.minecraft.commands.Commands
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent
import net.neoforged.neoforge.common.NeoForge

/**
 * The client's debug commands, under /relativitydebug: `ref` takes a reference shot of the view (physics-core's tracer,
 * per pixel: [ReferenceShot]); `galaxy` opens the galaxy's debug map ([GalaxyMapScreen]).
 */
object DebugCommands {
	fun init() {
		NeoForge.EVENT_BUS.addListener(RegisterClientCommandsEvent::class.java) { event ->
			event.dispatcher.register(
				Commands.literal("relativitydebug")
					.then(Commands.literal("ref").executes { ReferenceShot.start(); 1 })
					.then(Commands.literal("galaxy").executes { GalaxyMapScreen.open(); 1 }),
			)
		}
	}
}
