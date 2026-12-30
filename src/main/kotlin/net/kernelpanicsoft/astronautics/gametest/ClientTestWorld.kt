package net.kernelpanicsoft.astronautics.gametest

import java.util.concurrent.TimeUnit
import java.util.concurrent.CompletableFuture
import net.kernelpanicsoft.astronautics.world.PonderflatGenerator
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.ConfirmScreen
import net.minecraft.client.gui.screens.GenericMessageScreen
import net.minecraft.client.gui.screens.TitleScreen
import com.mojang.blaze3d.platform.NativeImage
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.archie.gametest.TestSingleplayerContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.grid.SpacetimeDebugRenderer
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.levelgen.presets.WorldPreset
import net.minecraft.world.level.levelgen.presets.WorldPresets
import net.minecraft.network.chat.Component
import java.nio.file.Files
import java.nio.file.Path

// Shared by the client GameTests: test worlds, waiting for the client, commands, screenshots.

/** [action] on the client thread, waited for at length (a program compiling cold, a long trace). */
internal fun <T> atLength(action: (Minecraft) -> T): T {
	val minecraft = Minecraft.getInstance()
	val result = CompletableFuture<T>()
	minecraft.execute { try { result.complete(action(minecraft)) } catch (e: Throwable) { result.completeExceptionally(e) } }
	return result.get(600, TimeUnit.SECONDS)
}

/**
 * Waits for the client thread directly, at length, and logs (and returns) how long it took: the first frames after a change of
 * lens compile programs (the terrain's, the tracer's) that can take longer than a harness call allows.
 */
internal fun settleClient(label: String): Long {
	val start = System.nanoTime()
	val ready = CompletableFuture<Unit>()
	repeat(3) {
		val frame = CompletableFuture<Unit>()
		Minecraft.getInstance().execute { frame.complete(Unit) }
		// (15 minutes: every lens program linked cold after a change to the lens core can take that on Mesa; past it, stuck.)
		frame.get(900, TimeUnit.SECONDS)
		Thread.sleep(200)
	}
	ready.complete(Unit)
	val millis = (System.nanoTime() - start) / 1_000_000
	CreateAstronautics.LOGGER.info("{}: client settled after {} ms", label, millis)
	return millis
}

/**
 * A singleplayer world for [block], deleted afterwards (Archie's withSingleplayer leaves every test world in
 * run/saves), named as test worlds are (ClientTestCleanup). With [sceneView], drawn as the scenes are shot: render
 * distance 8, no GUI, no view bobbing, no spacetime debug; the player's own settings back afterwards. With a [seed], of the game's own world type, or [preset].
 */
internal fun ClientGameTestContext.withTestWorld(seed: String? = null, ponderflat: Boolean = true, sceneView: Boolean = false,
                                                 preset: ResourceKey<WorldPreset> = WorldPresets.NORMAL, block: TestSingleplayerContext.() -> Unit) {
	runOnClient { ClientTestInput.lock(it) }
	val view = if (sceneView) computeOnClient { SceneView.enter(it) } else null
	waitTicks(20) // the window resizes
	// Ponderflat in its Contrast colours (seed 1: the floor at y -61, as superflat's), or superflat, or the default
	// world type with a given seed.
	val builder = worldBuilder()
	builder.adjustSettings { it.name = ClientTestCleanup.WORLD_NAME }
	if (seed != null) builder.setUseConsistentSettings(false).adjustSettings { it.name = ClientTestCleanup.WORLD_NAME; it.seed = seed
		it.worldType = WorldCreationUiState.WorldTypeEntry(it.settings.worldgenLoadContext().lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(preset)) }
	else if (ponderflat) builder.adjustSettings { state ->
		state.name = ClientTestCleanup.WORLD_NAME
		val ponderflat = ResourceKey.create(
			Registries.WORLD_PRESET,
			ResourceLocation.fromNamespaceAndPath(CreateAstronautics.MOD_ID, "ponderflat"),
		)
		state.worldType = WorldCreationUiState.WorldTypeEntry(
			state.settings.worldgenLoadContext().lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(ponderflat),
		)
		// (Its Contrast preset: white and blue concrete in 2-block squares, the scenes' floor, everywhere.)
		state.updateDimensions { registries, dimensions ->
			val overworld = dimensions.overworld()
			dimensions.replaceOverworldGenerator(registries, PonderflatGenerator(
				overworld.biomeSource, Blocks.WHITE_CONCRETE.defaultBlockState(), Blocks.BLUE_CONCRETE.defaultBlockState(), 2,
			))
		}
	}
	val world = try {
		builder.create()
	} catch (e: Throwable) {
		runOnClient { ClientTestInput.unlock(it) }
		view?.let { runOnClient(it::leave) }
		throw e
	}
	val save = world.saveDirectory
	try {
		// (After a lens change the world's programs compile cold: the first frames take long, past the harness's waits.)
		while (atLength { it.level == null || it.player == null }) Thread.sleep(500)
		// (Till frames come quickly: the programs compile lazily, a few each frame.)
		for (round in 0 until 40) if (settleClient("Test world") < 3000) break
		world.block()
	} catch (e: Throwable) {
		// (Said now: closing the world may fail too, and that's then all that's told.)
		CreateAstronautics.LOGGER.error("Test world: its test failed", e)
		throw e
	} finally {
		// (Left at length: a world with a lot to save takes longer over it than the ten seconds its closing's given.)
		atLength { minecraft ->
			minecraft.level?.disconnect()
			if (minecraft.level != null) minecraft.disconnect(GenericMessageScreen(Component.translatable("menu.savingLevel")))
		}
		world.close()
		runOnClient { ClientTestInput.unlock(it) }
		view?.let { runOnClient(it::leave) }
		if (save.parent?.fileName?.toString() == "saves") save.toFile().deleteRecursively()
	}
}

