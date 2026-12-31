package net.kernelpanicsoft.astronautics.client.flight

import com.mojang.blaze3d.vertex.PoseStack
import net.kernelpanicsoft.astronautics.content.flight.ImpulseDrive
import net.kernelpanicsoft.astronautics.content.warp.WarpFlight
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.map.Navball
import net.kernelpanicsoft.astronautics.content.flight.FlightMark
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlChannel
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlChannels
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlModule
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlModules
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlPanelBlock
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlPanelBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.panel.FittedModule
import net.kernelpanicsoft.astronautics.content.flight.panel.PanelSlots
import net.kernelpanicsoft.astronautics.content.flight.panel.PanelTop
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputers
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.block.state.properties.StairsShape
import org.joml.Matrix3f
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3d
import org.joml.Vector3f
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** A module's look: its solid [parts], at [place] (its frame, PanelSlots.frame), and what's written on it ([words]). A module without one is drawn blank. */
abstract class ModuleLook {
	abstract fun parts(fitted: FittedModule, place: Matrix4f): List<SolidPart>

	open fun words(fitted: FittedModule, effect: PanelEffect, on: PanelWords) {}
}

/** Writes on a module (its own frame, sixteenths): flat on it, or on a screen standing on it. */
class PanelWords(private val poseStack: PoseStack, private val buffers: MultiBufferSource, private val light: Int) {
	private val font: Font = Minecraft.getInstance().font

	/** [text] with its middle at ([x], [y], [z]), [high] tall, no wider than [wide]; [lean] (radians) how far it's stood up from flat, facing who's using it. */
	fun write(text: Component, x: Float, y: Float, z: Float, high: Float, wide: Float, colour: Int, glow: Boolean = false, lean: Float = 0f) {
		val across = font.width(text).coerceAtLeast(1)
		val scale = min(high / 8f, wide / across) / 16f
		val m = Matrix4f(poseStack.last().pose()).translate(x / 16f, y / 16f, z / 16f).rotateX(lean - (PI / 2).toFloat()).scale(scale, -scale, scale)
		font.drawInBatch(text, -across / 2f, -4f, colour, false, m, buffers, Font.DisplayMode.POLYGON_OFFSET, 0, if (glow) LightTexture.FULL_BRIGHT else light)
	}
}

/** A control panel: its body, as it's shaped (styleable), its edge and light, and each of its modules' look ([looks]). */
object PanelLook : FlightLook<ControlPanelBlockEntity>() {
	private const val MODEL = "panel"
	private const val DEGREES = (PI / 180.0).toFloat()

	/** Inconel casing without its frame, its bodies' sheet metal; and what it's framed and trimmed in. */
	private val CASING = CreateAstronautics.id("block/inconel_casing_connected")
	private val SHEET = SheetTile(6, 6)
	private val TRIM = CreateAstronautics.id("block/inconel_block")
	private val DARK_METAL = create("dark_metal_block")
	private val IRON = create("industrial_iron_block")
	private val WOOD = ResourceLocation.withDefaultNamespace("block/stripped_spruce_log")

	private val PLAIN = Vector3f(1f)
	val CREAM = Vector3f(1.0f, 0.97f, 0.88f)
	val STEEL = Vector3f(0.72f, 0.76f, 0.82f)
	val RED = Vector3f(0.95f, 0.2f, 0.16f)
	val AMBER = Vector3f(1.0f, 0.68f, 0.25f)
	val UNLIT = Vector3f(0.28f, 0.2f, 0.12f)

	private fun create(name: String) = ResourceLocation.fromNamespaceAndPath("create", "block/$name")

	/** A part in one of its metals (or wood), as they are. */
	private fun of(texture: ResourceLocation, name: String, place: Matrix4f, tint: Vector3f = PLAIN, tile: SheetTile? = null, styleable: Boolean = false, move: (FlareEffect<*>, Matrix4f) -> Unit = { _, _ -> }) =
		SolidPart(part(name), tint, styleable, place, texture, tile = tile, move = move)

