package net.kernelpanicsoft.astronautics.client.space

import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.space.Elsewhere
import net.kernelpanicsoft.astronautics.space.FarShips
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.Level
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent
import net.neoforged.neoforge.common.NeoForge
import org.joml.Matrix4d
import org.joml.Matrix4f
import org.joml.Quaterniond
import org.joml.Vector3d
import org.joml.Vector4d
import java.util.UUID
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Ships too far off for Sable to send, or in another level, as the server tells of them (space.FarShips): drawn from voxels
 * (ShipLods) till each is here itself and ready to be. In another level, they're where that's now by its own rails; from the ground,
 * those in space are drawn among the stars, under the air. One too far off to have a shape is a point of its star's light.
 */
object FarShipView {
	/** A ship's place in its level: where it was told to be last, and where it was drawn then. */
	private class Place(var from: FarShips.At, var to: FarShips.At)

	/** What's told of a level: its ships, and, a frame, its orbit when they were there. */
	private class There(val key: ResourceKey<Level>, val sea: Int, val sent: LocalFrames.Sent?) {
		val ships = LinkedHashMap<UUID, Place>()
		private val frame = sent?.frame()

		/** Where [pos] in it is at play time [t]. */
		fun of(pos: Vector3d, t: Double): Elsewhere.Place? = Elsewhere.of(GalaxyWorld.client ?: return null, { if (it == key && frame != null) LocalFrames.seen(frame) else LocalFrames.clientFrame(it) }, key, sea, pos, t)
	}

	private class Copy {
		var parts: Array<ByteArray?> = emptyArray()
		var coming = -1
		var bytes: ByteArray? = null
	}

	/** How many pixels a ship has to reach from its middle to be drawn as more than a point. */
	private const val SHAPE = 1.0

	/** How brightly a point shines, by how big it'd look (radians): fully from this; less, slowly, the farther off: still to be found among the stars from a million blocks. */
	private const val BRIGHT = 1.5e-3

	private var levels = LinkedHashMap<ResourceKey<Level>, There>()
	private var arrived = 0L
	private val copies = HashMap<UUID, Copy>()

	/** How many points were last drawn (tests). */
	var points = 0
		private set

	/** Where on the screen the last of them was (pixels, from its top left; tests). */
	var pixel: Vector3d? = null
		private set

	fun init() {
		FarShips.onPlaces = ::placed
		FarShips.onBlocks = ::came
		FarShips.onGone = { id -> copies -= id; for (there in levels.values) there.ships -= id }
		ShipLods.sources += ::ships
		NeoForge.EVENT_BUS.addListener<ClientPlayerNetworkEvent.LoggingOut> { levels.clear(); copies.clear() }
	}

