package net.kernelpanicsoft.astronautics.mixin.client;

import dev.ryanhcode.sable.render.dynamic_shade.SableDynamicDirectionalShadingPreProcessor;
import foundry.veil.api.client.render.shader.processor.ShaderPreProcessor;
import io.github.ocelot.glslprocessor.api.GlslInjectionPoint;
import io.github.ocelot.glslprocessor.api.GlslParser;
import io.github.ocelot.glslprocessor.api.GlslSyntaxException;
import io.github.ocelot.glslprocessor.api.node.GlslTree;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Ships' blocks in space lit by their star, each face as it's turned to it (SpaceLight), after Sable's shading of them by
 * the way they face in the world: lamps' light by that shading, from the lightmap's row without the star's (SpaceLight.SHADE, its middle), and the star's added.
 */
@Mixin(value = SableDynamicDirectionalShadingPreProcessor.class, remap = false)
public abstract class SunnyShipsMixin {
	@Inject(method = "modify", at = @At("TAIL"))
	private void astronautics$sun(ShaderPreProcessor.Context context, GlslTree tree, CallbackInfo ci) throws GlslSyntaxException {
		tree.getBody().add(GlslInjectionPoint.BEFORE_MAIN, GlslParser.parseExpression("uniform vec4 AstroShipSun;"));
		tree.getBody().add(GlslInjectionPoint.BEFORE_MAIN, GlslParser.parseExpression("uniform vec4 AstroShipLight;"));
		var body = tree.mainFunction().orElseThrow().getBody();
		body.add(GlslParser.parseExpression("vec3 astroFacing = normalize(inverse(NormalMat) * (ModelViewMat * vec4(Normal, 0.0)).xyz);"));
		body.add(GlslParser.parseExpression("vec3 astroLamps = minecraft_sample_lightmap(Sampler2, ivec2(UV2.x, 136)).rgb * block_brightness(astroFacing);"));
		body.add(GlslParser.parseExpression("vec3 astroStar = AstroShipLight.rgb * max(dot(astroFacing, AstroShipSun.xyz), 0.0);"));
		body.add(GlslParser.parseExpression("vertexColor.rgb = mix(vertexColor.rgb, Color.rgb * (astroLamps + astroStar + vec3(AstroShipLight.a)), AstroShipSun.w);"));
	}
}
