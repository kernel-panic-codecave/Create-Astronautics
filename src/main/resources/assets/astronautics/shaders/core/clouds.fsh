#version 150

// A layer of a planet's clouds (Clouds), in the game's style: flat blocks, each a cell of the layer's pattern standing
// as high as the weather over it has it (CloudField.thick, the same sum). A pixel's way is followed from cell to cell
// through the layer, laid on the planet's sphere, to the first cloud it meets.

// The squares of cells round the camera, one over another: each layer's pattern in its colour.
uniform sampler2D Sampler0;
// The weather over each square: cloud, rain, thunder.
uniform sampler2D Sampler1;
// The sky's table (sky.fsh).
uniform sampler2D Sampler2;
// The most of each layer's pattern there is in a block of cells of each square; and the worst weather round about.
uniform sampler2D Sampler3;
uniform sampler2D Sampler4;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
// The camera's place in each square, from its middle, in its cells: two squares to a column.
uniform mat4 CloudFrom;
// The clouds' own light.
uniform vec4 CloudLight;
// A cell's size (east, south), the planet's radius, and the camera's height over its sea.
uniform vec4 CloudCell;
// The camera from the weather's middle (east, south); and from how far off to how far off they're drawn.
uniform vec4 CloudSky;
// Which layer, its base over the sea, the highest it stands over that, and its share of the cloud there is.
uniform vec4 CloudLayer;
uniform vec4 SkySun;
uniform vec4 SkyTint;
uniform vec4 SkyRain;

in vec3 way;

out vec4 fragColor;

const int WIDE = 512;
const int LEVELS = 8;
const float SKY = 32.0;
// (How far from the camera a square's cells are used, in its own: within what's always there of it.)
const float USED = 200.0;
// (How many cells across a block of them is, and how many of both a way's followed through.)
const float BLOCK = 16.0;
const int BLOCKS = 160;
const int STEPS = 200;
const float STEP = 4.0;

float R = 1.0;
float H = 0.0;
vec3 d = vec3(0.0);

vec2 fromOf(int level) {
	vec4 c = CloudFrom[level >> 1];
	return (level & 1) == 0 ? c.xy : c.zw;
}

// How high over the sea it is [t] along the way. (As differences: the planet's radius is far too long to take from.)
float heightAt(float t) {
	float q = 2.0 * (R + H) * d.y * t + t * t;
	return H + q / (sqrt(max((R + H) * (R + H) + q, 0.0)) + R + H);
}

// Where it is on the map there, from under the camera (blocks east, south): as voxels.vsh lays it on the sphere.
vec2 placeAt(float t, float h) {
	return R * vec2(atan(d.x * t, R + H + d.y * t), asin(clamp(d.z * t / (R + h), -1.0, 1.0)));
}

// How thick the layer's cloud is where its pattern's [n], in weather [state] (cloud, rain, thunder).
float standing(float n, vec3 state) {
	float over = n - (1.0 - clamp(state.r * CloudLayer.w, 0.0, 1.0));
	if (over <= 0.0) return 0.0;
	if (CloudLayer.x < 0.5) {
		float heap = 4.0 + 28.0 * min(over / 0.5, 1.0) * (1.0 + 2.0 * state.g);
		float tower = state.b * state.g * 1300.0 * smoothstep(0.0, 1.0, (over - 0.25) / 0.6);
		return (floor((heap + tower) / STEP) + 1.0) * STEP;
	}
	return CloudLayer.x < 1.5 ? STEP * (1.0 + floor(3.0 * min(over / 0.6, 1.0))) : STEP * 0.5;
}

// The weather's place in its texture [at] from under the camera, in square [level].
vec2 weatherAt(int level, vec2 at) {
	vec2 uv = (at + CloudSky.xy) / (CloudCell.xy * float(WIDE << level)) + 0.5;
	uv = clamp(uv, vec2(0.5 / SKY), vec2(1.0 - 0.5 / SKY));
	return vec2(uv.x, (uv.y + float(level)) / float(LEVELS));
}

// How thick the cloud is in [cell] (from the square's middle) of square [level]; its middle [at] from under the camera. Its
// pattern under [least]: none, whatever the weather is.
float thick(ivec2 cell, int level, vec2 at, float least) {
	ivec2 p = cell + WIDE / 2;
	if (p.x < 0 || p.y < 0 || p.x >= WIDE || p.y >= WIDE) return 0.0;
	float n = texelFetch(Sampler0, ivec2(p.x, p.y + level * WIDE), 0)[int(CloudLayer.x)];
	return n <= least ? 0.0 : standing(n, texture(Sampler1, weatherAt(level, at)).rgb);
}

