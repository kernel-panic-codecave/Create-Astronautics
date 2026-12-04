#!/usr/bin/env python3
"""
Create: Astronautics' sound effects, synthesised from waveforms (oscillators, filtered noise, envelopes): thrusters
(hydrogen, ion, atmospheric: ignition, a seamless firing loop, shutdown) and the warp drive (spool-up, its loop at
warp, engaging and dropping out). Mono, so the game places them in the world; loops seamless (every modulation a whole
number of cycles in the loop, its ends crossfaded).

    python3 tools/sfx/synth.py [sound ...]

Needs numpy, scipy and ffmpeg (with libvorbis). Seeded: the same script, the same sounds.
"""
import os
import subprocess
import sys
import tempfile

import numpy as np
from scipy.io import wavfile
from scipy.signal import butter, sosfiltfilt

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
OUT = os.path.join(ROOT, "src/main/resources/assets/create_astronautics/sounds")
SR = 44100


def t_axis(seconds):
	return np.arange(int(seconds * SR)) / SR


def noise(seconds, seed):
	return np.random.default_rng(seed).standard_normal(int(seconds * SR))


def brown(seconds, seed):
	"""Brown noise (integrated white, its drift taken out): a deep rumble."""
	x = sosfiltfilt(butter(2, 10, "highpass", fs=SR, output="sos"), np.cumsum(noise(seconds, seed)))
	return x / (np.abs(x).max() + 1e-9)


def band(x, lo=None, hi=None, order=4):
	"""[x] filtered: above [lo], below [hi] (Hz), zero-phase."""
	if lo and hi:
		sos = butter(order, [lo, hi], "bandpass", fs=SR, output="sos")
	elif lo:
		sos = butter(order, lo, "highpass", fs=SR, output="sos")
	else:
		sos = butter(order, hi, "lowpass", fs=SR, output="sos")
	return sosfiltfilt(sos, x)


def sweep_filter(x, cutoffs, q=0.8):
	"""
	[x] low-passed (two poles) with a cutoff that moves ([cutoffs] per sample, or one): a state-variable filter
	(Chamberlin's, oversampled twice to stay stable up high) run a sample at a time, its state carried through, so the
	cutoff glides without zipper noise.
	"""
	c = np.broadcast_to(np.clip(np.asarray(cutoffs, dtype=float), 20, 16000), x.shape)
	f = 2 * np.sin(np.pi * c / (2 * SR))
	damp = 1.0 / q
	low = band_ = 0.0
	out = np.empty_like(x)
	xs = x.tolist()
	fs = f.tolist()
	for i in range(len(xs)):
		fi = fs[i]
		for _ in range(2):
			low += fi * band_
			high = xs[i] - low - damp * band_
			band_ += fi * high
		out[i] = low
	return out


def osc(freq, seconds, shape="sine", phase=0.0):
	"""An oscillator at [freq] (Hz: a number, or one a sample), its phase integrated."""
	n = int(seconds * SR)
	f = np.broadcast_to(np.asarray(freq, dtype=float), (n,)) if np.ndim(freq) == 0 else np.asarray(freq)[:n]
	ph = phase + 2 * np.pi * np.cumsum(f) / SR
	if shape == "sine":
		return np.sin(ph)
	if shape == "saw":
		# (Band-limited enough: a few harmonics, softly rolled off.)
		return sum(np.sin(k * ph) / k for k in range(1, 12)) * (2 / np.pi)
	if shape == "tri":
		return (2 / np.pi) * np.arcsin(np.sin(ph))
	raise ValueError(shape)


def env(seconds, points):
	"""A piecewise-linear envelope through [points]: (time, level) pairs."""
	t = t_axis(seconds)
	times, levels = zip(*points)
	return np.interp(t, times, levels)


def loop(x, fade=0.25):
	"""[x] made to loop: its last [fade] seconds crossfaded (equal power) into its first, then dropped."""
	k = int(fade * SR)
	head, body, tail = x[:k], x[k:-k], x[-k:]
	a = np.sqrt(np.linspace(0, 1, k))
	b = np.sqrt(np.linspace(1, 0, k))
	return np.concatenate([tail * b + head * a, body])


def lfo(seconds, cycles, depth, base=1.0, phase=0.0):
	"""A slow wobble of a whole number of [cycles] over [seconds] (so a loop meets itself)."""
	return base + depth * np.sin(2 * np.pi * cycles * t_axis(seconds) / seconds + phase)


