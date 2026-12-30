package net.kernelpanicsoft.astronautics.world

import net.kernelpanicsoft.astronautics.mixin.compat.aeronautics.LevititeTickersAccessor
import net.kernelpanicsoft.astronautics.mixin.compat.ip_aeronautics.ShipContraptionsAccessor
import net.minecraft.server.level.ServerLevel
import net.neoforged.fml.ModList
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.server.ServerStoppedEvent

/** What other mods keep of a world that's been left is let go of, as its server stops: by any of it they'd keep all of it, some 80 MB, till the game's closed. */
object LeftWorlds {
	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> {
			if (ModList.get().isLoaded("aeronautics")) LevititeTickersAccessor.`astronautics$tickers`().keys.removeIf { it is ServerLevel }
			ShipContraptionsAccessor.`astronautics$found`().clear()
		}
	}
}
