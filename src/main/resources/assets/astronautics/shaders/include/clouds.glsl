// How a way's followed through a layer of a planet's clouds, for our own drawing of them (clouds.fsh) and a shader pack's
// (PackPatches): cell by cell, laid on the planet's sphere, to the first it meets; each cell standing as high as the weather over
// it has it (CloudField.thick, the same sum).

// The squares of cells round the camera, one over another: each layer's pattern in its colour, and the low one's broad shapes alone in its alpha.
uniform sampler2D CloudCells;
// The weather over each square: cloud, rain, thunder.
uniform sampler2D CloudWeather;
// The most of each layer's pattern there is in a block of cells of each square; and the worst weather round about.
uniform sampler2D CloudBlocks;
uniform sampler2D CloudWorst;
// The camera's place in each square, from its middle, in its cells: two squares to a column.
uniform mat4 CloudFrom;
// A cell's size (east, south), the planet's radius, and the camera's height over its sea.
uniform vec4 CloudCell;
// The camera from the weather's middle (east, south); and from how far off to how far off they're drawn.
uniform vec4 CloudSky;
// Which layer, its base over the sea, the highest it stands over that, and its share of the cloud there is.
uniform vec4 CloudLayer;

// What's met: how far off (below 0: nothing); its face (0 its base, 1 its top, 2 and 3 its sides; -1: the camera's in it, and sees no other); how thick it
// is; and how much of the camera's own cloud is looked through first.
struct CloudMet { float t; int face; float up; float inside; };

const int CLOUD_WIDE = 512;
const int CLOUD_LEVELS = 8;
const float CLOUD_SKY = 32.0;
// (How far from the camera a square's cells are used, in its own: within what's always there of it.)
const float CLOUD_USED = 200.0;
// (How many cells across a block of them is, and how many of both a way's followed through.)
const float CLOUD_BLOCK = 16.0;
const int CLOUD_BLOCKS = 160;
const int CLOUD_STEPS = 200;
const float CLOUD_STEP = 4.0;

float cloudRadius = 1.0;
float cloudOver = 0.0;
vec3 cloudWay = vec3(0.0);

vec2 cloudFromOf(int level) {
	vec4 c = CloudFrom[level >> 1];
	return (level & 1) == 0 ? c.xy : c.zw;
}

// How high over the sea it is [t] along the way. (As differences: the planet's radius is far too long to take from.)
float cloudHeightAt(float t) {
	float q = 2.0 * (cloudRadius + cloudOver) * cloudWay.y * t + t * t;
	return cloudOver + q / (sqrt(max((cloudRadius + cloudOver) * (cloudRadius + cloudOver) + q, 0.0)) + cloudRadius + cloudOver);
}

// Where it is on the map there, from under the camera (blocks east, south): as voxels.vsh lays it on the sphere.
vec2 cloudPlaceAt(float t, float h) {
	return cloudRadius * vec2(atan(cloudWay.x * t, cloudRadius + cloudOver + cloudWay.y * t), asin(clamp(cloudWay.z * t / (cloudRadius + h), -1.0, 1.0)));
}

// How thick the layer's cloud is where its pattern's [n], its broad shapes' [broad], in weather [state] (cloud, rain, thunder).
float cloudStanding(float n, float broad, vec3 state) {
	float over = n - (1.0 - clamp(state.r * CloudLayer.w, 0.0, 1.0));
	if (over <= 0.0) return 0.0;
	if (CloudLayer.x < 0.5) {
		float heap = 4.0 + 28.0 * min(over / 0.5, 1.0) * (1.0 + 2.0 * state.g);
		float mass = state.b * state.g * smoothstep(0.0, 1.0, (broad - 0.5) / 0.12);
		float tower = mass * (1300.0 + 80.0 * over);
		return (floor((heap + tower) / CLOUD_STEP) + 1.0) * CLOUD_STEP;
	}
	return CloudLayer.x < 1.5 ? CLOUD_STEP * (1.0 + floor(3.0 * min(over / 0.6, 1.0))) : CLOUD_STEP * 0.5;
}

// The weather's place in its texture [at] from under the camera, in square [level].
vec2 cloudWeatherAt(int level, vec2 at) {
	vec2 uv = (at + CloudSky.xy) / (CloudCell.xy * float(CLOUD_WIDE << level)) + 0.5;
	uv = clamp(uv, vec2(0.5 / CLOUD_SKY), vec2(1.0 - 0.5 / CLOUD_SKY));
	return vec2(uv.x, (uv.y + float(level)) / float(CLOUD_LEVELS));
}

