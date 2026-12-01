package net.kernelpanicsoft.relativity.portal

import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import qouteall.imm_ptl.core.portal.Portal
import java.util.WeakHashMap

/**
 * A wormhole mouth as an Immersive Portals portal (spacetime/Wormholes): a sphere ([SpherePortalShape]) round the mouth,
 * the size of its throat, showing what's round the twin; one each way. It carries players through Immersive Portals' own
 * teleport (seamless, predicted on the client), but judged by the player's centre ([WormholeCrossing.eyeOffset]: Immersive Portals
 * follows eyes, and a centre comes to a stop at the throat, where an eye above it may never get in) and to the
 * wormhole's own exit ([crossing], [WormholeCrossing.exit]): out of the twin's opposite side, going on the same way, so things that go in
 * at different places round the mouth come out at different places and their paths never meet. Anything else is
 * carried to the same exit by the wormhole itself (Wormholes.pass, in its own tick: Immersive Portals' server would take
 * it a tick late, stalled at the throat). Its view keeps Immersive Portals' plain shift (TeleportCrossingMixin and
 * ServerTeleportCrossingMixin swap these in only where a player's carried). It's no wall.
 */
class WormholePortal(type: EntityType<*>, level: Level) : Portal(type, level) {
	init {
		portalShape = SpherePortalShape.WORMHOLE
		isTeleportable = true
		isCrossPortalCollisionEnabled = false
		isInteractable = false
	}

	/** Where an entity's centre at [centre], just inside this mouth, comes out ([WormholeCrossing.exit]). */
	fun crossingCentre(centre: Vec3): Vec3 = WormholeCrossing.exit(originPos, destPos, width / 2.0, centre)

	/**
	 * Where an eye at [eye], [WormholeCrossing.eyeOffset] above its entity's centre, comes out: carried with the centre ([crossingCentre]),
	 * the entity staying upright.
	 */
	fun crossing(eye: Vec3, eyeOffset: Double): Vec3 = crossingCentre(eye.subtract(0.0, eyeOffset, 0.0)).add(0.0, eyeOffset, 0.0)

	/**
	 * Players only (anything else: Wormholes.pass), and not one that's just come out of a wormhole (it can't be sent
	 * straight back while it's leaving the far mouth).
	 */
	override fun canTeleportEntity(entity: Entity): Boolean {
		if (entity !is Player || !super.canTeleportEntity(entity)) return false
		val arrived = synchronized(arrivals) { arrivals[entity] } ?: return true
		return entity.level().gameTime - arrived > ARRIVAL_TICKS
	}

	/**
	 * Its velocity through ([WormholeCrossing.exitVelocity]; [eye] its eye where it went in). Called on whichever side carries it, as it's
	 * carried: its arrival noted.
	 */
	override fun transformVelocityRelativeToPortal(velocity: Vec3, entity: Entity, eye: Vec3): Vec3 {
		arrived(entity)
		return WormholeCrossing.exitVelocity(originPos, width / 2.0, eye.subtract(0.0, WormholeCrossing.eyeOffset(entity), 0.0), velocity)
	}

	override fun onEntityTeleportedOnServer(entity: Entity) {
		arrived(entity)
		super.onEntityTeleportedOnServer(entity)
	}

	companion object {
		/** How long something that's come out of a mouth can't go back in (ticks). */
		private const val ARRIVAL_TICKS = 10L

		/**
		 * When each entity last came out of a wormhole (its level's game time). Client and server entities are different
		 * objects, so each side keeps its own.
		 */
		private val arrivals = WeakHashMap<Entity, Long>()

		private fun arrived(entity: Entity) {
			synchronized(arrivals) { arrivals[entity] = entity.level().gameTime }
		}
	}
}
