package net.kernelpanicsoft.astronautics.content.krasnikov

import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.network.UuidSerializer
import net.kernelpanicsoft.astronautics.spacetime.Cubic
import net.kernelpanicsoft.astronautics.spacetime.KrasnikovTube
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.neoforged.neoforge.event.tick.LevelTickEvent
import org.joml.Vector3d
import org.joml.Vector3dc
import java.util.UUID
import java.util.WeakHashMap

/**
 * The server's Krasnikov tubes, sent to the clients in each level: a tube follows its train's route, and only the
 * server's trains know their routes (a client's copy of a train has no destination), so a client can't work them out
 * itself. Sent when they change (a tube forming runs out and tilts a little each tick) and every [RESEND] ticks (players
 * joining or changing levels); the client lenses and shows what it was last sent ([received]).
 */
object KrasnikovSync {
	/** A tube as sent: its train's [owner] if one runs round it, its strength, radius, curve (each cubic's four points, flat) and tilts. */
	@Serializable
	class Sent(val owner: Owner?, val k: Float, val radius: Float, val points: DoubleArray, val tilts: FloatArray) {
		@Serializable
		data class Owner(@Serializable(with = UuidSerializer::class) val train: UUID, val from: Int, val to: Int)

		fun tube(): Pair<KrasnikovTubes.Owner?, KrasnikovTube> {
			fun point(n: Int): Vector3dc = Vector3d(points[3 * n], points[3 * n + 1], points[3 * n + 2])
			val curve = List(points.size / 12) { Cubic(point(4 * it), point(4 * it + 1), point(4 * it + 2), point(4 * it + 3)) }
			return owner?.let { KrasnikovTubes.Owner(it.train, it.from, it.to) } to KrasnikovTube(curve, k.toDouble(), radius.toDouble(), tilts.map { it.toDouble() })
		}

		companion object {
			fun of(owner: KrasnikovTubes.Owner?, tube: KrasnikovTube) = Sent(
				owner?.let { Owner(it.train, it.from, it.to) }, tube.k.toFloat(), tube.radius.toFloat(),
				tube.curve.flatMap { (a, b, c, d) -> listOf(a, b, c, d) }.flatMap { listOf(it.x(), it.y(), it.z()) }.toDoubleArray(),
				FloatArray(tube.tilts.size) { tube.tilts[it].toFloat() },
			)
		}
	}

	/** To the clients in a level: its tubes (KrasnikovTubes.owned). */
	@Serializable
	data class Payload(val tubes: List<Sent>) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) {
			val level = context.minecraft.level ?: return
			received = received + (level.dimension() to tubes.map { it.tube() })
		}
	}

	/** Ticks between sends of unchanged tubes (non-empty ones; an empty list goes out once, on change). */
	private const val RESEND = 40

	/** What each level was last sent, and when. */
	private val sent = WeakHashMap<Level, Pair<List<Pair<KrasnikovTubes.Owner?, KrasnikovTube>>, Long>>()

	/** The tubes the client was last sent for each level (by dimension). */
	@Volatile
	private var received: Map<ResourceKey<Level>, List<Pair<KrasnikovTubes.Owner?, KrasnikovTube>>> = emptyMap()

	/** On the client: [level]'s tubes as last sent, each with its train where it runs round it. */
	fun received(level: Level): List<Pair<KrasnikovTubes.Owner?, KrasnikovTube>> = received[level.dimension()] ?: emptyList()

	/** Each server level's tick: its tubes out to its players if they changed (or are due again). */
	fun onLevelTick(event: LevelTickEvent.Post) {
		val level = event.level as? ServerLevel ?: return
		val tubes = KrasnikovTubes.owned(level)
		val last = sent[level]
		val tick = level.gameTime
		val changed = last == null || last.first != tubes
		if (!changed && (tubes.isEmpty() || tick - last!!.second < RESEND)) return
		sent[level] = tubes to tick
		AstronauticsNetwork.toPlayersInDimension(level, Payload(tubes.map { (owner, tube) -> Sent.of(owner, tube) }))
	}
}
