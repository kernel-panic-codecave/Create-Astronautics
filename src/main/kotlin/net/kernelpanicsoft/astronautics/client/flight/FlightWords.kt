package net.kernelpanicsoft.astronautics.client.flight

import kotlin.math.abs
import kotlin.math.floor

/** How a flight plan's times are written. */
object FlightWords {
	/** Play time [seconds] as a date: which day of 24 hours it is, and the time in it. */
	fun date(seconds: Double): String {
		val all = floor(seconds).toLong()
		return "%d, %02d:%02d".format(all / 86400 + 1, all / 3600 % 24, all / 60 % 60)
	}

	/** [seconds] as a clock has them: minutes and seconds, hours before them once there are any, and days. */
	fun clock(seconds: Double): String {
		val all = floor(abs(seconds)).toLong()
		val (d, h) = all / 86400 to all / 3600 % 24
		val rest = "%02d:%02d".format(all / 60 % 60, all % 60)
		return (if (seconds <= -1.0) "-" else "") + when {
			d > 0 -> "${d}d %02d:%s".format(h, rest)
			h > 0 -> "$h:$rest"
			else -> rest
		}
	}
}
