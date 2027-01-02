package net.kernelpanicsoft.astronautics.content.gravity

import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.sublevel.SubLevel
import net.kernelpanicsoft.astronautics.content.flight.Flight
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.mixin.EntityGravityAccessor
import net.kernelpanicsoft.astronautics.throat.Throats
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.Pose
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.projectile.Projectile
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.CollisionContext
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.tick.EntityTickEvent
import org.joml.Quaterniond
import org.joml.Quaterniondc
import org.joml.Vector3d
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.withSign

/**
 * Ships' own gravity (docs/space.md: Ship gravity): the boxes their generators ([GravityGeneratorBlockEntity]) hold, and what's in them pulled their way in
 * place of whatever else pulls there. An entity's in a box by its eyes, which are where they are however it's turned.
 *
 * A player's stood up by its frame (PlayerOrientation, turned to the field's up by PlayerOrientationClient) and falls along its own down. Anything else has no
 * frame: where the ship's near enough upright ([LEVEL]) it falls as ever, at the field's strength; where it isn't, it's pushed the field's way each tick
 * ([pull]), its body turned to the decks ([body]: Sable's own custom orientation, which it has no use of itself).
 */
object ShipGravity {
	/**
	 * A generator's field, [ship]'s: its [box] in the ship's plot, its [way] up there, and its [strength] (1: as on Earth).
	 */
	class Field(val ship: SubLevel, val at: BlockPos, val box: AABB, val way: Direction, val strength: Double) {
		/** Its up, along the level's axes. */
		val up: Vector3d get() = ship.logicalPose().transformNormal(Vector3d(way.stepX.toDouble(), way.stepY.toDouble(), way.stepZ.toDouble())).normalize()

		/** Whether [point] (its level's) is in it. All of what's in a field or not is asked here: in a closed hull, its inside is to take the [box]'s place. */
		fun holds(point: Vec3): Boolean = box.contains(ship.logicalPose().transformPositionInverse(point))

		/** How its decks are turned, [part] of the way through the ship's last tick. */
		fun decks(part: Double): Quaterniond = Quaterniond(ship.lastPose().orientation()).slerp(ship.logicalPose().orientation(), part)
			.mul(way.rotation.let { Quaterniond(it.x.toDouble(), it.y.toDouble(), it.z.toDouble(), it.w.toDouble()) })

		/** How its ship turned in its last tick. */
		fun turned(): Quaterniond = Quaterniond(ship.logicalPose().orientation()).mul(Quaterniond(ship.lastPose().orientation()).conjugate()).normalize()

		/** How what's at [point] was carried by its ship in its last tick. */
		fun carried(point: Vec3): Vec3 = point.subtract(ship.lastPose().transformPosition(ship.logicalPose().transformPositionInverse(point)))
	}

	/** Up this near its level's (the cosine, of 15 degrees), a mob walks a deck as it would the ground. */
	private const val LEVEL = 0.966

	/** Each level's fields, as of a tick. (Both sides' levels; each only ever asked on its own side's thread.) */
	private val cache: MutableMap<Level, Pair<Long, List<Field>>> = Collections.synchronizedMap(WeakHashMap())

	/** The fields held in [level] now. */
	fun fields(level: Level): List<Field> {
		cache[level]?.let { (at, fields) -> if (at == level.gameTime) return fields }
		val fields = if (Throats.isThroat(level)) emptyList() else Flight.loaded(level).mapNotNull { (level.getBlockEntity(it) as? GravityGeneratorBlockEntity)?.field() }
		cache[level] = level.gameTime to fields
		return fields
	}

	/** The field [entity]'s in, if it's in one: the strongest. */
	@JvmStatic
	fun at(entity: Entity): Field? {
		val fields = fields(entity.level())
		if (fields.isEmpty() || entity.isPassenger || entity.isSpectator || Sable.HELPER.getContaining(entity) != null) return null
		val eyes = entity.eyePosition
		return fields.filter { it.holds(eyes) }.maxByOrNull { it.strength }
	}

	@JvmStatic
	fun holds(entity: Entity): Boolean = at(entity) != null

