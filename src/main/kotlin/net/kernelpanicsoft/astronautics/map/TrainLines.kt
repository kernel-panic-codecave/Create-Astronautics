package net.kernelpanicsoft.astronautics.map

import com.simibubi.create.Create
import com.simibubi.create.content.trains.entity.Train
import com.simibubi.create.content.trains.graph.EdgePointType
import com.simibubi.create.content.trains.graph.TrackEdge
import com.simibubi.create.content.trains.graph.TrackGraph
import com.simibubi.create.content.trains.schedule.ScheduleEntry
import com.simibubi.create.content.trains.schedule.ScheduleRuntime
import com.simibubi.create.content.trains.schedule.condition.ScheduledDelay
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction
import com.simibubi.create.content.trains.station.GlobalStation
import com.simibubi.create.content.trains.station.StationBlockEntity
import kotlinx.serialization.Serializable
import net.createmod.catnip.data.Couple
import net.createmod.catnip.data.Glob
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.archie.networking.ServerboundPacket
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.network.UuidSerializer
import net.minecraft.core.BlockPos
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.StringTag
import net.minecraft.nbt.Tag
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import java.util.PriorityQueue
import java.util.UUID
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Train lines (docs/space.md: Train lines): what Create's trains that go round a schedule for ever do, named by a player at one of its stations (client/map/StationLine). A line's
 * its stops, in turn; every train that makes the same ones is one of its. Everybody's told of those that are named: where they stop and run, and when their trains come.
 */
object TrainLines {
	/** Where a line's to stop: [name] as its schedule has it; in [level] at [x], [y], [z] (none: "", its station's not there, or may be any of some far apart). */
	@Serializable
	data class Stop(val name: String, val level: String = "", val x: Double = 0.0, val y: Double = 0.0, val z: Double = 0.0)

	/** Some of its track, in [level]: corners. */
	@Serializable
	data class Run(val level: String, val x: List<Float>, val y: List<Float>, val z: List<Float>)

	/** A line: its [stops] in turn, and the track it takes to each from the one before. */
	@Serializable
	data class Line(@Serializable(with = UuidSerializer::class) val id: UUID, val name: String, val colour: Int, val stops: List<Stop>, val runs: List<List<Run>>)

	/** One of its trains: in [ticks] it's at stop [next] (less than none: there, that long). */
	@Serializable
	data class Due(@Serializable(with = UuidSerializer::class) val train: UUID, val next: Int, val ticks: Int)

	/** How line [id] runs now: how long (ticks) it takes to each stop from the one before, and is at each; and its trains. */
	@Serializable
	data class Times(@Serializable(with = UuidSerializer::class) val id: UUID, val legs: List<Int>, val stays: List<Int>, val trains: List<Due>)

