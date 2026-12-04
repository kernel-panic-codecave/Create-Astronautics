package net.kernelpanicsoft.astronautics.client

import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.sublevel.SubLevel
import net.kernelpanicsoft.astronautics.content.flight.Flight
import net.kernelpanicsoft.astronautics.content.flight.ThrusterBlockEntity
import net.kernelpanicsoft.astronautics.content.warp.WarpCoreBlockEntity
import net.kernelpanicsoft.astronautics.content.warp.WarpDrive
import net.kernelpanicsoft.astronautics.sound.AstronauticsSounds
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.client.resources.sounds.SoundInstance
import net.minecraft.core.BlockPos
import net.minecraft.sounds.SoundEvent
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.common.NeoForge
import qouteall.imm_ptl.core.compat.sable_integration.IPSableBridge
import java.util.UUID
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Ships' sounds, worked out on the client from what it already has: each ship's thrusters by propulsion (one loop a
 * kind a ship, at its firing thrusters' throttle-weighted middle, louder and higher the harder they fire; lit and cut
 * as they start and stop), and each warp drive (spooled here as the server spools it: up to its warp over
 * [SPOOL_SECONDS], down as fast; its spool-up, its loop at warp, passing light speed, dropping out).
 *
 * In space there's no air: a ship's sounds are only heard aboard it (through its hull), not across the void.
 */
object ShipSounds {
	/** Matches ShipWarp's spool. */
	private const val SPOOL_SECONDS = 10.0

	/** How near a ship's bounds counts as aboard it (blocks). */
	private const val ABOARD = 3.0

	/** Whether the player's aboard a ship at warp now (the warp music plays while they are). */
	@Volatile
	var atWarp = false
		private set

	fun init() {
		NeoForge.EVENT_BUS.addListener<ClientTickEvent.Post> { tick() }
	}

	/** A loop that follows its source, easing to the volume and pitch it's given; stopped when told. */
	private class Loop(sound: SoundEvent, at: Vec3) : AbstractTickableSoundInstance(sound, SoundSource.BLOCKS, SoundInstance.createUnseededRandom()) {
		var targetVolume = 0f
		var targetPitch = 1f

		init {
			looping = true
			delay = 0
			volume = 0.01f
			x = at.x; y = at.y; z = at.z
		}

		fun follow(at: Vec3, volume: Float, pitch: Float) {
			x = at.x; y = at.y; z = at.z
			targetVolume = volume
			targetPitch = pitch
		}

		fun end() = stop()

		override fun tick() {
			volume += (targetVolume - volume) * 0.25f
			pitch += (targetPitch - pitch) * 0.25f
		}
	}

	private val thrusterLoops = HashMap<Pair<UUID?, String>, Loop>()

	private class Drive(var spool: Double = 0.0, var running: Boolean = false, var atWarp: Boolean = false, var loop: Loop? = null, var spooling: SoundInstance? = null)

	private val drives = HashMap<BlockPos, Drive>()
	private var lastLevel: ClientLevel? = null

	private fun tick() {
		val minecraft = Minecraft.getInstance()
		val level = minecraft.level
		val player = minecraft.player
		if (level == null || player == null || level !== lastLevel) {
			clear()
			lastLevel = level
			if (level == null || player == null) return
		}
		val space = SpaceDimensions.isSpace(level)
		thrusters(minecraft, level, player, space)
		atWarp = warp(minecraft, level, player, space)
	}

	private fun clear() {
		thrusterLoops.values.forEach { it.end() }
		thrusterLoops.clear()
		drives.values.forEach { it.loop?.end() }
		drives.clear()
		atWarp = false
	}

	/** The ship holding [pos], if any. */
	private fun shipAt(level: ClientLevel, pos: BlockPos): SubLevel? = Sable.HELPER.getContaining(level, pos)?.takeIf { !it.isRemoved }

	/** Where [pos] (maybe in a ship's plot) is in the world. */
	private fun world(level: ClientLevel, pos: BlockPos): Vec3 = Sable.HELPER.projectOutOfSubLevel(level, Vec3.atCenterOf(pos))

	/** Whether [player] can hear [ship] (or a block on no ship): anywhere with air; in space, only aboard it. */
	private fun hears(player: Player, ship: SubLevel?, space: Boolean): Boolean {
		if (!space) return true
		if (ship == null) return false
		if (Sable.HELPER.getTrackingSubLevel(player) === ship) return true
		return IPSableBridge.worldAabb(ship).inflate(ABOARD).contains(player.position())
	}

