// A planet's clouds seen from space (CloudShell): each layer a shell round its globe, its bottom as high over it as the layer
// is over its ground's sea and its top as high as its clouds stand, the same cells in the same weather as its ground has them
// over it (clouds.fsh). For the program that's in to say: CloudStyle, the style they're drawn in (0 the game's, 1 stylized, 2 realistic). A pixel's way is followed through the low layer's shell, from cell to cell, to the first cloud it meets, wherever
// storms stand high in it (the others are thinner than a cell's wide), its place
// found on the ground's map (GuyouMap.toGround, the same sums): cells of the squares round the camera near, of a picture of
// all the map's farther; from so far that no one cloud's to be seen, how much there is.

// The squares of cells round the camera's place, one over another: each layer's pattern in its colour (Clouds).
uniform sampler2D Sampler0;
// The weather over all the map: cloud, rain, thunder.
uniform sampler2D Sampler1;
// Each layer's pattern over all the map, a texel to [WHOLE] cells.
uniform sampler2D Sampler2;
// The winds that carry them over all the map (blocks a second, east and south), each of the two rounds there are.
uniform sampler2D Sampler3;
uniform mat4 ModelViewMat;
// What puts the globe's voxels on the screen, by whose depth these are hidden.
uniform mat4 CloudDepth;
// The ground's east, up and south at the camera's place, along the globe's own axes (GuyouMap's).
uniform mat4 CloudGlobe;
// For each layer, the camera's place in each square, from its middle, in its cells: two squares to a column.
uniform mat4 CloudFrom0;
uniform mat4 CloudFrom1;
uniform mat4 CloudFrom2;
// A cell's size (east, south), the planet's radius, and the camera's height over its sea.
uniform vec4 CloudCell;
// Half the map's width, the camera's place on it (blocks from its middle), and how much of the globe's own places are seen
// (as its voxels: globe.glsl).
uniform vec4 CloudMap;
// The layers' bases over the sea, and how wide a pixel is (radians); and their shares of the cloud there is.
uniform vec4 CloudBase;
uniform vec4 CloudShare;
// How much of the wind each layer goes with; how long each round's been carried (seconds, from half way through it) and how
// much of it's to be seen; and how far each layer's pattern in it is taken from its own start (cells), east and south.
uniform vec4 CloudBlown;
uniform vec4 CloudRound0;
uniform vec4 CloudRound1;
uniform vec4 CloudEast0;
uniform vec4 CloudEast1;
uniform vec4 CloudSouth0;
uniform vec4 CloudSouth1;
// The first of the squares there is, and 1 if there's the picture of all the map's.
uniform vec4 CloudThere;
// The star's way, along the ground's east, up and south at the camera's place; and the highest the low clouds stand.
uniform vec4 CloudSun;
// How deep the air is to red, green and blue.
uniform vec4 CloudAir;

in vec3 way;

out vec4 fragColor;

const int WIDE = 512;
const int LEVELS = 8;
// (As clouds.fsh's.)
const float USED = 200.0;
const float WHOLE = 128.0;
// (How far, in blocks, from the edges where the map meets itself turned round each side's clouds go into the other's.)
const float MEET = 24000.0;
// (How many cells a way's followed through the shell, and one toward the star.)
const int STEPS = 40;
const int SHADED = 4;
const float STEP = 4.0;

const float SQUASHED = 0.36;
const float EVEN = 0.85;
const float EASES = 0.7391304;
const float EASE = 2.2041667;
const float EIGHTH = 0.70710678;
const float SIDE = 1.8540747;

vec2 times(vec2 a, vec2 b) { return vec2(a.x * b.x - a.y * b.y, a.x * b.y + a.y * b.x); }

vec2 root(vec2 a) {
	float size = length(a);
	float r = sqrt(max(0.0, 0.5 * (size + a.x)));
	if (r > 0.0) return vec2(r, a.y / (2.0 * r));
	return vec2(0.0, sqrt(size));
}