// The least a cell's pattern can be for cloud in [block] of square [level] (x), and the thickest there can be in it (w).
vec4 mostIn(ivec2 block, int level, vec2 at) {
	int wide = WIDE / int(BLOCK);
	ivec2 p = block + wide / 2;
	if (p.x < 0 || p.y < 0 || p.x >= wide || p.y >= wide) return vec4(0.0);
	float n = texelFetch(Sampler3, ivec2(p.x, p.y + level * wide), 0)[int(CloudLayer.x)];
	vec3 worst = texture(Sampler4, weatherAt(level, at)).rgb;
	return vec4(1.0 - clamp(worst.r * CloudLayer.w, 0.0, 1.0), 0.0, 0.0, standing(n, worst));
}

// Where the way's at height [h] over the sea: both places, the nearer first; none: x > y.
vec2 meets(float h) {
	float b = (R + H) * d.y;
	float c = (H - h) * (2.0 * R + H + h);
	float q = b * b - c;
	if (q < 0.0) return vec2(1.0, -1.0);
	q = sqrt(q);
	// (The nearer to nothing of the two by the other, so it's not lost in the rounding.)
	if (b > 0.0) { float far = -b - q; return vec2(far, c / far); }
	float far = -b + q;
	return vec2(c / far, far);
}

// How much a cloud the camera's in hides, [through] of it to look through.
float fogged(float through) { return 0.92 * (1.0 - exp(-through / 12.0)); }

vec3 haze() {
	float turn = acos(clamp(dot(d.xz / max(length(d.xz), 1.0e-5), SkySun.xy), -1.0, 1.0)) / 3.14159265;
	vec4 air = texture(Sampler2, (vec2(turn, 0.04) * vec2(47.0, 63.0) + 0.5) / vec2(48.0, 64.0));
	vec3 colour = pow(1.0 - exp(-air.rgb * SkySun.w * SkyTint.rgb), vec3(1.0 / 2.2)) + vec3(0.010, 0.014, 0.030) * (1.0 - air.a);
	return mix(colour, SkyRain.rgb, SkyRain.a);
}

// The depth of what's [t] along the way.
void deep(float t) {
	vec4 clip = ProjMat * ModelViewMat * vec4(d * t, 1.0);
	gl_FragDepth = clamp(clip.z / clip.w * 0.5 + 0.5, 0.0, 0.9999999);
}

// A cloud's [face] met, [t] along the way, it [up] thick; through [inside] of the camera's own cloud, if it's in one.
void found(float t, int face, float up, float inside) {
	// (Shaded as the game's: bright on top, dark under, its sides between.)
	float shade = face == 1 ? 1.0 : face == 0 ? 0.7 : face == 2 ? 0.9 : 0.8;
	// (Darker under the thicker.)
	if (face == 0) shade *= 1.0 - 0.45 * min(up / 400.0, 1.0);
	float reach = sqrt(2.0 * R * (max(H, 0.0) + 200.0)) + sqrt(3000.0 * R);
	float far = smoothstep(0.15 * reach, 0.9 * reach, t) * step(H, CloudLayer.y + 4000.0);
	vec3 colour = mix(CloudLight.rgb * shade, SkySun.w > 0.0 || SkyRain.a > 0.0 ? haze() : CloudLight.rgb, far);
	float fog = CloudSky.z > 0.0 ? 0.0 : fogged(inside);
	float alpha = CloudLayer.x > 1.5 ? 0.45 : 0.8;
	float all = fog + (1.0 - fog) * alpha;
	fragColor = vec4(mix(colour, CloudLight.rgb * 0.9, fog / all), all);
	deep(t);
}

