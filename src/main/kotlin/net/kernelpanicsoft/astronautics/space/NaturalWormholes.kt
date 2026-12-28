package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.StarId
import net.kernelpanicsoft.astronautics.physics.galaxy.WormholeLink
import net.kernelpanicsoft.astronautics.spacetime.Wormholes
import net.kernelpanicsoft.astronautics.throat.Throats
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.tick.ServerTickEvent
import org.joml.Vector3d
import java.util.UUID
import kotlin.math.sqrt

/**
 * The galaxy's natural wormholes (physics-core galaxy.Wormholes: which stars are joined) as things to fly to and through
 * (docs/space.md: wormholes). Each end goes round its star on an orbit of its own ([WormholeLink.orbit]), and is there for
 * real only while something's near either: then each mouth's at the origin of a frame of its own falling along that orbit,
 * and the two are a wormhole like any other (spacetime.Wormholes: a throat between, seen through). What comes near one is
 * merged into the mouth's frame ([JOIN]: LocalFrames), which stays by its mouth; what's gone from both ends lets them go,
 * to be made again the same.
 */
object NaturalWormholes {
	/** How near a mouth (true blocks) something is for it to be made; twice that from both, they're let go. */
	const val MAKE = 2.0e6

	/** How near a mouth's frame's origin another frame comes to be merged into it, and how far off things leave it (true blocks). */
	const val JOIN = 16384.0
	const val LEAVE = 24576.0

	/** How often they're looked at (ticks). */
	private const val EVERY = 10

	/** A wormhole that's been made: its link, its ends' frames (its star a's, then b's), its throat. */
	class Made(val link: Long, val frameA: Long, val frameB: Long, val wormhole: UUID, val a: Long, val b: Long)

	class Data : SavedData() {
		val made = LinkedHashMap<Long, Made>()

		override fun save(tag: CompoundTag, registries: HolderLookup.Provider): CompoundTag {
			tag.put("Made", ListTag().apply {
				for (each in made.values) add(CompoundTag().apply {
					putLong("Link", each.link)
					putLong("FrameA", each.frameA)
					putLong("FrameB", each.frameB)
					putUUID("Wormhole", each.wormhole)
					putLong("A", each.a)
					putLong("B", each.b)
				})
			})
			return tag
		}

		companion object {
			fun load(tag: CompoundTag, registries: HolderLookup.Provider): Data = Data().apply {
				for (entry in tag.getList("Made", Tag.TAG_COMPOUND.toInt())) (entry as CompoundTag).let {
					made[it.getLong("Link")] = Made(it.getLong("Link"), it.getLong("FrameA"), it.getLong("FrameB"), it.getUUID("Wormhole"), it.getLong("A"), it.getLong("B"))
				}
			}
		}
	}

	private val FACTORY = SavedData.Factory(::Data, Data::load, null)

	private fun data(server: MinecraftServer): Data = server.overworld().dataStorage.computeIfAbsent(FACTORY, "astronautics_natural_wormholes")

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { if (it.server.tickCount % EVERY == 0) tick(it.server) }
	}

	/** Those made now. */
	fun made(server: MinecraftServer): Collection<Made> = data(server).made.values

	/** Whether frame [id] is a mouth's: at its origin, for as long as it's there. */
	fun isMouth(server: MinecraftServer, id: Long): Boolean = data(server).made.values.any { it.frameA == id || it.frameB == id }

	/** Where [link]'s mouth by [star] is and how it moves at [t], in the star's system's blocks. */
	fun at(galaxy: Galaxy, link: WormholeLink, star: Long, t: Double, r: DoubleArray, v: DoubleArray?): Boolean {
		link.orbit(SystemDimensions.play(galaxy.system(galaxy.star(star) ?: return false)), star).at(t, r, v)
		return true
	}

	/** [link]'s wormhole, made if it isn't there yet; null if either star's gone. */
	fun make(server: MinecraftServer, link: WormholeLink): Made? {
		data(server).made[link.id]?.let { return it }
		val galaxy = GalaxyWorld.of(server)
		if (galaxy.star(link.a) == null || galaxy.star(link.b) == null) return null
		val t = LocalFrames.now(server)
		fun end(star: Long): Pair<LocalFrames.Frame, ServerLevel> {
			val r = DoubleArray(3)
			val v = DoubleArray(3)
			at(galaxy, link, star, t, r, v)
			val made = LocalFrames.make(server, SystemDimensions.key(star), r, v)
			// (Its mouth there whether or not anyone's by it.)
			made.second.setChunkForced(0, 0, true)
			Throats.warm(made.second, Vec3.ZERO)
			return made
		}
		val a = end(link.a)
		val b = end(link.b)
		val id = Wormholes.add(a.second, Wormholes.Wormhole(Vector3d(), Vector3d(), link.throat, 0.0, a.first.key, b.first.key, link.tunnel)) ?: return null
		val made = Made(link.id, a.first.id, b.first.id, id, link.a, link.b)
		data(server).apply { this.made[link.id] = made; setDirty() }
		CreateAstronautics.LOGGER.info("Natural wormhole {}: {} to {}, frames {} and {}, throat {}", link.id, StarId.format(link.a), StarId.format(link.b), made.frameA, made.frameB, link.throat)
		return made
	}

	private fun tick(server: MinecraftServer) {
		val frames = LocalFrames.frames(server).filter { SystemDimensions.starOf(it.parent) != null }
		val made = data(server).made
		if (frames.isEmpty() && made.isEmpty()) return
		val galaxy = GalaxyWorld.of(server)
		val t = LocalFrames.now(server)
		val r = DoubleArray(3)
		val m = DoubleArray(3)
		val near = HashSet<Long>()
		for (frame in frames) {
			val star = SystemDimensions.starOf(frame.parent) ?: continue
			val links = galaxy.system(galaxy.star(star) ?: continue).wormholes
			if (links.isEmpty()) continue
			val level = server.getLevel(frame.key) ?: continue
			if (!held(level)) continue
			frame.at(t, r, null)
			for (link in links) {
				if (!at(galaxy, link, star, t, m, null)) continue
				val distance = sqrt((0..2).sumOf { (r[it] - m[it]) * (r[it] - m[it]) }) * SphereFrames.SYSTEM_GRID
				if (distance < 2.0 * MAKE) near += link.id
				if (distance < MAKE) make(server, link)
			}
		}
		for (each in made.values.toList()) {
			if (each.link in near) continue
			val levels = listOf(LocalFrames.key(each.frameA), LocalFrames.key(each.frameB), Throats.key(each.wormhole)).mapNotNull { server.getLevel(it) }
			if (levels.any(::held)) continue
			made.remove(each.link)
			data(server).setDirty()
			for (level in levels) for (mouth in Wormholes.mouths(level)) mouth.discard()
			Throats.remove(server, each.wormhole)
			LocalFrames.remove(server, each.frameA)
			LocalFrames.remove(server, each.frameB)
			CreateAstronautics.LOGGER.info("Natural wormhole {}: nothing by it, let go", each.link)
		}
	}

	/** Whether there's anything in [level]. */
	private fun held(level: ServerLevel): Boolean = level.players().isNotEmpty() || LocalFrames.ships(level).isNotEmpty() || LocalFrames.loose(level).isNotEmpty()

	/** Whether [key] is a mouth's frame's dimension. */
	fun isMouth(server: MinecraftServer, key: ResourceKey<Level>): Boolean = LocalFrames.idOf(key)?.let { isMouth(server, it) } == true
}