// The lemniscate sine's inverse in the unit disc: z R_F(1 - z^2, 1 + z^2, 1), by Carlson's doubling, thrice, and his series.
vec2 arcsl(vec2 z) {
	vec2 s = times(z, z);
	vec2 a = vec2(1.0 - s.x, -s.y);
	vec2 b = vec2(1.0 + s.x, s.y);
	vec2 c = vec2(1.0, 0.0);
	for (int n = 0; n < 3; n++) {
		vec2 ra = root(a);
		vec2 rb = root(b);
		vec2 rc = root(c);
		vec2 l = times(ra, rb) + times(rb, rc) + times(rc, ra);
		a = 0.25 * (a + l);
		b = 0.25 * (b + l);
		c = 0.25 * (c + l);
	}
	vec2 mean = (a + b + c) / 3.0;
	vec2 under = vec2(mean.x, -mean.y) / dot(mean, mean);
	vec2 x = times(mean - a, under);
	vec2 y = times(mean - b, under);
	vec2 e = -x - y;
	vec2 xy = times(x, y);
	vec2 two = xy - times(e, e);
	vec2 three = times(xy, e);
	vec2 sum = vec2(1.0, 0.0) - 0.1 * two + three / 14.0 + times(two, two) / 24.0 - times(two, three) * 3.0 / 44.0;
	vec2 r = root(mean);
	return times(times(z, sum), vec2(r.x, -r.y) / dot(r, r));
}

// Where on the map (in half its widths, east and south of its middle) the place [g] out on the globe is.
vec2 onMap(vec3 g) {
	float front = 1.0;
	if (g.x < 0.0) front = -1.0;
	vec2 disc = vec2(front * g.y, g.z) / (1.0 + abs(g.x));
	vec2 w = arcsl(vec2(disc.x - disc.y, disc.x + disc.y) * EIGHTH);
	vec2 square = vec2(w.x + w.y, w.y - w.x) * EIGHTH / SIDE;
	vec2 corner = vec2(0.5);
	if (square.x < 0.0) corner.x = -0.5;
	if (square.y < 0.0) corner.y = -0.5;
	vec2 off = square - corner;
	float far = length(off) / SQUASHED;
	if (far < 1.0 && far > 0.0) {
		float f = far * far;
		float t = f / EVEN;
		if (f > EVEN * EASES) t = EASES + (sqrt(EVEN * EVEN + 4.0 * EASE * (f - EVEN * EASES)) - EVEN) / (2.0 * EASE);
		square = corner + off * t / far;
	}
	if (front < 0.0) {
		if (square.x > 0.0) square.x -= 1.0;
		else square.x += 1.0;
	}
	return vec2(square.x, -square.y);
}

// [at] (in half widths) as it is inside the map's edges; and -1 if what's there is turned half round, 1 if not.
vec3 home(vec2 at) {
	float u = at.x;
	float v = at.y - 2.0 * floor((at.y + 0.5) / 2.0);
	float turned = 1.0;
	if (v >= 0.5) { v = 1.0 - v; u = 1.0 - u; turned = -1.0; }
	return vec3(u - 2.0 * floor((u + 1.0) / 2.0), v, turned);
}

// Where the place [up] out (east, up and south of the camera's) is on the map from the camera's, in half its widths: where
// the ground's own scale has it, as from its surface; where it really is on the globe; or between the two.
vec2 from(vec3 up) {
	vec2 camera = CloudMap.yz / CloudMap.x;
	vec2 near = CloudCell.z * vec2(atan(up.x, up.y), asin(clamp(up.z, -1.0, 1.0))) / CloudMap.x;
	vec2 there = onMap(mat3(CloudGlobe) * up);
	vec2 rel = there - camera;
	rel.x -= 2.0 * floor(0.5 * rel.x + 0.5);
	// (Or over the edge, turned round: whichever's nearer.)
	float over = 1.0;
	if (camera.y < 0.0) over = -1.0;
	vec2 other = vec2(1.0 - there.x, over - there.y) - camera;
	other.x -= 2.0 * floor(0.5 * other.x + 0.5);
	if (dot(other, other) < dot(rel, rel)) rel = other;
	return mix(near, rel, CloudMap.w);
}

vec2 fromOf(int layer, int level) {
	vec4 c = CloudFrom0[level >> 1];
	if (layer == 1) c = CloudFrom1[level >> 1];
	if (layer == 2) c = CloudFrom2[level >> 1];
	if ((level & 1) == 0) return c.xy;
	return c.zw;
}

// (An even spread's as a bell's, near enough, and back.)
float bell(float n) { float c = clamp(n, 0.002, 0.998); return log(c / (1.0 - c)); }

