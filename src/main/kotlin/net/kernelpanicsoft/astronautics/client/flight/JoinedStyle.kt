package net.kernelpanicsoft.astronautics.client.flight

import com.simibubi.create.foundation.block.connected.CTSpriteShiftEntry
import net.kernelpanicsoft.astronautics.content.flight.BoundingBlock
import net.kernelpanicsoft.astronautics.content.flight.Copycat
import net.kernelpanicsoft.astronautics.content.flight.FlightPartBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.GyroscopeBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.ThrusterBlockEntity
import net.kernelpanicsoft.astronautics.mixin.client.create.CTModelAccessor
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.RandomSource
import net.minecraft.world.level.BlockAndTintGetter
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import org.joml.Matrix4f
import org.joml.Vector3f
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Flight parts styled as a block whose textures join (Create's casings: Copycat) joined as it is: over the part itself, into blocks of it
 * beside it, and into other parts styled as it; and those blocks into the part ([covers], by the parts' blocks' appearance).
 */
object JoinedStyle {
	/** How often what's round a part is looked at again (ticks). */
	private const val EVERY = 10

	/** Just inside a block face's edge (blocks from its middle): where a part's looked for on it. */
	private const val INSIDE = 0.48f

	fun init() {
		Copycat.covers = ::covers
	}

	/** Whether [pos]'s face on [side] of what's styled at [entity] is covered by its casing where it meets [query]'s. */
	private fun covers(entity: FlightPartBlockEntity, pos: BlockPos, side: Direction, query: BlockPos): Boolean {
		val at = pos.subtract(entity.blockPos)
		val out = side.step()
		val p = Vector3f(at.x + 0.5f, at.y + 0.5f, at.z + 0.5f).fma(0.5f, out)
		for (axis in Direction.Axis.entries) if (axis != side.axis) {
			val way = (query.get(axis) - pos.get(axis)).coerceIn(-1, 1) * INSIDE
			p.setComponent(axis.ordinal, p.get(axis.ordinal) + way)
		}
		return surface(entity)?.any { JoinedCasing.level(it, out) && JoinedCasing.holds(it, p) } == true
	}

	/** Each styled part's casing as it stands, against its main block's corner: by its block and its style, all it's shaped by. */
	private val surfaces = ConcurrentHashMap<Pair<BlockState, BlockState>, List<SolidQuad>>()

	/** Counts the times resources were loaded: what was made of them before's no good. */
	@Volatile
	private var loaded = 0

	fun forget() {
		loaded++
		surfaces.clear()
	}

	/** [entity]'s casing, styled, that others may run on into; null if it's none (a control panel's is trimmed round). */
	private fun surface(entity: FlightPartBlockEntity): List<SolidQuad>? {
		val material = entity.material ?: return null
		return when (entity) {
			is ThrusterBlockEntity -> surface(entity, ThrusterLook, material)
			is GyroscopeBlockEntity -> surface(entity, GyroscopeLook, material)
			else -> null
		}
	}

	private fun <T : FlightPartBlockEntity> surface(entity: T, look: FlightLook<T>, material: BlockState): List<SolidQuad> =
		surfaces.computeIfAbsent(entity.blockState to material) { casing(entity, look) { true } }

	/** [entity]'s casing, of those of its parts that are [of] it. */
	private fun <T : BlockEntity> casing(entity: T, look: FlightLook<T>, of: (SolidPart) -> Boolean): List<SolidQuad> =
		look.parts(entity).filter { it.styleable && of(it) }.flatMap { part ->
			val mesh = FlightMeshes.meshes[part.mesh] ?: return@flatMap emptyList()
			put(mesh.quads, SolidParts.placement(entity, look, part, mesh, null))
		}

	/** [quads] put by [place]: no longer cells of their own mesh. */
	private fun put(quads: List<SolidQuad>, place: Matrix4f): List<SolidQuad> =
		quads.map { quad -> SolidQuad(quad.corners.map { place.transformPosition(Vector3f(it)) }, quad.uvs, place.transformDirection(Vector3f(quad.normal)).normalize()) }

	/** What a styled part's drawn in, by what was round it when last looked at. */
	private class Joined(val material: BlockState, val state: BlockState, val loaded: Int, val shift: CTSpriteShiftEntry, val near: List<Any>, val around: List<SolidQuad>) {
		val skins = ConcurrentHashMap<Pair<ResourceLocation, Matrix4f?>, Skin>()

		@Volatile
		var looked = 0L
	}

	/** What tells whether [entity]'s joined another way than it was: another object when it is; null if it's not joined. */
	fun of(entity: BlockEntity): Any? = joined(entity)

	private fun joined(entity: BlockEntity): Joined? {
		if (entity !is FlightPartBlockEntity) return null
		val material = entity.material ?: return null
		val level = entity.level ?: return null
		val old = (entity.joined as? Joined)?.takeIf { it.material === material && it.state === entity.blockState && it.loaded == loaded }
		if (old != null && level.gameTime - old.looked in 0 until EVERY) return old
		val shift = shift(material) ?: return null
		val (near, around) = around(entity, material, level)
		val now = old?.takeIf { it.shift === shift && it.near == near } ?: Joined(material, entity.blockState, loaded, shift, near, around)
		// (Not all of a ship's in the same tick.)
		now.looked = level.gameTime - if (old == null) Math.floorMod(entity.blockPos.hashCode(), EVERY) else 0
		entity.joined = now
		return now
	}

	/** How [material]'s texture (what a part's drawn in when it's styled as it) joins, if it does. */
	private fun shift(material: BlockState): CTSpriteShiftEntry? {
		val shaper = Minecraft.getInstance().blockRenderer.blockModelShaper
		val behaviour = (shaper.getBlockModel(material) as? CTModelAccessor)?.`astronautics$behaviour`() ?: return null
		val sprite = shaper.getParticleIcon(material)
		val random = RandomSource.create(0)
		return Direction.entries.firstNotNullOfOrNull { side -> behaviour.getShift(material, random, side, sprite)?.takeIf { it.original === sprite } }
	}

	/** What's round [entity] that its casing would run on into, styled as [material]: what tells it from other surroundings, and its faces against [entity]'s corner. */
	private fun around(entity: FlightPartBlockEntity, material: BlockState, level: Level): Pair<List<Any>, List<SolidQuad>> {
		val own = surface(entity) ?: return emptyList<Any>() to emptyList()
		val corners = own.flatMap { it.corners }
		if (corners.isEmpty()) return emptyList<Any>() to emptyList()
		fun low(of: (Vector3f) -> Float) = floor(corners.minOf(of) + 0.01f).toInt() - 1
		fun high(of: (Vector3f) -> Float) = ceil(corners.maxOf(of) - 0.01f).toInt()
		val near = ArrayList<Any>()
		val quads = ArrayList<SolidQuad>()
		val main = entity.blockPos
		val parts = HashSet<BlockPos>().apply { add(main) }
		for (at in BlockPos.betweenClosed(low { it.x }, low { it.y }, low { it.z }, high { it.x }, high { it.y }, high { it.z })) {
			val pos = main.offset(at)
			val state = level.getBlockState(pos)
			if (state.isAir) continue
			val part = part(level, pos, state)
			if (part != null) {
				if (part.material?.block !== material.block || !parts.add(part.blockPos)) continue
				near += part.blockPos to part.blockState
				val off = part.blockPos.subtract(main)
				surface(part)?.let { quads += put(it, Matrix4f().translate(off.x.toFloat(), off.y.toFloat(), off.z.toFloat())) }
			} else for (side in Direction.entries) {
				if (state.getAppearance(level, pos, side, null, null).block !== material.block || !Block.isFaceFull(state.getShape(level, pos), side)) continue
				val front = pos.relative(side)
				val before = level.getBlockState(front)
				if (before.canOcclude() && Block.isFaceFull(before.getShape(level, front), side.opposite)) continue
				near += pos.immutable() to side
				quads += face(at, side)
			}
		}
		return near to quads
	}

	/** The flight part [pos], in [state], is of, if it's one's. */
	private fun part(level: BlockGetter, pos: BlockPos, state: BlockState): FlightPartBlockEntity? =
		level.getBlockEntity((state.block as? BoundingBlock)?.main(level, pos) ?: pos) as? FlightPartBlockEntity

	/** The face of the block at [at] on [side]. */
	private fun face(at: BlockPos, side: Direction): SolidQuad {
		val normal = side.step()
		val across = if (side.axis == Direction.Axis.X) Vector3f(0f, 0f, 1f) else Vector3f(1f, 0f, 0f)
		val along = Vector3f(normal).cross(across)
		val middle = Vector3f(at.x + 0.5f, at.y + 0.5f, at.z + 0.5f).fma(0.5f, normal)
		val corners = listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f).map { (a, b) -> Vector3f(middle).fma(a * 0.5f, across).fma(b * 0.5f, along) }
		return SolidQuad(corners, FloatArray(8), normal)
	}

	/** What [part] of [entity], as [look] has it, is drawn in, styled as a block whose texture joins; null if it's not. */
	fun <T : BlockEntity> skin(entity: T, look: FlightLook<T>, part: SolidPart): Skin? {
		val joined = joined(entity) ?: return null
		return joined.skins.computeIfAbsent(part.mesh to part.place) {
			val size = joined.shift.type.sheetSize
			val mesh = FlightMeshes.meshes[part.mesh]
			// (What has a tile of its own, unstyled, is casing without its frame, as a control panel's body is, trimmed round itself: so too styled.)
			if (mesh == null || part.tile != null) Skin(joined.shift.target, JoinedCasing.whole(joined.shift.type), null, size)
			else {
				val back = SolidParts.placement(entity, look, part, mesh, null).invert()
				// (And its other parts': its own faces, cut as they are, are looked at by its mesh.)
				val others = casing(entity, look) { it.mesh != part.mesh || it.place != part.place }
				Skin(joined.shift.target, null, JoinedCasing.tiles(mesh, put(joined.around + others, back), joined.shift.type), size)
			}
		}
	}
}
