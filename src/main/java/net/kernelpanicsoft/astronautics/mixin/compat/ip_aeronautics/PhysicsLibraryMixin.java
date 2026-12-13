package net.kernelpanicsoft.astronautics.mixin.compat.ip_aeronautics;

import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.compat.sable_physics.IPPhysicsBackend;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Immersive Portals' physics library (its own build of Sable's natives, which ships straddle portals with) at f64, in
 * place of its f32 one: past about ±500 000 blocks an f32 step's move rounds away and ships freeze. Ours is built from
 * the same source with tools/ipa-rapier-f64's patch, for the version named in its BUILT-FOR, and bundled
 * ({@code natives/ipa_rapier_f64/}); a different version of Immersive Portals running (its JNI functions may differ)
 * keeps its own. {@code -Dastronautics.physicsLibrary=stock} keeps its own too; {@code =<file>} loads that file.
 */
@Mixin(value = IPPhysicsBackend.class, remap = false)
public abstract class PhysicsLibraryMixin {
	private static final Logger astronautics$LOGGER = LoggerFactory.getLogger("astronautics");

	@Inject(method = "extract", at = @At("HEAD"), cancellable = true)
	private static void astronautics$ownLibrary(String nativeName, CallbackInfoReturnable<Path> cir) throws Exception {
		String named = System.getProperty("astronautics.physicsLibrary");
		if ("stock".equals(named)) {
			astronautics$LOGGER.info("Physics library: Immersive Portals' own (f32), as -Dastronautics.physicsLibrary=stock asks");
			return;
		}
		if (named != null && !named.isBlank()) {
			Path file = Path.of(named).toAbsolutePath().normalize();
			if (!Files.isRegularFile(file)) throw new IllegalStateException("-Dastronautics.physicsLibrary: no library at " + file);
			astronautics$LOGGER.info("Physics library: {} in place of Immersive Portals' {}", file, nativeName);
			cir.setReturnValue(file);
			return;
		}
		Path bundled = astronautics$bundled(nativeName);
		if (bundled != null) cir.setReturnValue(bundled);
	}

	/** Ours for [nativeName], copied out to the game directory, or null (none for this platform or this version). */
	private static Path astronautics$bundled(String nativeName) throws Exception {
		String builtFor;
		try (InputStream in = PhysicsLibraryMixin.class.getResourceAsStream("/natives/ipa_rapier_f64/BUILT-FOR")) {
			if (in == null) return null;
			builtFor = new String(in.readAllBytes(), StandardCharsets.UTF_8).trim().split("\\s+")[0];
		}
		String running = ModList.get().getModContainerById("ip_aeronautics").map(mod -> mod.getModInfo().getVersion().toString())
			.or(() -> ModList.get().getModContainerById("immersive_portals_revamped").map(mod -> mod.getModInfo().getVersion().toString()))
			.orElse("?");
		if (!builtFor.equals(running)) {
			astronautics$LOGGER.warn("Physics library: ours is built for Immersive Portals {}, {} is running: its own (f32; ships freeze past about ±500 000 blocks)", builtFor, running);
			return null;
		}
		byte[] bytes;
		try (InputStream in = PhysicsLibraryMixin.class.getResourceAsStream("/natives/ipa_rapier_f64/" + nativeName)) {
			if (in == null) {
				astronautics$LOGGER.warn("Physics library: none of ours for {}: Immersive Portals' own (f32)", nativeName);
				return null;
			}
			bytes = in.readAllBytes();
		}
		Path dir = FMLPaths.GAMEDIR.get().resolve(".astronautics").resolve("natives").normalize();
		Files.createDirectories(dir);
		Path file = dir.resolve("f64-" + nativeName);
		// (A library another game has loaded can't be replaced on Windows: kept when it's the same.)
		if (!Files.exists(file) || !Arrays.equals(Files.readAllBytes(file), bytes)) Files.write(file, bytes);
		astronautics$LOGGER.info("Physics library: ours at f64 ({}), for Immersive Portals {}", file, builtFor);
		return file;
	}
}
