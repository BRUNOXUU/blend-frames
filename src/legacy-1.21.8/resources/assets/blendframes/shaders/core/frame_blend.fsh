#version 150

// 1.21.6 - 1.21.8 create an OpenGL 3.2 context, so GLSL 150 like vanilla.
// PrevFromMid / CurFromMid map a pixel of the in-between camera (ndc, 1) to where the same view
// direction landed in the previous / current real frame (homogeneous ndc).
// Params: x = reprojection on, y = scene copy (after the hand) valid, z = hand depth valid.
layout(std140) uniform ReprojectInfo {
    mat4 PrevFromMid;
    mat4 CurFromMid;
    vec4 Params;
} reprojectInfo;

uniform sampler2D PrevFinal;  // previous real frame as shown (with HUD)
uniform sampler2D CurFinal;   // current real frame as shown (with HUD)
uniform sampler2D PrevWorld;  // previous frame, world only (before hand/HUD)
uniform sampler2D CurWorld;   // current frame, world only (before hand/HUD)
uniform sampler2D CurScene;   // current frame after the hand, before the GUI
uniform sampler2D HandDepth;  // depth after the hand pass: below 1 (the clear value on 1.21.x) only on the hand

in vec2 texCoord;

out vec4 fragColor;

bool reproject(mat4 fromMid, vec2 ndc, out vec2 uv) {
    vec3 p = mat3(fromMid) * vec3(ndc, 1.0);
    if (p.z <= 1e-6) {
        uv = vec2(0.0);
        return false;
    }
    uv = (p.xy / p.z) * 0.5 + 0.5;
    return all(greaterThanEqual(uv, vec2(0.0))) && all(lessThanEqual(uv, vec2(1.0)));
}

float maxComponent(vec3 v) {
    return max(v.x, max(v.y, v.z));
}

void main() {
    vec3 curFinal = texture(CurFinal, texCoord).rgb;

    if (reprojectInfo.Params.x < 0.5) {
        // Plain frame blending.
        vec3 prevFinal = texture(PrevFinal, texCoord).rgb;
        fragColor = vec4(mix(prevFinal, curFinal, 0.5), 1.0);
        return;
    }

    // The hand: exact mask from the hand depth pass. Shown as rendered, never warped.
    if (reprojectInfo.Params.z > 0.5 && texture(HandDepth, texCoord).r < 1.0) {
        fragColor = vec4(curFinal, 1.0);
        return;
    }

    vec2 ndc = texCoord * 2.0 - 1.0;
    vec2 uvPrev;
    vec2 uvCur;
    bool inPrev = reproject(reprojectInfo.PrevFromMid, ndc, uvPrev);
    bool inCur = reproject(reprojectInfo.CurFromMid, ndc, uvCur);

    vec3 curWorldHere = texture(CurWorld, texCoord).rgb;
    vec3 world;
    if (inPrev && inCur) {
        world = mix(texture(PrevWorld, uvPrev).rgb, texture(CurWorld, uvCur).rgb, 0.5);
    } else if (inCur) {
        world = texture(CurWorld, uvCur).rgb;
    } else if (inPrev) {
        world = texture(PrevWorld, uvPrev).rgb;
    } else {
        world = curWorldHere;
    }

    // HUD and menus stay where they are: they are whatever the final image adds on top of the
    // scene (world + hand).
    vec3 base = reprojectInfo.Params.y > 0.5 ? texture(CurScene, texCoord).rgb : curWorldHere;
    vec3 overlay = curFinal - base;
    float strength = maxComponent(abs(overlay));
    vec3 result;
    if (strength < 0.004) {
        result = world;  // pure world pixel
    } else if (maxComponent(overlay) <= 0.004 && strength < 0.35) {
        // Mild darkening on top of the world (vignette): keep the same ratio.
        vec3 ratio = clamp(curFinal / max(base, vec3(0.004)), 0.0, 1.0);
        result = world * ratio;
    } else {
        result = curFinal;  // opaque HUD / GUI
    }
    fragColor = vec4(result, 1.0);
}