	fun trim(name: String, place: Matrix4f, move: (FlareEffect<*>, Matrix4f) -> Unit = { _, _ -> }) = of(TRIM, name, place, move = move)
	fun dark(name: String, place: Matrix4f, move: (FlareEffect<*>, Matrix4f) -> Unit = { _, _ -> }) = of(DARK_METAL, name, place, move = move)
	fun iron(name: String, place: Matrix4f) = of(IRON, name, place)

	/** Each kind of module's look (another mod's put in with ours). */
	val looks = HashMap<ResourceLocation, ModuleLook>()

	fun part(name: String): ResourceLocation = mesh(MODEL, name)

	fun init() {
		fun look(module: ControlModule, look: ModuleLook) { looks[module.id] = look }
		look(ControlModules.YOKE.get(), YokeLook)
		look(ControlModules.THROTTLE.get(), LeverLook)
		look(ControlModules.SWITCHES.get(), SwitchesLook)
		look(ControlModules.CUTOFF.get(), CutLook)
		look(ControlModules.GAUGE.get(), GaugeLook)
		look(ControlModules.NAVBALL.get(), NavballLook)
		look(ControlModules.PLAN.get(), PlanLook)
	}

	fun look(fitted: FittedModule): ModuleLook {
		if (looks.isEmpty()) init()
		return looks[fitted.id] ?: BlankLook
	}

	override fun effect(entity: ControlPanelBlockEntity) = PanelEffect(entity)

	override fun key(entity: ControlPanelBlockEntity): Any = Triple(entity.modules, entity.blockState, ends(entity))

	/** Which ends of a straight panel are a row's, with none beside them there: its left, its right. */
	private fun ends(entity: ControlPanelBlockEntity): Pair<Boolean, Boolean> {
		val state = entity.blockState
		val level = entity.level
		if (level == null || state.getValue(ControlPanelBlock.SHAPE) != StairsShape.STRAIGHT) return false to false
		fun end(right: Boolean): Boolean {
			val facing = ControlPanelBlock.forward(state)
			return level.getBlockState(entity.blockPos.relative(if (right) facing.clockWise else facing.counterClockWise)).block !is ControlPanelBlock
		}
		return end(false) to end(true)
	}

	override fun parts(entity: ControlPanelBlockEntity): List<SolidPart> {
		val shape = entity.blockState.getValue(ControlPanelBlock.SHAPE)
		val parts = ArrayList<SolidPart>()
		for (x in listOf(-4f, 4f)) for (z in listOf(-4f, 4f)) parts += dark("foot", Matrix4f().translate(0.5f + x / 16f, 0f, 0.5f + z / 16f))
		val (left, right) = ends(entity)
		for (place in PanelSlots.places(shape)) {
			val at = Matrix4f().translate(0.5f + place.slot.right / 4f, 0f, 0.5f + place.slot.near / 4f)
			val side = if (place.slot.right < 0) "left" else "right"
			fun turned(turn: Float) = Matrix4f(at).rotateY(turn * DEGREES)
			// (Its frame: along the front and back of each quarter, and round the ends of a row.)
			fun front(turn: Float) = turned(turn).let { listOf(trim("front", it), SolidPart(part("strip"), AMBER, place = it, glow = true)) }
			when (place.top) {
				PanelTop.SLOPE -> {
					parts += of(CASING, "quarter_$side", turned(place.turn), tile = SHEET, styleable = true)
					parts += front(place.turn)
					parts += trim("back", turned(place.turn))
					if (if (place.slot.right < 0) left else right) parts += trim("end_$side", at)
				}
				PanelTop.VALLEY -> {
					parts += of(CASING, "bend_$side", at, tile = SHEET, styleable = true)
					for (turn in listOf(0f, place.turn * 2)) parts += trim("back", turned(turn))
					parts += trim("post_back_$side", at)
				}
				PanelTop.RIDGE -> {
					parts += of(CASING, "point_$side", at, tile = SHEET, styleable = true)
					for (turn in listOf(0f, place.turn * 2)) parts += front(turn)
					parts += trim("post_front_$side", at)
				}
			}
		}
		for (fitted in entity.modules) {
			val frame = PanelSlots.frame(shape, fitted.slot, fitted.wide)
			if (PanelSlots.bent(shape, fitted.slot)) parts += dark("plinth", Matrix4f(frame).translate(0f, -PanelSlots.PLINTH / 16f, 0f))
			parts += look(fitted).parts(fitted, frame)
		}
		return parts
	}