	private fun thrusters(minecraft: Minecraft, level: ClientLevel, player: Player, space: Boolean) {
		class Group(var throttle: Double = 0.0, var x: Double = 0.0, var y: Double = 0.0, var z: Double = 0.0, var count: Int = 0)

		val groups = HashMap<Pair<UUID?, String>, Group>()
		for (pos in Flight.loaded(level)) {
			val thruster = level.getBlockEntity(pos) as? ThrusterBlockEntity ?: continue
			val throttle = thruster.throttle
			if (throttle < 0.02) continue
			val ship = shipAt(level, pos)
			if (!hears(player, ship, space)) continue
			val at = world(level, pos)
			val group = groups.getOrPut(ship?.uniqueId to thruster.kind.propulsion.id) { Group() }
			group.throttle += throttle
			group.x += at.x * throttle; group.y += at.y * throttle; group.z += at.z * throttle
			group.count++
		}
		val sounds = minecraft.soundManager
		for ((key, group) in groups) {
			val at = Vec3(group.x / group.throttle, group.y / group.throttle, group.z / group.throttle)
			val kind = AstronauticsSounds.thruster(key.second)
			// (Heard farther the more there are and the harder they fire: a hydrogen rocket's loudest.)
			val loudness = when (key.second) { "hydrogen" -> 3.0; "atmospheric" -> 2.0; else -> 1.0 }
			val volume = (loudness * (0.5 + 0.5 * min(sqrt(group.throttle), 3.0) / 3.0)).toFloat()
			val pitch = (0.85 + 0.25 * group.throttle / group.count).toFloat()
			val loop = thrusterLoops[key]
			if (loop == null || !sounds.isActive(loop)) {
				if (loop == null) sounds.play(SimpleSoundInstance(kind.start.get(), SoundSource.BLOCKS, volume, pitch, SoundInstance.createUnseededRandom(), at.x, at.y, at.z))
				val made = Loop(kind.loop.get(), at)
				thrusterLoops[key] = made
				sounds.play(made)
				made.follow(at, volume, pitch)
			} else loop.follow(at, volume, pitch)
		}
		val gone = thrusterLoops.keys - groups.keys
		for (key in gone) {
			val loop = thrusterLoops.remove(key) ?: continue
			loop.end()
			sounds.play(SimpleSoundInstance(AstronauticsSounds.thruster(key.second).stop.get(), SoundSource.BLOCKS, loop.targetVolume, loop.targetPitch, SoundInstance.createUnseededRandom(), loop.x, loop.y, loop.z))
		}
	}

	/** Each drive's sounds; whether the player's aboard one at warp. */
	private fun warp(minecraft: Minecraft, level: ClientLevel, player: Player, space: Boolean): Boolean {
		val sounds = minecraft.soundManager
		val step = 1.0 / (20.0 * SPOOL_SECONDS)
		var aboardAtWarp = false
		val seen = HashSet<BlockPos>()
		for (pos in WarpDrive.loaded(level)) {
			val core = level.getBlockEntity(pos) as? WarpCoreBlockEntity ?: continue
			seen += pos
			val drive = drives.getOrPut(pos) { Drive() }
			val running = core.formed && core.speed > 0.0
			val ship = shipAt(level, pos)
			val heard = hears(player, ship, space)
			val at = world(level, pos)
			fun play(sound: SoundEvent, volume: Float = 2f): SoundInstance? =
				if (heard) SimpleSoundInstance(sound, SoundSource.BLOCKS, volume, 1f, SoundInstance.createUnseededRandom(), at.x, at.y, at.z).also { sounds.play(it) } else null
			val before = drive.spool
			val wasRunning = drive.running
			drive.running = running
			drive.spool = if (running) min(1.0, drive.spool + step) else maxOf(0.0, drive.spool - step)
			// (Starting up from rest: the spool-up, its ten seconds the drive's.)
			if (running && !wasRunning && before == 0.0) drive.spooling = play(AstronauticsSounds.WARP_SPOOL.get())
			// (Past light speed: the crack, then the loop.)
			if (drive.spool >= 1.0 && !drive.atWarp) {
				drive.atWarp = true
				play(AstronauticsSounds.WARP_ENGAGE.get(), 3f)
				drive.loop = Loop(AstronauticsSounds.WARP_LOOP.get(), at).also { sounds.play(it) }
			}
			// (Switched off: the spool-up cut short, or out of warp.)
			if (!running && wasRunning) {
				drive.spooling?.let { sounds.stop(it) }
				drive.spooling = null
				if (drive.atWarp || before > 0.5) play(AstronauticsSounds.WARP_DROP.get(), 2.5f)
				drive.atWarp = false
				drive.loop?.end()
				drive.loop = null
			}
			drive.loop?.follow(at, if (heard) 2f else 0f, 1f)
			if (drive.atWarp && heard && ship != null && (Sable.HELPER.getTrackingSubLevel(player) === ship || IPSableBridge.worldAabb(ship).inflate(ABOARD).contains(player.position()))) aboardAtWarp = true
		}
		for (pos in drives.keys - seen) drives.remove(pos)?.loop?.end()
		return aboardAtWarp
	}
}
