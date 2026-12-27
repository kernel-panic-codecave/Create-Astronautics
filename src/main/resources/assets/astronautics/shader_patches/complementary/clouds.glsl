// Create: Astronautics: a planet's own clouds in place of what this draws of the game's: each pixel's way followed to the
// first cloud (lib/astronautics/clouds.glsl), whose colour, face and depth the rest of this then lights as its own.
#ifdef FRAGMENT_SHADER
	#include "/lib/astronautics/clouds.glsl"

	// 1 where it's ours that are drawn; and from the screen to the camera's ways out, and back.
	uniform float CloudOurs;
	uniform mat4 CloudBack;
	uniform mat4 CloudOnto;

	vec4 astronauticsCoord;
	vec3 astronauticsNormal;

	vec4 astronauticsCloud() {
		astronauticsCoord = gl_FragCoord;
		astronauticsNormal = normal;
		gl_FragDepth = gl_FragCoord.z;
		if (CloudOurs < 0.5) return texture2D(tex, texCoord) * vec4(vec3(1.0), glColor.a);
		vec4 off = CloudBack * vec4(gl_FragCoord.xy / vec2(viewWidth, viewHeight) * 2.0 - 1.0, 1.0, 1.0);
		vec3 toward = normalize(off.xyz / off.w);
		CloudMet met;
		CloudSoft soft = CloudSoft(-1.0, 0.0, 0.0);
		if (CloudStyle.x > 0.5) {
			// (Its grain another each frame, for the pack to even out.)
			soft = cloudSoft(toward, fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))) + 0.61803399 * float(frameCounter & 63)));
			if (soft.alpha <= 0.0) discard;
			met = CloudMet(soft.t, 1, 0.0, 0.0);
		} else if (!cloudMarch(toward, met)) discard;
		#ifdef VOXY
			// (Behind the far ground, whose depth's its own.)
			vec4 far = vxProjInv * vec4(gl_FragCoord.xy / vec2(viewWidth, viewHeight) * 2.0 - 1.0, texelFetch(vxDepthTexOpaque, ivec2(gl_FragCoord.xy), 0).r * 2.0 - 1.0, 1.0);
			if (texelFetch(vxDepthTexOpaque, ivec2(gl_FragCoord.xy), 0).r < 1.0 && length(far.xyz / far.w) < met.t) discard;
		#endif
		vec4 clip = CloudOnto * vec4(toward * met.t, 1.0);
		astronauticsCoord.z = clamp(clip.z / clip.w * 0.5 + 0.5, 0.0, 0.9999999);
		gl_FragDepth = astronauticsCoord.z;
		vec3 face = vec3(0.0, 1.0, 0.0);
		if (met.face == 0) face = vec3(0.0, -1.0, 0.0);
		if (met.face == 2) face = vec3(-sign(toward.x), 0.0, 0.0);
		if (met.face == 3) face = vec3(0.0, 0.0, -sign(toward.z));
		astronauticsNormal = normalize(mat3(gbufferModelView) * face);
		float reach = sqrt(2.0 * cloudRadius * (max(cloudOver, 0.0) + 200.0)) + sqrt(3000.0 * cloudRadius);
		float fade = 1.0 - smoothstep(0.15 * reach, 0.9 * reach, met.t) * step(cloudOver, CloudLayer.y + 4000.0);
		if (CloudStyle.x > 0.5) return vec4(vec3(soft.shade), soft.alpha * fade);
		float inside = 0.0;
		if (CloudSky.z <= 0.0) inside = cloudFogged(met.inside);
		if (met.face < 0) return vec4(vec3(1.0), inside);
		float alpha = 0.8;
		if (CloudLayer.x > 1.5) alpha = 0.45;
		// (Darker under the thicker; and gone into the sky as they near its edge.)
		float shade = 1.0;
		if (met.face == 0) shade = 1.0 - 0.45 * min(met.up / 400.0, 1.0);
		alpha *= fade;
		return vec4(vec3(shade), inside + (1.0 - inside) * alpha);
	}

	// (Where it is on the screen, which is what it's for once its picture's been looked at.)
	#define texCoord (gl_FragCoord.xy / vec2(viewWidth, viewHeight))
	#define gl_FragCoord astronauticsCoord
	#define normal astronauticsNormal
#endif

//Program//