	// (The look faces north; turned to the way its sitter looks.)
	override fun orient(entity: ControlPanelBlockEntity, matrix: Matrix4f) {
		matrix.rotateY((180f - ControlPanelBlock.forward(entity.blockState).toYRot()) * DEGREES)
	}

	/** [m] so small there's nothing of it, unless [shown]. */
	fun show(m: Matrix4f, shown: Boolean) {
		if (!shown) m.scale(1e-3f)
	}

	/** An unknown module: a blank plate. */
	private object BlankLook : ModuleLook() {
		override fun parts(fitted: FittedModule, place: Matrix4f) = listOf(iron(if (fitted.wide) "plate_wide" else "plate", place), dark("blank", place))
	}

	private object YokeLook : ModuleLook() {
		private const val TIP = 16f
		private const val WHEEL = 50f
		private const val TWIST = 14f

		/** How far its wheel's leant back to face whoever has it. */
		private const val FACE = -40f

		private fun column(effect: PanelEffect, m: Matrix4f) = m.rotateY(-effect.turn.y * TWIST * DEGREES).rotateX(effect.turn.x * TIP * DEGREES)

		// (On the column: from its pivot up to the wheel's middle.)
		private fun wheel(effect: FlareEffect<*>, m: Matrix4f) {
			effect as PanelEffect
			column(effect, m.translate(0f, 0.8f / 16f, 0f)).translate(0f, 6.6f / 16f, 0f).rotateX(FACE * DEGREES).rotateZ(-effect.turn.z * WHEEL * DEGREES)
		}

		override fun parts(fitted: FittedModule, place: Matrix4f) = listOf(
			iron("plate_wide", place),
			SolidPart(part("yoke_base"), STEEL, place = place),
			dark("yoke_gaiter", place),
			SolidPart(part("yoke_column"), STEEL, place = place) { e, m -> column(e as PanelEffect, m) },
			trim("yoke_collar", place) { e, m -> column(e as PanelEffect, m) },
			dark("yoke_wheel", place, ::wheel),
			of(WOOD, "yoke_grips", place, move = ::wheel),
			trim("yoke_trim", place, ::wheel),
			SolidPart(part("yoke_buttons"), RED, place = place, glow = true, move = ::wheel),
		)
	}

	private object LeverLook : ModuleLook() {
		private const val SWING = 46f

		private fun swing(fitted: FittedModule): (FlareEffect<*>, Matrix4f) -> Unit = { e, m -> m.rotateX((1f - 2f * (e as PanelEffect).channel(fitted, 0)) * SWING * DEGREES) }

		override fun parts(fitted: FittedModule, place: Matrix4f) = listOf(
			iron("plate", place),
			dark("lever_slot", place),
			SolidPart(part("lever_marks"), CREAM, place = place),
			SolidPart(part("lever_arm"), STEEL, place = place, move = swing(fitted)),
			trim("lever_knob", place, swing(fitted)),
		)

		override fun words(fitted: FittedModule, effect: PanelEffect, on: PanelWords) {
			fitted.channels.firstOrNull()?.let { on.write(ControlChannel.label(it), 0f, 0.4f, 3.45f, 0.9f, 6.8f, WORDS) }
		}
	}

	private object SwitchesLook : ModuleLook() {
		private const val TIP = 24f

		private fun at(place: Matrix4f, k: Int) = Matrix4f(place).translate((if (k % 2 == 0) -1.85f else 1.85f) / 16f, 0f, (if (k < 2) -2.05f else 2.05f) / 16f)