// [layer]'s pattern at [at] (cells), from the picture of all the map's.
float wholeAt(int layer, vec2 at, vec2 cells) {
	at -= cells * floor(at / cells);
	return bell(texelFetch(Sampler2, min(ivec2(at / WHOLE), textureSize(Sampler2, 0) - 1), 0)[layer]);
}

// [layer]'s pattern (3: the low one's broad shapes alone) at [place] (blocks from the map's middle), in cells as big as square [level]'s; below 0 if it isn't there.
float patternAt(int layer, vec2 place, int level) {
	vec2 size = vec2(2.0, 1.0) * CloudMap.x;
	vec2 rel = place - CloudMap.yz;
	rel -= size * floor(rel / size + 0.5);
	for (int l = level; l < LEVELS; l++) {
		ivec2 p = ivec2(floor(fromOf(layer, l) + rel / (CloudCell.xy * float(1 << l)))) + WIDE / 2;
		if (p.x >= 0 && p.y >= 0 && p.x < WIDE && p.y < WIDE) return texelFetch(Sampler0, ivec2(p.x, p.y + l * WIDE), 0)[layer];
	}
	if (CloudThere.y < 0.5) return -1.0;
	int blown = layer % 3;
	vec2 cells = floor(size / CloudCell.xy + 0.5);
	vec2 at = (place + 0.5 * size) / CloudCell.xy;
	// (Each round's carried as far as its own wind has it: CloudDrift, whose corners begin at the map's own edge.)
	vec2 corners = vec2(textureSize(Sampler3, 0));
	vec2 share = place / size + 0.5;
	share.y -= floor(share.y);
	vec4 wind = textureLod(Sampler3, vec2(share.x + 0.5 / corners.x, (share.y * (corners.y - 1.0) + 0.5) / corners.y), 0.0) * CloudBlown[blown];
	float a = wholeAt(layer, at - wind.xy * CloudRound0.x / CloudCell.xy + vec2(CloudEast0[blown], CloudSouth0[blown]), cells);
	float b = wholeAt(layer, at - wind.zw * CloudRound1.x / CloudCell.xy + vec2(CloudEast1[blown], CloudSouth1[blown]), cells);
	return 1.0 / (1.0 + exp(-(a * CloudRound0.y + b * CloudRound1.y) / length(vec2(CloudRound0.y, CloudRound1.y))));
}

// [patternAt], with what's over the edge where the map meets itself gone into it by that: the same either side.
float meeting(int layer, vec2 place, int level) {
	float n = patternAt(layer, place, level);
	float edge = 0.5 * CloudMap.x - abs(place.y);
	if (edge >= MEET || n < 0.0) return n;
	float side = 1.0;
	if (place.y < 0.0) side = -1.0;
	float m = patternAt(layer, vec2(CloudMap.x - place.x, side * CloudMap.x - place.y), level);
	if (m < 0.0) return n;
	float much = 0.5 * (1.0 - smoothstep(0.0, MEET, max(edge, 0.0)));
	return 1.0 / (1.0 + exp(-((1.0 - much) * bell(n) + much * bell(m)) / sqrt(much * much + (1.0 - much) * (1.0 - much))));
}

vec3 weather(vec2 place, float wide) {
	float texel = 2.0 * CloudMap.x / float(textureSize(Sampler1, 0).x);
	return textureLod(Sampler1, place / (vec2(2.0, 1.0) * CloudMap.x) + 0.5, max(log2(wide / texel), 0.0)).rgb;
}

// How thick a low cloud is [past] where it begins, its broad shapes' pattern [broad], in weather [state] (clouds.glsl's).
float standing(float past, float broad, vec3 state) {
	if (past <= 0.0) return 0.0;
	float heap = 4.0 + 28.0 * min(past / 0.5, 1.0) * (1.0 + 2.0 * state.g);
	float mass = state.b * state.g * smoothstep(0.0, 1.0, (broad - 0.5) / 0.12);
	float tower = mass * (1300.0 + 80.0 * past);
	return (floor((heap + tower) / STEP) + 1.0) * STEP;
}

// How high over the sea it is [t] along the way.
float heightAt(float t, float down) {
	float R = CloudCell.z;
	float H = CloudCell.w;
	float q = 2.0 * (R + H) * down * t + t * t;
	return H + q / (sqrt(max((R + H) * (R + H) + q, 0.0)) + R + H);
}

