package net.kernelpanicsoft.astronautics.spacetime

import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import org.joml.Vector3dc
import qouteall.imm_ptl.core.api.PortalAPI
import net.kernelpanicsoft.astronautics.space.NaturalWormholes
import net.kernelpanicsoft.astronautics.throat.Throats
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent
import java.util.Collections
import java.util.UUID
import java.util.WeakHashMap
import net.kernelpanicsoft.astronautics.entity.AstronauticsEntities
import net.kernelpanicsoft.astronautics.portal.WormholePortal

/**
 * Morris–Thorne wormholes (WormholeMouth): two mouths, in one level or two, each a field source (its pull and
 * redshift, its throat's shape: the physics' own), and between them a throat of its own length, a dimension things go
 * through (Throats: made with the wormhole, removed with it; going in at one mouth and straight on, out of the other's
 * opposite side).
 * Natural and artificial wormholes alike (they differ in how they're made). Clocks either side stay together (world time:
 * no time difference builds between the mouths). Placed by command (`astronautics wormhole`).
 *
 * A wormhole is its two mouths' portals (WormholePortal: they carry its throat, and save and sync with the world); here,
 * on either side, those loaded in each level ([index], kept by their joining and leaving).
 */
object Wormholes {
	/**
	 * A wormhole: its mouths [a] (in [levelA]) and [b] (in [levelB]), its throat (blocks), redshift (blocks: each
	 * mouth's pull) and tunnel's [length] (blocks). A level left null is the one it's added in ([add]).
	 */
	data class Wormhole(
		val a: Vector3dc, val b: Vector3dc, val throat: Double, val redshift: Double,
		val levelA: ResourceKey<Level>? = null, val levelB: ResourceKey<Level>? = null,
		val length: Double = DEFAULT_LENGTH * throat,
	)

	/** A tunnel's length unless given, in throats. */
	const val DEFAULT_LENGTH = 8.0

	/** Each level's loaded mouths, on either side. Weakly, as each holds its level, and none leaves as a server stops. */
	private val index = WeakHashMap<Level, MutableSet<WormholePortal>>()

	fun init() {
		NeoForge.EVENT_BUS.addListener<EntityJoinLevelEvent> { event ->
			val portal = event.entity as? WormholePortal ?: return@addListener
			synchronized(index) { index.getOrPut(event.level) { Collections.newSetFromMap(WeakHashMap()) } += portal }
		}
		NeoForge.EVENT_BUS.addListener<EntityLeaveLevelEvent> { event ->
			val portal = event.entity as? WormholePortal ?: return@addListener
			synchronized(index) { index[event.level]?.remove(portal) }
		}
		SpacetimeField.addProvider { level -> mouths(level).mapNotNull { if (it.rift) RiftSource.of(level, it) else it.mouth().source() } }
	}

	/** [level]'s loaded wormhole mouths: none in a frame that's in a natural one's throat, whose own sleeps till it's out (NaturalWormholes). */
	fun mouths(level: Level): List<WormholePortal> = there(level).takeUnless { it.isNotEmpty() && NaturalWormholes.inThroat(level) }.orEmpty()

	/** [level]'s mouths' portals, asleep or not. */
	fun there(level: Level): List<WormholePortal> = synchronized(index) { index[level]?.filter { !it.isRemoved }.orEmpty() }

	/** Adds [wormhole] (its unset levels [level]'s): its mouths' portals, on the server; its id. */
	fun add(level: Level, wormhole: Wormhole): UUID? {
		val server = (level as? ServerLevel)?.server ?: return null
		val levelA = wormhole.levelA ?: level.dimension()
		val levelB = wormhole.levelB ?: level.dimension()
		val id = UUID.randomUUID()
		fun portal(at: Vector3dc, here: ResourceKey<Level>, to: Vector3dc, there: ResourceKey<Level>) {
			val world = server.getLevel(here) ?: return
			val portal = AstronauticsEntities.WORMHOLE_PORTAL.get().create(world) ?: return
			portal.wormhole = id
			portal.throat = wormhole.throat
			portal.tunnel = wormhole.length
			portal.redshift = wormhole.redshift
			portal.originPos = Vec3(at.x(), at.y(), at.z())
			portal.setOrientationAndSize(Vec3(1.0, 0.0, 0.0), Vec3(0.0, 1.0, 0.0), 2.0 * wormhole.throat, 2.0 * wormhole.throat)
			portal.setDestinationDimension(there)
			portal.setDestination(Vec3(to.x(), to.y(), to.z()))
			PortalAPI.spawnServerEntity(portal)
		}
		portal(wormhole.a, levelA, wormhole.b, levelB)
		portal(wormhole.b, levelB, wormhole.a, levelA)
		Throats.create(server, Throats.Record(
			id, levelA, Vec3(wormhole.a.x(), wormhole.a.y(), wormhole.a.z()), levelB, Vec3(wormhole.b.x(), wormhole.b.y(), wormhole.b.z()),
			wormhole.throat, wormhole.length,
		))
		return id
	}

	/** The wormholes with a loaded mouth in [level] (each once, from here). */
	fun list(level: Level): List<Wormhole> = mouths(level).distinctBy { it.wormhole }.map { mouth ->
		Wormhole(
			Vector3d(mouth.originPos.x, mouth.originPos.y, mouth.originPos.z), Vector3d(mouth.destPos.x, mouth.destPos.y, mouth.destPos.z),
			mouth.throat, mouth.redshift, level.dimension(), mouth.dimensionTo, mouth.tunnel,
		)
	}

	/** Removes the wormholes with a loaded mouth in [level] (their twins too, wherever they are); how many. */
	fun clear(level: Level): Int {
		val gone = mouths(level).map { it.wormhole }.toSet()
		if (gone.isEmpty()) return 0
		val levels = (level as? ServerLevel)?.server?.allLevels?.toList() ?: listOf(level)
		for (each in levels) for (mouth in mouths(each)) if (mouth.wormhole in gone) mouth.discard()
		(level as? ServerLevel)?.server?.let { server -> for (id in gone) Throats.remove(server, id) }
		return gone.size
	}

}