// How thick the cloud is in [cell] (from the square's middle) of square [level]; its middle [at] from under the camera. Its
// pattern under [least]: none, whatever the weather is.
float cloudThick(ivec2 cell, int level, vec2 at, float least) {
	ivec2 p = cell + CLOUD_WIDE / 2;
	if (p.x < 0 || p.y < 0 || p.x >= CLOUD_WIDE || p.y >= CLOUD_WIDE) return 0.0;
	vec4 found = texelFetch(CloudCells, ivec2(p.x, p.y + level * CLOUD_WIDE), 0);
	float n = found[int(CloudLayer.x)];
	return n <= least ? 0.0 : cloudStanding(n, found.a, texture(CloudWeather, cloudWeatherAt(level, at)).rgb);
}

// The least a cell's pattern can be for cloud in [block] of square [level] (x), and the thickest there can be in it (w).
vec4 cloudMostIn(ivec2 block, int level, vec2 at) {
	int wide = CLOUD_WIDE / int(CLOUD_BLOCK);
	ivec2 p = block + wide / 2;
	if (p.x < 0 || p.y < 0 || p.x >= wide || p.y >= wide) return vec4(0.0);
	vec4 most = texelFetch(CloudBlocks, ivec2(p.x, p.y + level * wide), 0);
	vec3 worst = texture(CloudWorst, cloudWeatherAt(level, at)).rgb;
	return vec4(1.0 - clamp(worst.r * CloudLayer.w, 0.0, 1.0), 0.0, 0.0, cloudStanding(most[int(CloudLayer.x)], most.a, worst));
}

// Where the way's at height [h] over the sea: both places, the nearer first; none: x > y.
vec2 cloudMeets(float h) {
	float b = (cloudRadius + cloudOver) * cloudWay.y;
	float c = (cloudOver - h) * (2.0 * cloudRadius + cloudOver + h);
	float q = b * b - c;
	if (q < 0.0) return vec2(1.0, -1.0);
	q = sqrt(q);
	// (The nearer to nothing of the two by the other, so it's not lost in the rounding.)
	if (b > 0.0) { float far = -b - q; return vec2(far, c / far); }
	float far = -b + q;
	return vec2(c / far, far);
}

// How much a cloud the camera's in hides, [through] of it to look through.
float cloudFogged(float through) { return 0.92 * (1.0 - exp(-through / 12.0)); }

// How much of what's behind it a flat cloud [up] thick hides: ice least; a storm's towers, thick as they are, as good as all.
float cloudHides(float up) {
	if (CloudLayer.x > 1.5) return 0.45;
	return mix(0.8, 0.97, smoothstep(100.0, 400.0, up));
}

// What a way meets of the layer, from the camera along [way] (one long): false if it's nothing.
bool cloudMarch(vec3 way, out CloudMet met) {
	met = CloudMet(-1.0, -1, 0.0, 0.0);
	cloudWay = way;
	cloudRadius = CloudCell.z;
	cloudOver = CloudCell.w;
	float base = CloudLayer.y;
	float top = base + CloudLayer.z;
	// (Its way through the layer: between its top and its base, whichever side of them the camera is; not past the ground.)
	vec2 upper = cloudMeets(top);
	if (upper.x > upper.y || upper.y <= 0.0) return false;
	float t = max(upper.x, 0.0);
	float last = upper.y;
	vec2 lower = cloudMeets(base);
	if (lower.x <= lower.y) {
		if (cloudOver < base) t = max(t, lower.y);
		else if (lower.x > 0.0) last = min(last, lower.x);
	}
	// (Not past the ground.)
	if (cloudOver > 0.0) {
		vec2 ground = cloudMeets(0.0);
		if (ground.x <= ground.y && ground.x > 0.0) last = min(last, ground.x);
	}
	t = max(t, CloudSky.z);
	last = min(last, CloudSky.w + 1.0);
	if (t >= last) return false;
	// (Begun in a cloud, till it's out of it: the camera's own, or one of the near ones' where they end, which is theirs.)
	bool leaving = t == CloudSky.z;
	float inside = 0.0;
	int side = 1;
	int left = CLOUD_STEPS;
	// (A block of a square's cells at a time, those with nothing in them as high as the way is passed over whole.)
	for (int n = 0; n < CLOUD_BLOCKS && t < last && left > 0; n++) {
		float h = cloudHeightAt(t);
		vec2 at = cloudPlaceAt(t, h);
		// (As coarse as it's far, up or down too: a cell never so small it's only a speck.)
		float off = max(max(abs(at.x) / CloudCell.x, abs(at.y) / CloudCell.y), t / CloudCell.x);
		int level = clamp(int(ceil(log2(max(off / CLOUD_USED, 1.0)))), 0, CLOUD_LEVELS - 1);
		vec2 size = CloudCell.xy * float(1 << level);
		vec2 from = cloudFromOf(level);
		vec2 place = from + at / size;
		vec2 speed = cloudWay.xz * cloudRadius / (cloudRadius + h) / size;
		speed = vec2(abs(speed.x) > 1.0e-9 ? speed.x : 1.0e-9, abs(speed.y) > 1.0e-9 ? speed.y : 1.0e-9);
		vec2 forth = sign(speed);
		// (A little on, so a way along an edge is in the one it's going into.)
		vec2 block = floor((place + forth * 1.0e-3) / CLOUD_BLOCK);
		vec2 to = (((block + step(0.0, forth)) * CLOUD_BLOCK) - place) / speed;
		float end = min(t + max(min(to.x, to.y), 0.002 * size.x), last);
		float after = cloudHeightAt(end);
		vec4 most = cloudMostIn(ivec2(block), level, ((block + 0.5) * CLOUD_BLOCK - from) * size);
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
			float up = cloudThick(ivec2(cell), level, (cell + 0.5 - from) * size, most.x);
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
				} else if (h >= tall - 1.0e-2 && cloudWay.y < 0.0) face = 1;
				else if (h <= base + 1.0e-2 && cloudWay.y > 0.0) face = 0;
				if (t < CloudSky.w) { met = CloudMet(t, face, up, inside); return true; }
				left = 0;
			} else leaving = false;
			if (edges.x < edges.y) { side = 2; cell.x += forth.x; edges.x += every.x; }
			else { side = 3; cell.y += forth.y; edges.y += every.y; }
			t = max(next, t);
			h = then;
		}
	}
	if (inside <= 0.0 || CloudSky.z > 0.0) return false;
	met = CloudMet(min(inside, 8.0), -1, 0.0, inside);
	return true;
}

