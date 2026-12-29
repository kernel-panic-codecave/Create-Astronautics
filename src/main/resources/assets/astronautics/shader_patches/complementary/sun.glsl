// Create: Astronautics: the Sun where Iris has been told it is, not worked out again from the time of day.
#if defined OVERWORLD && !defined VOXY_PATCH
	uniform vec3 sunPosition;
	#undef GetSunVector
	#define GetSunVector() normalize(sunPosition)
#elif defined OVERWORLD
	// (What's far off is lit so too where it's told: ships in space, PackFar.Seen's star, as the camera sees it; its w 0, not.)
	uniform vec4 astroStar;
	#undef GetSunVector
	#define GetSunVector() (astroStar.w > 0.5 ? astroStar.xyz : normalize((gbufferModelView * vec4(vec3(-sin(overworldAngle), cos(overworldAngle) * SUN_ROTATION_DATA) * 2000.0, 1.0)).xyz))
#endif

// Our sky (PackSky): the star's height, the horizon's, how bright it's taken, and whose it is (0 the pack's, 1 ours, 2 ours
// with no air, 3 space's); the biomes' tint; how much air there is beside Earth's; the air's table; and what's beyond it.
uniform vec4 astroSky;
uniform vec4 astroTint;
uniform float astroAir;
// (How strong its star's light is, beside the Sun's at Earth.)
uniform float astroSun;
uniform sampler2D astroTable;
uniform sampler2D astroBodies;

// In a giant's air: its colour there as on the screen, and how much of what's about is air; how much of its star's light comes straight there.
uniform vec4 astroAbout;
uniform vec4 astroStraight;

// How much it's day, or how strong shadows are, by how high the star is as the pack has it ([low]): in space there's no up for it to set by.
float AstroDay(float low) {
	if (astroSky.w > 2.5) return 1.0;
	return low;
}

// What light the pack's own last step to the screen makes [seen] of: that step undone (its curve goes through a quarter at a
// quarter, and is white at eight; before it, what's drawn is taken as the screen's colours are), so the sky's as it is without a pack.
vec3 AstroLight(vec3 seen) {
    float grey = pow(0.25, TM_CONTRAST), white = pow(8.0, TM_CONTRAST);
    float b = (white - 4.0 * grey) / (white - grey);
    vec3 y = clamp(seen, 0.0, 0.97);
    return pow(pow((4.0 - b) * grey * y / (1.0 - b * y), vec3(1.0 / TM_CONTRAST)) / TM_EXPOSURE, vec3(1.0 / 2.2));
}

// Our clouds' shadows (CloudShade): the way to what lights the ground, and how much they're seen (0: there are none); how high
// each layer is over the sea, and the camera; how fast the ground falls away with its distance squared; and their picture.
uniform vec4 astroLight;
uniform vec4 astroLayers;
uniform float astroCurve;
uniform sampler2D astroShade;
#define ASTRO_SHADE_HALF 2000.0
