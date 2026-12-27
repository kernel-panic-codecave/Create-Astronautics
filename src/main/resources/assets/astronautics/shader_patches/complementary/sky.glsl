// Create: Astronautics: the planet's own air for the pack's sky (sky.fsh's sum, before its last step to the screen's colours).
    // What light the pack's own last step to the screen makes [seen] of: that step undone (its curve goes through a quarter at a
    // quarter, and is white at eight; before it, what's drawn is taken as the screen's colours are), so the sky's as it is without a pack.
    vec3 AstroLight(vec3 seen) {
        float grey = pow(0.25, TM_CONTRAST), white = pow(8.0, TM_CONTRAST);
        float b = (white - 4.0 * grey) / (white - grey);
        vec3 y = clamp(seen, 0.0, 0.97);
        return pow(pow((4.0 - b) * grey * y / (1.0 - b * y), vec3(1.0 / TM_CONTRAST)) / TM_EXPOSURE, vec3(1.0 / 2.2));
    }

    // The air's light [VdotU] up and [VdotS] towards the star, and how much comes through it from beyond.
    vec4 AstroAirAt(float VdotU, float VdotS) {
        float up = clamp(VdotU, -1.0, 1.0);
        float e = asin(up);
        float s = sqrt(clamp((e - astroSky.y) / (1.5707963 - astroSky.y), 0.0, 1.0));
        float across = sqrt(max((1.0 - up * up) * (1.0 - astroSky.x * astroSky.x), 1.0e-8));
        float turn = acos(clamp((VdotS - up * astroSky.x) / across, -1.0, 1.0)) / 3.14159265;
        vec4 air = texture2DLod(astroTable, (vec2(turn, s) * vec2(47.0, 63.0) + 0.5) / vec2(48.0, 64.0), 0.0);
        air.rgb = 1.0 - exp(-air.rgb * astroSky.z * astroTint.rgb);
        air.rgb *= 1.0 - 0.75 * astroTint.a * (1.0 - exp(-max(astroSky.y - e, 0.0) * 6.0));
        air.rgb += vec3(0.00004, 0.00008, 0.00045) * (1.0 - air.a);
        if (e < astroSky.y) air.a = 0.0;
        return air;
    }

    vec3 AstroSky(vec3 packs, float VdotU, float VdotS, float dither, bool doGround) {
        if (astroSky.w < 0.5 || isEyeInWater == 1) return packs;
        if (astroSky.w > 1.5) return vec3(0.0);
        vec3 sky = AstroLight(AstroAirAt(VdotU, VdotS).rgb);
        if (doGround) sky *= smoothstep1(pow2(1.0 + min(VdotU, 0.0)));
        sky = mix(sky, packs, rainFactor);
        #ifdef CAVE_FOG
            sky = mix(sky, caveFogColor, GetCaveFactor() * (1.0 - pow2(max(VdotU, 0.0))));
        #endif
        return max(sky + (dither - 0.5) / 128.0 * sqrt(sky), vec3(0.0));
    }

    // What's beyond the air at [at] on the screen, as much as comes through.
    vec3 AstroBeyond(vec2 at, float VdotU, float VdotS) {
        if (astroSky.w < 0.5) return vec3(0.0);
        vec3 there = AstroLight(pow(texture2DLod(astroBodies, at, 0.0).rgb, vec3(2.2)));
        // (The star itself far brighter than white, less so the farther off it is; these are the screen's colours, so by its root.)
        there *= 1.0 + max(10.0 * pow(astroSun, 1.0 / 2.2) - 1.0, 0.0) * smoothstep(0.7, 1.0, minOf(there)) * step(0.995, VdotS);
        if (astroSky.w > 1.5) return there;
        return there * AstroAirAt(VdotU, VdotS).a * (1.0 - rainFactor);
    }

    // What the far off fades into: the sky just over the horizon that way, not the pack's own haze.
    vec3 AstroHaze(vec3 packs, float VdotS) {
        if (astroSky.w < 0.5) return packs;
        return mix(AstroLight(AstroAirAt(sin(astroSky.y) + 0.02, VdotS).rgb), packs, rainFactor);
    }

    // How much of what's [far] off, at [there] from the camera, the air between hides, for the pack's own [packs]: its haze is made
    // for a few hundred blocks. The planet's lies low (thinner by e every 300 blocks up) and hides by e in 6000 along the ground, a fifth
    // of the Earth's, as the planet is; so it's thick towards the horizon, and next to nothing looking down from high up.
    float AstroThick(float packs, vec3 there, float far) {
        if (astroSky.w < 0.5) return packs;
        float low = exp(-clamp((cameraPosition.y - 63.0) / 300.0, -0.5, 40.0));
        float rise = clamp(there.y / 300.0, -40.0, 40.0);
        float along = 1.0;
        if (abs(rise) > 0.001) along = (1.0 - exp(-rise)) / rise;
        float hides = 1.0 - exp(-min(far * low * along / 6000.0, 40.0) * astroAir);
        #ifdef CAVE_FOG
            hides *= (0.2 + 0.8 * sqrt2(eyeBrightnessM)) * (1.0 - GetCaveFactor());
        #endif
        return mix(hides, packs, rainFactor);
    }

    vec3 GetSky(float VdotU, float VdotS, float dither, bool doGlare, bool doGround) {
        return AstroSky(GetPackSky(VdotU, VdotS, dither, doGlare, doGround), VdotU, VdotS, dither, doGround);
    }

    vec3 GetLowQualitySky(float VdotU, float VdotS, float dither, bool doGlare, bool doGround) {
        return AstroSky(GetPackLowQualitySky(VdotU, VdotS, dither, doGlare, doGround), VdotU, VdotS, dither, doGround);
    }

#endif //INCLUDE_SKY