def write(name, x, peak=0.89):
	os.makedirs(os.path.dirname(os.path.join(OUT, name)), exist_ok=True)
	x = x / (np.abs(x).max() + 1e-9) * peak
	with tempfile.TemporaryDirectory() as tmp:
		wav = os.path.join(tmp, "x.wav")
		wavfile.write(wav, SR, (x * 32767).astype(np.int16))
		ogg = os.path.join(OUT, name + ".ogg")
		subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", wav, "-ac", "1", "-c:a", "libvorbis", "-q:a", "5", ogg], check=True)
	print(f"{name}: {len(x) / SR:.2f} s")


# --- Turbulence: the building blocks of a real engine's noise. -----------------------------------------------------------

def wander(seconds, rate, seed):
	"""A slow random wander (−1..1): white noise smoothed below [rate] Hz, so it drifts rather than repeats."""
	x = band(noise(seconds, seed), hi=rate, order=2)
	return x / (np.abs(x).max() + 1e-9)


def svf(x, cutoffs, q=0.7, mode="low"):
	"""A state-variable filter (Chamberlin's, oversampled twice) with a moving cutoff: low-, band- or high-pass."""
	c = np.broadcast_to(np.clip(np.asarray(cutoffs, dtype=float), 20, 16000), x.shape)
	f = (2 * np.sin(np.pi * c / (2 * SR))).tolist()
	damp = 1.0 / q
	low = bp = 0.0
	out = np.empty_like(x)
	xs = x.tolist()
	pick = {"low": 0, "band": 1, "high": 2}[mode]
	for i in range(len(xs)):
		fi = f[i]
		for _ in range(2):
			low += fi * bp
			high = xs[i] - low - damp * bp
			bp += fi * high
		out[i] = (low, bp, high)[pick]
	return out


def turbulence(seconds, seed, bands):
	"""Noise in [bands] ((low Hz, high Hz, weight, how fast its loudness wanders)), each band's loudness drifting on its own."""
	out = np.zeros(int(seconds * SR))
	for k, (lo, hi, weight, rate) in enumerate(bands):
		b = band(noise(seconds, seed + 7 * k), lo, hi, order=2)
		b /= np.abs(b).max() + 1e-9
		out += b * weight * np.clip(1.0 + 0.6 * wander(seconds, rate, seed + 7 * k + 1) + 0.25 * wander(seconds, rate * 4, seed + 7 * k + 2), 0.05, None)
	return out


def crackle(seconds, seed, rate, size=1.0):
	"""
	Mach-wave crackle: pressure spikes (a sharp rise, a slower fall, mostly one way), their number a second drifting
	about [rate] so they come in flurries and lulls, their sizes uneven (a few big, many small).
	"""
	rng = np.random.default_rng(seed)
	n = int(seconds * SR)
	out = np.zeros(n)
	density = np.clip(1.0 + 0.9 * wander(seconds, 3.0, seed + 1), 0.05, None)
	expected = rate * density / SR
	hits = np.nonzero(rng.random(n) < expected)[0]
	shape_len = 90
	t = np.arange(shape_len)
	for h in hits:
		amp = size * rng.pareto(2.5) * (1 if rng.random() < 0.8 else -0.6)
		width = rng.uniform(4, 18)
		pulse = (1 - np.exp(-t / 1.5)) * np.exp(-t / width)
		end = min(n, h + shape_len)
		out[h:end] += amp * pulse[: end - h]
	return band(out, 600, 9000, order=2)


def sputter(seconds, seed, often, depth):
	"""Now and then the flow stumbles: brief dips in loudness ([often] a second, [depth] deep)."""
	rng = np.random.default_rng(seed)
	gain = np.ones(int(seconds * SR))
	for _ in range(rng.poisson(often * seconds)):
		at = rng.uniform(0, seconds)
		width = rng.uniform(0.03, 0.15)
		tt = t_axis(seconds)
		gain -= depth * rng.uniform(0.3, 1.0) * np.exp(-((tt - at) / width) ** 2)
	return np.clip(gain, 0.1, 1.0)


def grit(x, drive):
	"""Soft saturation: the rough edge of something overdriven."""
	return np.tanh(drive * x) / np.tanh(drive)


# --- Hydrogen thruster: a rocket's roar. Turbulent rumble, a ragged jet, crackle in flurries, a stumble now and then. --