// The same clouds with bodies to look into: stylized, their cells still, but round at every edge and corner; or realistic, no cells
// but one smooth body, domed over, nearly flat under, soft at its edges.

// The style (0 the game's, 1 stylized, 2 realistic), and the star's way (east, up, south).
uniform vec4 CloudStyle;

// What's seen of a layer along a way: how far off it is, how much of what's behind it hides (0: nothing), and how brightly it's lit.
struct CloudSoft { float t; float alpha; float shade; };

const int CLOUD_SAMPLES = 96;
// (How round a stylized cloud's edges are: blocks up and down.)
const float CLOUD_ROUND = 5.0;

// Pattern [c] at [place] (cells from the middle of square [level]), smoothly from each cell's middle to the next's.
float cloudSmooth(vec2 place, int level, int c) {
	vec2 at = place - 0.5 + float(CLOUD_WIDE / 2);
	ivec2 p = ivec2(floor(at));
	if (p.x < 0 || p.y < 0 || p.x >= CLOUD_WIDE - 1 || p.y >= CLOUD_WIDE - 1) return 0.0;
	vec2 f = at - vec2(p);
	f = f * f * (3.0 - 2.0 * f);
	p.y += level * CLOUD_WIDE;
	float north = mix(texelFetch(CloudCells, p, 0)[c], texelFetch(CloudCells, p + ivec2(1, 0), 0)[c], f.x);
	float south = mix(texelFetch(CloudCells, p + ivec2(0, 1), 0)[c], texelFetch(CloudCells, p + ivec2(1, 1), 0)[c], f.x);
	return mix(north, south, f.y);
}

// How high its top is over its base where its pattern's [over] what it takes to be cloud, its broad shapes' [broad], in weather [state]: steep at its edge, level further in.
float cloudDome(float over, float broad, vec3 state) {
	if (over <= 0.0) return 0.0;
	float edge = 1.0 - min(over / 0.3, 1.0);
	float dome = sqrt(max(1.0 - edge * edge, 0.0));
	if (CloudLayer.x < 0.5) {
		float mass = state.b * state.g * smoothstep(0.0, 1.0, (broad - 0.5) / 0.12);
		float tower = mass * (1300.0 + 80.0 * over);
		return dome * (26.0 + 38.0 * min(over / 0.5, 1.0) * (1.0 + state.g)) + tower;
	}
	if (CloudLayer.x < 1.5) return dome * 30.0;
	return dome * 14.0;
}

