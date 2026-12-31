package net.kernelpanicsoft.astronautics.map

import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.archie.networking.ServerboundPacket
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.content.survey.SatelliteBlocks.Someone
import net.kernelpanicsoft.astronautics.map.Satellites.Access
import net.kernelpanicsoft.astronautics.map.Satellites.Kind
import net.kernelpanicsoft.astronautics.map.Satellites.Satellite
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.network.UuidSerializer
import net.kernelpanicsoft.astronautics.physics.galaxy.Constellation
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.space.FarShips
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.ShipOrbits
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.saveddata.SavedData
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.tick.ServerTickEvent
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Satellites planned together (docs/space.md: the satellite planner): where each of a [Constellation] is to be round its world, made on the system's map
 * (client/map/ConstellationView) and kept with the world. A place in one is filled while a satellite of its kind goes round there; its maker's are set as it says as they come to theirs, all
 * alike, and again whenever that's changed: who has them, and the plan too.
 */
object Constellations {
	/** One: of [kind], its satellites for [access] and the [chosen], round planet [path] of [star]'s, all begun at play time [begun]; its shape as a [Constellation]'s. */
	@Serializable
	data class Plan(@Serializable(with = UuidSerializer::class) val id: UUID, val kind: Kind, val star: Long, val path: String, val begun: Double,
			val count: Int, val planes: Int, val shift: Int, val tilt: Double, val radius: Double, val spread: Double, val turned: Double,
			val access: Access = Access.CHOSEN, val chosen: List<Someone> = emptyList()) {
		val shape get() = Constellation(count, planes, shift, tilt, radius, spread, turned)

		constructor(id: UUID, kind: Kind, star: Long, path: String, begun: Double, it: Constellation, access: Access, chosen: List<Someone>) : this(id, kind, star, path, begun, it.count, it.planes, it.shift, it.tilt, it.radius, it.spread, it.turned, access, chosen)
	}

	private class Kept(val plan: Plan, val owner: UUID, val ownerName: String)

	private class Data : SavedData() {
		val all = LinkedHashMap<UUID, Kept>()

		override fun save(tag: CompoundTag, registries: HolderLookup.Provider): CompoundTag {
			tag.put("Plans", ListTag().apply {
				for (each in all.values) add(CompoundTag().apply {
					val it = each.plan
					putUUID("Id", it.id); putUUID("Owner", each.owner); putString("OwnerName", each.ownerName); putString("Kind", it.kind.name)
					putLong("Star", it.star); putString("Path", it.path); putDouble("Begun", it.begun)
					putInt("Count", it.count); putInt("Planes", it.planes); putInt("Shift", it.shift)
					putDouble("Tilt", it.tilt); putDouble("Radius", it.radius); putDouble("Spread", it.spread); putDouble("Turned", it.turned)
					putString("Access", it.access.name)
					put("Chosen", ListTag().apply { for (who in it.chosen) add(CompoundTag().apply { putUUID("Id", who.id); putString("Name", who.name) }) })
				})
			})
			return tag
		}

		companion object {
			fun load(tag: CompoundTag, registries: HolderLookup.Provider) = Data().apply {
				for (each in tag.getList("Plans", Tag.TAG_COMPOUND.toInt())) (each as CompoundTag).let {
					val plan = Plan(it.getUUID("Id"), Kind.valueOf(it.getString("Kind")), it.getLong("Star"), it.getString("Path"), it.getDouble("Begun"),
						it.getInt("Count"), it.getInt("Planes"), it.getInt("Shift"), it.getDouble("Tilt"), it.getDouble("Radius"), it.getDouble("Spread"), it.getDouble("Turned"),
						Access.valueOf(it.getString("Access")), it.getList("Chosen", Tag.TAG_COMPOUND.toInt()).map { who -> (who as CompoundTag).let { w -> Someone(w.getUUID("Id"), w.getString("Name")) } })
					all[plan.id] = Kept(plan, it.getUUID("Owner"), it.getString("OwnerName"))
				}
			}
		}
	}

	private val FACTORY = SavedData.Factory(::Data, Data::load, null)
	private fun data(server: MinecraftServer): Data = server.overworld().dataStorage.computeIfAbsent(FACTORY, "astronautics_constellations")

	/** The most one player may keep. */
	private const val MOST = 32

	/** How far from its place a satellite may be and fill it: round (radians), and up (of how far out it is). */
	private const val OFF = 0.1
	private const val HIGH = 0.03

