package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.CellFace
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.SpaceCell
import net.kernelpanicsoft.astronautics.physics.galaxy.StarId
import net.kernelpanicsoft.astronautics.world.DynamicDimensions
import net.kernelpanicsoft.astronautics.world.AstronauticsDimensions
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.event.level.BlockEvent
import dev.ryanhcode.sable.Sable
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.tick.ServerTickEvent
import net.kernelpanicsoft.astronautics.entity.AstronauticsEntities
import qouteall.imm_ptl.core.portal.Portal
import net.neoforged.neoforge.event.level.LevelEvent
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage
import qouteall.imm_ptl.core.portal.global_portals.VerticalConnectingPortal
import qouteall.imm_ptl.core.portal.global_portals.WorldWrappingPortal
import qouteall.imm_ptl.core.portal.shape.SpecialFlatPortalShape
import qouteall.q_misc_util.my_util.Mesh2D
import java.lang.Long.parseUnsignedLong
import java.lang.Long.toHexString
import kotlin.math.abs

/**
 * The galaxy's space cells (SpaceCells) as dimensions: one each (`space/s_<id>` round a star, `space/i_<id>` an
 * interstellar one: the id hidden, never shown; `space/b_<id>` the central black hole's), made when first wanted (DynamicDimensions). A cell's place in light
 * years maps to its dimension's blocks round its seed, [blocksPerLy] the same in every cell, so its faces are
 * Immersive Portals global portals straight across to its neighbours' (a translation by the seeds' difference).
 *
 * Lazily: a face's portal (and its neighbour's dimension, which must exist first: IP drops a global portal whose
 * destination is missing) is made only when a player comes within [APPROACH] spacings of it. Going between cells
 * without warp is allowed, only very slow: a cell is millions of blocks across.
 *
 * Space holds no static blocks: nothing's placed outside Sable's plots (ships' and stations' blocks), and chunks outside
 * them are never saved ([keepsChunk]: SpaceChunkSaveMixin).
 */
object SpaceDimensions {
	/** How near a face (in spacings) a player comes before its portal is made. */
	const val APPROACH = 0.02

	/** The most a cell may reach from its seed (spacings) that still fits in a dimension: the scale's margin. */
	private const val MOST_REACH = 3.0

	/** How far from a dimension's centre a cell may reach (blocks): inside the ±15M the world must work to. */
	private const val ROOM = 14_000_000.0

	private const val TAG = "astronautics:cell_face"

	/** Whether [level] is space: a cell's or a star system's (SystemDimensions). */
	@JvmStatic
	fun isSpace(level: Level): Boolean =
		cellOf(level.dimension()) != null || SystemDimensions.starOf(level.dimension()) != null || LocalFrames.idOf(level.dimension()) != null

	/** Whether [level]'s chunk at [pos] is saved: always, but in space only a Sable plot's. */
	@JvmStatic
	fun keepsChunk(level: ServerLevel, pos: ChunkPos): Boolean = !isSpace(level) || Sable.HELPER.getContaining(level, pos) != null

	fun init() {
		// (Space has no floor, ceiling or edge: Immersive Portals' dimension stacking and world wrapping portals don't
		// belong in it, and would clash with its faces and boundaries.)
		NeoForge.EVENT_BUS.addListener<LevelEvent.Load> { event ->
			val level = event.level as? ServerLevel ?: return@addListener
			if (!isSpace(level)) return@addListener
			val storage = GlobalPortalStorage.get(level)
			// (A system's boundary's crossed by frames now, by their grids: its spheres from before taken away.)
			if (storage.data.any { it.portalTag == SystemDimensions.TAG }) storage.removePortals { it.portalTag == SystemDimensions.TAG }
			val stray = storage.data.filter { it is VerticalConnectingPortal || it is WorldWrappingPortal }
			if (stray.isEmpty()) return@addListener
			CreateAstronautics.LOGGER.warn("Space {}: removed {} dimension stacking or world wrapping portals", level.dimension().location(), stray.size)
			storage.removePortals { it is VerticalConnectingPortal || it is WorldWrappingPortal }
		}
		// (No block placed in space but in a ship's or station's plot.)
		NeoForge.EVENT_BUS.addListener<BlockEvent.EntityPlaceEvent> { event ->
			val level = event.level as? Level ?: return@addListener
			if (!isSpace(level) || Sable.HELPER.getContaining(level, event.pos) != null) return@addListener
			event.isCanceled = true
			(event.entity as? Player)?.displayClientMessage(Component.translatable("message.astronautics.space.no_blocks"), true)
		}
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { event ->
			val server = event.server
			if (server.tickCount % 20 != 0) return@addListener
			// (A copy: a player nearing a system makes its level, adding to the server's.)
			for (level in server.allLevels.toList()) {
				if (cellOf(level.dimension()) == null || level.players().isEmpty()) continue
				for (player in level.players()) approach(level, player.position())
			}
		}
	}