	/** What [entity] falls by a tick along its own down, where a field has it ([usual]: on Earth); NaN where none has. */
	@JvmStatic
	fun gravity(entity: Entity, usual: Double): Double {
		val field = at(entity) ?: return Double.NaN
		if (entity is Player) return usual * field.strength * max(0.0, own(entity).dot(field.up))
		return if (field.up.y >= LEVEL) usual * field.strength else 0.0
	}

	/** [player]'s own up, along its level's axes. */
	private fun own(player: Player): Vector3d = PlayerOrientation.frame(player)?.transform(Vector3d(0.0, 1.0, 0.0)) ?: Vector3d(0.0, 1.0, 0.0)

	/** Whether [entity], no player, is in a field whose decks aren't near level. */
	@JvmStatic
	fun lies(entity: Entity): Boolean = entity !is Player && at(entity)?.let { it.up.y < LEVEL } == true

	/** Pulls [entity] the way of the decks it's over, if they aren't near level. */
	private fun pull(entity: Entity) {
		if (entity is Player || entity.isNoGravity || fields(entity.level()).isEmpty()) return
		// (A living thing's moved by the server alone; the rest by each side.)
		if (entity is LivingEntity && entity.level().isClientSide) return
		val field = at(entity) ?: return
		val up = field.up
		if (up.y >= LEVEL) return
		val by = (entity as EntityGravityAccessor).`astronautics$usualGravity`() * field.strength
		entity.deltaMovement = entity.deltaMovement.add(-up.x * by, -up.y * by, -up.z * by)
	}

	/**
	 * How [entity]'s body is turned, hung from its eyes, [part] of the way through the tick; null if it's upright. Square to the decks it's over in a field, as
	 * near as its own up allows; a player's out of one, by its frame.
	 */
	@JvmStatic
	fun body(entity: Entity, part: Float): Quaterniondc? = body(entity, part, at(entity))

	/** The same, [entity] in [held] (as it was before it was moved about to see what it runs into). */
	@JvmStatic
	fun body(entity: Entity, part: Float, held: Field?): Quaterniondc? {
		if (entity is Player) {
			if (entity.isPassenger || Throats.isThroat(entity.level())) return null
			val frame = PlayerOrientation.frame(entity) ?: return null
			val up = frame.transform(Vector3d(0.0, 1.0, 0.0))
			if (up.y > UPRIGHT) return null
			val field = held ?: return frame
			val was = field.decks(0.0)
			val lean = Quaterniond().rotationTo(was.transform(Vector3d(0.0, 1.0, 0.0)), up)
			// (As it stands now, carried round with its ship.)
			return field.decks(part.toDouble()).mul(Quaterniond(was).conjugate()).mul(lean).mul(was).normalize()
		}
		// (What's shot or thrown is drawn the way it flies.)
		if (entity is Projectile || held == null) return null
		return if (held.up.y >= LEVEL) null else held.decks(part.toDouble())
	}

	/** Up nearer its level's than this is no turn to speak of. */
	private const val UPRIGHT = 1.0 - 1e-6

	/** Where [entity]'s feet are, or [down] under them, its body turned by [by]. */
	@JvmStatic
	fun feet(entity: Entity, by: Quaterniondc, down: Double): Vector3d {
		val eyes = entity.eyePosition
		return by.transform(Vector3d(0.0, -(entity.eyeHeight + down), 0.0)).add(eyes.x, eyes.y, eyes.z)
	}

	/** The box round [entity]'s body, turned as it is; null if it's upright (its own is that). */
	@JvmStatic
	fun box(entity: Entity): AABB? {
		val by = body(entity, 1f) ?: return null
		val feet = feet(entity, by, 0.0)
		val half = entity.bbWidth / 2.0
		val corner = Vector3d()
		var box: AABB? = null
		for (x in SIDES) for (z in SIDES) for (y in ENDS) {
			by.transform(corner.set(x * half, y * entity.bbHeight, z * half)).add(feet)
			box = AABB(corner.x, corner.y, corner.z, corner.x, corner.y, corner.z).let { box?.minmax(it) ?: it }
		}
		return box
	}

	private val SIDES = doubleArrayOf(-1.0, 1.0)
	private val ENDS = doubleArrayOf(0.0, 1.0)

