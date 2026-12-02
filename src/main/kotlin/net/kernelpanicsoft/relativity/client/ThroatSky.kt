package net.kernelpanicsoft.relativity.client

import com.mojang.blaze3d.vertex.PoseStack
import net.kernelpanicsoft.relativity.throat.Throats
import net.minecraft.client.Camera
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.DimensionSpecialEffects
import net.minecraft.client.renderer.LightTexture
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.ViewportEvent
import org.joml.Matrix4f

/**
 * A wormhole's throat's sky (its dimension type's effects): none of its own, no clouds, no weather, black. All that's
 * seen past what's in a throat is the light from round its mouths, the stylized lens's to draw (StylizedLens,
 * stylized_lens.fsh's throatLook); anything drawn here would only hide it.
 */
object ThroatSky : DimensionSpecialEffects(Float.NaN, false, SkyType.NONE, false, false) {
	override fun getBrightnessDependentFogColor(color: Vec3, brightness: Float): Vec3 = Vec3.ZERO

	override fun isFoggyAt(x: Int, y: Int): Boolean = false

	override fun renderSky(level: ClientLevel, ticks: Int, partialTick: Float, modelViewMatrix: Matrix4f, camera: Camera, projectionMatrix: Matrix4f, isFoggy: Boolean, setupFog: Runnable): Boolean = true

	override fun renderClouds(level: ClientLevel, ticks: Int, partialTick: Float, poseStack: PoseStack, camX: Double, camY: Double, camZ: Double, modelViewMatrix: Matrix4f, projectionMatrix: Matrix4f): Boolean = true

	override fun renderSnowAndRain(level: ClientLevel, ticks: Int, partialTick: Float, lightTexture: LightTexture, camX: Double, camY: Double, camZ: Double): Boolean = true

	/** A throat's clear colour: black (vanilla's leans toward the biome's sky). */
	fun fogColour(event: ViewportEvent.ComputeFogColor) {
		val level = Minecraft.getInstance().level ?: return
		if (!Throats.isThroat(level)) return
		event.red = 0f
		event.green = 0f
		event.blue = 0f
	}
}