// The most any of it can stand, in weather [state] and with its patterns no more than [n] and [broad].
float cloudDomed(float n, float broad, vec3 state) {
	if (CloudStyle.x < 1.5) {
		float standing = cloudStanding(n, broad, state);
		if (standing > 0.0) standing += 10.0;
		return standing;
	}
	float over = n - (1.0 - clamp(state.r * CloudLayer.w, 0.0, 1.0));
	return cloudDome(over, broad, state);
}

// What there is of the cloud at [place] of square [level] in weather [state]: its top over its base, how far in from its sides
// it is (0: at them, 1: well in), and its underside.
vec3 cloudBody(vec2 place, int level, vec3 state) {
	if (CloudStyle.x > 1.5) {
		float least = 1.0 - clamp(state.r * CloudLayer.w, 0.0, 1.0);
		float over = cloudSmooth(place, level, int(CloudLayer.x)) - least;
		if (over <= 0.0) return vec3(0.0);
		float broad = 0.0;
		if (state.b * state.g > 0.0 && CloudLayer.x < 0.5) broad = cloudSmooth(place, level, 3);
		float tall = cloudDome(over, broad, state);
		// (Hollowed a little under its edge, so it's round there too.)
		return vec3(tall, 1.0, 0.18 * min(tall, 30.0) * (1.0 - min(over / 0.12, 1.0)));
	}
	// (Of the four cells about it, those with cloud, each most of itself: only near where they meet is one turned into the next.)
	vec2 at = place - 0.5 + float(CLOUD_WIDE / 2);
	ivec2 p = ivec2(floor(at));
	if (p.x < 0 || p.y < 0 || p.x >= CLOUD_WIDE - 1 || p.y >= CLOUD_WIDE - 1) return vec3(0.0);
	vec2 f = smoothstep(vec2(0.14), vec2(0.86), at - vec2(p));
	p.y += level * CLOUD_WIDE;
	int c = int(CloudLayer.x);
	vec4 nw = texelFetch(CloudCells, p, 0);
	vec4 ne = texelFetch(CloudCells, p + ivec2(1, 0), 0);
	vec4 sw = texelFetch(CloudCells, p + ivec2(0, 1), 0);
	vec4 se = texelFetch(CloudCells, p + ivec2(1, 1), 0);
	vec4 tops = vec4(cloudStanding(nw[c], nw.a, state), cloudStanding(ne[c], ne.a, state), cloudStanding(sw[c], sw.a, state), cloudStanding(se[c], se.a, state));
	vec4 much = vec4((1.0 - f.x) * (1.0 - f.y), f.x * (1.0 - f.y), (1.0 - f.x) * f.y, f.x * f.y) * step(0.01, tops);
	float all = much.x + much.y + much.z + much.w;
	if (all <= 0.5) return vec3(0.0);
	return vec3(dot(tops, much) / all + 10.0, min((all - 0.5) * 2.0, 1.0), 0.0);
}