		override fun parts(fitted: FittedModule, place: Matrix4f): List<SolidPart> {
			val parts = mutableListOf(dark("plate", place))
			for (k in fitted.channels.indices.take(4)) {
				val at = at(place, k)
				parts += iron("switch_plate", at)
				parts += dark("switch_base", at)
				parts += SolidPart(part("switch_toggle"), STEEL, place = at) { e, m -> m.rotateX((1f - 2f * (e as PanelEffect).channel(fitted, k)) * TIP * DEGREES) }
				parts += SolidPart(part("switch_lamp"), AMBER, place = at, glow = true) { e, m -> show(m, (e as PanelEffect).channel(fitted, k) > 0.5f) }
				parts += SolidPart(part("switch_lamp"), UNLIT, place = at) { e, m -> show(m, (e as PanelEffect).channel(fitted, k) <= 0.5f) }
			}
			return parts
		}

		override fun words(fitted: FittedModule, effect: PanelEffect, on: PanelWords) {
			for ((k, id) in fitted.channels.withIndex().take(4))
				on.write(ControlChannel.label(id), if (k % 2 == 0) -1.85f else 1.85f, 0.6f, (if (k < 2) -2.05f else 2.05f) + 1.15f, 0.95f, 3.0f, WORDS)
		}
	}

	private object CutLook : ModuleLook() {
		override fun parts(fitted: FittedModule, place: Matrix4f) = listOf(
			iron("plate", place),
			dark("button_stripes_dark", place),
			SolidPart(part("button_stripes"), Vector3f(1f, 0.75f, 0.16f), place = place),
			SolidPart(part("button_base"), STEEL, place = place),
			SolidPart(part("button_cap"), RED, place = place) { e, m -> m.translate(0f, -0.5f / 16f * (e as PanelEffect).pressed, 0f) },
		)

		override fun words(fitted: FittedModule, effect: PanelEffect, on: PanelWords) {
			on.write(Component.translatable("panel.astronautics.cut"), 0f, 0.4f, 3.35f, 0.9f, 6.8f, WORDS)
		}
	}

	private object GaugeLook : ModuleLook(), DialLook {
		private const val SWEEP = 135f

		override fun parts(fitted: FittedModule, place: Matrix4f) = listOf(
			iron("plate", place),
			trim("gauge_rim", place),
			SolidPart(part("gauge_face"), CREAM, place = place),
			dark("gauge_ticks", place),
			SolidPart(part("gauge_needle"), RED, place = place) { e, m -> m.rotateY(-(2f * (e as PanelEffect).needle(fitted) - 1f) * SWEEP * DEGREES) },
			dark("gauge_hub", place),
		)

		override fun words(fitted: FittedModule, effect: PanelEffect, on: PanelWords) {
			val channel = fitted.channel(0) ?: return
			on.write(ControlChannel.label(channel.id), 0f, 0.4f, 3.7f, 0.8f, 6.8f, WORDS)
			on.write(PanelReadings.words(channel, effect.reading(channel)), 0f, 0.9f, 1.75f, 0.85f, 2.9f, INK)
		}
	}

	/** The ball, as the map's (Navball), made round: turned as the ground's turned from the ship, its marks over it; and its words on a screen. */
	object NavballLook : ModuleLook() {
		/** How far it's stood up from flat, toward whoever's looking. */
		private const val STAND = 32f
		const val RADIUS = 3f / 16f
		private const val HELD = 1.45f
		private val PICTURE = CreateAstronautics.id("block/navball")
		private val SKY = Vector3f(0.92f, 0.92f, 0.92f)

		/** The ball's own frame on a module at [place]: right, up, and out of its face; [RADIUS] its size. */
		fun ball(place: Matrix4f) = Matrix4f(place).translate(-4f / 16f, 4.4f / 16f, 0.2f / 16f).rotateX((STAND - 90f) * DEGREES)
		private fun screen(place: Matrix4f) = Matrix4f(place).translate(3.7f / 16f, 2.9f / 16f, 0.2f / 16f).rotateX((STAND - 90f) * DEGREES)

		/** The way [way] is on the ball: right, up, and out toward whoever's looking. */
		fun shown(at: Navball.Attitude, way: Vector3d) = Vector3f(way.dot(at.right).toFloat(), way.dot(at.up).toFloat(), way.dot(at.forward).toFloat())