vec3 upAt(vec3 d, float t) { return normalize(vec3(d.x * t, CloudCell.z + CloudCell.w + d.y * t, d.z * t)); }

// Where the way first meets the height [h] over the sea (below 0: it doesn't).
float meets(float down, float h) {
	float b = (CloudCell.z + CloudCell.w) * down;
	float c = (CloudCell.w - h) * (2.0 * CloudCell.z + CloudCell.w + h);
	float q = b * b - c;
	if (q < 0.0 || b >= 0.0) return -1.0;
	return c / (sqrt(q) - b);
}

// What's met of a layer: how much of it hides what's behind, how bright it is, and how far off.
struct Met { float alpha; float shade; float t; };

float inner(float past) { return 0.3 + 0.7 * clamp(past / 0.45, 0.0, 1.0); }

// The low clouds where storms stand in them: followed from their tops, at [t] ([start]: where that is from the camera), to
// their bottom, cell by cell.
Met storms(vec3 d, float t, vec2 place, vec2 start, float turned, int level, float wide, float high) {
	Met none = Met(0.0, 1.0, t);
	float base = CloudBase.x;
	float last = meets(d.y, base);
	// (Past the globe's edge, out at its top again.)
	if (last < 0.0) last = t + 2.0 * max(-(CloudCell.z + CloudCell.w) * d.y - t, 0.0);
	vec2 size = CloudCell.xy * float(1 << level);
	vec2 speed = (from(upAt(d, last)) - start) * turned * CloudMap.x / size;
	if (length(speed) > 200.0) speed = vec2(0.0);
	if (abs(speed.x) < 1.0e-6) speed.x = 1.0e-6;
	if (abs(speed.y) < 1.0e-6) speed.y = 1.0e-6;
	vec2 forth = sign(speed);
	vec2 rel = place - CloudMap.yz;
	rel -= vec2(2.0, 1.0) * CloudMap.x * floor(rel / (vec2(2.0, 1.0) * CloudMap.x) + 0.5);
	vec2 grid = fromOf(0, level) + rel / size;
	vec2 cell = floor(grid);
	vec2 edges = (cell + step(0.0, forth) - grid) / speed;
	vec2 every = abs(1.0 / speed);
	float s = 0.0;
	float h = heightAt(t, d.y);
	bool top = true;
	for (int n = 0; n < STEPS && s < 1.0; n++) {
		float next = min(min(edges.x, edges.y), 1.0);
		float then = heightAt(mix(t, last, next), d.y);
		vec2 middle = place + (cell + 0.5 - grid) * size;
		vec3 here = weather(middle, wide);
		float past = meeting(0, middle, level) - 1.0 + here.r * CloudShare.x;
		float tall = standing(past, meeting(3, middle, level), here);
		if (tall > 0.0 && min(h, then) <= base + tall) {
			float f = s;
			if (h > base + tall) { top = true; f = mix(s, next, clamp((h - base - tall) / max(h - then, 1.0e-3), 0.0, 1.0)); }
			float shade = 1.0;
			if (!top) shade = 0.82;
			// (What stands between it and its star.)
			vec3 lit = CloudSun.xyz - upAt(d, t) * high;
			float along = length(lit);
			if (high > 0.0 && along > 0.05) {
				vec2 toward = (from(normalize(upAt(d, t) + lit / along * 0.002)) - start) * turned * CloudMap.x / (0.002 * CloudCell.z);
				float at = base + tall;
				if (!top) at = min(h, at);
				float dark = 0.0;
				for (int k = 1; k <= SHADED; k++) {
					float off = float(k) * size.x;
					float other = standing(meeting(0, middle + toward * off, level) - 1.0 + here.r * CloudShare.x, meeting(3, middle + toward * off, level), here);
					dark = max(dark, clamp((base + other - at - off * high / along) / (0.4 * size.x), 0.0, 1.0));
				}
				shade *= 1.0 - 0.45 * dark;
			}
			return Met(mix(inner(past), 1.1, here.g) * 0.85, shade * mix(0.9, 1.0, clamp(past / 0.5, 0.0, 1.0)), mix(t, last, f));
		}
		top = false;
		if (edges.x < edges.y) { cell.x += forth.x; edges.x += every.x; }
		else { cell.y += forth.y; edges.y += every.y; }
		s = next;
		h = then;
	}
	return none;
}

