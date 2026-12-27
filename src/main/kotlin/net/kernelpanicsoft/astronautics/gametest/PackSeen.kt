package net.kernelpanicsoft.astronautics.gametest

import net.irisshaders.iris.Iris
import net.irisshaders.iris.api.v0.IrisApi
import net.irisshaders.iris.shadows.ShadowRenderer
import net.irisshaders.iris.uniforms.CelestialUniforms
import net.minecraft.client.Minecraft
import net.minecraft.server.packs.repository.PackRepository
import org.joml.Vector3f

/** What Iris has for its shader pack, for tests: apart, as it's only there with Iris. */
internal object PackSeen {
	@Volatile
	private var loading = false

	/** The pack loaded afresh: its compiling takes longer than a step of a test may, so it's begun here and waited for off the game's thread. */
	fun reload() {
		loading = true
		Minecraft.getInstance().tell { try { Iris.reload() } finally { loading = false } }
		val by = System.nanoTime() + 120_000_000_000L
		while (loading) { check(System.nanoTime() < by) { "the pack's still loading" }; Thread.sleep(100) }
	}

	/** Waits till the player's in the level [named], and the pack's compiled for it: off the game's thread, as [reload]. */
	fun arrived(named: String) {
		val by = System.nanoTime() + 120_000_000_000L
		val mc = Minecraft.getInstance()
		while (mc.level?.dimension()?.location()?.toString() != named) { check(System.nanoTime() < by) { "never came to $named" }; Thread.sleep(50) }
		// (A few frames there, the first of them the one it's compiled in.)
		repeat(3) {
			Thread.sleep(200)
			loading = true
			mc.tell { loading = false }
			while (loading) { check(System.nanoTime() < by) { "the pack's still compiling for $named" }; Thread.sleep(50) }
		}
	}

	/** [change] made to which resource packs there are or are in use, them loaded again, and the shader pack if it has to be: waited for as [reload]. */
	fun repack(change: (PackRepository) -> Unit) {
		val mc = Minecraft.getInstance()
		loading = true
		mc.tell {
			mc.resourcePackRepository.reload()
			change(mc.resourcePackRepository)
			// (And a turn of the game's own after, in which the shader pack's loaded.)
			mc.reloadResourcePacks().thenRun { mc.tell { mc.tell { loading = false } } }
		}
		val by = System.nanoTime() + 180_000_000_000L
		while (loading) { check(System.nanoTime() < by) { "the resource packs are still loading" }; Thread.sleep(100) }
	}

	fun inUse(): Boolean = IrisApi.getInstance().isShaderPackInUse && !Iris.isFallback()

	/** Which way it has the light by day, along the level's axes. */
	fun light(): Vector3f = CelestialUniforms(IrisApi.getInstance().sunPathRotation).shadowLightPositionInWorldSpace.let { Vector3f(it.x, it.y, it.z).normalize() }

	/** Which way its shadows' view looks from. */
	fun shadowsFrom(): Vector3f = ShadowRenderer.createShadowModelView(IrisApi.getInstance().sunPathRotation, 0f, 0f, 256f).last().pose().getRow(2, Vector3f()).normalize()
}