	/** The box in the ship's plot of a body [width] across from [low] to [high] over the feet of turned [player], moved by [step] (its level's axes); null if it stands in no field, or is upright. */
	private fun aboard(player: Player, width: Double, low: Double, high: Double, step: Vec3): Pair<Field, AABB>? {
		val by = body(player, 1f) ?: return null
		val field = at(player) ?: return null
		val feet = feet(player, by, 0.0).add(step.x, step.y, step.z)
		field.ship.logicalPose().transformPositionInverse(feet)
		val half = width / 2.0
		val way = field.way
		val from = Vector3d(feet).add(way.stepX * low, way.stepY * low, way.stepZ * low)
		val to = Vector3d(feet).add(way.stepX * high, way.stepY * high, way.stepZ * high)
		fun side(axis: Direction.Axis) = if (way.axis == axis) 0.0 else half
		return field to AABB(from.x, from.y, from.z, to.x, to.y, to.z).inflate(side(Direction.Axis.X), side(Direction.Axis.Y), side(Direction.Axis.Z))
	}

	/** Whether nothing solid to [player] is in [box], a plot's. */
	private fun empty(player: Player, box: AABB): Boolean {
		val level = player.level()
		val context = CollisionContext.of(player)
		// (A block under it too: fences.)
		return BlockPos.betweenClosed(BlockPos.containing(box.minX - 1.0, box.minY - 1.0, box.minZ - 1.0), BlockPos.containing(box.maxX, box.maxY, box.maxZ)).all { pos ->
			level.getBlockState(pos).getCollisionShape(level, pos, context).toAabbs().none { it.move(pos).intersects(box) }
		}
	}

	/** Whether turned [player] has room to take up [pose]; null if it isn't turned, or stands in no field. */
	@JvmStatic
	fun fits(player: Player, pose: Pose): Boolean? {
		val size = player.getDimensions(pose)
		val (_, box) = aboard(player, size.width.toDouble(), 0.0, size.height.toDouble(), Vec3.ZERO) ?: return null
		return empty(player, box.deflate(1e-3))
	}

	/** Turned [player]'s [step] (along its level's axes), short of any edge it would go over: as vanilla's for one sneaking; as it is, over nothing now or going up. Null if it isn't turned. */
	@JvmStatic
	fun backOff(player: Player, step: Vec3): Vec3? {
		val reach = player.maxUpStep().toDouble()
		// (Held by less than that, it's pushed off sideways: Sable takes the shortest way out of a block.)
		fun over(by: Vec3) = aboard(player, player.bbWidth - 2.0 * BACK, -reach, -1e-3, by)?.let { (_, box) -> !empty(player, box.deflate(1e-3)) }
		val own = PlayerOrientation.toOwn(player, step)
		if (!(over(Vec3.ZERO) ?: return null) || own.y > 1e-6) return step
		fun level(x: Double, z: Double) = PlayerOrientation.toLevel(player, Vec3(x, 0.0, z))
		fun less(a: Double) = if (abs(a) <= BACK) 0.0 else a - BACK.withSign(a)
		var x = own.x
		var z = own.z
		while (x != 0.0 && over(level(x, 0.0)) == false) x = less(x)
		while (z != 0.0 && over(level(0.0, z)) == false) z = less(z)
		while (x != 0.0 && z != 0.0 && over(level(x, z)) == false) { x = less(x); z = less(z) }
		return PlayerOrientation.toLevel(player, Vec3(x, own.y, z))
	}

	private const val BACK = 0.05

	/** How far [entity] went up by the field it's in, going ([x], [y], [z]); [y] in none. With [carried], less how its ship carried it. */
	@JvmStatic
	fun rise(entity: Entity, x: Double, y: Double, z: Double, carried: Boolean): Double {
		val field = at(entity) ?: return y
		val up = field.up
		val by = if (carried) field.carried(entity.eyePosition) else Vec3.ZERO
		return (x - by.x) * up.x + (y - by.y) * up.y + (z - by.z) * up.z
	}

	fun init() {
		NeoForge.EVENT_BUS.addListener<EntityTickEvent.Pre> { pull(it.entity) }
	}
}
