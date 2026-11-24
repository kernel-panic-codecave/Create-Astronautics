package net.kernelpanicsoft.relativity.gametest

import java.awt.BasicStroke
import java.awt.Color
import java.awt.RenderingHints
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.io.path.name

/**
 * The lens gate's misses, seen (LensGateTest): its screenshot of a scene with every true image marked by how the lens
 * drew it, and every image drawn where there's none, saved beside it as `<shot>_misses.png`.
 *
 * Found within 1 px: a small green dot. 1 to 3 px: a yellow ring. Missed: a red ring (a primary image) or a magenta
 * one (a later order). Drawn with no true image: a cyan cross.
 */
object MissView {
	enum class Kind(val colour: Color, val radius: Int, val width: Float) {
		FOUND(Color(40, 220, 60), 2, 1f),
		IMPRECISE(Color(255, 220, 0), 6, 2f),
		MISSED_PRIMARY(Color(255, 30, 30), 9, 3f),
		MISSED_OTHER(Color(255, 0, 255), 9, 3f),
		WRONG(Color(0, 230, 255), 7, 3f),
	}

	/** A view direction (view space, the camera looking down -z) and how it went. */
	class Mark(val direction: FloatArray, val kind: Kind)

	/**
	 * Draws [marks] on the screenshot named [shot] (the newest capture under [gameDirectory] ending in it), projected by
	 * the projection's [m00] and [m11]; the file written, or null if the screenshot isn't there.
	 */
	fun draw(gameDirectory: Path, shot: String, marks: List<Mark>, m00: Double, m11: Double): Path? {
		val captures = gameDirectory.resolve("build/gametests/screenshots/captures")
		if (!Files.isDirectory(captures)) return null
		val source = Files.list(captures).use { files ->
			files.filter { it.name.endsWith("_$shot.png") }.toList().maxByOrNull { Files.getLastModifiedTime(it) }
		} ?: return null
		val image = ImageIO.read(source.toFile()) ?: return null
		val g = image.createGraphics()
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
		val w = image.width
		val h = image.height
		val scale = maxOf(1, h / 720)
		// (Found ones first, so the misses are drawn over them.)
		for (mark in marks.sortedBy { it.kind.ordinal }) {
			val d = mark.direction
			if (d[2] >= 0f) continue
			val cx = (((d[0] / -d[2]) * m00 + 1.0) * 0.5 * w).toInt()
			val cy = ((1.0 - (d[1] / -d[2]) * m11) * 0.5 * h).toInt()
			val k = mark.kind
			val r = k.radius * scale
			g.color = k.colour
			g.stroke = BasicStroke(k.width * scale)
			when (k) {
				Kind.FOUND -> g.fillOval(cx - r, cy - r, 2 * r, 2 * r)
				Kind.WRONG -> {
					g.drawLine(cx - r, cy - r, cx + r, cy + r)
					g.drawLine(cx - r, cy + r, cx + r, cy - r)
				}
				else -> g.drawOval(cx - r, cy - r, 2 * r, 2 * r)
			}
		}
		g.dispose()
		val out = source.resolveSibling(source.name.removeSuffix(".png") + "_misses.png")
		ImageIO.write(image, "png", out.toFile())
		return out
	}

	/** A table ray's verdict: its view direction and its worst crossing error on screen (px), or a [CAPTURE_WRONG] / [SPHERES_WRONG] code. */
	class TableCell(val direction: FloatArray, val pixels: Double) {
		companion object {
			const val CAPTURE_WRONG = -1.0
			const val SPHERES_WRONG = -2.0
		}
	}

	/**
	 * The table's accuracy over the screenshot named [shot], saved as `<shot>_table.png`: each ray a translucent square
	 * its spacing ([step]: view-plane units across and up) wide, green (under 0.1 px off on screen) through yellow (1 px)
	 * to red (10 px and more); magenta where it's wrong about capture, blue where it lacks spheres light reaches (or has
	 * ones it doesn't). The file written, or null.
	 */
	fun drawTable(gameDirectory: Path, shot: String, cells: List<TableCell>, step: FloatArray, m00: Double, m11: Double): Path? {
		val captures = gameDirectory.resolve("build/gametests/screenshots/captures")
		if (!Files.isDirectory(captures)) return null
		val source = Files.list(captures).use { files ->
			files.filter { it.name.endsWith("_$shot.png") }.toList().maxByOrNull { Files.getLastModifiedTime(it) }
		} ?: return null
		val image = ImageIO.read(source.toFile()) ?: return null
		val g = image.createGraphics()
		val w = image.width
		val h = image.height
		val sx = (step[0] * m00 * 0.5 * w).toInt() + 1
		val sy = (step[1] * m11 * 0.5 * h).toInt() + 1
		for (cell in cells) {
			val d = cell.direction
			if (d[2] >= 0f) continue
			val cx = (((d[0] / -d[2]) * m00 + 1.0) * 0.5 * w).toInt()
			val cy = ((1.0 - (d[1] / -d[2]) * m11) * 0.5 * h).toInt()
			if (cx < -sx || cy < -sy || cx > w + sx || cy > h + sy) continue
			g.color = colour(cell.pixels)
			g.fillRect(cx - sx / 2, cy - sy / 2, sx, sy)
		}
		// (The key: the scale, bottom left.)
		val keys = listOf(0.01, 0.1, 0.3, 1.0, 3.0, 10.0)
		g.font = g.font.deriveFont(14f * maxOf(1, h / 720))
		for ((i, v) in keys.withIndex()) {
			val x = 10 + i * 70 * maxOf(1, h / 720)
			g.color = Color(colour(v).rgb or (255 shl 24), true)
			g.fillRect(x, h - 40 * maxOf(1, h / 720), 20 * maxOf(1, h / 720), 20 * maxOf(1, h / 720))
			g.color = Color.BLACK
			g.drawString("$v px", x + 24 * maxOf(1, h / 720), h - 24 * maxOf(1, h / 720))
		}
		g.dispose()
		val out = source.resolveSibling(source.name.removeSuffix(".png") + "_table.png")
		ImageIO.write(image, "png", out.toFile())
		return out
	}

	/** An error's colour, translucent: green (0.01 px and less) through yellow (1 px) to red (10 px); the codes their own. */
	private fun colour(pixels: Double): Color = when {
		pixels == TableCell.CAPTURE_WRONG -> Color(255, 0, 255, 170)
		pixels == TableCell.SPHERES_WRONG -> Color(30, 80, 255, 170)
		else -> {
			val t = ((Math.log10(maxOf(pixels, 1e-4)) + 2.0) / 3.0).coerceIn(0.0, 1.0) // 0.01 px -> 0, 10 px -> 1
			val r = (if (t < 2.0 / 3.0) t * 1.5 else 1.0)
			val gr = (if (t < 2.0 / 3.0) 1.0 else 1.0 - (t - 2.0 / 3.0) * 3.0)
			Color((255 * r).toInt(), (220 * gr).toInt(), 0, 120)
		}
	}
}
