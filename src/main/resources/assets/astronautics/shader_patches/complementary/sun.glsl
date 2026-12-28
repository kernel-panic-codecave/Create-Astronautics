// Create: Astronautics: the Sun where Iris has been told it is, not worked out again from the time of day.
#if defined OVERWORLD && !defined VOXY_PATCH
	uniform vec3 sunPosition;
	#undef GetSunVector
	#define GetSunVector() normalize(sunPosition)
#endif

// Our sky (PackSky): the star's height, the horizon's, how bright it's taken, and whose it is (0 the pack's, 1 ours, 2 ours
// with no air); the biomes' tint; how much air there is beside Earth's; the air's table; and what's beyond it.
uniform vec4 astroSky;
uniform vec4 astroTint;
uniform float astroAir;
// (How strong its star's light is, beside the Sun's at Earth.)
uniform float astroSun;
uniform sampler2D astroTable;
uniform sampler2D astroBodies;

// Our clouds' shadows (CloudShade): the way to what lights the ground, and how much they're seen (0: there are none); how high
// each layer is over the sea, and the camera; how fast the ground falls away with its distance squared; and their picture.
uniform vec4 astroLight;
uniform vec4 astroLayers;
uniform float astroCurve;
uniform sampler2D astroShade;
#define ASTRO_SHADE_HALF 2000.0
