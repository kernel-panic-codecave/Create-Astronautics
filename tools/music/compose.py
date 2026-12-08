#!/usr/bin/env python3
"""
Create: Astronautics' space music, composed in code: each piece written as MIDI, rendered with FluidSynth (S. Christian
Collins's GeneralUser GS, a General MIDI soundfont free for any music made with it: only the music ships, not the
soundfont) and its reverb, then encoded to Ogg Vorbis, loudness-normalised, into the mod's sounds. Original pieces: airy, wondering orbital music and sparse, quiet piano, in the spirit of space games'
and Minecraft's soundtracks (no melody or harmony taken from them).

    python3 tools/music/compose.py [piece ...]

Needs fluidsynth and ffmpeg (with libvorbis) on the path. The soundfont's fetched beside this script the first time
(kept out of git); SOUNDFONT picks another, MUSIC_OUT where the music goes (to try one without touching the mod's). Every piece is seeded: the same script, the same music.
"""
import os
import random
import shutil
import struct
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
OUT = os.environ.get("MUSIC_OUT", os.path.join(ROOT, "src/main/resources/assets/create_astronautics/sounds/music"))
GENERALUSER = os.path.join(HERE, "GeneralUser-GS.sf2")
GENERALUSER_URL = "https://github.com/mrbumpy409/GeneralUser-GS/raw/main/GeneralUser-GS.sf2"
SOUNDFONT = os.environ.get("SOUNDFONT", GENERALUSER)
PPQ = 480
BEND_RANGE = 12  # Semitones a full pitch bend reaches (set on every channel).

# General MIDI programs (0-based).
PIANO, E_PIANO, CELESTA, VIBES = 0, 4, 8, 11
FINGERED_BASS, ACOUSTIC_BASS = 33, 32
STRINGS, SLOW_STRINGS, CHOIR = 48, 49, 52
PAD_NEW_AGE, PAD_WARM, PAD_POLYSYNTH, PAD_CHOIR, PAD_BOWED, PAD_SWEEP = 88, 89, 90, 91, 92, 95
SYNTH_BASS, SAW_LEAD, FX_CRYSTAL, FX_BRIGHTNESS = 38, 81, 98, 100
MUSIC_BOX, MARIMBA, TUBULAR_BELLS = 10, 12, 14
VIOLIN, CELLO, PIZZICATO, HARP, TIMPANI = 40, 42, 45, 46, 47
FRENCH_HORN, BRASS, CLARINET, FLUTE = 60, 61, 71, 73
PAD_METALLIC, PAD_HALO = 93, 94
FX_SOUNDTRACK, FX_ATMOSPHERE, FX_ECHOES, FX_SCIFI, TINKLE_BELL = 97, 99, 102, 103, 112
DRUMS = 9  # (The percussion channel: notes are drums.)
KICK, SNARE_SIDE, CLOSED_HAT, RIDE_BELL, CRASH = 36, 37, 42, 53, 49

NOTE = {"C": 0, "D": 2, "E": 4, "F": 5, "G": 7, "A": 9, "B": 11}


def n(name):
	"""A note's MIDI number from its name: C4 = 60; sharps #, flats b."""
	letter, rest = name[0], name[1:]
	acc = 0
	while rest and rest[0] in "#b":
		acc += 1 if rest[0] == "#" else -1
		rest = rest[1:]
	return 12 * (int(rest) + 1) + NOTE[letter] + acc


class Part:
	"""One instrument's notes on one MIDI channel: (start beat, length in beats, note, velocity)."""

	def __init__(self, name, channel, program, volume=100, pan=64, reverb=90, chorus=20):
		self.name, self.channel, self.program = name, channel, program
		self.volume, self.pan, self.reverb, self.chorus = volume, pan, reverb, chorus
		self.notes = []
		self.sustain = []  # (beat, on)
		self.bends = []  # (beat, semitones: within BEND_RANGE)
		self.expression = []  # (beat, 0..127: CC 11, the part's swell)

	def add(self, beat, length, note, velocity):
		self.notes.append((beat, length, note, max(1, min(127, int(velocity)))))

	def pedal(self, beat, on):
		self.sustain.append((beat, on))

	def glide(self, start, beats, from_semitones, to_semitones, steps_per_beat=16):
		"""The part's pitch bent from [from_semitones] to [to_semitones] over [beats] (every note on its channel)."""
		count = max(1, int(beats * steps_per_beat))
		for k in range(count + 1):
			self.bends.append((start + beats * k / count, from_semitones + (to_semitones - from_semitones) * k / count))

	def swell(self, start, beats, low, high, steps_per_beat=8):
		"""The part's loudness (expression) moved from [low] to [high] over [beats]."""
		count = max(1, int(beats * steps_per_beat))
		for k in range(count + 1):
			self.expression.append((start + beats * k / count, int(low + (high - low) * k / count)))


class Piece:
	def __init__(self, name, tempo, seed, jitter=0.02, swing=0.0):
		self.name, self.tempo = name, tempo
		self.random = random.Random(seed)
		self.jitter, self.swing = jitter, swing
		self.parts = []
		# (Synthesised layers mixed into the render: functions of its length in seconds giving mono samples at 44.1 kHz.)
		self.layers = []

	def part(self, *args, **kwargs):
		p = Part(*args, **kwargs)
		self.parts.append(p)
		return p

	def midi(self):
		"""The piece as a format-1 MIDI file's bytes (human timing: each note a little early or late)."""

		def var(v):
			out = [v & 0x7F]
			v >>= 7
			while v:
				out.insert(0, (v & 0x7F) | 0x80)
				v >>= 7
			return bytes(out)

		def track(events):
			events.sort(key=lambda e: (e[0], e[1]))
			data, last = b"", 0
			for tick, _, body in events:
				data += var(tick - last) + body
				last = tick
			data += var(0) + b"\xff\x2f\x00"
			return b"MTrk" + struct.pack(">I", len(data)) + data

		tempo = int(60_000_000 / self.tempo)
		tracks = [track([(0, 0, b"\xff\x51\x03" + tempo.to_bytes(3, "big"))])]
		for p in self.parts:
			c = p.channel
			events = [
				(0, 0, bytes([0xC0 | c, p.program])),
				(0, 0, bytes([0xB0 | c, 7, p.volume])),
				(0, 0, bytes([0xB0 | c, 10, p.pan])),
				(0, 0, bytes([0xB0 | c, 91, p.reverb])),
				(0, 0, bytes([0xB0 | c, 93, p.chorus])),
			]
			# (Pitch bend range: RPN 0, BEND_RANGE semitones.)
			events += [(0, 0, bytes([0xB0 | c, 101, 0])), (0, 0, bytes([0xB0 | c, 100, 0])), (0, 0, bytes([0xB0 | c, 6, BEND_RANGE])),
				(0, 0, bytes([0xB0 | c, 38, 0])), (0, 0, bytes([0xB0 | c, 11, 127]))]
			for beat, semitones in p.bends:
				v = max(0, min(16383, int(8192 + 8191 * semitones / BEND_RANGE)))
				events.append((int(beat * PPQ), 1, bytes([0xE0 | c, v & 0x7F, v >> 7])))
			for beat, value in p.expression:
				events.append((int(beat * PPQ), 1, bytes([0xB0 | c, 11, max(0, min(127, value))])))
			for beat, on in p.sustain:
				events.append((int(beat * PPQ), 1, bytes([0xB0 | c, 64, 127 if on else 0])))
			for beat, length, note, velocity in p.notes:
				shift = self.random.gauss(0.0, self.jitter)
				if self.swing and abs((beat * 2) % 2 - 1) < 1e-6:
					shift += self.swing
				start = max(0, int((beat + shift) * PPQ))
				end = max(start + 1, int((beat + shift + length) * PPQ) - 4)
				events.append((start, 3, bytes([0x90 | c, note, velocity])))
				events.append((end, 2, bytes([0x80 | c, note, 0])))
			tracks.append(track(events))
		return b"MThd" + struct.pack(">IHHH", 6, 1, len(tracks), PPQ) + b"".join(tracks)

	def length(self):
		return max(b + l for p in self.parts for b, l, _, _ in p.notes)


