package net.kernelpanicsoft.astronautics.client.flight

import com.mojang.blaze3d.vertex.ByteBufferBuilder
import com.mojang.blaze3d.vertex.PoseStack
import foundry.veil.api.client.render.VeilRenderBridge
import foundry.veil.api.flare.EffectHost
import foundry.veil.api.flare.FlareEffectManager
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.flight.FlightPartBlockEntity
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.phys.AABB
import org.joml.Matrix4f
import java.util.WeakHashMap
import kotlin.math.max

/**
 * A flight part drawn: its solid parts by its [look] (SolidParts, when Flywheel isn't drawing them:
 * FlightPartVisual), and its effects by Veil Flare ([template]: FlareThrusterAssets'; flames, glows, holograms, glass;
 * their shells the OBJ ones, ThrusterShells), its values from its [FlareEffect] (FlightEffects), turned from its look's
 * frame to the block's.
 */
abstract class FlareBlockRenderer<T : FlightPartBlockEntity>(private val look: FlightLook<T>) : BlockEntityRenderer<T> {
	/** [entity]'s effects' template, or null for none. */
	protected abstract fun template(entity: T): ResourceLocation?

	/** How far its effect may reach past its block (blocks): drawn while any of it may be on screen. */
	protected open val reach: Double = 2.0

	override fun render(entity: T, partialTick: Float, poseStack: PoseStack, buffers: MultiBufferSource, light: Int, overlay: Int) {
		val effect = FlightEffects.of(entity, look)
		effect.step(brightness(light, partialTick), partialTick)
		val template = template(entity)?.let(FlareEffectManager::getTemplate)
		if (SolidParts.drawnByRenderer(entity)) {
			// (Flare draws its effects now, blended, writing no depth; the frame's own solid batch would draw at its end,
			// over them. So drawn here and now, in a batch of their own: the frame's can't be told to under a shader pack,
			// Iris's leaving out endBatch for one render type.)
			val solids = if (template != null) SOLIDS else buffers
			SolidParts.draw(entity, look, effect, poseStack, solids)
			if (template != null) SOLIDS.endBatch()
		}
		if (template == null) return
		poseStack.pushPose()
		poseStack.last().pose().mul(Matrix4f().translate(0.5f, 0.5f, 0.5f).also { look.orient(entity, it) }.translate(-0.5f, -0.5f, -0.5f))
		template.render(effect, VeilRenderBridge.create(poseStack), partialTick, ThrusterShells.shells)
		poseStack.popPose()
	}

	/** The light on it (0..1): its block light, or its sky light as bright as the sky is now. */
	private fun brightness(packed: Int, partialTick: Float): Float {
		val sky = Minecraft.getInstance().level?.getSkyDarken(partialTick) ?: 1f
		return max(LightTexture.block(packed) / 15f, LightTexture.sky(packed) / 15f * sky)
	}

	private companion object {
		/** Solid parts drawn at once, before their effects. */
		val SOLIDS: MultiBufferSource.BufferSource = MultiBufferSource.immediate(ByteBufferBuilder(1 shl 18))
	}

	override fun shouldRenderOffScreen(entity: T): Boolean = true

	override fun getRenderBoundingBox(entity: T): AABB = AABB(entity.blockPos).inflate(reach)

	override fun getViewDistance(): Int = 128
}

/** Each drawn flight part's effect host, while its block entity lives (closed with it: Flare's controllers let go). */
object FlightEffects {
	private val effects = WeakHashMap<BlockEntity, FlareEffect<*>>()

	/** [entity]'s host ([look] makes it). */
	fun <T : FlightPartBlockEntity> of(entity: T, look: FlightLook<T>): FlareEffect<*> =
		synchronized(effects) { effects.getOrPut(entity) { look.effect(entity) } }

	/** Lets go of removed block entities' hosts (called each client tick). */
	fun prune() {
		synchronized(effects) {
			val gone = effects.entries.filter { it.key.isRemoved }
			for (entry in gone) {
				entry.value.close()
				effects.remove(entry.key)
			}
		}
	}
}

/**
 * The values a flight part's look and effects read (Flare's controllers; its solid parts' motion), worked out once a
 * frame ([advance], with the seconds since the last); `light` (0..1, the light on the block) for all, the rest each
 * kind's ([value]).
 */
abstract class FlareEffect<T : BlockEntity>(protected val entity: T) : EffectHost {
	private val name = "${CreateAstronautics.MOD_ID}:${javaClass.simpleName}/${System.identityHashCode(entity)}"
	private var light = 1f
	private var last = 0L

	override fun getName(): String = name

	// (Worked out once a frame, in step: Flare calls this for each controller.)
	override fun update(partialTick: Float) {}

	/** This frame's values; [brightness] the light on it (0..1). Twice in a frame (renderer, visual) moves nothing on. */
	fun step(brightness: Float, partialTick: Float) {
		light = brightness
		val now = Util.getNanos()
		val dt = if (last == 0L) 0f else ((now - last) / 1e9f).coerceIn(0f, 0.25f)
		last = now
		advance(dt, partialTick)
	}

	/** Moves its values on by [dt] seconds. */
	protected abstract fun advance(dt: Float, partialTick: Float)

	/** Its controller [name]'s value now (0 for one it hasn't). */
	protected abstract fun value(name: String): Float

	override fun getValue(name: String): Float = if (name == "light") light else value(name)
}
