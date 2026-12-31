package net.kernelpanicsoft.astronautics.space

import com.mojang.brigadier.arguments.DoubleArgumentType
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.CompactBody
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.RemnantSort
import net.kernelpanicsoft.astronautics.physics.galaxy.Star
import net.kernelpanicsoft.astronautics.physics.galaxy.StarId
import net.kernelpanicsoft.astronautics.physics.galaxy.StellarKind
import net.kernelpanicsoft.astronautics.physics.toDegrees
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.network.chat.Component
import net.minecraft.world.level.portal.DimensionTransition
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * `/astronautics space`: into space and round it (until planets lead there): `enter` (home star's cell, just outside its
 * system boundary, facing the star), `where` (the cell you're in, your place in light years, the nearest face), `face` (just inside the nearest
 * face, looking at it: for trying a crossing), `frame` (into a new local frame where you are, in a cell or a system:
 * LocalFrames), `orbit` (by a natural wormhole, the nearest field of rocks in a belt of the star system you're in (or home's: the first belt, or the one asked for), or into a frame round the nearest black hole, neutron star, white dwarf, pulsar... ([KINDS]), or the galaxy's core,
 * looking at it: as near as a ship's safe, or as told).
 */
object SpaceCommands {
	/** How far outside home's system boundary `enter` puts you (blocks). */
	private const val OUTSIDE = 32.0

	fun node(): LiteralArgumentBuilder<CommandSourceStack> =
		Commands.literal("space")
			.then(Commands.literal("enter").executes(::enter))
			.then(Commands.literal("where").executes(::where))
			.then(Commands.literal("face").executes(::face))
			.then(Commands.literal("frame").executes(::frame))
			.then(Commands.literal("orbit").also { orbit ->
				for ((name, end) in listOf("wormhole" to false, "rift" to true)) orbit.then(Commands.literal(name).executes { wormhole(it, 600.0, end) }
					.then(Commands.argument("distance", DoubleArgumentType.doubleArg(1.0, NaturalWormholes.JOIN)).executes { wormhole(it, DoubleArgumentType.getDouble(it, "distance"), end) }))
				orbit.then(Commands.literal("belt").executes { belt(it, 1, 600.0) }
					.then(Commands.argument("which", IntegerArgumentType.integer(1)).executes { belt(it, IntegerArgumentType.getInteger(it, "which"), 600.0) }
						.then(Commands.argument("distance", DoubleArgumentType.doubleArg(1.0, NaturalWormholes.JOIN))
							.executes { belt(it, IntegerArgumentType.getInteger(it, "which"), DoubleArgumentType.getDouble(it, "distance")) })))
				orbit.then(Commands.literal("rings").executes { rings(it, null) }
					.then(Commands.argument("planet", StringArgumentType.word()).executes { rings(it, StringArgumentType.getString(it, "planet")) }))
				for ((name, kind) in KINDS) orbit.then(Commands.literal(name).executes { orbit(it, kind, null) }
					.then(Commands.argument("distance", DoubleArgumentType.doubleArg(1.0)).executes { orbit(it, kind, DoubleArgumentType.getDouble(it, "distance")) }))
			})

	private fun enter(ctx: CommandContext<CommandSourceStack>): Int {
		val player = ctx.source.playerOrException
		val server = ctx.source.server
		val galaxy = GalaxyWorld.of(server)
		val level = SpaceDimensions.level(server, galaxy, galaxy.home.id)
		// (Just outside home's system boundary, facing the star: fly on and you're in the system.)
		val r = SystemDimensions.boundary(galaxy.system(galaxy.home))
		player.changeDimension(DimensionTransition(level, Vec3(r + OUTSIDE, 0.0, 0.0), Vec3.ZERO, 90f, 0f, DimensionTransition.DO_NOTHING))
		ctx.source.sendSuccess({ Component.translatable("commands.astronautics.space.entered") }, false)
		return 1
	}