// The same clouds with bodies to them, as clouds.glsl has them near: stylized, their cells still, but round at every edge and corner;
// or realistic, no cells but one smooth body.

// What there is of [layer]'s cloud at [place], in cells as big as square [level]'s, in weather [state]: how high it stands, how far in
// from its edge it is (0: at it, 1: well in), and how much more than cloud its pattern is.
vec3 bodyAt(int layer, vec2 place, int level, vec3 state) {
	vec2 size = CloudCell.xy * float(1 << level);
	vec2 rel = place - CloudMap.yz;
	rel -= vec2(2.0, 1.0) * CloudMap.x * floor(rel / (vec2(2.0, 1.0) * CloudMap.x) + 0.5);
	vec2 at = fromOf(layer, level) + rel / size - 0.5;
	vec2 f = at - floor(at);
	// (The four cells' middles about it.)
	vec2 a = place - f * size;
	vec2 b = a + size;
	vec4 past = vec4(0.0);
	vec4 broad = vec4(0.0);
	ivec2 p = ivec2(floor(at)) + WIDE / 2;
	if (p.x >= 0 && p.y >= 0 && p.x < WIDE - 1 && p.y < WIDE - 1 && 0.5 * CloudMap.x - abs(place.y) > MEET + size.y) {
		// (All in the one square, as most are.)
		p.y += level * WIDE;
		vec4 nw = texelFetch(Sampler0, p, 0);
		vec4 ne = texelFetch(Sampler0, p + ivec2(1, 0), 0);
		vec4 sw = texelFetch(Sampler0, p + ivec2(0, 1), 0);
		vec4 se = texelFetch(Sampler0, p + ivec2(1, 1), 0);
		past = vec4(nw[layer], ne[layer], sw[layer], se[layer]);
		broad = vec4(nw.a, ne.a, sw.a, se.a);
	} else {
		past = vec4(meeting(layer, a, level), meeting(layer, vec2(b.x, a.y), level), meeting(layer, vec2(a.x, b.y), level), meeting(layer, b, level));
		if (layer == 0 && state.b * state.g > 0.0) broad = vec4(meeting(3, a, level), meeting(3, vec2(b.x, a.y), level), meeting(3, vec2(a.x, b.y), level), meeting(3, b, level));
	}
	past -= 1.0 - state.r * CloudShare[layer];
	if (CloudStyle.x > 1.5) {
		f = f * f * (3.0 - 2.0 * f);
		vec4 much = vec4((1.0 - f.x) * (1.0 - f.y), f.x * (1.0 - f.y), (1.0 - f.x) * f.y, f.x * f.y);
		float over = dot(past, much);
		if (over <= 0.0) return vec3(0.0);
		float edge = 1.0 - min(over / 0.3, 1.0);
		float mass = state.b * state.g * smoothstep(0.0, 1.0, (dot(broad, much) - 0.47) / 0.2);
		float tall = sqrt(max(1.0 - edge * edge, 0.0)) * (26.0 + 38.0 * min(over / 0.5, 1.0) * (1.0 + state.g)) + mass * (1300.0 + 80.0 * over);
		return vec3(tall, smoothstep(0.0, 0.07, over), over);
	}
	// (Of the four, those with cloud, each most of itself: only near where they meet is one turned into the next.)
	f = smoothstep(vec2(0.14), vec2(0.86), f);
	vec4 much = vec4((1.0 - f.x) * (1.0 - f.y), f.x * (1.0 - f.y), (1.0 - f.x) * f.y, f.x * f.y) * step(1.0e-5, past);
	float all = much.x + much.y + much.z + much.w;
	if (all <= 0.5) return vec3(0.0);
	vec4 tops = vec4(standing(past.x, broad.x, state), standing(past.y, broad.y, state), standing(past.z, broad.z, state), standing(past.w, broad.w, state));
	return vec3(dot(tops, much) / all + 10.0, smoothstep(0.0, 0.5, (all - 0.5) * 2.0), dot(past, much) / all);
}

