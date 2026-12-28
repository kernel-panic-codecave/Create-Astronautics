package net.kernelpanicsoft.astronautics.world

import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Body
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass
import net.kernelpanicsoft.astronautics.space.GlobeMaps
import net.kernelpanicsoft.astronautics.space.Grid
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.SharedSuggestionProvider
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.minecraft.world.level.levelgen.Heightmap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * `/astronautics planet`: planets' surface levels (PlanetSurfaces), for trying them out.
 *
 * - `create <name> <class> [size]`: a planet of its own of a class (its style's surface), [size] blocks across.
 * - `visit <body>`: the home system's body by its path (`0` Vulkan, `4` Mars, `3.1` the Moon, `5.2` Europa): its surface level, made
 *   as it would be (its size from its radius, its own seed, as its globe shows it); Earth is the overworld, Vulkan the
 *   nether's surface.
 * - `orbit <body>`: into the home system's body's sphere of influence (SphereFrames), over its globe.
 * - `tp <name>`: onto a planet made before (by `create`, or `visit`'s, named `home_<path>`).
 * - `list`, and `remove <name>` (its level and its files).
 *
 * Teleports land a player on dry ground near the planet's middle; run by anything else (the console, a function), the
 * planet's only made.
 */
object PlanetCommands {
	/** A planet made by `create` this many blocks across, unless told. */
	private const val DEFAULT_SIZE = 8192

	fun node(): LiteralArgumentBuilder<CommandSourceStack> =
		Commands.literal("planet")
			.then(Commands.literal("create").then(Commands.argument("name", StringArgumentType.word())
				.then(Commands.argument("class", StringArgumentType.word())
					.suggests { ctx, builder -> SharedSuggestionProvider.suggest(styledClasses(ctx.source).map { it.letter }, builder) }
					.executes { create(it, DEFAULT_SIZE) }
					.then(Commands.argument("size", IntegerArgumentType.integer(1024, 1 shl 22))
						.executes { create(it, IntegerArgumentType.getInteger(it, "size")) }))))
			.then(Commands.literal("visit").then(Commands.argument("body", StringArgumentType.word())
				.suggests { ctx, builder -> SharedSuggestionProvider.suggest(homeBodies(ctx.source).map { it.path }, builder) }
				.executes(::visit)))
			.then(Commands.literal("orbit").then(Commands.argument("body", StringArgumentType.word())
				.suggests { ctx, builder -> SharedSuggestionProvider.suggest(homeBodies(ctx.source).map { it.path }, builder) }
				.executes(::orbit)))
			.then(Commands.literal("tp").then(Commands.argument("name", StringArgumentType.word())
				.suggests { ctx, builder -> SharedSuggestionProvider.suggest(PlanetSurfaces.list(ctx.source.server).keys, builder) }
				.executes(::tp)))
			.then(Commands.literal("list").executes(::list))
			.then(Commands.literal("remove").then(Commands.argument("name", StringArgumentType.word())
				.suggests { ctx, builder -> SharedSuggestionProvider.suggest(PlanetSurfaces.list(ctx.source.server).keys, builder) }
				.executes(::remove)))

	/** The planet classes with a style (a surface to make). */
	private fun styledClasses(source: CommandSourceStack): List<PlanetClass> =
		PlanetClassFiles.classes(source.server.registryAccess()).all.filter { PlanetStyles.of(source.server.registryAccess(), it) != null }

	/** The home system's bodies, planets and moons. */
	private fun homeBodies(source: CommandSourceStack): List<Body> {
		val galaxy = GalaxyWorld.of(source.server)
		return galaxy.system(galaxy.home).planets.flatMap { listOf(it) + it.moons }
	}

	private fun create(ctx: CommandContext<CommandSourceStack>, size: Int): Int {
		val source = ctx.source
		val name = StringArgumentType.getString(ctx, "name").lowercase()
		if (!ResourceLocation.isValidPath(name)) return fail(source, "commands.astronautics.planet.bad_name", name)
		val letter = StringArgumentType.getString(ctx, "class")
		val planetClass = PlanetClassFiles.classes(source.server.registryAccess()).all.let { all -> all.firstOrNull { it.letter.equals(letter, true) } ?: all.firstOrNull { it.id.substringAfter(':') == letter } }
			?: return fail(source, "commands.astronautics.planet.no_class", letter)
		val style = PlanetStyles.of(source.server.registryAccess(), planetClass)
			?: return fail(source, "commands.astronautics.planet.no_style", letter)
		// (Its width whole cells of 64 blocks, half as high; as a body's surface is shaped, GlobeMaps.shapeOf.)
		val side = size / 64 * 64
		val shape = PlanetNoise.Shape(0, 0, side / 2, maxOf(256, side / 64 / 16 * 16), climateScale = 8192.0 / side, halfZ = side / 4,
			biomeScale = PlanetNoise.biomes(side).first, split = true, whole = true, regions = PlanetNoise.biomes(side).second, ranges = PlanetNoise.ranges(side))
		val seed = source.server.overworld().seed xor (name.hashCode().toLong() * 0x9E3779B97F4A7C15uL.toLong())
		val level = PlanetSurfaces.level(source.server, name, shape, style, seed)
		source.sendSuccess({ Component.translatable("commands.astronautics.planet.created", name, letter, side) }, true)
		return land(source, level, shape.centreX, shape.centreZ)
	}

	private fun visit(ctx: CommandContext<CommandSourceStack>): Int {
		val source = ctx.source
		val server = source.server
		val path = StringArgumentType.getString(ctx, "body")
		val body = homeBodies(source).firstOrNull { it.path == path }
			?: return fail(source, "commands.astronautics.planet.no_body", path)
		if (body.build.giant) return fail(source, "commands.astronautics.planet.no_surface", body.name)
		val galaxy = GalaxyWorld.of(server)
		val level = PlanetSurfaces.surface(server, galaxy.home.id, body)
			?: return fail(source, "commands.astronautics.planet.no_style", body.planetClass.letter)
		val shape = PlanetSurfaces.plan(server, galaxy.home.id, body)?.shape
			?: GlobeMaps.shapeOf(SystemDimensions.play(galaxy.system(galaxy.home)).body(body.path)!!)
		source.sendSuccess({ Component.translatable("commands.astronautics.planet.visiting", body.name, body.planetClass.letter, shape.side) }, true)
		// (Earth and Vulkan are the overworld and the nether, as they are: landed near their middles.)
		if (body.overworld || body.nether) return land(source, level, 0, 0)
		return land(source, level, shape.centreX, shape.centreZ)
	}

	/**
	 * Into a circular orbit round the home system's body, [ORBIT] blocks over its shell (over its globe, if it has no
	 * surface), over its equator: in a frame falling through its map (LocalFrames), at the frame's origin, looking down.
	 */
	private fun orbit(ctx: CommandContext<CommandSourceStack>): Int {
		val source = ctx.source
		val server = source.server
		val path = StringArgumentType.getString(ctx, "body")
		val galaxy = GalaxyWorld.of(server)
		val play = SystemDimensions.play(galaxy.system(galaxy.home))
		val body = play.body(path)?.takeIf { it.star < 0 } ?: return fail(source, "commands.astronautics.planet.no_body", path)
		val sf = SphereFrames
		val radius = sf.trueRadius(body)
		source.sendSuccess({ Component.translatable("commands.astronautics.planet.orbiting", body.name, "%.0f".format(radius)) }, true)
		val player = source.player ?: return 1
		val map = sf.mapKey(galaxy.home.id, path)
		val grid = Grid.scale(galaxy, map)
		val r = (sf.shell(server, galaxy.home.id, body) ?: radius) + ORBIT
		// (Over the equator on +x, going east as the ground does there (−z), at circular speed.)
		val speed = sqrt(sf.gm(body) / r)
		val (_, level) = LocalFrames.make(server, map, doubleArrayOf(r / grid, 0.0, 0.0), doubleArrayOf(0.0, 0.0, -speed / grid))
		// (Looking down: toward the planet, −x.)
		player.teleportTo(level, 0.0, 0.0, 0.0, setOf(), 90f, 0f)
		// (Its yaw and pitch the level's, as a command means them: no frame carried from where it was.)
		PlayerOrientation.reset(player, level.dimension())
		return 1
	}

	/** How far over its shell `orbit` puts you (true blocks): well clear of the ground, on a circular orbit. */
	private const val ORBIT = 20_000.0

	private fun tp(ctx: CommandContext<CommandSourceStack>): Int {
		val source = ctx.source
		val name = StringArgumentType.getString(ctx, "name").lowercase()
		val shape = PlanetSurfaces.list(source.server)[name] ?: return fail(source, "commands.astronautics.planet.unknown", name)
		val level = source.server.getLevel(PlanetSurfaces.key(name)) ?: return fail(source, "commands.astronautics.planet.unknown", name)
		return land(source, level, shape.centreX, shape.centreZ)
	}

	private fun list(ctx: CommandContext<CommandSourceStack>): Int {
		val planets = PlanetSurfaces.list(ctx.source.server)
		for ((name, shape) in planets) ctx.source.sendSuccess({ Component.translatable("commands.astronautics.planet.entry", name, shape.side) }, false)
		ctx.source.sendSuccess({ Component.translatable("commands.astronautics.planet.count", planets.size) }, false)
		return planets.size
	}

	private fun remove(ctx: CommandContext<CommandSourceStack>): Int {
		val name = StringArgumentType.getString(ctx, "name").lowercase()
		if (name !in PlanetSurfaces.list(ctx.source.server)) return fail(ctx.source, "commands.astronautics.planet.unknown", name)
		PlanetSurfaces.remove(ctx.source.server, name)
		ctx.source.sendSuccess({ Component.translatable("commands.astronautics.planet.removed", name) }, true)
		return 1
	}

	/**
	 * The player put down in [level] near ([x], [z]): on the first dry ground found going out in rings (16 blocks apart,
	 * up to 128 out), else there anyway.
	 */
	private fun land(source: CommandSourceStack, level: ServerLevel, x: Int, z: Int): Int {
		val player = source.player ?: return 1
		fun top(px: Int, pz: Int): Int = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, px, pz)
		fun dry(px: Int, pz: Int): Boolean = level.getFluidState(BlockPos(px, top(px, pz) - 1, pz)).isEmpty
		var at = x to z
		search@ for (r in 0..128 step 16) {
			val ring = if (r == 0) listOf(0 to 0) else (0 until 8).map { k ->
				val a = k * PI / 4
				(r * cos(a)).toInt() to (r * sin(a)).toInt()
			}
			for ((dx, dz) in ring) if (dry(x + dx, z + dz)) { at = (x + dx) to (z + dz); break@search }
		}
		val (px, pz) = at
		player.teleportTo(level, px + 0.5, top(px, pz).toDouble(), pz + 0.5, setOf(), player.yRot, player.xRot)
		PlayerOrientation.reset(player, level.dimension())
		source.sendSuccess({ Component.translatable("commands.astronautics.planet.landed", level.dimension().location().toString(), px, pz) }, false)
		return 1
	}

	private fun fail(source: CommandSourceStack, key: String, vararg args: Any): Int {
		source.sendFailure(Component.translatable(key, *args))
		return 0
	}
}