def hydrogen_roar(seconds, seed):
	roar = turbulence(seconds, seed, [(25, 120, 1.0, 2.0), (90, 400, 0.9, 3.5), (350, 1500, 0.55, 6.0), (1200, 4500, 0.28, 9.0), (4000, 11000, 0.08, 14.0)])
	# (The whole thing's brightness wandering: the exhaust's mixing never settles.)
	cutoff = 2200 * np.exp(0.5 * wander(seconds, 1.5, seed + 50) + 0.25 * wander(seconds, 7.0, seed + 51))
	roar = 0.6 * svf(roar, cutoff, q=0.6) + 0.4 * roar
	roar += crackle(seconds, seed + 60, rate=140, size=0.25)
	roar *= sputter(seconds, seed + 70, often=0.6, depth=0.35)
	return grit(roar / (np.abs(roar).max() + 1e-9) * 1.4, 1.8)


def hydrogen():
	write("thruster/hydrogen_loop", loop(hydrogen_roar(7.0, 11), fade=0.6))
	# Ignition: a ragged pop and a low thump, the roar catching and opening up, rough at first.
	s = 2.0
	t = t_axis(s)
	pop = crackle(s, 21, rate=900, size=0.9) * np.exp(-t / 0.12)
	thump = osc(np.interp(t, [0, 0.4], [80, 34]) * (1 + 0.05 * wander(s, 20, 25)), s) * np.exp(-t / 0.25) * 0.6
	roar = hydrogen_roar(s, 22) * env(s, [(0, 0), (0.05, 0.25), (0.2, 0.15), (0.35, 0.5), (0.9, 1.0), (s, 1.0)])
	opening = svf(roar, np.interp(t, [0, 1.0], [250, 9000]) * np.exp(0.3 * wander(s, 8, 23)), q=0.6)
	write("thruster/hydrogen_start", pop + thump + opening)
	# Shutdown: the roar choked off unevenly, a last cough of gas and a few late pops.
	s = 1.8
	t = t_axis(s)
	roar = hydrogen_roar(s, 23) * env(s, [(0, 1.0), (0.3, 0.7), (0.4, 0.8), (0.8, 0.3), (s, 0)])
	choke = svf(roar, np.interp(t, [0, 1.1], [9000, 140]) * np.exp(0.3 * wander(s, 6, 26)), q=0.6)
	cough = turbulence(s, 24, [(150, 1200, 1.0, 10)]) * env(s, [(0, 0), (0.7, 0), (0.75, 0.45), (1.1, 0)])
	late = crackle(s, 27, rate=40, size=0.4) * env(s, [(0, 0), (0.6, 0), (0.7, 1), (s, 0)])
	write("thruster/hydrogen_stop", choke + cough + late)


# --- Ion thruster: electric, but alive. A hum that wavers, a whine made of narrow noise drifting in pitch, plasma hiss
# breathing, and small sparks. -------------------------------------------------------------------------------------------

def ion_hum(seconds, seed, pitch=1.0):
	pitch = np.broadcast_to(np.asarray(pitch, dtype=float), (int(seconds * SR),))
	drift = 1 + 0.012 * wander(seconds, 0.8, seed) + 0.004 * wander(seconds, 9, seed + 1)
	hum = sum(osc(120.0 * k * pitch * drift, seconds) / k ** 1.3 for k in (1, 2, 3, 4, 6)) * 0.35
	hum *= 1 + 0.25 * wander(seconds, 4, seed + 2)
	# (The whine: noise rung through a narrow band whose centre drifts, not a pure tone.)
	whine = svf(noise(seconds, seed + 3), 2400.0 * pitch * drift * (1 + 0.01 * wander(seconds, 2.5, seed + 4)), q=30, mode="band")
	whine = whine / (np.abs(whine).max() + 1e-9) * 0.35 * (1 + 0.4 * wander(seconds, 3, seed + 5))
	hiss = turbulence(seconds, seed + 6, [(2500, 6000, 0.12, 5.0), (6000, 12000, 0.07, 8.0)])
	sparks = crackle(seconds, seed + 7, rate=12, size=0.12)
	return hum + whine + hiss + sparks


