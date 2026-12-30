package net.kernelpanicsoft.astronautics.galaxy

import com.mojang.brigadier.arguments.DoubleArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import net.kernelpanicsoft.astronautics.physics.galaxy.CompactBody
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.Greek
import net.kernelpanicsoft.astronautics.physics.galaxy.Star
import net.kernelpanicsoft.astronautics.physics.galaxy.StarId
import net.kernelpanicsoft.astronautics.world.Ores
import net.kernelpanicsoft.astronautics.space.CompactStars
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.world.PlanetClassFiles
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.network.chat.Component
import kotlin.math.sqrt

/**
 * `/astronautics galaxy`: the world's galaxy inspected. `info`; `home`; `star <id>`; `system <id>`; `near <range> [<id>]`
 * (the stars within range light years of a star, home by default); `at <x> <y> <z>` (whose Voronoi cell a place in
 * light years is in: the nearest star). All at the galactic clock's time now, worked out off the server thread.
 */
object GalaxyCommands {
	private const val LISTED = 20

	fun node(): LiteralArgumentBuilder<CommandSourceStack> =
		Commands.literal("galaxy")
			.then(Commands.literal("info").executes(::info))
			.then(Commands.literal("home").executes { ctx -> system(ctx, "home") })
			.then(Commands.literal("star").then(Commands.argument("star", StringArgumentType.greedyString()).executes { ctx -> star(ctx, named(ctx)) }))
			.then(Commands.literal("system").then(Commands.argument("star", StringArgumentType.greedyString()).executes { ctx -> system(ctx, named(ctx)) }))
			.then(Commands.literal("near").then(Commands.argument("range", DoubleArgumentType.doubleArg(0.1, 200.0))
				.executes { ctx -> near(ctx, "home") }
				.then(Commands.argument("star", StringArgumentType.greedyString()).executes { ctx -> near(ctx, named(ctx)) })))
			.then(Commands.literal("at").then(Commands.argument("x", DoubleArgumentType.doubleArg())
				.then(Commands.argument("y", DoubleArgumentType.doubleArg()).then(Commands.argument("z", DoubleArgumentType.doubleArg()).executes(::at)))))

	private fun named(ctx: CommandContext<CommandSourceStack>): String = StringArgumentType.getString(ctx, "star")

	/** The line for a star that [text] doesn't name ([Galaxy.lookup] takes a designation, a full name, an id or home). */
	private fun unknown(text: String) = listOf(Component.translatable("commands.astronautics.galaxy.bad_id", text))

	/** [work] off thread, its lines sent back (or a failure). */
	private fun reply(ctx: CommandContext<CommandSourceStack>, work: (Galaxy, Double) -> List<Component>): Int {
		val source = ctx.source
		val years = GalaxyWorld.years(source.server)
		GalaxyWorld.query(source.server, { galaxy -> work(galaxy, years) }, { lines ->
			for (line in lines) source.sendSuccess({ line }, false)
		}, { source.sendFailure(Component.translatable("commands.astronautics.galaxy.failed")) })
		return 1
	}

	private fun info(ctx: CommandContext<CommandSourceStack>) = reply(ctx) { galaxy, years ->
		val home = galaxy.position(galaxy.home, years)
		listOf(Component.translatable("commands.astronautics.galaxy.info", galaxy.parameters.preset.id, big(galaxy.parameters.stars),
			ly(galaxy.radius), "%.2f".format(galaxy.cellSize), big(years)),
			Component.translatable("commands.astronautics.galaxy.info_home", place(home), ly(sqrt(home[0] * home[0] + home[2] * home[2]))),
			Component.translatable("commands.astronautics.galaxy.info_core", big(galaxy.core.mass), "%,.0f".format(CompactStars.horizon(SystemDimensions.play(galaxy.system(galaxy.coreStar)).stars[0]))))
	}

	private fun star(ctx: CommandContext<CommandSourceStack>, text: String) = reply(ctx) { galaxy, years ->
		val star = galaxy.lookup(text) ?: return@reply unknown(text)
		listOf(describe(galaxy, star, years))
	}

	private fun describe(galaxy: Galaxy, star: Star, years: Double): Component {
		val system = galaxy.system(star)
		return Component.translatable("commands.astronautics.galaxy.star", galaxy.fullName(star), StarId.format(star.id), CompactBody.describe(galaxy, star),
			star.spectralClass.letter.toString(), "%.3g".format(star.mass), "%.3g".format(star.luminosity), "%.0f".format(star.temperature),
			big(star.age), place(galaxy.position(star, years)), system.planets.size)
	}