	private fun where(ctx: CommandContext<CommandSourceStack>): Int {
		val level = ctx.source.level
		val id = SpaceDimensions.cellOf(level.dimension())
		if (id == null) {
			ctx.source.sendFailure(Component.translatable("commands.astronautics.space.not_in_space"))
			return 0
		}
		val galaxy = GalaxyWorld.of(ctx.source.server)
		val cell = galaxy.spaceCells.cell(id) ?: return 0
		val ly = SpaceDimensions.toLy(galaxy, cell, ctx.source.position)
		val nearest = cell.faces.minOf { f -> abs(f.normal[0] * ly[0] + f.normal[1] * ly[1] + f.normal[2] * ly[2] - f.offset) }
		val what = if (id == StarId.CORE) Component.translatable("commands.astronautics.space.core")
			else if (galaxy.spaceCells.isInterstellar(id)) Component.translatable("commands.astronautics.space.interstellar")
			else Component.literal(galaxy.fullName(galaxy.star(id)!!))
		ctx.source.sendSuccess({
			Component.translatable("commands.astronautics.space.where", what, "%.4f".format(ly[0]), "%.4f".format(ly[1]), "%.4f".format(ly[2]),
				cell.faces.size, "%.4f".format(nearest), "%.0f".format(nearest * SpaceDimensions.blocksPerLy(galaxy)))
		}, false)
		return 1
	}

	private fun face(ctx: CommandContext<CommandSourceStack>): Int {
		val player = ctx.source.playerOrException
		val level = ctx.source.level
		val id = SpaceDimensions.cellOf(level.dimension())
		if (id == null) {
			ctx.source.sendFailure(Component.translatable("commands.astronautics.space.not_in_space"))
			return 0
		}
		val galaxy = GalaxyWorld.of(ctx.source.server)
		val cell = galaxy.spaceCells.cell(id) ?: return 0
		val ly = SpaceDimensions.toLy(galaxy, cell, player.position())
		val face = cell.faces.minBy { f -> abs(f.normal[0] * ly[0] + f.normal[1] * ly[1] + f.normal[2] * ly[2] - f.offset) }
		// (Its corners' middle, 100 blocks in, looking out through it.)
		val middle = DoubleArray(3) { k -> face.corners.sumOf { it[k] } / face.corners.size }
		val onFace = SpaceDimensions.toBlocks(galaxy, cell, middle)
		val out = Vec3(face.normal[0], face.normal[1], face.normal[2])
		val at = onFace.subtract(out.scale(100.0))
		player.teleportTo(level, at.x, at.y, at.z, setOf(), yaw(out), pitch(out))
		SpaceDimensions.approach(level, at)
		ctx.source.sendSuccess({ Component.translatable("commands.astronautics.space.at_face") }, false)
		return 1
	}

	private fun frame(ctx: CommandContext<CommandSourceStack>): Int {
		val player = ctx.source.playerOrException
		val level = ctx.source.level
		if (SpaceDimensions.cellOf(level.dimension()) == null && SystemDimensions.starOf(level.dimension()) == null) {
			ctx.source.sendFailure(Component.translatable("commands.astronautics.space.not_in_space"))
			return 0
		}
		// (Its origin where you are, moving as you are: you at rest at it.)
		val at = player.position()
		val v = player.deltaMovement.scale(20.0)
		val (frame, inside) = LocalFrames.make(ctx.source.server, level.dimension(), doubleArrayOf(at.x, at.y, at.z), doubleArrayOf(v.x, v.y, v.z))
		player.changeDimension(DimensionTransition(inside, Vec3.ZERO, Vec3.ZERO, player.yRot, player.xRot, DimensionTransition.DO_NOTHING))
		ctx.source.sendSuccess({ Component.translatable("commands.astronautics.space.framed", frame.id) }, false)
		return 1
	}

	/** What `orbit` goes to (null: the galaxy's core). */
	private val KINDS: Map<String, ((Galaxy, Star) -> Boolean)?> = mapOf("core" to null) +
		(listOf("black_hole" to StellarKind.BLACK_HOLE, "neutron_star" to StellarKind.NEUTRON_STAR, "white_dwarf" to StellarKind.WHITE_DWARF) +
			listOf(StellarKind.NEWBORN, StellarKind.GIANT, StellarKind.SUPERGIANT, StellarKind.STRIPPED).map { it.id to it })
			.associate { (name, kind) -> name to { _: Galaxy, star: Star -> star.kind === kind } } +
		listOf(RemnantSort.MICROQUASAR, RemnantSort.PULSAR, RemnantSort.MILLISECOND, RemnantSort.MAGNETAR).associate { sort ->
			sort.id to { galaxy: Galaxy, star: Star -> star.kind.remnant && CompactBody.of(galaxy, star).sort === sort }
		}

	/** How long a ship `orbit` keeps whole (blocks), and how many times farther than it must it stays. */
	private const val SHIP = 20.0
	private const val CLEAR = 3.0

	/** How far over its system's plane `orbit` puts you (radians): a disk's seen from a little above. */
	private const val ABOVE = 0.15

	/** How far `orbit` looks for one (light years) before it looks here and there in all the galaxy: farther, and going through every cell takes minutes. */
	private const val SEARCH = 50.0

