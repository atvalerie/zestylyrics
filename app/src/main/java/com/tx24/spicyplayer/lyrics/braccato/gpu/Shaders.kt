package com.tx24.spicyplayer.lyrics.braccato.gpu

/**
 * The renderer's two programs in GLSL ES 3.00. Both read the target's size from the `Globals`
 * uniform block, bound to [Shaders.GLOBALS_BINDING].
 */
internal object Shaders {
    const val GLOBALS_BLOCK = "Globals"
    const val GLOBALS_BINDING = 0

    const val LINE_PAGES = "linePages"
    const val BLUR_ATLAS = "blurAtlas"
    const val BLUR_SOURCE = "source"

    /**
     * An instanced quad cut out of a texture. Attribute 0 is the shared corner (0 or 1 on each
     * axis), 1 to 6 the fields of [Quad] in order.
     */
    const val QUAD_VERTEX = """#version 300 es
precision highp float;

layout(std140) uniform Globals {
    // The size of what is drawn into, in the units quad rectangles are given in: the canvas in CSS
    // pixels, or the blur atlas in texels.
    vec2 viewport;
};

layout(location = 0) in vec2 corner;
layout(location = 1) in vec4 rect;
layout(location = 2) in vec4 uv;
layout(location = 3) in vec4 unlit;
layout(location = 4) in vec4 lit;
layout(location = 5) in vec4 ramp;
layout(location = 6) in vec4 wave;

// The fragment's position in texels of the texture.
out vec2 vTexel;
flat out vec4 vUnlit;
flat out vec4 vLit;
flat out vec4 vRamp;
flat out vec4 vWave;

void main() {
    vec2 pos = rect.xy + corner * rect.zw;
    vTexel = mix(uv.xy, uv.zw, corner);
    vUnlit = unlit;
    vLit = lit;
    vRamp = ramp;
    vWave = wave;
    // y down to clip space, y up.
    vec2 clip = pos / viewport * 2.0 - 1.0;
    gl_Position = vec4(clip.x, -clip.y, 0.0, 1.0);
}
"""

    /**
     * `wave.z` picks what is read: `layer * 4 + kind`, kind 1 for page coverage to tint, 2 for page
     * texels in their own colours, 3 for the blur atlas; 0 draws a rounded box. `wave.w` is the mip
     * level read from the pages.
     */
    const val QUAD_FRAGMENT = """#version 300 es
precision highp float;
precision highp int;
precision highp sampler2D;
precision highp sampler2DArray;

uniform sampler2DArray linePages;
uniform sampler2D blurAtlas;

in vec2 vTexel;
flat in vec4 vUnlit;
flat in vec4 vLit;
flat in vec4 vRamp;
flat in vec4 vWave;

layout(location = 0) out vec4 fragColor;

void main() {
    if (vWave.z == 0.0) {
        vec2 halfSize = vRamp.xy;
        float radius = vRamp.z;
        vec2 q = abs(vTexel - halfSize) - halfSize + vec2(radius);
        float dist = length(max(q, vec2(0.0))) + min(max(q.x, q.y), 0.0) - radius;
        float inside = clamp(0.5 - dist, 0.0, 1.0);
        float withinBorder = clamp(0.5 - dist - vRamp.w, 0.0, 1.0);
        // lit is the border already over the fill.
        fragColor = mix(vLit, vUnlit, withinBorder) * inside;
        return;
    }
    float layer = floor(vWave.z / 4.0);
    float kind = vWave.z - layer * 4.0;
    vec4 texel;
    if (kind > 2.5) {
        vec2 size = vec2(textureSize(blurAtlas, 0));
        texel = textureLod(blurAtlas, vTexel / size, 0.0);
    } else {
        vec2 size = vec2(textureSize(linePages, 0).xy);
        texel = textureLod(linePages, vec3(vTexel / size, float(int(layer))), vWave.w);
    }

    float ramp = dot(vTexel, vRamp.xy) + vRamp.z;
    if (vRamp.w != 0.0) {
        ramp += vRamp.w * sin(vTexel.x * vWave.x + vWave.y);
    }
    float litAmount = clamp(ramp, 0.0, 1.0);

    // Its own colours (an emoji, the blur atlas), faded with the line.
    if (kind > 1.5) {
        fragColor = texel * mix(vUnlit.a, vLit.a, litAmount);
        return;
    }
    fragColor = mix(vUnlit, vLit, litAmount) * texel.r;
}
"""

    /** One region of the atlas per instance: attribute 1 its rect, 2 its params (sigma, direction). */
    const val BLUR_VERTEX = """#version 300 es
precision highp float;

layout(std140) uniform Globals {
    // The atlas size in texels, which region rectangles are given in.
    vec2 viewport;
};

layout(location = 0) in vec2 corner;
layout(location = 1) in vec4 rect;
layout(location = 2) in vec4 params;

flat out vec4 vRect;
flat out vec4 vParams;

void main() {
    vec2 pos = rect.xy + corner * rect.zw;
    // Atlas texels to clip space; the atlas's rows run bottom up, like clip space.
    vec2 clip = pos / viewport * 2.0 - 1.0;
    gl_Position = vec4(clip, 0.0, 1.0);
    vRect = rect;
    vParams = params;
}
"""

    /**
     * One direction of a Gaussian blur, reading texels exactly and only from inside the region, so
     * regions packed side by side never bleed into one another.
     */
    const val BLUR_FRAGMENT = """#version 300 es
precision highp float;
precision highp int;
precision highp sampler2D;

uniform sampler2D source;

flat in vec4 vRect;
flat in vec4 vParams;

layout(location = 0) out vec4 fragColor;

// Beyond three sigma the weight is below 1%, and sigma is at most 3 texels here.
const int MAX_REACH = 12;

void main() {
    float sigma = max(vParams.x, 0.01);
    ivec2 dir = ivec2(int(vParams.y), int(vParams.z));
    ivec2 here = ivec2(gl_FragCoord.xy);
    ivec2 low = ivec2(vRect.xy);
    ivec2 high = ivec2(vRect.xy + vRect.zw) - ivec2(1, 1);
    int reach = min(int(ceil(3.0 * sigma)), MAX_REACH);
    vec4 sum = vec4(0.0);
    float total = 0.0;
    for (int k = -MAX_REACH; k <= MAX_REACH; k++) {
        if (k < -reach || k > reach) {
            continue;
        }
        ivec2 at = here + dir * k;
        float weight = exp(-float(k * k) / (2.0 * sigma * sigma));
        total += weight;
        // Outside the region counts as empty.
        if (all(greaterThanEqual(at, low)) && all(lessThanEqual(at, high))) {
            sum += weight * texelFetch(source, at, 0);
        }
    }
    fragColor = sum / total;
}
"""

    /** A full-canvas quad with no attributes, for the edge fade. */
    const val FADE_VERTEX = """#version 300 es
void main() {
    vec2 p = vec2(float(gl_VertexID & 1), float(gl_VertexID >> 1));
    gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
}
"""

    /** Alpha that the canvas is multiplied by: ramps in over the top stops and out over the bottom ones (pixels from the top). */
    const val FADE_FRAGMENT = """#version 300 es
precision highp float;
uniform vec4 uStops;
uniform float uHeight;
out vec4 fragColor;
void main() {
    float y = uHeight - gl_FragCoord.y;
    float top = clamp((y - uStops.x) / max(uStops.y - uStops.x, 0.001), 0.0, 1.0);
    float bottom = clamp((uStops.w - y) / max(uStops.w - uStops.z, 0.001), 0.0, 1.0);
    fragColor = vec4(0.0, 0.0, 0.0, top * bottom);
}
"""
}