	private fun system(ctx: CommandContext<CommandSourceStack>, text: String) = reply(ctx) { galaxy, years ->
		val star = galaxy.lookup(text) ?: return@reply unknown(text)
		val system = galaxy.system(star)
		val lines = ArrayList<Component>()
		lines += describe(galaxy, star, years)
		// (A multiple system's stars: Alpha, then each companion with its orbit's size.)
		for (companion in star.companions) lines += Component.translatable("commands.astronautics.galaxy.companion",
			"${system.name} ${Greek.of(companion.letter)}", CompactBody.describe(galaxy, star, companion.letter), companion.spectralClass.letter.toString(),
			"%.3g".format(companion.mass), "%.0f".format(companion.temperature), "%.3g".format(companion.orbit.a))
		for (planet in system.planets) {
			lines += Component.translatable("commands.astronautics.galaxy.planet", planet.path, planet.name, planet.planetClass.letter,
				PlanetClassFiles.name(planet.planetClass, Ores.about(ctx.source.registryAccess(), star.id, planet)), planet.build.description, "%.3g".format(planet.orbit.a), "%.3g".format(planet.mass), "%.3g".format(planet.orbit.period),
				planet.moons.size, if (planet.overworld) Component.translatable("commands.astronautics.galaxy.overworld") else Component.empty())
			for (moon in planet.moons) lines += Component.translatable("commands.astronautics.galaxy.moon", moon.path, moon.name,
				moon.planetClass.letter, PlanetClassFiles.name(moon.planetClass, Ores.about(ctx.source.registryAccess(), star.id, moon)), "%.3g".format(moon.mass))
		}
		for (belt in system.belts) lines += Component.translatable("commands.astronautics.galaxy.belt", belt.name, "%.3g".format(belt.inner), "%.3g".format(belt.outer))
		for (link in system.wormholes) {
			val other = galaxy.star(link.other(star.id))
			val distance = other?.let { distance(galaxy, star, it, years) } ?: 0.0
			lines += Component.translatable("commands.astronautics.galaxy.wormhole", other?.let { Component.literal(galaxy.fullName(it)) } ?: Component.translatable("commands.astronautics.galaxy.the_end"),
				StarId.format(link.other(star.id)), ly(distance))
		}
		lines
	}

	private fun near(ctx: CommandContext<CommandSourceStack>, text: String): Int {
		val range = DoubleArgumentType.getDouble(ctx, "range")
		return reply(ctx) { galaxy, years ->
			val centre = galaxy.lookup(text) ?: return@reply unknown(text)
			val at = galaxy.position(centre, years)
			val found = galaxy.near(at[0], at[1], at[2], range, years).filter { it.id != centre.id }
				.map { it to distance(galaxy, centre, it, years) }.sortedBy { it.second }
			val lines = ArrayList<Component>()
			lines += Component.translatable("commands.astronautics.galaxy.near", found.size, ly(range), galaxy.fullName(centre))
			for ((star, d) in found.take(LISTED)) lines += Component.translatable("commands.astronautics.galaxy.near_star", ly(d),
				galaxy.fullName(star), StarId.format(star.id), CompactBody.describe(galaxy, star), star.spectralClass.letter.toString(), "%.2f".format(star.mass))
			if (found.size > LISTED) lines += Component.translatable("commands.astronautics.galaxy.more", found.size - LISTED)
			lines
		}
	}

	private fun at(ctx: CommandContext<CommandSourceStack>): Int {
		val x = DoubleArgumentType.getDouble(ctx, "x")
		val y = DoubleArgumentType.getDouble(ctx, "y")
		val z = DoubleArgumentType.getDouble(ctx, "z")
		return reply(ctx) { galaxy, years ->
			val star = galaxy.nearest(x, y, z, years)
				?: return@reply listOf(Component.translatable("commands.astronautics.galaxy.empty", place(doubleArrayOf(x, y, z))))
			val p = galaxy.position(star, years)
			val d = sqrt((p[0] - x) * (p[0] - x) + (p[1] - y) * (p[1] - y) + (p[2] - z) * (p[2] - z))
			listOf(Component.translatable("commands.astronautics.galaxy.cell", place(doubleArrayOf(x, y, z)), galaxy.fullName(star),
				StarId.format(star.id), ly(d)))
		}
	}

	private fun distance(galaxy: Galaxy, a: Star, b: Star, years: Double): Double {
		val p = galaxy.position(a, years)
		val q = galaxy.position(b, years)
		return sqrt((p[0] - q[0]) * (p[0] - q[0]) + (p[1] - q[1]) * (p[1] - q[1]) + (p[2] - q[2]) * (p[2] - q[2]))
	}

	private fun ly(v: Double) = if (v < 100.0) "%.2f".format(v) else "%.0f".format(v)
	private fun big(v: Double) = "%.3g".format(v)
	private fun place(p: DoubleArray) = "(%.1f, %.1f, %.1f)".format(p[0], p[1], p[2])
}