	/** How many of the galaxy's places it looks in then. */
	private const val SAMPLED = 30_000

	/** How far (true blocks) from [body]'s middle an orbit's clear of its tides and its light: out of a ship's danger, ten of a black hole's horizons, three of a white dwarf's radii. */
	fun clear(body: PlayBody): Double = maxOf(CLEAR * cbrt(2.0 * SphereFrames.gm(body) * SHIP / AstronauticsConfig.Server.BlackHoles.shipTidalStrength),
		(if (body.kind === StellarKind.BLACK_HOLE) 10.0 else 3.0) * CompactStars.radius(body))

	private fun orbit(ctx: CommandContext<CommandSourceStack>, kind: ((Galaxy, Star) -> Boolean)?, distance: Double?): Int {
		val player = ctx.source.playerOrException
		val server = ctx.source.server
		val galaxy = GalaxyWorld.of(server)
		val star = if (kind == null) galaxy.coreStar else nearest(galaxy, SpaceDimensions.lyAt(galaxy, ctx.source.level, player.position()) ?: galaxy.position(galaxy.home, 0.0), kind)
		if (star == null) {
			ctx.source.sendFailure(Component.translatable("commands.astronautics.space.none_near", SEARCH.toInt()))
			return 0
		}
		val body = SystemDimensions.play(galaxy.system(star)).stars[0]
		val r = maxOf(distance ?: clear(body), 1.01 * CompactStars.radius(body))
		val k = r / SphereFrames.SYSTEM_GRID
		val speed = sqrt(SphereFrames.gm(body) / r) / SphereFrames.SYSTEM_GRID
		val (_, level) = LocalFrames.make(server, SystemDimensions.key(star.id), doubleArrayOf(k * cos(ABOVE), k * sin(ABOVE), 0.0), doubleArrayOf(0.0, 0.0, -speed))
		player.teleportTo(level, 0.0, 0.0, 0.0, setOf(), 90f, toDegrees(ABOVE).toFloat())
		PlayerOrientation.reset(player, level.dimension())
		ctx.source.sendSuccess({ Component.translatable("commands.astronautics.space.orbiting", galaxy.fullName(star), "%,.0f".format(r)) }, true)
		return 1
	}

	/** To the nearest natural wormhole's mouth (of those between stars; or the home system's, to the [end]), [distance] blocks from it in its frame, looking at it. */
	private fun wormhole(ctx: CommandContext<CommandSourceStack>, distance: Double, end: Boolean): Int {
		val player = ctx.source.playerOrException
		val server = ctx.source.server
		val galaxy = GalaxyWorld.of(server)
		val from = SpaceDimensions.lyAt(galaxy, ctx.source.level, player.position()) ?: galaxy.position(galaxy.home, 0.0)
		val (link, star) = if (end) galaxy.wormholes.toTheEnd to galaxy.home else galaxy.wormholes.near(from[0], from[1], from[2], SEARCH).firstOrNull() ?: run {
			ctx.source.sendFailure(Component.translatable("commands.astronautics.space.none_near", SEARCH.toInt()))
			return 0
		}
		val level = NaturalWormholes.by(server, link, star.id) ?: return 0
		// (A tear's looked at square on.)
		val out = if (link.torn) galaxy.wormholes.endRift.normal.let { Vec3(it[0], it[1], it[2]) } else Vec3(1.0, 0.0, 0.0)
		player.teleportTo(level, out.x * distance, out.y * distance - player.eyeHeight, out.z * distance, setOf(), yaw(out.reverse()), 0f)
		PlayerOrientation.reset(player, level.dimension())
		ctx.source.sendSuccess({ Component.translatable("commands.astronautics.space.by_wormhole", galaxy.fullName(star), galaxy.star(link.other(star.id))?.let { Component.literal(galaxy.fullName(it)) } ?: Component.translatable("commands.astronautics.galaxy.the_end")) }, true)
		return 1
	}