void main() {
	d = normalize(way);
	R = CloudCell.z;
	H = CloudCell.w;
	float base = CloudLayer.y;
	float top = base + CloudLayer.z;
	// (Its way through the layer: between its top and its base, whichever side of them the camera is; not past the ground.)
	vec2 upper = meets(top);
	if (upper.x > upper.y || upper.y <= 0.0) discard;
	float t = max(upper.x, 0.0);
	float last = upper.y;
	vec2 lower = meets(base);
	if (lower.x <= lower.y) {
		if (H < base) t = max(t, lower.y);
		else if (lower.x > 0.0) last = min(last, lower.x);
	}
	// (Not past the ground.)
	if (H > 0.0) {
		vec2 ground = meets(0.0);
		if (ground.x <= ground.y && ground.x > 0.0) last = min(last, ground.x);
	}
	t = max(t, CloudSky.z);
	last = min(last, CloudSky.w + 1.0);
	if (t >= last) discard;
	// (Begun in a cloud, till it's out of it: the camera's own, or one of the near ones' where they end, which is theirs.)
	bool leaving = t == CloudSky.z;
	float inside = 0.0;
	int side = 1;
	int left = STEPS;
	// (A block of a square's cells at a time, those with nothing in them as high as the way is passed over whole.)
	for (int n = 0; n < BLOCKS && t < last && left > 0; n++) {
		float h = heightAt(t);
		vec2 at = placeAt(t, h);
		// (As coarse as it's far, up or down too: a cell never so small it's only a speck.)
		float off = max(max(abs(at.x) / CloudCell.x, abs(at.y) / CloudCell.y), t / CloudCell.x);
		int level = clamp(int(ceil(log2(max(off / USED, 1.0)))), 0, LEVELS - 1);
		vec2 size = CloudCell.xy * float(1 << level);
		vec2 from = fromOf(level);
		vec2 place = from + at / size;
		vec2 speed = d.xz * R / (R + h) / size;
		speed = vec2(abs(speed.x) > 1.0e-9 ? speed.x : 1.0e-9, abs(speed.y) > 1.0e-9 ? speed.y : 1.0e-9);
		vec2 forth = sign(speed);
		// (A little on, so a way along an edge is in the one it's going into.)
		vec2 block = floor((place + forth * 1.0e-3) / BLOCK);
		vec2 to = (((block + step(0.0, forth)) * BLOCK) - place) / speed;
		float end = min(t + max(min(to.x, to.y), 0.002 * size.x), last);
		float after = heightAt(end);
		vec4 most = mostIn(ivec2(block), level, ((block + 0.5) * BLOCK - from) * size);
		if (most.w <= 0.0 || min(h, after) > base + most.w || max(h, after) < base) {
			leaving = false;
			side = to.x < to.y ? 2 : 3;
			t = end;
			continue;
		}
		// (Its cells one by one: over so short a way, as good as straight.)
		float climb = (after - h) / (end - t);
		vec2 cell = floor(place + forth * 1.0e-3);
		vec2 edges = t + (cell + step(0.0, forth) - place) / speed;
		vec2 every = abs(1.0 / speed);
		for (int m = 0; m < 40 && t < end && left > 0; m++) {
			left -= 1;
			float next = min(min(edges.x, edges.y), end);
			float then = h + climb * (next - t);
			float up = thick(ivec2(cell), level, (cell + 0.5 - from) * size, most.x);
			float tall = base + up;
			bool hit = up > 0.0 && min(h, then) < tall - 1.0e-3 && max(h, then) > base + 1.0e-3;
			bool starts = hit && h <= tall + 1.0e-2 && h >= base - 1.0e-2;
			if (leaving && starts) {
				// (Out through its top or its base, or on into the next cell. Its share of the step apart: Veil, putting
				// shaders through its own reader, loses the brackets round a choice.)
				float share = 1.0;
				if (then > tall) { share = clamp((tall - h) / (then - h), 0.0, 1.0); leaving = false; }
				else if (then < base) { share = clamp((base - h) / (then - h), 0.0, 1.0); leaving = false; }
				inside += (next - t) * share;
			} else if (hit) {
				int face = side;
				if (!starts) {
					float edge = h > tall ? tall : base;
					t += (next - t) * clamp((edge - h) / (then - h), 0.0, 1.0);
					face = edge == base ? 0 : 1;
				} else if (h >= tall - 1.0e-2 && d.y < 0.0) face = 1;
				else if (h <= base + 1.0e-2 && d.y > 0.0) face = 0;
				if (t < CloudSky.w) { found(t, face, up, inside); return; }
				left = 0;
			} else leaving = false;
			if (edges.x < edges.y) { side = 2; cell.x += forth.x; edges.x += every.x; }
			else { side = 3; cell.y += forth.y; edges.y += every.y; }
			t = max(next, t);
			h = then;
		}
	}
	if (inside <= 0.0 || CloudSky.z > 0.0) discard;
	fragColor = vec4(CloudLight.rgb * 0.9, fogged(inside));
	deep(min(inside, 8.0));
}
