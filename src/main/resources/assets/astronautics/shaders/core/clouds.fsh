#version 150

// A layer of a planet's clouds (Clouds) (clouds.glsl): in the game's style, flat blocks, each a cell of the layer's pattern standing
// as high as the weather over it has it; or, stylized or realistic, the same ones with bodies to them.

// (As the game numbers what a shader's given.)
#define CloudCells Sampler0
#define CloudWeather Sampler1
#define CloudBlocks Sampler3
#define CloudWorst Sampler4
#moj_import <astronautics:clouds.glsl>

// The sky's table (sky.fsh).
uniform sampler2D Sampler2;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
// The clouds' own light.
uniform vec4 CloudLight;
uniform vec4 SkySun;
uniform vec4 SkyTint;
uniform vec4 SkyRain;

in vec3 way;

out vec4 fragColor;

vec3 haze() {
	float turn = acos(clamp(dot(cloudWay.xz / max(length(cloudWay.xz), 1.0e-5), SkySun.xy), -1.0, 1.0)) / 3.14159265;
	vec4 air = texture(Sampler2, (vec2(turn, 0.04) * vec2(47.0, 63.0) + 0.5) / vec2(48.0, 64.0));
	vec3 colour = pow(1.0 - exp(-air.rgb * SkySun.w * SkyTint.rgb), vec3(1.0 / 2.2)) + vec3(0.010, 0.014, 0.030) * (1.0 - air.a);
	return mix(colour, SkyRain.rgb, SkyRain.a);
}

// The depth of what's [t] along the way.
void deep(float t) {
	vec4 clip = ProjMat * ModelViewMat * vec4(cloudWay * t, 1.0);
	gl_FragDepth = clamp(clip.z / clip.w * 0.5 + 0.5, 0.0, 0.9999999);
}

// How far gone into the sky what's [t] off is.
float fading(float t) {
	float reach = sqrt(2.0 * cloudRadius * (max(cloudOver, 0.0) + 200.0)) + sqrt(3000.0 * cloudRadius);
	return smoothstep(0.15 * reach, 0.9 * reach, t) * step(cloudOver, CloudLayer.y + 4000.0);
}

// A cloud's [face] met, [t] along the way, it [up] thick; through [inside] of the camera's own cloud, if it's in one.
void found(float t, int face, float up, float inside) {
	// (Shaded as the game's: bright on top, dark under, its sides between.)
	float shade = face == 1 ? 1.0 : face == 0 ? 0.7 : face == 2 ? 0.9 : 0.8;
	// (Darker under the thicker.)
	if (face == 0) shade *= 1.0 - 0.45 * min(up / 400.0, 1.0);
	float far = fading(t);
	vec3 colour = mix(CloudLight.rgb * shade, SkySun.w > 0.0 || SkyRain.a > 0.0 ? haze() : CloudLight.rgb, far);
	float fog = CloudSky.z > 0.0 ? 0.0 : cloudFogged(inside);
	float alpha = CloudLayer.x > 1.5 ? 0.45 : 0.8;
	float all = fog + (1.0 - fog) * alpha;
	fragColor = vec4(mix(colour, CloudLight.rgb * 0.9, fog / all), all);
	deep(t);
}

void main() {
	if (CloudStyle.x > 0.5) {
		CloudSoft soft = cloudSoft(normalize(way), fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))));
		if (soft.alpha <= 0.0) discard;
		vec3 colour = CloudLight.rgb * soft.shade;
		if (SkySun.w > 0.0 || SkyRain.a > 0.0) colour = mix(colour, haze(), fading(soft.t));
		fragColor = vec4(colour, soft.alpha);
		deep(soft.t);
		return;
	}
	CloudMet met;
	if (!cloudMarch(normalize(way), met)) discard;
	if (met.face >= 0) { found(met.t, met.face, met.up, met.inside); return; }
	fragColor = vec4(CloudLight.rgb * 0.9, cloudFogged(met.inside));
	deep(met.t);
}