	/** Blocks per light year in [galaxy]'s cells: its biggest cells fit ±[ROOM]. */
	fun blocksPerLy(galaxy: Galaxy): Double = ROOM / (MOST_REACH * galaxy.spaceCells.spacing)

	/** Cell [id]'s dimension key. */
	fun key(galaxy: Galaxy, id: Long): ResourceKey<Level> {
		// (A star's, an interstellar cell's, or the central black hole's.)
		val kind = if (id == StarId.CORE) "b" else if (galaxy.spaceCells.isInterstellar(id)) "i" else "s"
		return ResourceKey.create(Registries.DIMENSION, CreateAstronautics.id("space/${kind}_${toHexString(id)}"))
	}

	/** The cell [key] is the dimension of, or null if it's no cell's. */
	fun cellOf(key: ResourceKey<Level>): Long? {
		val id = key.location()
		if (id.namespace != CreateAstronautics.MOD_ID || !id.path.startsWith("space/")) return null
		return parseUnsignedLong(id.path.substringAfter('_'), 16)
	}

	/** Cell [id]'s level, made if it isn't yet. */
	fun level(server: MinecraftServer, galaxy: Galaxy, id: Long): ServerLevel =
		DynamicDimensions.getOrCreate(server, key(galaxy, id)) { DynamicDimensions.voidStem(server, AstronauticsDimensions.SPACE) }

	/** A place in light years (the galaxy's frame) in cell [cell]'s dimension's blocks. */
	fun toBlocks(galaxy: Galaxy, cell: SpaceCell, ly: DoubleArray): Vec3 {
		val k = blocksPerLy(galaxy)
		return Vec3((ly[0] - cell.centre[0]) * k, (ly[1] - cell.centre[1]) * k, (ly[2] - cell.centre[2]) * k)
	}

	/**
	 * Where [pos] in [level] is in light years (the galaxy's frame): in a cell's dimension by its scale, in a star system's
	 * by the system's round the star; null elsewhere.
	 */
	fun lyAt(galaxy: Galaxy, level: Level, pos: Vec3): DoubleArray? {
		// (In a frame or a sphere of influence (nested, each its own grid): where it is out in the system or cell they're in.)
		val (key, at) = SphereFrames.outward(level, SpaceClock.seconds(level), doubleArrayOf(pos.x, pos.y, pos.z)) ?: return lyAt(galaxy, level.dimension(), pos)
		return lyAt(galaxy, key, Vec3(at[0], at[1], at[2]))
	}

	/**
	 * Where [pos] in dimension [key] is in light years: in a cell's by its scale, in a system's round its star, in a
	 * body's map carried out to its system at play time [t]; else null.
	 */
	fun lyAt(galaxy: Galaxy, key: ResourceKey<Level>, pos: Vec3, t: Double = 0.0): DoubleArray? {
		if (SphereFrames.mapOf(key) != null) {
			val (outer, at) = SphereFrames.outward(galaxy, { null }, key, t, doubleArrayOf(pos.x, pos.y, pos.z))
			return if (outer == key) null else lyAt(galaxy, outer, Vec3(at[0], at[1], at[2]), t)
		}
		cellOf(key)?.let { id -> return galaxy.spaceCells.cell(id)?.let { toLy(galaxy, it, pos) } }
		val star = SystemDimensions.starOf(key)?.let { galaxy.star(it) } ?: return null
		val centre = galaxy.position(star, 0.0)
		// (A system's map's its own grid, round its star.)
		val k = Grid.LIGHT_YEAR / Grid.scale(galaxy, key)
		return doubleArrayOf(centre[0] + pos.x / k, centre[1] + pos.y / k, centre[2] + pos.z / k)
	}