def ion():
	write("thruster/ion_loop", loop(ion_hum(6.0, 31), fade=0.5))
	s = 1.6
	t = t_axis(s)
	rise = np.interp(t, [0, 1.2], [0.2, 1.0]) ** 0.7
	zap = crackle(s, 32, rate=300, size=0.5) * np.exp(-t / 0.15)
	write("thruster/ion_start", ion_hum(s, 33, rise) * env(s, [(0, 0), (0.1, 0.7), (s, 1.0)]) + zap)
	s = 1.4
	t = t_axis(s)
	fall = np.interp(t, [0, s], [1.0, 0.25])
	write("thruster/ion_stop", ion_hum(s, 34, fall) * env(s, [(0, 1), (s, 0)]) + crackle(s, 35, rate=20, size=0.2) * env(s, [(0, 1), (s, 0)]))


# --- Atmospheric thruster: a turbine. Its blade tone narrow noise wavering in pitch, rushing air buffeting, a rumble. ----

def turbine(seconds, speed, seed):
	"""[speed]: one a sample (0..1) or a number; the blade tone about 950 Hz at full speed."""
	speed = np.broadcast_to(np.asarray(speed, dtype=float), (int(seconds * SR),))
	wobble = 1 + 0.008 * wander(seconds, 1.2, seed) + 0.003 * wander(seconds, 12, seed + 1)
	tone = 0.0
	for k, (mult, q, weight) in enumerate(((1.0, 25, 0.35), (2.0, 30, 0.15), (0.5, 18, 0.2))):
		b = svf(noise(seconds, seed + 2 + k), 950.0 * mult * speed * wobble, q=q, mode="band")
		tone = tone + b / (np.abs(b).max() + 1e-9) * weight
	air = turbulence(seconds, seed + 10, [(150, 600, 0.6, 4.0), (500, 2500, 0.5, 7.0), (2000, 7000, 0.18, 11.0)]) * (0.3 + 0.7 * speed)
	rumble = turbulence(seconds, seed + 20, [(25, 140, 0.7, 2.0)]) * speed
	buffet = sputter(seconds, seed + 30, often=0.8, depth=0.2)
	return grit((tone * (1 + 0.3 * wander(seconds, 5, seed + 31)) + air + rumble) * buffet, 1.3)


def atmospheric():
	write("thruster/atmospheric_loop", loop(turbine(6.0, 1.0, 41), fade=0.5))
	s = 2.4
	t = t_axis(s)
	write("thruster/atmospheric_start", turbine(s, np.interp(t, [0, 2.0], [0.1, 1.0]) ** 0.8, 42) * env(s, [(0, 0), (0.25, 0.6), (s, 1)]))
	s = 2.6
	t = t_axis(s)
	write("thruster/atmospheric_stop", turbine(s, np.interp(t, [0, s], [1.0, 0.08]), 43) * env(s, [(0, 1), (s, 0)]))


# --- Warp drive. --------------------------------------------------------------------------------------------------------

def drone(seconds, root, cycles=3):
	"""The drive's drone: a detuned saw stack at [root] Hz through a slowly breathing filter, a sub under it."""
	t = t_axis(seconds)
	stack = sum(osc(root * d, seconds, "saw", phase=k) for k, d in enumerate((1.0, 1.004, 0.996, 2.0, 2.003)))
	cut = 300 + 500 * (0.5 + 0.5 * np.sin(2 * np.pi * cycles * t / seconds))
	return sweep_filter(stack, cut) * 0.5 + osc(root / 2, seconds) * 0.4


def shimmer(seconds, base, seed, cycles=(2, 3, 5)):
	"""High partials beating against each other: the bubble's wall."""
	parts = [osc(base * r, seconds) * (0.08 / (i + 1)) * lfo(seconds, c, 0.7, phase=i) for i, (r, c) in enumerate(zip((1.0, 1.5, 2.0, 2.67), cycles + (7,)))]
	return sum(parts) + band(noise(seconds, seed), 5000, 12000) * 0.015


