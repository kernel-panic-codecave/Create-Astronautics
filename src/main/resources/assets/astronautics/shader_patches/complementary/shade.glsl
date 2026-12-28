// Create: Astronautics: how much of its light a planet's own clouds let through to a place (CloudShade): from their picture, a layer
// to a colour, by where on the sea its light would have come to.
float AstroShade(vec3 playerPos) {
	if (astroLight.w <= 0.0) return 1.0;
	float up = playerPos.y + astroLayers.w;
	vec2 sea = playerPos.xz - astroLight.xz / astroLight.y * up;
	vec3 through = texture2D(astroShade, sea / (abs(sea) + ASTRO_SHADE_HALF) * 0.5 + 0.5).rgb;
	// (Only of those over it.)
	float over = up + dot(playerPos.xz, playerPos.xz) * astroCurve;
	through = mix(vec3(1.0), through, clamp((astroLayers.xyz - over) / 8.0 + 1.0, 0.0, 1.0));
	// (In rain the light's dim already.)
	return mix(1.0, through.r * through.g * through.b, astroLight.w * (1.0 - 0.8 * rainFactor));
}