	/** To the field of rocks nearest you in the [which]th belt of the star's system you're in (or home's), [distance] blocks from its middle in its frame, looking at it. */
	private fun belt(ctx: CommandContext<CommandSourceStack>, which: Int, distance: Double): Int {
		val player = ctx.source.playerOrException
		val server = ctx.source.server
		val galaxy = GalaxyWorld.of(server)
		val here = Elsewhere.of(galaxy, { LocalFrames.frame(server, it) }, ctx.source.level.dimension(), ctx.source.level.seaLevel, Vector3d(player.x, player.y, player.z), LocalFrames.now(server))
		val star = here?.star ?: galaxy.home.id
		val fields = Belts.of(galaxy, star, which - 1)
		val id = fields?.nearest(here?.at ?: DoubleArray(3), LocalFrames.now(server)) ?: run {
			ctx.source.sendFailure(Component.translatable("commands.astronautics.space.no_belt"))
			return 0
		}
		val level = Belts.by(server, LocalFrames.Field(star, which - 1, id)) ?: return 0
		player.teleportTo(level, distance, -player.eyeHeight.toDouble(), 0.0, setOf(), 90f, 0f)
		PlayerOrientation.reset(player, level.dimension())
		ctx.source.sendSuccess({ Component.translatable("commands.astronautics.space.in_belt", fields.belt.name) }, true)
		return 1
	}

	/** In among the rocks of the rings of the giant at [path] in the star's system you're in (or home's); or of the first there with bright ones. */
	private fun rings(ctx: CommandContext<CommandSourceStack>, path: String?): Int {
		val player = ctx.source.playerOrException
		val server = ctx.source.server
		val galaxy = GalaxyWorld.of(server)
		val star = Elsewhere.of(galaxy, { LocalFrames.frame(server, it) }, ctx.source.level.dimension(), ctx.source.level.seaLevel, Vector3d(player.x, player.y, player.z), LocalFrames.now(server))?.star ?: galaxy.home.id
		val play = SystemDimensions.play(galaxy.system(galaxy.star(star)!!))
		val body = if (path != null) play.body(path) else play.bodies.firstOrNull { it.star < 0 && PlanetRings.of(play, it)?.bright == true }
		val rocks = body?.let { PlanetRings.rocks(play, it) } ?: run {
			ctx.source.sendFailure(Component.translatable("commands.astronautics.space.no_rings"))
			return 0
		}
		// (The middle of where they're deepest, going round as they do; a while past their noon, out of the giant's shadow.)
		val depths = rocks.rings.profile()
		val deep = depths.indices.filter { depths[it] > 0.7f * depths.max() }.let { it[it.size / 2] }
		val out = (rocks.rings.inner + (deep + 0.5) / depths.size * (rocks.rings.outer - rocks.rings.inner)) * rocks.radius
		val key = SphereFrames.mapKey(star, body.path)
		val k = 1.0 / Grid.scale(galaxy, key)
		val speed = rocks.rate(out) * out
		val middle = DoubleArray(3).also { play.position(body, LocalFrames.now(server), it) }
		val noon = (0 until 64).map { it * PI / 32.0 }.minBy { round -> rocks.at(1.0, round, 0.0).let { way -> (0..2).sumOf { way[it] * middle[it] } } }
		val at = rocks.at(out, noon + 1.0, 0.0)
		val way = rocks.at(1.0, noon + 1.0 + 0.5 * PI, 0.0)
		val (_, level) = LocalFrames.make(server, key, DoubleArray(3) { at[it] * k }, DoubleArray(3) { way[it] * speed * k })
		val up = Vector3d(rocks.rings.pole).mul(60.0)
		player.teleportTo(level, up.x, up.y - player.eyeHeight, up.z, setOf(), 90f, 0f)
		PlayerOrientation.reset(player, level.dimension())
		ctx.source.sendSuccess({ Component.translatable("commands.astronautics.space.in_rings", body.name) }, true)
		return 1
	}

	/** The nearest star of [kind] to [at] (light years), looked for farther and farther out to [SEARCH]. */
	private fun nearest(galaxy: Galaxy, at: DoubleArray, kind: (Galaxy, Star) -> Boolean): Star? {
		var range = 12.5
		while (range <= SEARCH) {
			galaxy.near(at[0], at[1], at[2], range).filter { kind(galaxy, it) }
				.minByOrNull { star -> galaxy.position(star, 0.0).let { p -> (0..2).sumOf { (p[it] - at[it]) * (p[it] - at[it]) } } }?.let { return it }
			range *= 2.0
		}
		// (A kind there are few of: the nearest of those met with among stars taken from all over the galaxy.)
		return galaxy.sample(SAMPLED).filter { kind(galaxy, it) }.minByOrNull { star -> galaxy.position(star, 0.0).let { p -> (0..2).sumOf { (p[it] - at[it]) * (p[it] - at[it]) } } }
	}

	private fun yaw(d: Vec3) = toDegrees(atan2(-d.x, d.z)).toFloat()

	private fun pitch(d: Vec3) = toDegrees(-asin(d.y.coerceIn(-1.0, 1.0))).toFloat()
}