		override fun parts(fitted: FittedModule, place: Matrix4f): List<SolidPart> {
			val ball = ball(place)
			val screen = screen(place)
			val parts = mutableListOf(
				iron("plate_wide", place),
				dark("ball_stand", place),
				dark("readout_stand", place),
				SolidPart(part("ball_cup"), STEEL, place = ball),
				trim("ball_ring", ball),
				SolidPart(part("ball_nose"), AMBER, place = ball, glow = true),
				SolidPart(part("ball"), SKY, place = ball, texture = PICTURE, glow = true) { e, m ->
					val at = (e as PanelEffect).attitude
					m.mul(Matrix4f(Matrix3f(shown(at, at.east), shown(at, at.sky), shown(at, at.north))))
				},
				SolidPart(part("readout_frame"), STEEL, place = screen),
				SolidPart(part("readout_screen"), Vector3f(0.05f, 0.09f, 0.1f), place = screen),
			)
			for (mark in FlightMark.entries) {
				val colour = Vector3f((mark.colour shr 16 and 255) / 255f, (mark.colour shr 8 and 255) / 255f, (mark.colour and 255) / 255f)
				parts += SolidPart(part("mark_" + mark.name.lowercase()), colour, place = ball, glow = true) { e, m ->
					val at = (e as PanelEffect).attitude
					val way = at.marks.firstOrNull { it.first == mark }?.second?.let { shown(at, it) }
					show(m, way != null && way.z > 0.1f)
					if (way != null) m.translate(way.x * RADIUS * 1.03f, way.y * RADIUS * 1.03f, way.z * RADIUS * 1.03f).rotate(Quaternionf().rotationTo(Vector3f(0f, 0f, 1f), way.normalize()))
					// (The one it's held to, larger.)
					if (way != null && e.holding == mark) m.scale(HELD, HELD, 1f)
				}
			}
			return parts
		}

		override fun words(fitted: FittedModule, effect: PanelEffect, on: PanelWords) {
			val at = effect.attitude
			fun line(k: Int, text: Component, colour: Int) {
				// (Down the screen, from its middle, standing as it does.)
				val down = -1.45f + k * 0.98f
				val a = STAND * DEGREES
				on.write(text, 3.7f, 2.9f - down * sin(a) + 0.12f * cos(a), 0.2f + down * cos(a) + 0.12f * sin(a), 0.72f, 5.6f, colour, glow = true, lean = a)
			}
			line(0, at.body?.let { Component.literal(it.name) } ?: Component.translatable("panel.astronautics.ground"), GLOW)
			line(1, WarpFlight.told() ?: ImpulseDrive.told(at.velocity?.length() ?: 0.0) { Component.translatable("panel.astronautics.speed", PanelReadings.number(it)) }, GLOW)
			line(2, Component.translatable("panel.astronautics.altitude", PanelReadings.number(at.altitude)), GLOW)
			val pitch = asin(at.forward.dot(at.sky).coerceIn(-1.0, 1.0)) * 180 / PI
			line(3, Component.translatable("panel.astronautics.heading", "%03d".format(effect.heading()), "%+d".format(pitch.toInt())), GLOW)
		}
	}

	/** The plan's next burn on a screen of its own: how long till it, how much, how long it takes; and what's to be done now. */
	private object PlanLook : ModuleLook() {
		private const val STAND = 32f
		private const val HIGH = 3.2f

		private fun screen(place: Matrix4f) = Matrix4f(place).translate(0f, HIGH / 16f, 0.2f / 16f).rotateX((STAND - 90f) * DEGREES)

		override fun parts(fitted: FittedModule, place: Matrix4f): List<SolidPart> {
			val screen = screen(place)
			return listOf(
				iron("plate_wide", place),
				dark("plan_stand", place),
				trim("plan_frame", screen),
				SolidPart(part("plan_screen"), Vector3f(0.05f, 0.09f, 0.1f), place = screen),
			)
		}

