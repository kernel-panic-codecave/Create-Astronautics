package net.kernelpanicsoft.astronautics.space

import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.Level
import net.minecraft.world.level.saveddata.SavedData
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.server.ServerStartedEvent
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent

/**
 * The one clock everything in space goes by (docs/space.md: day and night by place): planets' turning, moons, orbits on
 * their rails. The game's time and what's been warped past it ([Data.extra]), so it can run fast ([rate]) while blocks
 * and creatures keep their own time. Either side's: the server's kept with the world, clients told it.
 */
object SpaceClock {
	/** How far it's ahead of the game's time (ticks), kept with the world. */
	private class Data(var extra: Double = 0.0, var begun: Boolean = false) : SavedData() {
		override fun save(tag: CompoundTag, registries: HolderLookup.Provider): CompoundTag = tag.apply { putDouble("Extra", extra); putBoolean("Begun", begun) }
	}

	private val FACTORY = SavedData.Factory(::Data, { tag, _ -> Data(tag.getDouble("Extra"), tag.getBoolean("Begun")) }, null)

	/** The server's, found once for each server (asked many times a tick, and off its thread). */
	@Volatile
	private var kept: Pair<MinecraftServer, Data>? = null

	private fun data(server: MinecraftServer): Data {
		kept?.let { (of, data) -> if (of === server) return data }
		return server.overworld().dataStorage.computeIfAbsent(FACTORY, "astronautics_clock").also { kept = server to it }
	}

	/** How many ticks it goes on by each of the game's, over the one (0: as the game's time). The server's. */
	@Volatile
	var rate = 0.0
		private set

	/** The clock as the server last told it (the client's). */
	@Volatile
	private var told = Told(0.0, 0.0)

	/** To clients: how far it's ahead, and how fast it's running ([rate]). */
	@Serializable
	data class Told(val extra: Double, val rate: Double) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) {
			told = this
		}
	}

	/** Play time (seconds) as it is in [level], [partialTick] into its tick: a ship's on its journey may be ahead ([LocalFrames.Frame.own]). */
	fun seconds(level: Level, partialTick: Float = 0f): Double = LocalFrames.own(level, everyones(level, partialTick))

	/** Everyone's play time (seconds), [partialTick] into [level]'s tick. */
	fun everyones(level: Level, partialTick: Float = 0f): Double {
		val (extra, rate) = if (level is ServerLevel) data(level.server).extra to rate else told.extra to told.rate
		return (level.gameTime + extra + partialTick * (1.0 + rate)) / 20.0
	}

	/** Play time now (seconds) on [server]. */
	fun now(server: MinecraftServer): Double = everyones(server.overworld())

	/** Runs it [rate] ticks a tick faster than the game's time from here on (0: as the game's). */
	fun run(server: MinecraftServer, rate: Double) {
		if (rate == this.rate) return
		this.rate = rate
		tell(server)
	}

	/** Moves it on by [ticks] at once (/time, a new world's morning). */
	fun skip(server: MinecraftServer, ticks: Double) {
		data(server).run {
			extra += ticks
			setDirty()
		}
		tell(server)
	}

	/** The hour a new world begins at (the game's /time set day). */
	private const val MORNING = 1000L

	private fun tell(server: MinecraftServer) = AstronauticsNetwork.toPlayers(server.playerList.players, Told(data(server).extra, rate))

	fun init() {
		// (Moved on before anything ticks, so all of a tick has one time.)
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Pre> { if (rate != 0.0) skip(it.server, rate) }
		// (A new world begins in its spawn's morning.)
		NeoForge.EVENT_BUS.addListener<ServerStartedEvent> { event ->
			val overworld = event.server.overworld()
			val data = data(event.server)
			if (data.begun) return@addListener
			data.begun = true
			data.setDirty()
			val spawn = overworld.sharedSpawnPos
			if (overworld.gameTime < 20L) LocalTime.set(overworld, spawn.x.toDouble(), spawn.z.toDouble(), MORNING)
		}
		NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerLoggedInEvent> { event ->
			(event.entity as? ServerPlayer)?.let { AstronauticsNetwork.toPlayer(it, Told(data(it.server).extra, rate)) }
		}
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> {
			kept = null
			rate = 0.0
			told = Told(0.0, 0.0)
		}
	}
}
