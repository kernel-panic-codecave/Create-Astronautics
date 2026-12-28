#version 150

// How much of its star's light comes through one layer of a planet's clouds (CloudShade) to each place on the sea round the
// camera; whatever's over or under that place on the same way to the star has the same. CloudStyle's way is the light's here.

#define CloudCells Sampler0
#define CloudWeather Sampler1
#define CloudBlocks Sampler2
#define CloudWorst Sampler3
#moj_import <astronautics:clouds.glsl>

// How far off the picture's half used up (blocks), and how many pixels across it is.
uniform vec4 ShadeSize;

in vec3 way;

out vec4 fragColor;

// How much of the light way through [place] of square [level] is in the layer, [up] over its base; [at] from under the camera.
float covered(vec2 place, int level, vec2 at, float up) {
	if (CloudStyle.x > 0.5) {
		vec3 body = cloudBody(place, level, texture(CloudWeather, cloudWeatherAt(level, at)).rgb);
		if (body.x <= up) return 0.0;
		// (Stylized: whole but at its round edges; realistic: thinner toward them.)
		if (CloudStyle.x < 1.5) return body.y;
		return 1.0 - exp(-0.14 * (body.x - up));
	}
	vec2 corner = floor(place - 0.5);
	vec2 f = smoothstep(vec2(0.25), vec2(0.75), place - 0.5 - corner);
	vec2 size = CloudCell.xy * float(1 << level);
	vec4 much = vec4((1.0 - f.x) * (1.0 - f.y), f.x * (1.0 - f.y), (1.0 - f.x) * f.y, f.x * f.y);
	float all = 0.0;
	for (int n = 0; n < 4; n++) {
		vec2 cell = corner + vec2(float(n & 1), float(n >> 1));
		if (much[n] > 0.0 && cloudThick(ivec2(cell), level, at + (cell + 0.5 - place) * size, 0.0) > up) all += much[n];
	}
	return all;
}

void main() {
	vec2 n = clamp(way.xy, vec2(-0.9995), vec2(0.9995));
	vec2 sea = n * ShadeSize.x / (1.0 - abs(n));
	vec2 wide = 2.0 * ShadeSize.x / ((1.0 - abs(n)) * (1.0 - abs(n))) / ShadeSize.y;
	vec3 light = CloudStyle.yzw;
	cloudRadius = CloudCell.z;
	cloudOver = CloudCell.w;
	float most = 0.0;
	// (A storm's tower stands in its light far over its base: looked for higher and higher.)
	int looks = CloudLayer.z > 200.0 ? 5 : 1;
	float up = 0.0;
	for (int look = 0; look < looks; look++) {
		float h = CloudLayer.y + up;
		// (Where the light's way comes down through it, from the planet's middle.)
		float b = dot(light.xz, sea) + light.y * cloudRadius;
		float c = dot(sea, sea) - h * (2.0 * cloudRadius + h);
		float q = b * b - c;
		if (b <= 0.0 || q < 0.0) break;
		vec3 there = vec3(sea.x, -cloudOver, sea.y) + light * (-c / (b + sqrt(q)));
		float t = max(length(there), 1.0e-3);
		cloudWay = there / t;
		vec2 at = cloudPlaceAt(t, h);
		// (The square as the clouds are drawn from, or as coarse as the picture is there.)
		float off = max(max(abs(at.x) / CloudCell.x, abs(at.y) / CloudCell.y), t / CloudCell.x) / CLOUD_USED;
		float grain = max(wide.x / CloudCell.x, wide.y / CloudCell.y);
		int level = clamp(int(ceil(log2(max(max(off, grain), 1.0)))), 0, CLOUD_LEVELS - 1);
		most = max(most, covered(cloudFromOf(level) + at / (CloudCell.xy * float(1 << level)), level, at, up));
		up = up * 2.0 + 80.0;
	}
	// (The low ones stop most of it, those of ice little.)
	float stops = 0.8;
	if (CloudLayer.x > 0.5) stops = 0.5;
	if (CloudLayer.x > 1.5) stops = 0.2;
	fragColor = vec4(vec3(1.0 - stops * most), 1.0);
}