// What a way sees of the layer, [grain] (0 to 1, each pixel's own) of a step on from where it would begin.
CloudSoft cloudSoft(vec3 way, float grain) {
	CloudSoft none = CloudSoft(-1.0, 0.0, 0.0);
	cloudWay = way;
	cloudRadius = CloudCell.z;
	cloudOver = CloudCell.w;
	float base = CloudLayer.y;
	float top = base + CloudLayer.z;
	vec2 upper = cloudMeets(top);
	if (upper.x > upper.y || upper.y <= 0.0) return none;
	float t = max(upper.x, 0.0);
	float last = upper.y;
	vec2 lower = cloudMeets(base);
	if (lower.x <= lower.y) {
		if (cloudOver < base) t = max(t, lower.y);
		else if (lower.x > 0.0) last = min(last, lower.x);
	}
	if (cloudOver > 0.0) {
		vec2 ground = cloudMeets(0.0);
		if (ground.x <= ground.y && ground.x > 0.0) last = min(last, ground.x);
	}
	t = max(t, CloudSky.z);
	last = min(last, CloudSky.w);
	if (t >= last) return none;
	float thick = 0.075;
	if (CloudLayer.x > 0.5) thick = 0.05;
	if (CloudLayer.x > 1.5) thick = 0.03;
	bool celled = CloudStyle.x < 1.5;
	if (celled) thick *= 3.0;
	float toward = max(dot(way, CloudStyle.yzw), 0.0);
	float see = 1.0;
	float bright = 0.0;
	float off = 0.0;
	int left = CLOUD_SAMPLES;
	for (int n = 0; n < CLOUD_BLOCKS && t < last && left > 0 && see > 0.02; n++) {
		float h = cloudHeightAt(t);
		vec2 at = cloudPlaceAt(t, h);
		float across = max(max(abs(at.x) / CloudCell.x, abs(at.y) / CloudCell.y), t / CloudCell.x);
		int level = clamp(int(ceil(log2(max(across / CLOUD_USED, 1.0)))), 0, CLOUD_LEVELS - 1);
		vec2 size = CloudCell.xy * float(1 << level);
		vec2 from = cloudFromOf(level);
		vec2 place = from + at / size;
		vec2 speed = cloudWay.xz * cloudRadius / (cloudRadius + h) / size;
		speed = vec2(abs(speed.x) > 1.0e-9 ? speed.x : 1.0e-9, abs(speed.y) > 1.0e-9 ? speed.y : 1.0e-9);
		vec2 forth = sign(speed);
		vec2 block = floor((place + forth * 1.0e-3) / CLOUD_BLOCK);
		vec2 to = (((block + step(0.0, forth)) * CLOUD_BLOCK) - place) / speed;
		float end = min(t + max(min(to.x, to.y), 0.002 * size.x), last);
		float after = cloudHeightAt(end);
		// (The next blocks' too, whose edges reach half a cell into this one.)
		ivec2 p = ivec2(block) + CLOUD_WIDE / int(CLOUD_BLOCK) / 2;
		int wide = CLOUD_WIDE / int(CLOUD_BLOCK);
		float most = 0.0;
		if (p.x >= 0 && p.y >= 0 && p.x < wide && p.y < wide) {
			vec4 all = vec4(0.0);
			for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) {
				ivec2 q = clamp(p + ivec2(i, j), ivec2(0), ivec2(wide - 1));
				all = max(all, texelFetch(CloudBlocks, ivec2(q.x, q.y + level * wide), 0));
			}
			most = cloudDomed(all[int(CloudLayer.x)], all.a, texture(CloudWorst, cloudWeatherAt(level, ((block + 0.5) * CLOUD_BLOCK - from) * size)).rgb);
		}
		if (most <= 0.0 || min(h, after) > base + most || max(h, after) < base) { t = end; continue; }
		float climb = (after - h) / (end - t);
		// (Finer near, and never so long a step up or down as to pass over what's there.)
		float stride = 5.0 + 0.012 * t;
		if (celled) stride = 3.0 + 0.012 * t;
		stride = min(stride, 0.14 * min(most, 160.0) / max(abs(climb), 1.0e-4));
		stride = max(stride, 2.0);
		float s = t + stride * grain;
		for (int m = 0; m < CLOUD_SAMPLES && s < end && left > 0 && see > 0.02; m++) {
			float up = h + climb * (s - t) - base;
			if (up > 0.0 && up < most) {
				left -= 1;
				vec2 there = place + speed * (s - t);
				vec2 ground = (there - from) * size;
				vec3 state = texture(CloudWeather, cloudWeatherAt(level, ground)).rgb;
				vec3 body = cloudBody(there, level, state);
				float tall = body.x;
				float dense = min(min(tall - up, up - body.z) / 5.0, 1.0);
				if (celled && dense > 0.0) {
					// (Round: as far in from its sides and its top or base together as a circle has it.)
					vec2 edge = vec2(1.0 - body.y, 1.0 - min(min(tall - up, up) / CLOUD_ROUND, 1.0));
					dense = smoothstep(0.0, 0.35, 1.0 - length(edge));
				}
				if (dense > 0.0) {
					float hides = 1.0 - exp(-dense * thick * stride);
					// (How much of itself its star's light has come through to here.)
					vec3 sun = CloudStyle.yzw;
					float reach = 14.0 / max(length(sun.xz), 0.35);
					float beside = cloudBody(there + sun.xz * reach / size, level, state).x;
					float through = max(beside - up - sun.y * reach, 0.0) / max(sun.y + 0.35, 0.35);
					float lit = exp(-through * 0.05);
					float high = clamp(up / max(tall, 1.0), 0.0, 1.0);
					float shade = 0.50 + 0.14 * high + 0.34 * lit;
					// (Bright at its edges against its star; dark in the depths of a storm.)
					shade += 0.45 * toward * toward * toward * toward * toward * toward * (1.0 - dense) * lit;
					shade *= 1.0 - 0.45 * min(max(tall - up, 0.0) / 400.0, 1.0);
					bright += see * hides * shade;
					off += see * hides * s;
					see *= 1.0 - hides;
				}
			}
			s += stride;
		}
		t = end;
	}
	float alpha = 1.0 - see;
	if (alpha <= 0.004) return none;
	CloudSoft soft = CloudSoft(off / alpha, alpha, bright / alpha);
	// (As good as whole, whole.)
	soft.alpha = min(alpha / 0.97, 1.0);
	return soft;
}