	/** To everyone, as any's changed: all of them. */
	@Serializable
	data class Told(val lines: List<Line>) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) = onTold(lines)
	}

	@Serializable
	data class Running(val times: List<Times>) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) = onRunning(times)
	}

	/** What calls at a station: its [stops], and what it's named, if it is. */
	@Serializable
	data class Service(val stops: List<String>, val name: String, val colour: Int)

	@Serializable
	data class Calls(val pos: Long, val services: List<Service>) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) = onCalls(this)
	}

	/** From a player by the station at [pos]: what calls there. */
	@Serializable
	data class Ask(val pos: Long) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			val (graph, station) = station(player, BlockPos.of(pos)) ?: return
			AstronauticsNetwork.toPlayer(player, Calls(pos, calls(player.server, graph, station)))
		}
	}

	/** From a player by the station at [pos]: what makes [stops] is [name]d ("": no line any more). */
	@Serializable
	data class Name(val pos: Long, val stops: List<String>, val name: String, val colour: Int) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			val (graph, station) = station(player, BlockPos.of(pos)) ?: return
			name(player.server, graph, station, stops, name, colour)
		}
	}

	/** On the client: what to do with what's told (client/map/Lines, StationLine). */
	@JvmField
	var onTold: (List<Line>) -> Unit = {}

	@JvmField
	var onRunning: (List<Times>) -> Unit = {}

	@JvmField
	var onCalls: (Calls) -> Unit = {}

	/** A line as it's kept: named at station [at]; [trains] those that have run on it. */
	private class Kept(val id: UUID, var name: String, var colour: Int, var stops: List<String>, val at: UUID, val trains: MutableSet<UUID> = HashSet()) {
		/** Its track as it was last found, and for which stations of how big a graph. */
		var found: Line? = null
		var by: List<Any?> = emptyList()
		var lengths: List<Double?> = emptyList()
	}

	private class Data : SavedData() {
		val all = LinkedHashMap<UUID, Kept>()

		override fun save(tag: CompoundTag, registries: HolderLookup.Provider): CompoundTag {
			tag.put("Lines", ListTag().apply {
				for (it in all.values) add(CompoundTag().apply {
					putUUID("Id", it.id); putString("Name", it.name); putInt("Colour", it.colour); putUUID("At", it.at)
					put("Stops", ListTag().apply { for (stop in it.stops) add(StringTag.valueOf(stop)) })
					put("Trains", ListTag().apply { for (train in it.trains) add(CompoundTag().apply { putUUID("Id", train) }) })
				})
			})
			return tag
		}

		companion object {
			fun load(tag: CompoundTag, registries: HolderLookup.Provider) = Data().apply {
				for (each in tag.getList("Lines", Tag.TAG_COMPOUND.toInt())) (each as CompoundTag).let {
					val line = Kept(it.getUUID("Id"), it.getString("Name"), it.getInt("Colour"), it.getList("Stops", Tag.TAG_STRING.toInt()).map { stop -> stop.asString }, it.getUUID("At"),
						it.getList("Trains", Tag.TAG_COMPOUND.toInt()).mapTo(HashSet()) { train -> (train as CompoundTag).getUUID("Id") })
					all[line.id] = line
				}
			}
		}
	}

	private val FACTORY = SavedData.Factory(::Data, Data::load, null)
	private fun data(server: MinecraftServer): Data = server.overworld().dataStorage.computeIfAbsent(FACTORY, "astronautics_train_lines")

	/** How often trains' times are told, and lines looked over again (ticks). */
	private const val TIMES = 40
	private const val LOOKS = 100

	const val LONGEST = 32
	private const val MOST = 256

	/** As far from a station as it's worked at (blocks, squared). */
	private const val REACH = 20.0 * 20.0

	/** Stations one stop may be any of are all it, this near together (blocks). */
	private const val TOGETHER = 96.0

	/** How long a train's taken to stay where its schedule has no set time for it (ticks), and how much of its top speed it does over a leg it's not done yet. */
	private const val STAYS = 300
	private const val PART = 0.7

	/** Those there are, as everybody's told of them. */
	var lines: List<Line> = emptyList()
		private set
	private var ran = false

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { tick(it.server) }
		NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerLoggedInEvent> { (it.entity as? ServerPlayer)?.let { player -> AstronauticsNetwork.toPlayer(player, Told(lines)) } }
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> { lines = emptyList(); ran = false }
	}

	private fun tick(server: MinecraftServer) {
		if (server.tickCount % LOOKS == 0) look(server)
		if (server.tickCount % TIMES == 0 && (lines.isNotEmpty() || ran)) {
			ran = lines.isNotEmpty()
			val running = Running(times(server))
			for (player in server.playerList.players) AstronauticsNetwork.toPlayer(player, running)
		}
	}

	// --- What trains do ---

	/** What a train does for ever: its [stops] begun at the one that puts them first in order, and which of its schedule's entries each is. */
	private class Round(val train: Train, val stops: List<String>, val entries: List<Int>)

	private fun round(train: Train): Round? {
		val runtime = train.runtime ?: return null
		val schedule = runtime.schedule ?: return null
		if (!schedule.cyclic || runtime.paused || train.derailed || train.graph == null) return null
		val entries = schedule.entries.indices.filter { schedule.entries[it].instruction is DestinationInstruction }
		val names = entries.map { (schedule.entries[it].instruction as DestinationInstruction).filter }
		if (names.any { it.isBlank() } || names.distinct().size < 2) return null
		val n = names.size
		// (The same round wherever its schedule begins.)
		val from = names.indices.minWith { a, b -> (0 until n).firstNotNullOfOrNull { k -> names[(a + k) % n].compareTo(names[(b + k) % n]).takeIf { it != 0 } } ?: 0 }
		return Round(train, List(n) { names[(from + it) % n] }, List(n) { entries[(from + it) % n] })
	}

	private fun rounds() = Create.RAILWAYS.trains.values.mapNotNull(::round)

	private fun matches(filter: String, name: String) = runCatching { name.matches(Regex(Glob.toRegexPattern(filter, ""))) }.getOrDefault(filter == name)

	private fun has(graph: TrackGraph, station: UUID) = graph.getPoint(EdgePointType.STATION, station) != null

	/** The network line [it]'s on: that of the station it was named at, or of its trains if that's gone. */
	private fun graph(it: Kept): TrackGraph? = Create.RAILWAYS.trackNetworks.values.firstOrNull { graph -> has(graph, it.at) } ?: it.trains.firstNotNullOfOrNull { train -> Create.RAILWAYS.trains[train]?.graph }

	// --- Naming ---

	private fun station(player: ServerPlayer, pos: BlockPos): Pair<TrackGraph, GlobalStation>? {
		if (player.distanceToSqr(Vec3.atCenterOf(pos)) > REACH || !player.serverLevel().isLoaded(pos)) return null
		val station = (player.serverLevel().getBlockEntity(pos) as? StationBlockEntity)?.station ?: return null
		return Create.RAILWAYS.trackNetworks.values.firstOrNull { has(it, station.id) }?.let { it to station }
	}

	/** What calls at [station]: what trains do now, and lines named before whose trains don't run. */
	fun calls(server: MinecraftServer, graph: TrackGraph, station: GlobalStation): List<Service> {
		val lines = data(server).all.values.filter { graph(it) === graph }
		val all = (rounds().filter { it.train.graph === graph }.map { it.stops } + lines.map { it.stops }).distinct()
		return all.filter { stops -> stops.any { matches(it, station.name) } }.map { stops -> lines.firstOrNull { it.stops == stops }.let { Service(stops, it?.name ?: "", it?.colour ?: 0) } }
	}

	fun name(server: MinecraftServer, graph: TrackGraph, station: GlobalStation, stops: List<String>, name: String, colour: Int) {
		val data = data(server)
		val was = data.all.values.firstOrNull { it.stops == stops && graph(it) === graph }
		val said = name.trim().take(LONGEST)
		if (said.isEmpty()) { if (was != null) data.all.remove(was.id) else return }
		else if (was != null) { was.name = said; was.colour = colour and 0xFFFFFF; was.found = null }
		else {
			if (data.all.size >= MOST || calls(server, graph, station).none { it.stops == stops }) return
			Kept(UUID.randomUUID(), said, colour and 0xFFFFFF, stops, station.id).let { data.all[it.id] = it }
		}
		data.setDirty()
		look(server)
	}

	// --- Looked over ---

	private fun look(server: MinecraftServer) {
		val data = data(server)
		if (data.all.isEmpty() && lines.isEmpty()) return
		val rounds = rounds()
		for (it in data.all.values) {
			val graph = graph(it) ?: continue
			val on = rounds.filter { round -> round.train.graph === graph && round.stops == it.stops }
			// (Its trains all given another round that's no line yet: that's what it is now.)
			if (on.isEmpty()) rounds.firstOrNull { round -> round.train.id in it.trains && round.train.graph === graph && data.all.values.none { other -> other.stops == round.stops && graph(other) === graph } }
				?.let { round -> it.stops = round.stops; it.trains.clear(); it.trains += round.train.id; data.setDirty() }
			else if (on.map { round -> round.train.id }.toSet() != it.trains) { it.trains.clear(); on.mapTo(it.trains) { round -> round.train.id }; data.setDirty() }
			lay(graph, it)
		}
		val now = data.all.values.mapNotNull { it.found }
		if (now == lines) return
		lines = now
		for (player in server.playerList.players) AstronauticsNetwork.toPlayer(player, Told(now))
	}

	/** Where [line] stops and runs, found again if its stations or the track have changed. */
	private fun lay(graph: TrackGraph, line: Kept) {
		val all = graph.getPoints(EdgePointType.STATION).sortedBy { it.name }
		val stations = line.stops.map { filter -> all.filter { matches(filter, it.name) }.takeIf { some -> some.isNotEmpty() && together(graph, some) }?.first() }
		val by = stations.map { it?.let { s -> Triple(s.id, s.edgeLocation, s.position) } } + graph.nodes.size + line.name + line.colour
		if (line.found != null && by == line.by) return
		line.by = by
		val places = stations.map { it?.let { s -> place(graph, s) } }
		val ways = stations.indices.map { k -> val a = stations[(k + stations.size - 1) % stations.size]; val b = stations[k]; if (a == null || b == null) null else way(graph, a, b) }
		line.lengths = ways.mapIndexed { k, way -> way?.first ?: places[k]?.let { to -> places[(k + places.size - 1) % places.size]?.takeIf { it.first == to.first }?.second?.distanceTo(to.second)?.times(1.3) } }
		line.found = Line(line.id, line.name, line.colour, line.stops.mapIndexed { k, name -> places[k]?.let { (level, at) -> Stop(name, level, at.x, at.y, at.z) } ?: Stop(name) }, ways.map { it?.second ?: emptyList() })
	}

	private fun together(graph: TrackGraph, some: List<GlobalStation>): Boolean {
		if (some.size == 1) return true
		val places = some.map { place(graph, it) ?: return false }
		return places.all { it.first == places[0].first && it.second.distanceTo(places[0].second) < TOGETHER }
	}

	private fun edge(graph: TrackGraph, station: GlobalStation, back: Boolean): TrackEdge? {
		val a = graph.locateNode(station.edgeLocation.first) ?: return null
		val b = graph.locateNode(station.edgeLocation.second) ?: return null
		return graph.getConnection(if (back) Couple.create(b, a) else Couple.create(a, b))
	}

	private fun part(edge: TrackEdge, blocks: Double) = if (edge.length > 0.0) blocks / edge.length else 0.0

	private fun place(graph: TrackGraph, station: GlobalStation): Pair<String, Vec3>? =
		edge(graph, station, false)?.let { it.node1.location.dimension.location().toString() to it.getPosition(graph, part(it, station.getLocationOn(it))) }

	/** The far end of [edge], [far] along the way there; or, [end]ing on it, where it's to. */
	private class Reach(val edge: TrackEdge, val far: Double, val before: Reach?, val end: Boolean = false)

	/** The shortest way along the track from [a] to [b], begun whichever way: how long it is, and where it runs. */
	private fun way(graph: TrackGraph, a: GlobalStation, b: GlobalStation): Pair<Double, List<Run>>? {
		if (a === b) return 0.0 to emptyList()
		val ends = listOf(false, true).mapNotNull { edge(graph, b, it) }
		val queue = PriorityQueue<Reach>(compareBy { it.far })
		val done = HashSet<TrackEdge>()
		for (back in listOf(false, true)) {
			val edge = edge(graph, a, back) ?: continue
			val at = a.getLocationOn(edge)
			if (edge in ends && b.getLocationOn(edge) >= at) queue += Reach(edge, b.getLocationOn(edge) - at, null, true)
			queue += Reach(edge, edge.length - at, null)
		}
		while (true) {
			val it = queue.poll() ?: return null
			if (it.end) return it.far to runs(graph, it, a, b)
			if (!done.add(it.edge)) continue
			for ((node, next) in graph.getConnectionsFrom(it.edge.node2)) {
				if (node === it.edge.node1 || next in done || !it.edge.canTravelTo(next)) continue
				if (next in ends) queue += Reach(next, it.far + b.getLocationOn(next), it, true)
				queue += Reach(next, it.far + next.length, it)
			}
		}
	}

	private fun runs(graph: TrackGraph, end: Reach, a: GlobalStation, b: GlobalStation): List<Run> {
		val edges = generateSequence(end) { it.before }.map { it.edge }.toList().reversed()
		val out = ArrayList<Run>()
		var level = ""
		var xs = ArrayList<Float>(); var ys = ArrayList<Float>(); var zs = ArrayList<Float>()
		fun close() { if (xs.size > 1) out += Run(level, xs, ys, zs); xs = ArrayList(); ys = ArrayList(); zs = ArrayList() }
		for ((n, edge) in edges.withIndex()) {
			if (edge.isInterDimensional) { close(); continue }
			val on = edge.node1.location.dimension.location().toString()
			if (on != level) { close(); level = on }
			val from = if (n == 0) part(edge, a.getLocationOn(edge)) else 0.0
			val to = if (n == edges.size - 1) part(edge, b.getLocationOn(edge)) else 1.0
			val parts = if (edge.isTurn) ceil(edge.length * (to - from) / 4.0).toInt().coerceAtLeast(1) else 1
			for (k in (if (xs.isEmpty()) 0 else 1)..parts) {
				val at = edge.getPosition(graph, from + (to - from) * k / parts)
				val x = at.x.toFloat(); val y = at.y.toFloat(); val z = at.z.toFloat()
				// (Straight on, it's one piece.)
				val m = xs.size
				if (m > 1 && ys[m - 2] == ys[m - 1] && ys[m - 1] == y && straight(xs[m - 2], zs[m - 2], xs[m - 1], zs[m - 1], x, z)) { xs[m - 1] = x; zs[m - 1] = z } else { xs += x; ys += y; zs += z }
			}
		}
		close()
		return out
	}

	private fun straight(ax: Float, az: Float, bx: Float, bz: Float, cx: Float, cz: Float): Boolean {
		val ux = bx - ax; val uz = bz - az; val vx = cx - bx; val vz = cz - bz
		// (How far the one between is off the line between the others.)
		return abs(ux * vz - uz * vx) < 0.05f * hypot(cx - ax, cz - az) && ux * vx + uz * vz > 0f
	}

	// --- Times ---

	/** How long a train stays by [entry]: what it waits out if that's all it waits for. */
	private fun stays(entry: ScheduleEntry): Int = entry.conditions.firstOrNull { all -> all.all { it is ScheduledDelay } }?.sumOf { (it as ScheduledDelay).totalWaitTicks() } ?: STAYS

	fun times(server: MinecraftServer): List<Times> {
		val rounds = rounds()
		return data(server).all.values.mapNotNull { line ->
			if (line.found == null) return@mapNotNull null
			val graph = graph(line)
			val on = rounds.filter { it.stops == line.stops && it.train.graph === graph }
			val n = line.stops.size
			val legs = List(n) { k ->
				val known = on.mapNotNull { it.train.runtime.predictionTicks.getOrNull(it.entries[k])?.takeIf { ticks -> ticks > 0 } }
				if (known.isNotEmpty()) known.average().roundToInt()
				else ((line.lengths.getOrNull(k) ?: 0.0) / (PART * (on.firstOrNull()?.train?.maxSpeed() ?: 1f))).roundToInt() + 60
			}
			val stays = List(n) { k -> on.firstOrNull()?.let { stays(it.train.runtime.schedule.entries[it.entries[k]]) } ?: STAYS }
			Times(line.id, legs, stays, on.map { due(it, legs) })
		}
	}

	private fun due(round: Round, legs: List<Int>): Due {
		val train = round.train
		val runtime = train.runtime
		// (Between stops its schedule may have a title or a speed to set: on to the next one.)
		val size = runtime.schedule.entries.size
		val entry = (0 until size).map { (runtime.currentEntry + it) % size }.first { it in round.entries }
		val next = round.entries.indexOf(entry)
		val there = runtime.state == ScheduleRuntime.State.POST_TRANSIT && entry == runtime.currentEntry
		if (there) return Due(train.id, next, -(runtime.conditionContext.firstOrNull()?.getInt("Time") ?: 0))
		val way = train.navigation
		if (runtime.state != ScheduleRuntime.State.IN_TRANSIT || way.destination == null || way.distanceStartedAt <= 0.0) return Due(train.id, next, legs[next])
		return Due(train.id, next, (legs[next] * (way.distanceToDestination / way.distanceStartedAt).coerceIn(0.0, 1.0)).roundToInt())
	}
}