// [storms], of those with bodies: followed down to where the way first goes under their tops.
Met softStorms(vec3 d, float t, vec2 place, vec2 start, float turned, int level, float wide, float high) {
	float base = CloudBase.x;
	float last = meets(d.y, base);
	if (last < 0.0) last = t + 2.0 * max(-(CloudCell.z + CloudCell.w) * d.y - t, 0.0);
	Met none = Met(0.0, 1.0, last);
	vec2 size = CloudCell.xy * float(1 << level);
	vec2 gone = (from(upAt(d, last)) - start) * turned * CloudMap.x;
	float cells = length(gone / size);
	if (cells > 200.0) { gone = vec2(0.0); cells = 0.0; }
	float steps = clamp(ceil(cells * 2.0), 6.0, float(STEPS));
	// (The weather's far wider than a storm's walls are: as it is where the way comes in, to where it goes out.)
	vec3 begins = weather(place, wide);
	vec3 ends = weather(place + gone, wide);
	float over = 0.0;
	float under = -1.0;
	for (int n = 0; n <= STEPS && float(n) <= steps; n++) {
		float s = float(n) / steps;
		vec2 there = place + gone * s;
		float tall = bodyAt(0, there, level, mix(begins, ends, s)).x;
		if (tall > 0.0 && heightAt(mix(t, last, s), d.y) <= base + tall) { under = s; break; }
		over = s;
	}
	if (under < 0.0) return none;
	// (Nearer to where that is.)
	for (int n = 0; n < 3; n++) {
		float s = 0.5 * (over + under);
		vec2 there = place + gone * s;
		float tall = bodyAt(0, there, level, mix(begins, ends, s)).x;
		if (tall > 0.0 && heightAt(mix(t, last, s), d.y) <= base + tall) under = s;
		else over = s;
	}
	float off = mix(t, last, under);
	vec2 there = place + gone * under;
	vec3 here = mix(begins, ends, under);
	vec3 body = bodyAt(0, there, level, here);
	float at = min(heightAt(off, d.y), base + body.x);
	float shade = mix(0.9, 1.0, clamp(body.z / 0.5, 0.0, 1.0));
	// (Less lit the more it's faced away from its star, and behind what stands between.)
	vec3 lit = CloudSun.xyz - upAt(d, t) * high;
	float along = length(lit);
	if (high > 0.0 && along > 0.05) {
		vec2 toward = (from(normalize(upAt(d, t) + lit / along * 0.002)) - start) * turned * CloudMap.x / (0.002 * CloudCell.z);
		float dark = 0.0;
		for (int k = 1; k <= 2; k++) {
			float far = float(k) * size.x;
			float other = base + bodyAt(0, there + toward * far, level, here).x;
			dark = max(dark, clamp((other - at - far * high / along) / (2.5 * size.x), 0.0, 1.0));
		}
		shade *= 1.0 - 0.4 * dark;
	}
	return Met(mix(inner(body.z), 1.1, here.g) * 0.85 * body.y, shade, off);
}

// One of the layers with bodies where no storm stands in it: met as it lies, at [place], [far] off.
Met softly(int layer, vec2 place, int level, vec3 state, float far, float opaque) {
	vec3 body = bodyAt(layer, place, level, state);
	if (body.z <= 0.0) return Met(0.0, 1.0, far);
	float shade = mix(0.9, 1.0, clamp(body.z / 0.5, 0.0, 1.0));
	// (Round: a little darker toward its edge.)
	shade *= mix(0.88, 1.0, body.y);
	return Met(mix(inner(body.z), 1.1, state.g * float(layer == 0)) * opaque * body.y, shade, far);
}