def render(piece, tail=8.0):
	"""Writes the piece's MIDI, renders it (reverb on), encodes it as Ogg Vorbis, normalised to −18 LUFS."""
	os.makedirs(OUT, exist_ok=True)
	with tempfile.TemporaryDirectory() as tmp:
		mid = os.path.join(tmp, piece.name + ".mid")
		wav = os.path.join(tmp, piece.name + ".wav")
		with open(mid, "wb") as f:
			f.write(piece.midi())
		shutil.copy(mid, os.path.join(HERE, piece.name + ".mid"))
		subprocess.run(["fluidsynth", "-ni", "-q", "-g", "0.5", "-r", "44100", "-R", "1", "-C", "1",
			"-o", "synth.reverb.room-size=0.85", "-o", "synth.reverb.damp=0.3", "-o", "synth.reverb.width=0.9",
			"-o", "synth.reverb.level=0.7", "-F", wav, SOUNDFONT, mid], check=True)
		seconds = piece.length() * 60.0 / piece.tempo + tail
		if piece.layers:
			import numpy as np
			from scipy.io import wavfile
			rate, audio = wavfile.read(wav)
			audio = audio.astype(np.float64)
			peak = np.abs(audio).max() or 1.0
			for layer in piece.layers:
				extra = layer(len(audio) / rate)[: len(audio)] * peak
				audio[: len(extra)] += extra[:, None] if audio.ndim == 2 else extra
			audio *= 32000.0 / max(np.abs(audio).max(), 1.0)
			wavfile.write(wav, rate, audio.astype(np.int16))
		ogg = os.path.join(OUT, piece.name + ".ogg")
		subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", wav, "-t", f"{seconds:.2f}",
			"-af", f"afade=t=out:st={seconds - tail:.2f}:d={tail:.2f},loudnorm=I=-18:TP=-1.5:LRA=11",
			"-ar", "44100", "-c:a", "libvorbis", "-q:a", "5", ogg], check=True)
		print(f"{piece.name}: {seconds:.0f} s -> {os.path.relpath(ogg, ROOT)}")


# ---------------------------------------------------------------------------------------------------------------------
# Low Orbit: D Lydian, 92 bpm. Electric piano arpeggios, a vibraphone tune, strings swelling under the second half.

def low_orbit():
	p = Piece("low_orbit", 92, seed=7, jitter=0.012, swing=0.03)
	ep = p.part("ep", 0, E_PIANO, volume=92, pan=50, reverb=80, chorus=50)
	vib = p.part("vibes", 1, VIBES, volume=96, pan=80, reverb=100)
	strings = p.part("strings", 2, SLOW_STRINGS, volume=70, pan=64, reverb=110)
	bass = p.part("bass", 3, FINGERED_BASS, volume=88, pan=64, reverb=40)
	r = p.random

	# Chords (bass note, then the voicing's notes): a Lydian lift (E over D), then down and round.
	chords = {
		"Dmaj9": ("D2", ["D3", "A3", "C#4", "E4", "F#4"]),
		"E/D": ("D2", ["E3", "B3", "D4", "G#4", "B4"]),
		"F#m7": ("F#2", ["F#3", "C#4", "E4", "A4"]),
		"Gmaj7#11": ("G2", ["G3", "D4", "F#4", "B4", "C#5"]),
		"Bm9": ("B1", ["B2", "F#3", "A3", "C#4", "D4"]),
		"A6sus": ("A1", ["A2", "E3", "F#3", "B3", "D4"]),
	}
	verse = ["Dmaj9", "E/D", "F#m7", "Gmaj7#11", "Dmaj9", "E/D", "Bm9", "A6sus"]
	bridge = ["Gmaj7#11", "F#m7", "Bm9", "E/D"]
	form = [("intro", verse[:4]), ("a", verse), ("b", verse), ("bridge", bridge), ("a2", verse), ("b2", verse), ("outro", ["Dmaj9", "E/D", "Dmaj9", "Dmaj9"])]

	# The tune: two-bar phrases, (beat, length, note), answered a step higher the second time round.
	call = [(0.5, 0.5, "F#5"), (1.0, 0.5, "E5"), (1.5, 1.0, "F#5"), (2.5, 1.5, "A5"), (4.0, 1.5, "G#5"), (5.5, 0.5, "E5"), (6.0, 2.0, "C#5")]
	answer = [(0.5, 0.5, "A5"), (1.0, 0.5, "G#5"), (1.5, 1.0, "A5"), (2.5, 1.0, "C#6"), (3.5, 0.5, "B5"), (4.0, 2.0, "F#5"), (6.5, 1.5, "E5")]
	high = [(0.0, 1.5, "C#6"), (1.5, 0.5, "B5"), (2.0, 1.0, "A5"), (3.0, 1.0, "G#5"), (4.0, 1.0, "A5"), (5.0, 3.0, "E5")]
	low = [(0.5, 1.0, "D5"), (1.5, 0.5, "E5"), (2.0, 2.0, "F#5"), (4.5, 0.5, "B4"), (5.0, 3.0, "C#5")]
	tunes = {"a": [call, answer, call, high], "b": [high, answer, low, call], "a2": [call, answer, high, low], "b2": [answer, high, call, low]}

	pattern = [0, 2, 1, 3, 2, 4, 3, 1]  # Which of the voicing's notes each eighth plays.
	bar = 0
	for section, progression in form:
		for k, name in enumerate(progression):
			root, voicing = chords[name]
			start = bar * 4.0
			loud = {"intro": 52, "outro": 46, "bridge": 50}.get(section, 60)
			for e, idx in enumerate(pattern):
				if section in ("bridge", "outro") and e % 2 == 1:
					continue
				note = n(voicing[idx % len(voicing)])
				ep.add(start + e * 0.5, 0.9, note, loud + r.randint(-6, 6) + (6 if e in (0, 3, 6) else 0))
			if section != "intro":
				b = n(root)
				bass.add(start, 1.4, b, 70 + r.randint(-4, 4))
				bass.add(start + 1.5, 0.5, b + 7, 58 + r.randint(-4, 4))
				bass.add(start + 2.5, 1.0, b + 12 if section in ("b", "b2") else b, 62 + r.randint(-4, 4))
				if section != "outro":
					bass.add(start + 3.5, 0.5, b + 7, 54)
			if section in ("b", "b2", "bridge"):
				for v in voicing[1:4]:
					strings.add(start, 4.0, n(v) + 12, 44 if section == "bridge" else 52)
			bar += 1
		if section in tunes:
			first = bar - len(progression)
			for phrase, tune in enumerate(tunes[section]):
				for beat, length, note in tune:
					vib.add((first + 2 * phrase) * 4.0 + beat, length, n(note), 70 + r.randint(-8, 8))
	return p