	/** A place in cell [cell]'s dimension in light years. */
	fun toLy(galaxy: Galaxy, cell: SpaceCell, pos: Vec3): DoubleArray {
		val k = blocksPerLy(galaxy)
		return doubleArrayOf(cell.centre[0] + pos.x / k, cell.centre[1] + pos.y / k, cell.centre[2] + pos.z / k)
	}

	/** Makes the portals of the faces of [level]'s cell near [pos] (blocks), and their neighbours' dimensions. */
	fun approach(level: ServerLevel, pos: Vec3) {
		val id = cellOf(level.dimension()) ?: return
		val galaxy = GalaxyWorld.of(level.server)
		val cell = galaxy.spaceCells.cell(id) ?: return
		val ly = toLy(galaxy, cell, pos)
		val near = APPROACH * galaxy.spaceCells.spacing
		val storage = GlobalPortalStorage.get(level)
		for (face in cell.faces) {
			val distance = abs(face.normal[0] * ly[0] + face.normal[1] * ly[1] + face.normal[2] * ly[2] - face.offset)
			if (distance > near) continue
			val there = key(galaxy, face.neighbour)
			if (storage.data.any { it.portalTag == TAG && it.destDim == there }) continue
			level(level.server, galaxy, face.neighbour)
			storage.addPortal(facePortal(level, galaxy, cell, face))
		}
	}

	/**
	 * [face]'s portal in [cell]'s [level]: the face's polygon (its fitted rectangle in the plane, the polygon a fan of
	 * triangles in it), facing into the cell, leading to the neighbour's dimension at the same place in light years.
	 */
	fun facePortal(level: ServerLevel, galaxy: Galaxy, cell: SpaceCell, face: CellFace): Portal {
		val k = blocksPerLy(galaxy)
		val corners = face.corners.map { toBlocks(galaxy, cell, it) }
		// (Facing in: IP's normal is axisW × axisH, and things on its side go through.)
		val m = Vec3(-face.normal[0], -face.normal[1], -face.normal[2])
		val ref = if (abs(m.x) < 0.9) Vec3(1.0, 0.0, 0.0) else Vec3(0.0, 1.0, 0.0)
		val w = m.cross(ref).normalize()
		val h = m.cross(w)
		val base = corners[0]
		val us = corners.map { it.subtract(base).dot(w) }
		val vs = corners.map { it.subtract(base).dot(h) }
		val (u0, u1) = us.min() to us.max()
		val (v0, v1) = vs.min() to vs.max()
		val width = (u1 - u0).coerceAtLeast(1e-3)
		val height = (v1 - v0).coerceAtLeast(1e-3)
		val origin = base.add(w.scale((u0 + u1) / 2.0)).add(h.scale((v0 + v1) / 2.0))
		val mesh = Mesh2D()
		val nx = { i: Int -> (us[i] - (u0 + u1) / 2.0) / (width / 2.0) }
		val ny = { i: Int -> (vs[i] - (v0 + v1) / 2.0) / (height / 2.0) }
		for (i in 1 until corners.size - 1) {
			val t = mesh.addTriangle(nx(0), ny(0), nx(i), ny(i), nx(i + 1), ny(i + 1))
			mesh.turnTriangleToCounterClockwise(t)
		}
		val neighbour = galaxy.spaceCells.seed(face.neighbour)!!
		val shift = Vec3((cell.centre[0] - neighbour[0]) * k, (cell.centre[1] - neighbour[1]) * k, (cell.centre[2] - neighbour[2]) * k)
		val portal = AstronauticsEntities.CELL_FACE_PORTAL.get().create(level)!!
		portal.originPos = origin
		portal.setOrientationAndSize(w, h, width, height)
		portal.portalShape = SpecialFlatPortalShape(mesh)
		portal.setDestinationDimension(key(galaxy, face.neighbour))
		portal.setDestination(origin.add(shift))
		portal.portalTag = TAG
		portal.isInteractable = false
		return portal
	}
}