void main() {
	vec3 d = normalize(way);
	float R = CloudCell.z;
	// (The pixel's place is found once, over the low clouds; past the globe's edge there, over the highest.)
	float t = meets(d.y, CloudBase.x);
	float lowest = CloudBase.x;
	if (t < 0.0) { t = meets(d.y, CloudBase.z); lowest = CloudBase.z; }
	if (t < 0.0) discard;
	vec3 up = upAt(d, t);
	float slant = max(-dot(d, up), 0.0);
	float wide = t * CloudBase.w / max(slant, 0.15);
	vec2 start = from(up);
	vec3 at = home(CloudMap.yz / CloudMap.x + start);
	vec2 place = at.xy * CloudMap.x;
	vec3 state = weather(place, wide);
	if (state.r <= 0.0) discard;
	float high = dot(up, CloudSun.xyz);
	// (Its cells, till they're too small to be told apart: then how much of the sky they cover.)
	float blur = smoothstep(0.35, 2.0, wide / (WHOLE * CloudCell.x));
	int level = clamp(int(ceil(log2(max(t / CloudCell.x / USED, 1.0)))), min(int(CloudThere.x), LEVELS - 1), LEVELS - 1);
	if (blur < 1.0 && patternAt(0, place, level) < 0.0) blur = 1.0;

	float see = 1.0;
	float bright = 0.0;
	float nearest = -1.0;
	vec2 flat0 = R * vec2(atan(up.x, up.y), asin(clamp(up.z, -1.0, 1.0)));
	Met low = Met(0.0, 1.0, t);
	Met middle = low;
	Met highest = low;
	for (int layer = 2; layer >= 0; layer--) {
		float base = CloudBase[layer];
		if (base < lowest - 0.5) break;
		float opaque = 0.85;
		if (layer == 2) opaque = 0.45;
		float cover = state.r * CloudShare[layer];
		// (Seen aslant, more of them's in the way.)
		Met met = Met((1.0 - pow(1.0 - min(cover, 0.98), 1.0 / max(slant, 0.4))) * (0.3 + 0.7 * cover) * opaque, mix(0.9, 1.0, cover), t);
		if (blur < 1.0) {
			float far = t;
			vec2 there = place;
			if (layer > 0) {
				// (Higher, met nearer: that much to the side of the low ones there.)
				far = meets(d.y, base);
				vec3 over = upAt(d, far);
				there += (R * vec2(atan(over.x, over.y), asin(clamp(over.z, -1.0, 1.0))) - flat0) * at.z;
			}
			Met near = Met(0.0, 1.0, far);
			float tower = 0.0;
			// (Wherever a storm's near enough to stand in the way.)
			if (layer == 0) {
				vec3 round = weather(place, max(wide, 3000.0 / max(slant, 0.2)));
				tower = max(round.b * round.g, state.b * state.g);
			}
			if (tower > 0.01) {
				float up0 = meets(d.y, base + CloudSun.w);
				vec2 from0 = from(upAt(d, up0));
				vec3 at0 = home(CloudMap.yz / CloudMap.x + from0);
				if (CloudStyle.x > 0.5) near = softStorms(d, up0, at0.xy * CloudMap.x, from0, at0.z, level, wide, high);
				else near = storms(d, up0, at0.xy * CloudMap.x, from0, at0.z, level, wide, high);
				if (near.alpha <= 0.0) near.t = far;
			} else if (CloudStyle.x > 0.5) near = softly(layer, there, level, state, far, opaque);
			else {
				float past = meeting(layer, there, level) - 1.0 + cover;
				if (past > 0.0) near = Met(mix(inner(past), 1.1, state.g * float(layer == 0)) * opaque, mix(0.9, 1.0, clamp(past / 0.5, 0.0, 1.0)), far);
			}
			met = Met(mix(near.alpha, met.alpha, blur), mix(near.shade, met.shade, blur), near.t);
		}
		if (layer == 2) highest = met;
		else if (layer == 1) middle = met;
		else low = met;
	}
	// (The nearest first: a storm's top stands over the higher layers.)
	if (low.alpha > 0.004 && low.t < middle.t) {
		Met other = middle;
		middle = low;
		low = other;
		if (middle.t < highest.t) { other = highest; highest = middle; middle = other; }
	}
	for (int n = 0; n < 3; n++) {
		Met met = highest;
		if (n == 1) met = middle;
		if (n == 2) met = low;
		float alpha = clamp(met.alpha, 0.0, 1.0);
		if (alpha <= 0.004) continue;
		if (nearest < 0.0) nearest = met.t;
		bright += see * alpha * met.shade;
		see *= 1.0 - alpha;
	}
	if (nearest < 0.0) discard;

	// (Lit by its star, which reaches clouds a little past the ground's own dusk, reddened by the air it's come through.)
	float day = smoothstep(-0.06, 0.45, high);
	vec3 through = exp(-CloudAir.rgb * 0.8 / (max(high, 0.0) + 0.06));
	through /= max(max(through.r, through.g), max(through.b, 1.0e-6));
	vec3 light = mix(vec3(1.0), through, 0.4) * (0.03 + 0.97 * day);
	fragColor = vec4(light * bright / (1.0 - see), 1.0 - see);
	// (As far as the first of them: a peak through the low ones stands before them.)
	vec4 clip = CloudDepth * ModelViewMat * vec4(d * nearest, 1.0);
	gl_FragDepth = clamp(clip.z / clip.w * 0.5 + 0.5, 0.0, 0.9999999);
}