/** Leaves the world, its server stopping with all of it saved, and opens it again from its save, as after a restart of the game. */
internal fun TestSingleplayerContext.reopen() {
	atLength { minecraft ->
		minecraft.level?.disconnect()
		minecraft.disconnect(GenericMessageScreen(Component.translatable("menu.savingLevel")))
		minecraft.setScreen(TitleScreen())
	}
	while (atLength { it.level != null || it.singleplayerServer != null }) Thread.sleep(200)
	CreateAstronautics.LOGGER.info("Test world: left, opened again")
	atLength { it.createWorldOpenFlows().openWorld(saveDirectory.fileName.toString()) { it.setScreen(TitleScreen()) } }
	// (Asked about its experimental settings, yes.)
	while (atLength { minecraft ->
		(minecraft.screen as? ConfirmScreen)?.let { screen -> screen.children().filterIsInstance<Button>().first().onPress() }
		minecraft.level == null || minecraft.player == null
	}) Thread.sleep(500)
	for (round in 0 until 40) if (settleClient("Test world") < 3000) break
}

/** Waits (up to 30 s) until every chunk section in view is drawn and the lens's grids are in, then a second more. */
internal fun ClientGameTestContext.settle() {
	for (i in 0 until 600) {
		if (computeOnClient { it.levelRenderer.hasRenderedAllSections() }) break
		waitTick()
	}
	waitTicks(20)
}

/**
 * Runs a command as the server (Archie's runCommand fails on its reflective call here), waited for at length: a
 * command that makes a hole can stall a while as the client compiles the lens's programs cold.
 */
internal fun TestSingleplayerContext.command(command: String) {
	val server = Minecraft.getInstance().singleplayerServer ?: error("no integrated server")
	val done = CompletableFuture<Unit>()
	server.execute {
		try {
			server.commands.performPrefixedCommand(server.createCommandSourceStack(), command)
			done.complete(Unit)
		} catch (e: Throwable) {
			done.completeExceptionally(e)
		}
	}
	done.get(600, TimeUnit.SECONDS)
}

/** Runs [action] on the integrated server's thread, waited for. */
internal fun TestSingleplayerContext.onServer(action: (MinecraftServer) -> Unit) {
	val server = Minecraft.getInstance().singleplayerServer ?: error("no integrated server")
	val done = CompletableFuture<Unit>()
	server.execute {
		try {
			action(server)
			done.complete(Unit)
		} catch (e: Throwable) {
			done.completeExceptionally(e)
		}
	}
	done.get(600, TimeUnit.SECONDS)
}

/** Fraction of a screenshot's pixels whose (red, green, blue) pass [test]. */
internal fun fraction(shot: Path, test: (Int, Int, Int) -> Boolean): Double =
	Files.newInputStream(shot).use { NativeImage.read(it) }.use { image ->
		var count = 0L
		for (y in 0 until image.height) for (x in 0 until image.width) {
			val abgr = image.getPixelRGBA(x, y)
			if (test(abgr and 0xFF, abgr shr 8 and 0xFF, abgr shr 16 and 0xFF)) count += 1
		}
		count.toDouble() / (image.width.toLong() * image.height)
	}

/** The view settings scenes are shot with, the player's own kept to put back ([leave]). */
internal class SceneView private constructor(minecraft: Minecraft) {
	private val renderDistance = minecraft.options.renderDistance().get()
	private val hideGui = minecraft.options.hideGui
	private val bobView = minecraft.options.bobView().get()
	private val debugHidden = SpacetimeDebugRenderer.hidden

	fun leave(minecraft: Minecraft) {
		minecraft.options.renderDistance().set(renderDistance)
		minecraft.options.hideGui = hideGui
		minecraft.options.bobView().set(bobView)
		SpacetimeDebugRenderer.hidden = debugHidden
	}

	companion object {
		/** On the client thread. */
		fun enter(minecraft: Minecraft): SceneView = SceneView(minecraft).also {
			minecraft.options.renderDistance().set(8)
			minecraft.options.hideGui = true
			minecraft.options.bobView().set(false)
			SpacetimeDebugRenderer.hidden = true
		}
	}
}