	private fun placed(told: FarShips.Places) {
		val level = Minecraft.getInstance().level ?: return
		val t = SpaceClock.seconds(level)
		val now = LinkedHashMap<ResourceKey<Level>, There>()
		for (each in told.levels) {
			val key = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(each.level))
			val there = There(key, each.sea, each.frame).also { now[key] = it }
			val was = levels[key]
			// (Its frame put elsewhere since, its ships' places in it are others for the same place. Your own's, FrameShifts has seen to.)
			val moved = if (was == null || key == level.dimension() || was.sent == there.sent) null
				else was.of(Vector3d(), t)?.let { old -> there.of(Vector3d(), t)?.let(old::from) }
			// (On from where each is drawn, whether that's short of where it was told to be or not: none jumps when a telling's early or late.)
			for (at in each.ships) {
				val from = was?.ships?.get(at.id)?.let { place(it) }?.let { (where, turn) -> FarShips.At(at.id, if (moved == null) where else where.add(moved), turn, at.about, at.size) } ?: at
				there.ships[at.id] = Place(from, at)
			}
		}
		levels = now
		arrived = System.nanoTime()
	}

	/** Everything in your frame put elsewhere in it at once (FrameShifts). */
	fun shifted(about: Vector3d, to: Vector3d, turn: Quaterniond) {
		fun put(at: FarShips.At) = FarShips.At(at.id, turn.transform(Vector3d(at.at).sub(about)).add(to), Quaterniond(turn).mul(at.turn).normalize(), at.about, at.size)
		val here = Minecraft.getInstance().level?.dimension() ?: return
		for (place in levels[here]?.ships?.values.orEmpty()) { place.from = put(place.from); place.to = put(place.to) }
	}

	private fun came(part: FarShips.Blocks) {
		val copy = copies.getOrPut(part.ship, ::Copy)
		if (copy.coming != part.revision) { copy.coming = part.revision; copy.parts = arrayOfNulls(part.parts) }
		copy.parts[part.part] = part.data
		if (copy.parts.any { it == null }) return
		copy.bytes = copy.parts.fold(ByteArray(0)) { all, more -> all + more!! }
		copy.parts = emptyArray()
		copy.coming = -1
	}

	/** Where [place]'s ship is drawn now in its own level: on its way to the last place told, a telling behind. */
	private fun place(place: Place): Pair<Vector3d, Quaterniond> {
		val t = ((System.nanoTime() - arrived) / (FarShips.EVERY * 5e7)).coerceIn(0.0, 1.0)
		return Vector3d(place.from.at).lerp(place.to.at, t) to Quaterniond(place.from.turn).slerp(place.to.turn, t)
	}

	/** Where ship [id] is drawn now in its own level. */
	fun place(id: UUID): Pair<Vector3d, Quaterniond>? = levels.values.firstNotNullOfOrNull { it.ships[id] }?.let(::place)

	/** How far ship [id] is from [eye] in [level] now, whichever level it's in (blocks; tests); null if it isn't told of. */
	fun away(level: ClientLevel, eye: Vector3d, id: UUID): Vector3d? {
		val there = levels.values.firstOrNull { id in it.ships } ?: return null
		val (at, _) = place(there.ships[id]!!)
		if (there.key == level.dimension()) return at.sub(eye)
		val t = seconds(level)
		return there.of(at, t)?.from(from(level, eye, t) ?: return null)
	}

	private fun seconds(level: ClientLevel) = SpaceClock.seconds(level, Minecraft.getInstance().timer.getGameTimeDeltaPartialTick(false))

	private fun from(level: ClientLevel, eye: Vector3d, t: Double): Elsewhere.Place? = Elsewhere.of(GalaxyWorld.client ?: return null, LocalFrames::clientFrame, level.dimension(), level.seaLevel, eye, t)

	private fun ships(level: ClientLevel, eye: Vector3d): List<ShipLods.Ship> {
		if (levels.isEmpty()) return emptyList()
		val t = seconds(level)
		val planet = PlanetGravity.of(level)
		val from = if (levels.keys.any { it != level.dimension() }) from(level, eye, t) else null
		val play = from?.let { play(it.star) }
		return levels.values.flatMap { there ->
			val here = there.key == level.dimension()
			there.ships.values.mapNotNull { each ->
				val id = each.to.id
				val bytes = copies[id]?.bytes ?: return@mapNotNull null
				if (ShipLods.itself(level, id)) return@mapNotNull null
				val (at, turn) = place(each)
				// (In your own level, as it is there; but over a planet's ground, as that falls away.)
				if (here) { if (planet != null) curve(at.sub(eye), eye.y - planet.sea, planet.radius).add(eye) } else {
					val place = there.of(at, t) ?: return@mapNotNull null
					if (from == null || play == null || Elsewhere.hidden(play, t, from.at, place.at)) return@mapNotNull null
					// (From the ground, against the sky, one in the dark isn't there to be seen.)
					if (planet != null && Elsewhere.hidden(play, t, place.at, sun(play, t))) return@mapNotNull null
					// (In another star's system, as past a wormhole you've gone through: not seen.)
					at.set(place.from(from) ?: return@mapNotNull null).add(eye)
					turn.premul(place.axes).premul(Quaterniond(from.axes).conjugate())
				}
				ShipLods.Ship(id, bytes, at, turn, each.to.about, beyond = !here && planet != null) { block ->
					FarShips.read(bytes) { x, y, z, blocks -> for ((n, state) in blocks.withIndex()) block(x * 16 + (n and 15), y * 16 + (n shr 8), z * 16 + ((n shr 4) and 15), state) }
				}
			}
		}
	}

	/** [off] (from the camera, [height] over its sea) on a planet of [radius], laid as its far ground is (globe.glsl). */
	private fun curve(off: Vector3d, height: Double, radius: Double): Vector3d {
		val east = off.x / radius
		val north = -off.z / radius
		val out = radius + height + off.y
		val down = 2.0 * sin(0.5 * north).let { it * it } + cos(north) * 2.0 * sin(0.5 * east).let { it * it }
		return off.set(out * cos(north) * sin(east), off.y - out * down, -out * sin(north))
	}

	private fun play(star: Long): PlaySystem? = GalaxyWorld.client?.let { galaxy -> galaxy.star(star)?.let { SystemDimensions.play(galaxy.system(it)) } }

	private fun sun(play: PlaySystem, t: Double) = DoubleArray(3).also { play.position(play.bodies[0], t, it) }

	/**
	 * Those too far off to have a shape, as points of light, among [play]'s bodies as Globes draws them at [t]: round a camera at [cam]
	 * (the system's blocks; [modelView] its turn from the system's axes), [sky] off.
	 */
	fun points(level: ClientLevel, play: PlaySystem, cam: DoubleArray, modelView: Matrix4f, projection: Matrix4f, t: Double, sky: Double) {
		points = 0
		if (levels.isEmpty()) return
		val focal = projection.m11() * Minecraft.getInstance().window.height / 2.0
		val sun = sun(play, t)
		for (there in levels.values) for (each in there.ships.values) {
			if (ShipLods.itself(level, each.to.id)) continue
			val place = there.of(place(each).first, t) ?: continue
			if (place.star != play.system.star.id) continue
			val way = DoubleArray(3) { place.at[it] - cam[it] }
			val far = sqrt(way.sumOf { it * it })
			val looks = each.to.size / (far * SphereFrames.SYSTEM_GRID)
			if (looks * focal >= SHAPE || Elsewhere.hidden(play, t, cam, place.at) || Elsewhere.hidden(play, t, place.at, sun)) continue
			points++
			val clip = Vector4d(way[0], way[1], way[2], 0.0).mul(Matrix4d(modelView)).also { it.w = 1.0 }.mul(Matrix4d(projection))
			val window = Minecraft.getInstance().window
			pixel = if (clip.w <= 0.0) null else Vector3d((0.5 + 0.5 * clip.x / clip.w) * window.width, (0.5 - 0.5 * clip.y / clip.w) * window.height, 0.0)
			// (Wider the brighter, or it's a lone pixel among the stars'.)
			val bright = (looks / BRIGHT).pow(0.2).coerceIn(0.15, 1.0)
			Globes.halo(DoubleArray(3) { way[it] / far * sky }, sky * Globes.POINT * (1.6 + 3.0 * bright), 0xFFFFFF, bright.toFloat(), modelView, projection)
		}
	}
}