	private const val EVERY = 40

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { if (it.server.tickCount % EVERY == 0) tick(it.server) }
	}

	/** Each one's maker's satellites that have come to a place in it, and aren't another's, made its own. */
	private fun tick(server: MinecraftServer) {
		val plans = data(server).all
		val satellites = Satellites.data(server)
		for (each in satellites.satellites.values) if (each.plan != null && !plans.containsKey(each.plan)) { each.plan = null; satellites.setDirty() }
		for (it in plans.values) filled(server, it.plan) { each -> each.owner == it.owner && each.plan == null }.values.forEach { each -> each.plan = it.plan.id; set(server, each, it.plan) }
	}

	private fun set(server: MinecraftServer, satellite: Satellite, plan: Plan) {
		satellite.access = plan.access
		satellite.chosen = plan.chosen.associate { it.id to it.name }
		Satellites.data(server).setDirty()
	}

	/** Who satellite [id] is for, by the constellation it's one of; null if it's in none. */
	fun settings(server: MinecraftServer, id: UUID): Pair<Access, Map<UUID, String>>? =
		Satellites.data(server).satellites[id]?.plan?.let { data(server).all[it] }?.plan?.let { it.access to it.chosen.associate { who -> who.id to who.name } }

	private fun has(player: ServerPlayer, it: Kept): Boolean = Satellites.has(player.server, it.owner, it.ownerName, it.plan.access, it.plan.chosen.map { who -> who.id }, player.uuid, player.scoreboardName)

	/** Which of [plan]'s places are filled, by which of the satellites that are [any]. */
	private fun filled(server: MinecraftServer, plan: Plan, any: (Satellite) -> Boolean): Map<Int, Satellite> {
		val galaxy = GalaxyWorld.of(server)
		val play = SystemDimensions.play(galaxy.system(galaxy.star(plan.star) ?: return emptyMap()))
		val body = play.body(plan.path) ?: return emptyMap()
		val now = LocalFrames.now(server)
		val at = Satellites.data(server).satellites.values.filter { it.kind == plan.kind && it.over == Satellites.Planet(plan.star, plan.path) && any(it) }.mapNotNull { each ->
			val (level, ships) = FarShips.data(server).known.entries.firstOrNull { each.ship in it.value.by } ?: return@mapNotNull null
			ShipOrbits.find(server, level, ships.sea, ships.by.getValue(each.ship!!), now)?.second?.let { each to it.r }
		}.toMutableList()
		val filled = LinkedHashMap<Int, Satellite>()
		val way = DoubleArray(3)
		val shape = plan.shape
		for (n in 0 until plan.count) {
			shape.way(n, shape.gone(body.gm, now - plan.begun), way)
			val it = at.firstOrNull { (_, r) ->
				val far = sqrt(r.sumOf { it * it })
				abs(far / plan.radius - 1.0) < HIGH && (0..2).sumOf { k -> r[k] * way[k] } / far > cos(OFF)
			} ?: continue
			at -= it
			filled[n] = it.first
		}
		return filled
	}

	/** Whether [it]'s one there could be round [body]: nothing a player's sent may be taken as it comes. */
	private fun sound(it: Plan, body: PlayBody): Boolean = it.count in 1..Constellation.MOST && it.planes in 1..it.count && it.count % it.planes == 0 && it.shift in 0 until it.planes &&
		listOf(it.begun, it.tilt, it.radius, it.spread, it.turned).all(Double::isFinite) && it.radius > body.radius && it.radius < body.reach && abs(it.tilt) <= PI

	/** One as it's told: whether it's the player's own, whose it is, and which places are filled. */
	@Serializable
	data class Shown(val plan: Plan, val mine: Boolean, val owner: String, val filled: List<Int>)

	/** To the server: which are there in [star]'s system? */
	@Serializable
	data class Ask(val star: Long) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) { (context.player as? ServerPlayer)?.let { tell(it, star) } }
	}

	/** To the server: this one's to be kept. */
	@Serializable
	data class Keep(val plan: Plan) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			val galaxy = GalaxyWorld.of(player.server)
			val body = galaxy.star(plan.star)?.let { SystemDimensions.play(galaxy.system(it)).body(plan.path) } ?: return
			val data = data(player.server)
			if (!sound(plan, body) || data.all[plan.id]?.let { it.owner != player.uuid } == true || data.all.values.count { it.owner == player.uuid && it.plan.id != plan.id } >= MOST) return
			// (Only those it's for already, or who are here now.)
			val names = data.all[plan.id]?.plan?.chosen.orEmpty().associate { it.id to it.name } + player.server.playerList.players.associate { it.uuid to it.scoreboardName }
			val sound = plan.copy(chosen = plan.chosen.map { it.id }.distinct().mapNotNull { id -> names[id]?.let { Someone(id, it) } })
			data.all[plan.id] = Kept(sound, player.uuid, player.scoreboardName)
			data.setDirty()
			for (each in Satellites.data(player.server).satellites.values) if (each.plan == plan.id) set(player.server, each, sound)
			tell(player, plan.star)
		}
	}

	/** To the server: the one with this [id]'s to be kept no more. */
	@Serializable
	data class Drop(@Serializable(with = UuidSerializer::class) val id: UUID) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			val data = data(player.server)
			val it = data.all[id]?.takeIf { it.owner == player.uuid } ?: return
			data.all -= id
			data.setDirty()
			tell(player, it.plan.star)
		}
	}

	/** To a player: those there are for them in [star]'s system. */
	@Serializable
	data class Told(val star: Long, val plans: List<Shown>) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) = onTold(this)
	}

	/** On the client: what to do with what's told. */
	@JvmField
	var onTold: (Told) -> Unit = {}

	private fun tell(player: ServerPlayer, star: Long) = AstronauticsNetwork.toPlayer(player, Told(star, data(player.server).all.values.filter { it.plan.star == star && has(player, it) }
		.map { Shown(it.plan, it.owner == player.uuid, it.ownerName, filled(player.server, it.plan) { each -> each.has(player.server, player.uuid, player.scoreboardName) }.keys.toList()) }))
}