# ---------------------------------------------------------------------------------------------------------------------
# Hollow Moon: a slow 3/4 piano, F major to D minor, a few notes and a lot of room; a warm pad from the middle on.

def hollow_moon():
	p = Piece("hollow_moon", 66, seed=11, jitter=0.03)
	piano = p.part("piano", 0, PIANO, volume=100, pan=60, reverb=110)
	pad = p.part("pad", 1, PAD_WARM, volume=58, pan=70, reverb=120, chorus=40)
	r = p.random

	chords = [
		("F2", ["C3", "A3"], ["F4", "A4", "C5", "E5"]),
		("A1", ["E2", "C3"], ["E4", "G4", "A4", "C5"]),
		("D2", ["A2", "F3"], ["D4", "E4", "F4", "A4"]),
		("Bb1", ["F2", "D3"], ["D4", "F4", "A4", "E5"]),
	]
	# A motif that comes back (beat in the two bars, length, note): the same rise each time, its end changing.
	motif = [(0.0, 1.0, "A4"), (1.0, 1.0, "C5"), (2.0, 2.0, "E5")]
	ends = [[(4.0, 2.0, "D5")], [(4.0, 1.0, "C5"), (5.0, 1.0, "G4")], [(4.0, 2.0, "F5")], [(3.5, 2.5, "A4")]]
	bars = 56
	for bar in range(bars):
		bass, inner, tones = chords[bar % 4]
		start = bar * 3.0
		quiet = bar < 4 or bar >= bars - 4
		piano.pedal(start, False)
		piano.pedal(start + 0.05, True)
		piano.add(start, 3.0, n(bass), 48 if quiet else 56)
		piano.add(start + 1.0, 2.0, n(inner[0]), 36 + r.randint(-4, 4))
		piano.add(start + 2.0, 1.0, n(inner[1]), 34 + r.randint(-4, 4))
		if 24 <= bar < bars - 2:
			for t in tones[:3]:
				pad.add(start, 3.0, n(t) - 12, 40)
		if bar % 8 == 4 and 4 <= bar < bars - 4:
			# (Every eight bars, the motif: in the middle stretch an octave up.)
			lift = 12 if 28 <= bar < 44 else 0
			for beat, length, note in motif + ends[(bar // 8) % len(ends)]:
				piano.add(start + beat, length, n(note) + lift, 58 + r.randint(-6, 6))
		elif bar >= 4 and r.random() < 0.55:
			# (Otherwise a note or two of the chord, unhurried; sometimes none.)
			for _ in range(r.choice([1, 1, 2])):
				t = n(r.choice(tones)) + (12 if r.random() < 0.3 else 0)
				piano.add(start + r.choice([0.0, 1.0, 1.5, 2.0]), r.choice([1.0, 2.0]), t, 44 + r.randint(-6, 8))
	piano.pedal(bars * 3.0, False)
	piano.add(bars * 3.0, 6.0, n("F2"), 42)
	piano.add(bars * 3.0, 6.0, n("C4"), 34)
	piano.add(bars * 3.0 + 0.5, 6.0, n("A4"), 38)
	return p


# ---------------------------------------------------------------------------------------------------------------------
# Between Stars: deep space. Slow choir and bowed pads over a low C, the harmony drifting off and home; celesta glints.

def between_stars():
	p = Piece("between_stars", 52, seed=23, jitter=0.05)
	choir = p.part("choir", 0, PAD_CHOIR, volume=80, pan=54, reverb=127, chorus=60)
	bowed = p.part("bowed", 1, PAD_BOWED, volume=70, pan=76, reverb=127, chorus=40)
	drone = p.part("drone", 2, STRINGS, volume=64, pan=64, reverb=110)
	glints = p.part("celesta", 3, CELESTA, volume=72, pan=90, reverb=127)
	r = p.random

	chords = [
		["C4", "D4", "G4"],
		["Ab3", "C4", "Eb4"],
		["F3", "Ab3", "C4", "G4"],
		["Bb3", "D4", "F4"],
		["C4", "E4", "G4", "D5"],
		["Db4", "F4", "Ab4"],
		["Bb3", "D4", "G4"],
		["C4", "G4", "D5"],
	]
	bars = 36
	for bar in range(bars):
		start = bar * 4.0
		chord = chords[(bar // 2) % len(chords)]
		fade = min(1.0, (bar + 1) / 4.0, (bars - bar) / 4.0)
		if bar % 2 == 0:
			for t in chord:
				choir.add(start, 8.0, n(t), int(58 * fade) + 10)
			bowed.add(start + 2.0, 6.0, n(chord[-1]) + 12, int(46 * fade) + 8)
		if bar % 4 == 0:
			drone.add(start, 16.0, n("C2"), int(54 * fade) + 6)
			drone.add(start, 16.0, n("G2"), int(40 * fade) + 6)
		if 2 <= bar < bars - 2:
			for _ in range(r.choice([0, 1, 1, 2, 3])):
				t = n(r.choice(chord)) + r.choice([12, 24])
				glints.add(start + r.choice([0.0, 0.5, 1.0, 1.5, 2.0, 2.5, 3.0]), 2.0, t, 40 + r.randint(0, 24))
	return p


# ---------------------------------------------------------------------------------------------------------------------
# Writing helpers.

def chord(part, start, beats, notes, velocity, octave=0):
	"""Each of [notes] held from [start] for [beats]."""
	for t in notes:
		part.add(start, beats, n(t) + 12 * octave, velocity)


def line(part, start, phrase, velocity, r, transpose=0, spread=6):
	"""A tune: [phrase]'s (beat, length, note) from [start], [velocity] give or take [spread]."""
	for beat, length, note in phrase:
		part.add(start + beat, length, n(note) + transpose, velocity + r.randint(-spread, spread))


def arpeggio(part, start, beats, notes, step, velocity, r, shape=None, length=None):
	"""[notes] broken over [beats] every [step] beats, in [shape]'s order (up and down if none)."""
	order = shape or list(range(len(notes))) + list(range(len(notes) - 2, 0, -1))
	k = 0
	t = 0.0
	while t < beats - 1e-9:
		part.add(start + t, length or step * 1.5, n(notes[order[k % len(order)] % len(notes)]), velocity + r.randint(-5, 5) + (6 if k % 4 == 0 else 0))
		k += 1
		t += step


def roll(part, start, beats, note, low, high):
	"""A timpani roll on [note], swelling from [low] to [high]."""
	count = int(beats * 6)
	for k in range(count):
		part.add(start + k / 6.0, 0.2, n(note), int(low + (high - low) * k / max(count - 1, 1)))


# ---------------------------------------------------------------------------------------------------------------------
# Superluminal: at warp. D major, 72 bpm. A horn theme climbing in fourths and sixths over the major chords a fourth and
# a sixth below (Bb, C: the far-off, open sound of space opera), strings taking it up, all of them together, and the
# piano left alone at the end.

def superluminal():
	p = Piece("superluminal", 72, seed=31, jitter=0.015)
	horn = p.part("horn", 0, FRENCH_HORN, volume=96, pan=56, reverb=110)
	violins = p.part("violins", 1, STRINGS, volume=88, pan=44, reverb=110)
	low = p.part("low strings", 2, SLOW_STRINGS, volume=84, pan=76, reverb=110)
	harp = p.part("harp", 3, HARP, volume=82, pan=88, reverb=100)
	piano = p.part("piano", 4, PIANO, volume=86, pan=60, reverb=120)
	timp = p.part("timpani", 5, TIMPANI, volume=90, pan=64, reverb=90)
	r = p.random

	a = [("D2", ["D3", "A3", "E4", "F#4"]), ("Bb1", ["F3", "A3", "D4", "E4"]), ("G1", ["G3", "B3", "D4", "F#4"]), ("A1", ["A3", "D4", "E4", "A4"]),
		("D2", ["D3", "A3", "E4", "F#4"]), ("C2", ["G3", "C4", "E4", "B4"]), ("G1", ["G3", "B3", "D4", "A4"]), ("A1", ["A3", "C#4", "E4", "G4"])]
	b = [("B1", ["F#3", "A3", "D4", "C#5"]), ("G1", ["G3", "B3", "D4", "F#4"]), ("E2", ["G3", "B3", "D4", "F#4"]), ("F#2", ["F#3", "B3", "C#4", "E4"]),
		("C2", ["E3", "G3", "B3", "F#4"]), ("Bb1", ["F3", "A3", "D4", "E4"]), ("A1", ["G3", "A3", "D4", "E4"]), ("A1", ["G3", "A3", "C#4", "E4"])]
	theme = [(0, 2, "D4"), (2, 2, "A4"), (4, 3, "F4"), (7, 1, "E4"), (8, 2, "G4"), (10, 1, "B4"), (11, 1, "A4"), (12, 4, "A4"),
		(16, 2, "D4"), (18, 2, "B4"), (20, 1, "A4"), (21, 1, "G4"), (22, 2, "E4"), (24, 2, "G4"), (26, 2, "D5"), (28, 4, "C#5")]
	answer = [(0, 3, "F#5"), (3, 1, "E5"), (4, 2, "D5"), (6, 2, "B4"), (8, 3, "B4"), (11, 1, "A4"), (12, 2, "G4"), (14, 2, "F#4"),
		(16, 3, "G4"), (19, 1, "A4"), (20, 4, "A4"), (24, 2, "C5"), (26, 2, "D5"), (28, 4, "E5")]
	sections = [("intro", a[:4]), ("a", a), ("b", b), ("a2", a), ("coda", [a[0], a[1], a[5], a[0]])]
	bar = 0
	for name, progression in sections:
		first = bar
		for k, (root, voicing) in enumerate(progression):
			start = bar * 4.0
			soft = name in ("intro", "coda")
			low.add(start, 4.0, n(root) + 12, 48 if soft else 60)
			low.add(start, 4.0, n(root), 40 if soft else 56)
			chord(violins, start, 4.0, voicing, 34 if soft else (52 if name == "a2" else 44))
			arpeggio(harp, start, 4.0, [voicing[0]] + voicing + [voicing[1]], 0.5, 46 if soft else 52, r, length=1.5)
			if soft or (name == "b" and k % 2 == 1):
				# (The piano, C418's: a high note or two, and room round them.)
				top = voicing[-1]
				piano.add(start + 1.0, 2.0, n(top) + 12, 44 + r.randint(-4, 4))
				if r.random() < 0.5:
					piano.add(start + 2.5, 1.5, n(voicing[-2]) + 12, 38)
			bar += 1
		start = first * 4.0
		if name == "a":
			line(horn, start, theme, 74, r)
		elif name == "b":
			line(violins, start, answer, 72, r, transpose=0)
			line(horn, start, [(0, 4, "D4"), (4, 4, "D4"), (8, 4, "B3"), (12, 4, "C#4"), (16, 4, "E4"), (20, 4, "D4"), (24, 8, "C#4")], 54, r)
		elif name == "a2":
			line(horn, start, theme, 84, r)
			line(violins, start, theme, 70, r, transpose=12)
			roll(timp, start - 2.0, 2.0, "A2", 30, 80)
			timp.add(start, 2.0, n("D2"), 86)
			roll(timp, start + 26.0, 2.0, "A2", 40, 76)
	piano.add(bar * 4.0, 8.0, n("D3"), 40)
	piano.add(bar * 4.0 + 0.5, 8.0, n("A4"), 38)
	piano.add(bar * 4.0 + 1.0, 8.0, n("F#5"), 40)
	return p


# ---------------------------------------------------------------------------------------------------------------------
# Bow Wave: at warp. A major in 3/4, 92 bpm: a piano figure turning over and over (C418's), strings under it, a horn
# singing long notes over, the minor four and the flat seven (D minor, G) for the far-off ache.

def bow_wave():
	p = Piece("bow_wave", 92, seed=37, jitter=0.012)
	piano = p.part("piano", 0, PIANO, volume=96, pan=56, reverb=110)
	strings = p.part("strings", 1, SLOW_STRINGS, volume=80, pan=72, reverb=120)
	horn = p.part("horn", 2, FRENCH_HORN, volume=92, pan=60, reverb=120)
	harp = p.part("harp", 3, HARP, volume=70, pan=90, reverb=110)
	cello = p.part("cello", 4, CELLO, volume=84, pan=48, reverb=100)
	r = p.random

	progression = [("A2", ["A3", "E4", "B4", "C#5"]), ("G2", ["G3", "D4", "A4", "B4"]), ("F#2", ["F#3", "C#4", "A4", "E5"]), ("D2", ["D3", "A3", "F4", "E5"]),
		("A2", ["A3", "E4", "B4", "C#5"]), ("E2", ["E3", "B3", "G#4", "D5"]), ("D2", ["D3", "A3", "F#4", "C#5"]), ("E2", ["E3", "B3", "D4", "B4"])]
	tune = [(0, 6, "E5"), (6, 3, "D5"), (9, 3, "C#5"), (12, 6, "A4"), (18, 3, "B4"), (21, 3, "C#5"), (24, 9, "E5"), (33, 3, "F#5"), (36, 6, "E5"), (42, 6, "B4")]
	turn = [0, 1, 2, 3, 2, 1]
	bars = 0
	for rnd in range(6):
		for k, (root, voicing) in enumerate(progression):
			start = bars * 3.0
			quiet = rnd in (0, 5)
			arpeggio(piano, start, 3.0, voicing, 0.5, 46 if quiet else 52, r, shape=turn, length=1.2)
			piano.add(start, 3.0, n(root), 48 if quiet else 56)
			if rnd >= 1:
				chord(strings, start, 3.0, voicing[1:3], 40 if rnd < 3 else 50)
				cello.add(start, 3.0, n(root) + 12, 44 if rnd != 3 else 58)
			if rnd in (3, 4):
				arpeggio(harp, start, 3.0, voicing + [voicing[1]], 0.25, 40, r, length=0.8)
			bars += 1
		if rnd in (2, 3, 4):
			line(horn, (bars - 8) * 3.0, tune, 70 if rnd != 4 else 80, r, transpose=-12 if rnd == 2 else 0)
	piano.add(bars * 3.0, 6.0, n("A2"), 44)
	piano.add(bars * 3.0, 6.0, n("E4"), 36)
	piano.add(bars * 3.0 + 0.5, 6.0, n("C#5"), 40)
	return p


# ---------------------------------------------------------------------------------------------------------------------
# Farther Than Light: at warp. Eb major, 64 bpm: choir and low strings, a cello line handed to the horns, swelling to
# all of them over the flat six (Cb) and back home.

def farther_than_light():
	p = Piece("farther_than_light", 64, seed=41, jitter=0.02)
	choir = p.part("choir", 0, CHOIR, volume=80, pan=64, reverb=127)
	low = p.part("low strings", 1, SLOW_STRINGS, volume=86, pan=70, reverb=120)
	cello = p.part("cello", 2, CELLO, volume=92, pan=48, reverb=110)
	horn = p.part("horns", 3, BRASS, volume=78, pan=58, reverb=120)
	piano = p.part("piano", 4, PIANO, volume=82, pan=62, reverb=127)
	timp = p.part("timpani", 5, TIMPANI, volume=86, pan=64, reverb=100)
	harp = p.part("harp", 6, HARP, volume=70, pan=90, reverb=110)
	r = p.random

	progression = [("Eb2", ["Eb3", "Bb3", "G4"]), ("Cb2", ["Gb3", "Cb4", "Eb4"]), ("Ab1", ["Ab3", "C4", "Eb4"]), ("Bb1", ["F3", "Bb3", "Eb4"]),
		("C2", ["G3", "C4", "Eb4"]), ("Ab1", ["Ab3", "C4", "Eb4"]), ("Db2", ["F3", "Ab3", "Db4"]), ("Bb1", ["F3", "Bb3", "D4"])]
	melody = [(0, 3, "G3"), (3, 1, "Bb3"), (4, 4, "Eb4"), (8, 3, "F4"), (11, 1, "Eb4"), (12, 4, "C4"), (16, 2, "Eb4"), (18, 2, "Ab4"),
		(20, 4, "G4"), (24, 2, "F4"), (26, 2, "Eb4"), (28, 4, "D4")]
	bars = 0
	for rnd in range(4):
		first = bars
		for k, (root, voicing) in enumerate(progression):
			start = bars * 4.0
			level = [0.6, 0.8, 1.0, 0.55][rnd]
			low.add(start, 4.0, n(root), int(66 * level))
			low.add(start, 4.0, n(root) + 12, int(56 * level))
			chord(choir, start, 4.0, voicing, int(60 * level))
			if rnd == 2:
				arpeggio(harp, start, 4.0, voicing + [voicing[0]], 0.5, 44, r, length=1.2)
			if rnd in (0, 3) and k % 2 == 0:
				piano.add(start + 1.0, 3.0, n(voicing[-1]) + 12, 42 + r.randint(-4, 4))
			bars += 1
		start = first * 4.0
		if rnd == 0:
			line(cello, start, melody, 70, r)
		elif rnd == 1:
			line(horn, start, melody, 70, r, transpose=12)
			line(cello, start, [(0, 8, "Eb3"), (8, 8, "Ab2"), (16, 8, "C3"), (24, 8, "Bb2")], 52, r)
		elif rnd == 2:
			roll(timp, start - 3.0, 3.0, "Bb1", 30, 84)
			timp.add(start, 3.0, n("Eb2"), 90)
			line(horn, start, melody, 84, r, transpose=12)
			line(cello, start, melody, 76, r)
			roll(timp, start + 16.0, 4.0, "Eb2", 40, 80)
	piano.add(bars * 4.0, 8.0, n("Eb3"), 40)
	piano.add(bars * 4.0 + 0.5, 8.0, n("Bb4"), 36)
	piano.add(bars * 4.0 + 1.0, 8.0, n("G5"), 40)
	return p


# ---------------------------------------------------------------------------------------------------------------------
# Apoapsis: G major, 104 bpm, playful: a pizzicato bass hopping, a marimba figure, a clarinet tune and a flute answering.

def apoapsis():
	p = Piece("apoapsis", 104, seed=43, jitter=0.01, swing=0.04)
	pizz = p.part("pizzicato", 0, PIZZICATO, volume=92, pan=60, reverb=80)
	marimba = p.part("marimba", 1, MARIMBA, volume=84, pan=82, reverb=90)
	clarinet = p.part("clarinet", 2, CLARINET, volume=88, pan=46, reverb=100)
	flute = p.part("flute", 3, FLUTE, volume=80, pan=74, reverb=110)
	strings = p.part("strings", 4, STRINGS, volume=66, pan=64, reverb=110)
	r = p.random

	progression = [("G2", ["G3", "B3", "D4", "F#4"]), ("E2", ["E3", "G3", "B3", "D4"]), ("C2", ["C3", "E3", "G3", "B3"]), ("D2", ["D3", "F#3", "A3", "C4"]),
		("G2", ["G3", "B3", "D4", "A4"]), ("B1", ["B2", "D#3", "F#3", "A3"]), ("C2", ["C3", "E3", "G3", "B3"]), ("D2", ["C3", "D3", "F#3", "A3"])]
	tune = [(0, 0.5, "D5"), (0.5, 0.5, "B4"), (1, 1, "G4"), (2.5, 0.5, "A4"), (3, 1, "B4"), (4, 1.5, "E5"), (5.5, 0.5, "D5"), (6, 2, "B4"),
		(8, 0.5, "C5"), (8.5, 0.5, "B4"), (9, 1, "A4"), (10.5, 0.5, "G4"), (11, 1, "A4"), (12, 3, "F#4"),
		(16, 0.5, "D5"), (16.5, 0.5, "E5"), (17, 1, "D5"), (18.5, 0.5, "B4"), (19, 1, "D#5"), (20, 2, "F#5"), (22.5, 1.5, "E5"),
		(24, 1, "E5"), (25, 1, "D5"), (26, 1, "C5"), (27, 1, "B4"), (28, 1.5, "A4"), (29.5, 0.5, "G4"), (30, 2, "A4")]
	figure = [0, 2, 1, 3, 2, 1, 3, 2]
	bars = 0
	for rnd in range(5):
		first = bars
		for k, (root, voicing) in enumerate(progression):
			start = bars * 4.0
			b = n(root)
			for beat, step in ((0, 0), (1.5, 7), (2, 12), (3, 7)):
				pizz.add(start + beat, 0.4, b + step, 66 + r.randint(-6, 6))
			if rnd >= 1:
				for e, idx in enumerate(figure):
					marimba.add(start + e * 0.5, 0.45, n(voicing[idx]) + 12, 48 + r.randint(-5, 5) + (6 if e % 4 == 0 else 0))
			if rnd in (2, 3):
				chord(strings, start, 4.0, voicing[1:], 36)
			bars += 1
		start = first * 4.0
		if rnd in (1, 3):
			line(clarinet, start, tune, 70, r)
		if rnd == 2:
			line(flute, start, tune, 66, r, transpose=12)
		if rnd == 3:
			line(flute, start, [(t + 0.5, l, nn) for t, l, nn in tune[::3]], 54, r, transpose=12)
	pizz.add(bars * 4.0, 1.0, n("G2"), 70)
	marimba.add(bars * 4.0, 2.0, n("G5"), 56)
	return p


# ---------------------------------------------------------------------------------------------------------------------
# Terminator: E minor, 70 bpm: the piano, a music box far off, and a great deal of quiet.

def terminator():
	p = Piece("terminator", 70, seed=47, jitter=0.035)
	piano = p.part("piano", 0, PIANO, volume=96, pan=58, reverb=120)
	box = p.part("music box", 1, MUSIC_BOX, volume=70, pan=86, reverb=127)
	pad = p.part("pad", 2, PAD_NEW_AGE, volume=50, pan=64, reverb=127, chorus=50)
	r = p.random

	progression = [("E2", ["B3", "D4", "G4"]), ("C2", ["G3", "B3", "E4"]), ("G1", ["D3", "B3", "E4"]), ("D2", ["F#3", "A3", "D4"])]
	motif = [(0, 1, "B4"), (1, 1, "G4"), (2, 2, "E5"), (4, 3, "D5"), (7, 1, "B4")]
	bars = 48
	for bar in range(bars):
		root, voicing = progression[bar % 4]
		start = bar * 4.0
		piano.pedal(start, False)
		piano.pedal(start + 0.05, True)
		piano.add(start, 4.0, n(root), 44)
		if r.random() < 0.7:
			piano.add(start + 1.0, 3.0, n(voicing[0]), 32)
		if bar % 8 == 2 and 2 <= bar < bars - 4:
			line(piano, start, motif, 52, r, transpose=12 if bar in (18, 26) else 0)
		elif r.random() < 0.35:
			piano.add(start + r.choice([1.0, 2.0, 2.5]), 2.0, n(r.choice(voicing)) + 12, 40 + r.randint(-4, 6))
		if 16 <= bar < 40 and bar % 2 == 0:
			chord(pad, start, 8.0, voicing, 34)
		if bar % 6 == 5 and bar < bars - 2:
			box.add(start + 2.0, 2.0, n(r.choice(voicing)) + 24, 44)
	piano.pedal(bars * 4.0, False)
	piano.add(bars * 4.0, 8.0, n("E2"), 40)
	piano.add(bars * 4.0 + 0.5, 8.0, n("G4"), 34)
	piano.add(bars * 4.0 + 1.0, 8.0, n("B4"), 36)
	return p


# ---------------------------------------------------------------------------------------------------------------------
# Ascending Node: Bb Lydian, 84 bpm: electric piano chords, a vibraphone tune, a warm pad and a round bass.

def ascending_node():
	p = Piece("ascending_node", 84, seed=53, jitter=0.012, swing=0.02)
	ep = p.part("ep", 0, E_PIANO, volume=90, pan=52, reverb=90, chorus=50)
	vib = p.part("vibes", 1, VIBES, volume=90, pan=80, reverb=110)
	pad = p.part("pad", 2, PAD_WARM, volume=64, pan=64, reverb=120, chorus=40)
	bass = p.part("bass", 3, ACOUSTIC_BASS, volume=90, pan=64, reverb=50)
	r = p.random

	progression = [("Bb1", ["F3", "A3", "D4", "E4"]), ("C2", ["E3", "G3", "C4", "D4"]), ("Dm", None), ("G1", ["F3", "Bb3", "D4", "A4"])]
	progression[2] = ("D2", ["F3", "A3", "C4", "E4"])
	tune = [(0, 1.5, "F5"), (1.5, 0.5, "E5"), (2, 2, "D5"), (4, 1, "C5"), (5, 1, "D5"), (6, 2, "E5"), (8, 3, "A5"), (11, 1, "G5"), (12, 4, "E5"),
		(16, 1.5, "D5"), (17.5, 0.5, "C5"), (18, 2, "A4"), (20, 1, "Bb4"), (21, 1, "C5"), (22, 2, "D5"), (24, 2, "E5"), (26, 2, "C5"), (28, 4, "D5")]
	bars = 0
	for rnd in range(6):
		first = bars
		for rep in range(2):
			for k, (root, voicing) in enumerate(progression):
				start = bars * 4.0
				for beat in (0.0, 1.5, 2.5):
					chord(ep, start + beat, 0.9 if beat else 1.4, voicing, 46 + r.randint(-5, 5) + (6 if beat == 0 else 0))
				if rnd >= 1:
					bass.add(start, 1.5, n(root), 66)
					bass.add(start + 2.0, 1.0, n(root) + 7, 56)
					bass.add(start + 3.0, 1.0, n(root) + 12, 52)
				if rnd in (2, 3, 4):
					chord(pad, start, 4.0, voicing[1:], 38)
				bars += 1
		if rnd in (1, 2, 4):
			line(vib, first * 4.0, tune, 68, r, transpose=-12 if rnd == 1 else 0)
	chord(ep, bars * 4.0, 4.0, ["Bb2", "F3", "A3", "D4", "E4"], 46)
	return p


# ---------------------------------------------------------------------------------------------------------------------
# Heliopause: deep space. F, 46 bpm: halo and bowed pads, a low drone, bells and piano notes far off.

def heliopause():
	p = Piece("heliopause", 46, seed=59, jitter=0.06)
	halo = p.part("halo", 0, PAD_HALO, volume=80, pan=50, reverb=127, chorus=70)
	bowed = p.part("bowed", 1, PAD_BOWED, volume=66, pan=80, reverb=127)
	drone = p.part("drone", 2, SLOW_STRINGS, volume=60, pan=64, reverb=120)
	bells = p.part("bells", 3, TUBULAR_BELLS, volume=56, pan=92, reverb=127)
	piano = p.part("piano", 4, PIANO, volume=70, pan=36, reverb=127)
	r = p.random

	chords_ = [["F3", "C4", "G4"], ["Db3", "Ab3", "F4"], ["Bb2", "F3", "C4", "D4"], ["Eb3", "Bb3", "G4"], ["F3", "C4", "A4"], ["Gb3", "Db4", "Bb4"]]
	bars = 32
	for bar in range(bars):
		start = bar * 4.0
		c = chords_[(bar // 2) % len(chords_)]
		fade = min(1.0, (bar + 1) / 4.0, (bars - bar) / 4.0)
		if bar % 2 == 0:
			chord(halo, start, 8.0, c, int(56 * fade) + 8)
			bowed.add(start + 3.0, 5.0, n(c[-1]) + 12, int(40 * fade) + 6)
		if bar % 4 == 0:
			drone.add(start, 16.0, n("F1"), int(50 * fade) + 6)
			drone.add(start, 16.0, n("C2"), int(36 * fade) + 6)
		if 3 <= bar < bars - 3 and r.random() < 0.3:
			bells.add(start + r.choice([1.0, 2.0, 3.0]), 4.0, n(r.choice(c)) + 12, 30 + r.randint(0, 16))
		if 4 <= bar < bars - 4 and r.random() < 0.25:
			piano.add(start + r.choice([0.5, 1.5, 2.5]), 4.0, n(r.choice(c)) + 12, 34 + r.randint(0, 10))
	return p


# ---------------------------------------------------------------------------------------------------------------------
# Event Horizon: near a black hole. 40 bpm, whole tones. A drone so low it beats against itself, pads sliding slowly
# down, and a piano note struck again and again, each time a little later and a little lower: time dilating, light
# reddening, as it falls toward the horizon.

def event_horizon():
	p = Piece("event_horizon", 40, seed=61, jitter=0.03)
	drone = p.part("drone", 0, SLOW_STRINGS, volume=84, pan=64, reverb=127)
	beat_ = p.part("beating", 1, PAD_BOWED, volume=70, pan=40, reverb=127)
	pads = p.part("pads", 2, PAD_HALO, volume=76, pan=84, reverb=127, chorus=80)
	piano = p.part("piano", 3, PIANO, volume=90, pan=56, reverb=127)
	glass = p.part("glass", 4, FX_ECHOES, volume=58, pan=96, reverb=127)
	r = p.random

	total = 96.0  # beats: 2:24
	drone.add(0, total, n("C1"), 70)
	drone.add(0, total, n("C2"), 54)
	# (A second drone a hair off the first: the two beat, slowly then faster.)
	beat_.add(4, total - 8, n("C2"), 50)
	beat_.glide(4, total - 8, 0.0, 0.35)
	whole = [["C3", "E3", "F#3", "A#3"], ["D3", "F#3", "G#3", "C4"], ["E3", "G#3", "A#3", "D4"]]
	for k, start in enumerate(range(0, int(total) - 16, 16)):
		chord(pads, start, 16.0, whole[k % 3], 56)
	# (The pads sink: a whole tone over the piece.)
	pads.glide(0, total, 0.0, -2.0)
	# The falling note: struck at gaps growing by a fifth each time (dilation), each a little flatter.
	at = 6.0
	gap = 1.5
	pitch = n("A#5")
	while at < total - 8:
		piano.add(at, 3.0, pitch, max(24, 62 - int(at / 3)))
		at += gap
		gap *= 1.18
		pitch -= 1 if r.random() < 0.6 else 0
	for _ in range(10):
		glass.add(r.uniform(8, total - 12), 6.0, n(r.choice(["F#5", "G#5", "A#5", "C6", "D6"])), 34 + r.randint(0, 14))

	# Falling for ever: a Shepard-Risset descent, an octave every twelve seconds, a second stack a mistuned tritone off
	# grinding against it; in from nothing over the first half, there to the end.
	def fall(seconds):
		sys.path.insert(0, os.path.join(ROOT, "tools/sfx"))
		import numpy as np
		import synth
		x = synth.risset(seconds, -1 / 12.0, base=45.0, octaves=6, seed=62, fifths=0.6, second=1.42)
		x = synth.band(x, 60, 3000, order=2)
		x /= np.abs(x).max() + 1e-9
		return x * synth.env(seconds, [(0, 0), (seconds * 0.5, 0.35), (seconds - 10, 0.4), (seconds, 0)])

	p.layers.append(fall)
	return p


# ---------------------------------------------------------------------------------------------------------------------
# Pulsar: near a neutron star. A steady, quick tick like a beam sweeping past (its pitch wobbling a hair, as a pulsar's
# timing does), over octatonic pads and a metallic shimmer.

def pulsar():
	p = Piece("pulsar", 84, seed=67, jitter=0.0)
	tick = p.part("tick", 0, TINKLE_BELL, volume=82, pan=64, reverb=90)
	under = p.part("under", 1, CELESTA, volume=70, pan=40, reverb=110)
	pads = p.part("pads", 2, PAD_METALLIC, volume=74, pan=80, reverb=127, chorus=70)
	low = p.part("low", 3, PAD_SWEEP, volume=72, pan=64, reverb=127)
	bass = p.part("bass", 4, SLOW_STRINGS, volume=74, pan=64, reverb=120)
	r = p.random

	bars = 44
	# (Octatonic: C D Eb F F# G# A B, chords from it.)
	octatonic = [["C3", "Eb3", "F#3", "A3"], ["D3", "F3", "G#3", "B3"], ["Eb3", "F#3", "A3", "C4"], ["F3", "G#3", "B3", "D4"]]
	for bar in range(bars):
		start = bar * 4.0
		fade = min(1.0, (bar + 1) / 4.0, (bars - bar) / 4.0)
		# The pulse: every three eighths (a period that doesn't sit on the beat), always the same note.
		for e in range(8):
			if (bar * 8 + e) % 3 == 0:
				tick.add(start + e * 0.5, 0.3, n("E6"), int((64 + r.randint(-3, 3)) * fade) + 4)
		if bar % 2 == 0:
			c = octatonic[(bar // 2) % 4]
			chord(pads, start, 8.0, c, int(50 * fade) + 6, octave=1)
			low.add(start, 8.0, n(c[0]) - 12, int(48 * fade) + 6)
		if bar % 4 == 0:
			bass.add(start, 16.0, n("C2"), int(54 * fade) + 6)
		if 6 <= bar < bars - 6 and bar % 3 == 1:
			c = octatonic[(bar // 2) % 4]
			for i, t in enumerate(c):
				under.add(start + 0.5 + i * 0.75, 2.0, n(t) + 24, 40 + r.randint(0, 10))
	# (Its timing wobbling: the tick's pitch drifting a few cents, back and forth.)
	for k in range(bars):
		tick.glide(k * 4.0, 4.0, 0.08 * ((k % 2) * 2 - 1), -0.08 * ((k % 2) * 2 - 1), steps_per_beat=4)
	return p


# ---------------------------------------------------------------------------------------------------------------------
# Throat: in a wormhole. A palindrome: a motif, then the same backwards, in two keys a tritone apart blending; swells
# that grow and cut off as if played in reverse.

def throat():
	p = Piece("throat", 58, seed=71, jitter=0.02)
	piano = p.part("piano", 0, PIANO, volume=90, pan=50, reverb=127)
	mirror = p.part("mirror", 1, CELESTA, volume=74, pan=82, reverb=127)
	swells = p.part("swells", 2, PAD_BOWED, volume=86, pan=64, reverb=127)
	air = p.part("air", 3, FX_ATMOSPHERE, volume=60, pan=30, reverb=127)
	low = p.part("low", 4, SLOW_STRINGS, volume=76, pan=64, reverb=120)
	r = p.random

	motif = [(0, 1, "D4"), (1, 1, "F4"), (2, 1, "A4"), (3, 2, "C#5"), (5, 1, "E5"), (6, 2, "G#4")]
	length = 8.0
	back = [(length - b - l, l, nn) for b, l, nn in motif]
	sections = 10
	for k in range(sections):
		start = k * length
		forward = k % 2 == 0
		# (Each forward motif in D, its mirror a tritone off, in Ab.)
		line(piano, start, motif if forward else back, 54, r, transpose=0 if forward else 6)
		line(mirror, start, back if forward else motif, 40, r, transpose=12 + (6 if forward else 0))
		# A reversed swell: from nothing to loud, then cut.
		c = ["D3", "A3", "E4"] if forward else ["Ab3", "Eb4", "Bb4"]
		chord(swells, start, length - 0.1, c, 80)
		swells.swell(start, length - 0.3, 0, 120)
		swells.swell(start + length - 0.2, 0.1, 120, 0)
		low.add(start, length, n("D2") + (0 if forward else 6), 50)
	for k in range(6):
		air.add(r.uniform(4, sections * length - 10), 8.0, n(r.choice(["D5", "G#5", "A5", "Eb6"])), 36)
	piano.add(sections * length, 8.0, n("D3"), 40)
	piano.add(sections * length, 8.0, n("G#3"), 34)
	return p


PIECES = {
	"low_orbit": low_orbit, "hollow_moon": hollow_moon, "between_stars": between_stars,
	"apoapsis": apoapsis, "terminator": terminator, "ascending_node": ascending_node, "heliopause": heliopause,
	"superluminal": superluminal, "bow_wave": bow_wave, "farther_than_light": farther_than_light,
	"event_horizon": event_horizon, "pulsar": pulsar, "throat": throat,
}

def fetch_soundfont():
	"""GeneralUser GS, from its own repository, if it's the soundfont wanted and isn't here yet."""
	if SOUNDFONT != GENERALUSER or os.path.exists(GENERALUSER):
		return
	import urllib.request
	print(f"fetching GeneralUser GS from {GENERALUSER_URL}")
	partial = GENERALUSER + ".part"
	urllib.request.urlretrieve(GENERALUSER_URL, partial)
	os.replace(partial, GENERALUSER)


if __name__ == "__main__":
	fetch_soundfont()
	for name in sys.argv[1:] or PIECES:
		render(PIECES[name]())
