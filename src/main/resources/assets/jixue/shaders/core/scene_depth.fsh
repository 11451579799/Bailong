#version 330
#extension GL_ARB_separate_shader_objects : require
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:fog.glsl>

uniform sampler2D SceneDepth;
layout(location = 0) in float distanceSphere;
layout(location = 1) in float distanceCylinder;
layout(location = 2) in vec4 tint;
layout(location = 0) out vec4 result;

void main() {
    // Super Resolution upscales color only. Sample the original reverse-Z viewport.
    vec2 pixel = (TextureMat * vec4(gl_FragCoord.xy, 0.0, 1.0)).xy;
    float scene = texelFetch(SceneDepth, ivec2(pixel), 0).r;
    if (gl_FragCoord.z < scene) discard;
    float fog = total_fog_value(distanceSphere, distanceCylinder, FogEnvironmentalStart,
            FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd);
    result = tint * (1.0 - fog);
}
