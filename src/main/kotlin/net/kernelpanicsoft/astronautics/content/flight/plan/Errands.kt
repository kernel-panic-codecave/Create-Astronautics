package net.kernelpanicsoft.astronautics.content.flight.plan

import dev.ryanhcode.sable.sublevel.ServerSubLevel
import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.archie.networking.ServerboundPacket
import net.kernelpanicsoft.astronautics.content.flight.PilotInput
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.map.Gps
import net.kernelpanicsoft.astronautics.map.ShipOwners
import net.kernelpanicsoft.astronautics.network.UuidSerializer
import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.space.Elsewhere
import net.kernelpanicsoft.astronautics.space.FarShips
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.throat.Throats
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.core.registries.Registries
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import org.joml.Vector3d
import java.util.UUID
import kotlin.math.sqrt

/**
 * Ships sent to people and other ships (docs/space.md: GPS, the autopilot): to come alongside a ship in space, or to land beside whoever, or whatever, is on
 * a planet, by where GPS has them; then after them as they go, till it's nearly down. Only to those the sender may know the places of ([Gps.together],
 * [ShipOwners.shows]), for as long as they may.
 */
object Errands {
	/** From a player by a ship: the one of the computer at [pos] is to go to [to], a player or a ship. */
	@Serializable
	data class Send(val pos: Long, @Serializable(with = UuidSerializer::class) val to: UUID) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			val at = BlockPos.of(pos)
			if (FlightComputers.reaches(player, at)) send(player, player.serverLevel(), at, to)?.let { player.displayClientMessage(it, true) }
		}
	}

	/** Where someone or something is: aboard (or itself) [ship] in space, or on the ground of [body] of [star]'s at [land]. */
	private class There(val ship: UUID?, val star: Long = 0L, val body: String = "", val land: List<Double> = emptyList())

	/** How often one on its way to somebody has their place looked at again (ticks), and how far they've to have gone (blocks). */
	private const val LOOKS = 100L
	private const val MOVED = 30.0

	/** How far clear of whoever it's landed beside it is (blocks, past the sizes of both). */
	private const val CLEAR = 16.0

	/** The ship of the computer at [pos] sent to [to] by [player]; what's against it, if anything. */
	fun send(player: ServerPlayer, level: ServerLevel, pos: BlockPos, to: UUID): Component? {
		val ship = PilotInput.shipAt(level, pos)?.takeIf { it != to } ?: return null
		val there = find(player, to, ship) ?: return Component.translatable("message.astronautics.computer.unknown")
		if (there.ship != null) return if (there.ship == ship) Component.translatable("message.astronautics.computer.aboard") else FlightComputers.meet(level, pos, there.ship)
		return FlightComputers.go(level, pos, there.star, there.body, 0.0, there.land, Goal.Beside(to, player.uuid))
	}

	/** [plan] of [ship], on its way to somebody, by where they are now; the same while that's hardly changed, or isn't to be known. */
	fun follow(level: ServerLevel, ship: ServerSubLevel, plan: FlightPlan): FlightPlan {
		val goal = plan.goal ?: return plan
		val beside = goal.beside ?: return plan
		val land = goal.land ?: return plan
		if ((level.gameTime + ship.uniqueId.hashCode()) % LOOKS != 0L) return plan
		val by = level.server.playerList.getPlayer(beside.by) ?: return plan
		val there = find(by, beside.who, ship.uniqueId)?.takeIf { it.ship == null && it.star == plan.star && it.body == goal.body } ?: return plan
		val galaxy = GalaxyWorld.of(level.server)
		val body = SystemDimensions.play(galaxy.system(galaxy.star(plan.star) ?: return plan)).body(goal.body) ?: return plan
		if (sqrt((0..2).sumOf { (there.land[it] - land[it]).let { d -> d * d } }) * SphereFrames.trueRadius(body) < MOVED) return plan
		return plan.with(plan.star, plan.burns, goal.copy(land = there.land), plan.before)
	}

	/** Where [id] is as [player] may know, for [ship] to go to; null if they mayn't, or it's nowhere one can. */
	private fun find(player: ServerPlayer, id: UUID, ship: UUID): There? {
		val server = player.server
		val known = FarShips.data(server).known
		fun level(ship: UUID) = known.entries.firstOrNull { ship in it.value.by }
		val other = server.playerList.getPlayer(id)
		val key = if (other != null) other.level().dimension() else level(id)?.key ?: return null
		if (if (other != null) !Gps.together(player, id, other.scoreboardName) else !ShipOwners.shows(player, id)) return null
		if (LocalFrames.frame(server, key) != null) {
			if (other == null) return There(id)
			return Throats.shipOf(other)?.uniqueId?.takeIf { ShipOwners.shows(player, it) }?.let(::There)
		}
		// (On the ground: just there, or only about, as its satellites have it.)
		val mark = Gps.find(player, id) ?: return null
		val galaxy = GalaxyWorld.of(server)
		val at = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(mark.level))
		val (star, found) = PlanetSurfaces.bodyOf(galaxy, at) ?: return null
		val play = SystemDimensions.play(galaxy.system(galaxy.star(star) ?: return null))
		val body: PlayBody = play.body(found.path) ?: return null
		val sea = known[at]?.sea ?: other?.level()?.seaLevel ?: return null
		val clear = if (mark.rough > 0.0) 0.0 else CLEAR + listOfNotNull(id, ship).sumOf { level(it)?.value?.by?.get(it)?.size ?: 0.0 }
		val t = LocalFrames.now(server)
		val place = Elsewhere.of(galaxy, { LocalFrames.frame(server, it) }, at, sea, Vector3d(mark.x + clear, sea.toDouble(), mark.z), t) ?: return null
		val middle = DoubleArray(3).also { play.position(body, t, it) }
		val out = DoubleArray(3) { place.at[it] - middle[it] }
		val far = sqrt(out.sumOf { it * it })
		return There(null, star, body.path, GlobeChart.toPlanet(DoubleArray(3) { out[it] / far }, SphereFrames.spin(play, body, t)).toList())
	}
}