		override fun words(fitted: FittedModule, effect: PanelEffect, on: PanelWords) {
			fun line(k: Int, text: Component, colour: Int = GLOW) {
				val down = -2.1f + k * 1.15f
				val a = STAND * DEGREES
				on.write(text, 0f, HIGH - down * sin(a) + 0.12f * cos(a), 0.2f + down * cos(a) + 0.12f * sin(a), 0.92f, 13.4f, colour, glow = true, lean = a)
			}
			val level = effect.panel.level ?: return
			val computer = FlightComputers.guiding(level, effect.panel.blockPos)
			val burn = computer?.plan?.burns?.firstOrNull()
			line(0, Component.translatable("panel.astronautics.plan"), HEAD)
			when {
				computer == null -> line(2, Component.translatable("panel.astronautics.plan.none"))
				burn == null && computer.plan.goal?.warp == true && computer.guide != null -> {
					line(1, WarpFlight.told() ?: Component.translatable("panel.astronautics.plan.turning"), FlightMark.BURN.colour)
					line(3, Component.translatable("panel.astronautics.plan.there", FlightWords.clock(computer.guide!!.lasts)))
				}
				burn == null -> line(2, Component.translatable("panel.astronautics.plan.empty"))
				else -> {
					val guide = computer.guide
					val now = SpaceClock.seconds(level)
					val size = burn.size * SphereFrames.SYSTEM_GRID
					line(1, if (guide?.burning == true) Component.translatable("panel.astronautics.plan.burning") else Component.translatable("panel.astronautics.plan.in", Component.literal(FlightWords.clock((guide?.from ?: burn.time) - now))),
						if (guide?.burning == true) FlightMark.BURN.colour else GLOW)
					line(2, Component.translatable("panel.astronautics.plan.left", PanelReadings.number(guide?.left ?: size)))
					line(3, Component.translatable("panel.astronautics.plan.lasts", guide?.lasts?.takeIf { it.isFinite() }?.let(FlightWords::clock) ?: "—"))
					val auto = computer.flies && effect.panel.settings.on(ControlChannels.AUTOPILOT.get())
					line(4, Component.translatable(if (auto) "panel.astronautics.plan.auto" else "panel.astronautics.plan.hand"), if (auto) HEAD else GLOW)
				}
			}
		}
	}

	private const val HEAD = 0xFFFFB84D.toInt()

	/** Words on a panel, on a dial's face, and on a screen. */
	private const val WORDS = 0xFFE8E2D0.toInt()
	private const val INK = 0xFF2A2320.toInt()
	private const val GLOW = 0xFF8CF0E0.toInt()
}

/** A control panel drawn: its look, and what's written on its modules, from near enough to read. */
class ControlPanelRenderer(@Suppress("UNUSED_PARAMETER") context: BlockEntityRendererProvider.Context) : FlareBlockRenderer<ControlPanelBlockEntity>(PanelLook) {
	override fun render(entity: ControlPanelBlockEntity, partialTick: Float, poseStack: PoseStack, buffers: MultiBufferSource, light: Int, overlay: Int) {
		super.render(entity, partialTick, poseStack, buffers, light, overlay)
		if (entity.modules.isEmpty()) return
		// (From the eye: the pose is, its own block's or its ship's.)
		val from = poseStack.last().pose().transformPosition(Vector3f(0.5f, 0.75f, 0.5f)).length()
		if (from > READABLE) return
		val effect = FlightEffects.of(entity, PanelLook) as PanelEffect
		val shape: StairsShape = entity.blockState.getValue(ControlPanelBlock.SHAPE)
		for (fitted in entity.modules) {
			poseStack.pushPose()
			val m = Matrix4f().translate(0.5f, 0.5f, 0.5f).also { PanelLook.orient(entity, it) }.translate(-0.5f, -0.5f, -0.5f).mul(PanelSlots.frame(shape, fitted.slot, fitted.wide))
			poseStack.last().pose().mul(m)
			PanelLook.look(fitted).words(fitted, effect, PanelWords(poseStack, buffers, light))
			poseStack.popPose()
		}
	}

	private companion object {
		/** How far off its words are drawn (blocks). */
		const val READABLE = 12f
	}
}