def risset(seconds, rate, base=55.0, octaves=7, seed=0, fifths=0.35, second=1.5):
	"""
	A Risset glissando (Shepard's tone, sliding): tones an octave apart, all gliding together at [rate] octaves a second
	(a number, or one a sample: negative falls), each fading in at the bottom of [octaves] above [base] Hz and out at
	the top under a fixed bell over the log of frequency. The ear follows the glide and never hears one leave, so it
	climbs (or falls) for ever and stays where it is; after one octave's glide the stack is as it was. A fainter second
	stack [second] times up ([fifths] as loud: a fifth for body, a mistuned tritone for unease).
	"""
	n = int(seconds * SR)
	rate = np.broadcast_to(np.asarray(rate, dtype=float), (n,))
	travelled = np.cumsum(rate) / SR  # octaves glided so far
	rng = np.random.default_rng(seed)
	out = np.zeros(n)
	for stack, (offset, weight) in enumerate(((0.0, 1.0), (np.log2(second), fifths))):
		for k in range(octaves):
			position = np.mod(k + travelled, octaves)  # where in the range this tone is (octaves above base)
			freq = base * 2 ** (position + offset)
			loud = np.exp(-0.5 * ((position - octaves / 2) / (octaves / 6)) ** 2)
			phase = rng.uniform(0, 2 * np.pi) + 2 * np.pi * np.cumsum(freq) / SR
			out += weight * loud * np.sin(phase)
	return out / (np.abs(out).max() + 1e-9)


def warp():
	# Spool-up (the drive's ten seconds): the drone rising an octave and two fifths, the shimmer gathering.
	s = 10.0
	t = t_axis(s)
	root = 55.0 * np.exp(np.interp(t, [0, s], [0, np.log(6.0)]))
	stack = sum(osc(root * d, s, "saw", phase=k) for k, d in enumerate((1.0, 1.006, 0.994, 2.0)))
	rising = sweep_filter(stack, np.interp(t, [0, s], [200, 4000])) * 0.5 + osc(root / 2, s) * 0.35
	glow = shimmer(s, 880, 51) * env(s, [(0, 0), (4, 0.3), (s, 1.0)])
	# (Under it all, a hint of an endless rise, quickening: an octave each eight seconds to one each three. Kept low and
	# soft, a narrow band, no deep or shrill ends: a lift, not the unease a Shepard tone brings out in the open.)
	climb = band(risset(s, np.interp(t, [0, s], [1 / 8, 1 / 3]), base=110.0, octaves=5, seed=57), 150, 2500, order=2) * env(s, [(0, 0), (3, 0.08), (s, 0.2)])
	swell = band(noise(s, 52), 400, 6000) * env(s, [(0, 0), (7, 0.05), (9.6, 0.4), (s, 0.1)])
	write("warp/spool", (rising + glow * 3 + swell + climb) * env(s, [(0, 0), (1.5, 0.7), (s, 1)]))
	# At warp: a deep, slowly breathing drone with the bubble shimmering round it.
	# (The endless rise, an octave over the loop's length: after it the stack is as it began, so it loops.)
	s = 6.0
	climb = band(risset(s + 0.5, 1 / 5.5, base=110.0, octaves=5, seed=58)[: int(s * SR)], 150, 2500, order=2)
	write("warp/loop", loop(drone(s, 82.5) + shimmer(s, 990, 53) * 2.5 + climb * 0.15, fade=0.5))
	# Engaging (past light speed): a bright crack, a deep boom, a rush.
	s = 3.0
	t = t_axis(s)
	crack = band(noise(s, 54), 1500, 12000) * np.exp(-t / 0.05) * 1.5
	boom = osc(np.interp(t, [0, 1.5], [120, 30]), s) * np.exp(-t / 0.7) * 1.2
	rush = sweep_filter(band(noise(s, 55), 200), np.interp(t, [0, s], [8000, 300])) * np.exp(-t / 1.0) * 0.6
	write("warp/engage", crack + boom + rush)
	# Dropping out: the drone sliding down to nothing, the shimmer scattering, a thump as space settles.
	s = 3.5
	t = t_axis(s)
	root = 82.5 * np.exp(np.interp(t, [0, s], [0, np.log(0.2)]))
	stack = sum(osc(root * d, s, "saw", phase=k) for k, d in enumerate((1.0, 1.006, 0.994)))
	falling = sweep_filter(stack, np.interp(t, [0, s], [2500, 120])) * 0.6 * env(s, [(0, 1), (s, 0)])
	scatter = shimmer(s, 990, 56) * 2.5 * np.exp(-t / 0.6)
	thump = osc(np.interp(t, [2.4, 3.0], [70, 35]), s) * env(s, [(0, 0), (2.4, 0), (2.45, 1), (3.4, 0)]) * 0.8
	write("warp/drop", falling + scatter + thump)


SOUNDS = {"hydrogen": hydrogen, "ion": ion, "atmospheric": atmospheric, "warp": warp}

if __name__ == "__main__":
	for name in sys.argv[1:] or SOUNDS:
		SOUNDS[name]()
