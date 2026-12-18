#version 150

uniform sampler2D DiffuseSampler;
in vec2 texCoord;
out vec4 fragColor;

float luma(vec3 color) {
    return dot(color, vec3(0.299, 0.587, 0.114));
}

float brightness(vec2 uv) {
    return luma(texture(DiffuseSampler, uv).rgb);
}

// 沿边缘找台阶两端，返回距当前像素的距离和亮度偏差。
vec2 endpoint(vec2 origin, vec2 stepUV, float mid, float threshold) {
    const float steps[5] = float[5](1.0, 2.0, 3.5, 6.0, 10.0);
    for (int i = 0; i < 5; ++i) {
        float delta = brightness(origin + stepUV * steps[i]) - mid;
        if (abs(delta) >= threshold) return vec2(steps[i], delta);
    }
    return vec2(14.0, 0.0);
}

void main() {
    vec2 pixel = 1.0 / vec2(textureSize(DiffuseSampler, 0));
    vec2 dx = vec2(pixel.x, 0.0);
    vec2 dy = vec2(0.0, pixel.y);
    vec4 center = texture(DiffuseSampler, texCoord);
    float m = luma(center.rgb);
    float n = brightness(texCoord + dy);
    float s = brightness(texCoord - dy);
    float e = brightness(texCoord + dx);
    float w = brightness(texCoord - dx);
    float high = max(m, max(max(n, s), max(e, w)));
    float low = min(m, min(min(n, s), min(e, w)));
    float contrast = high - low;
    if (contrast < max(0.04, high * 0.125)) {
        fragColor = center;
        return;
    }

    float nw = brightness(texCoord + dy - dx);
    float ne = brightness(texCoord + dy + dx);
    float sw = brightness(texCoord - dy - dx);
    float se = brightness(texCoord - dy + dx);
    float acrossY = abs(nw + sw - 2.0*w) + 2.0*abs(n + s - 2.0*m) + abs(ne + se - 2.0*e);
    float acrossX = abs(nw + ne - 2.0*n) + 2.0*abs(w + e - 2.0*m) + abs(sw + se - 2.0*s);
    bool horizontal = acrossY >= acrossX;
    vec2 tangent = horizontal ? dx : dy;
    vec2 normal = horizontal ? dy : dx;
    float plus = horizontal ? n : e;
    float minus = horizontal ? s : w;
    if (abs(minus - m) > abs(plus - m)) {
        normal = -normal;
        plus = minus;
    }

    float mid = (m + plus) * 0.5;
    float threshold = abs(m - plus) * 0.25;
    vec2 origin = texCoord + normal * 0.5;
    vec2 a = endpoint(origin, -tangent, mid, threshold);
    vec2 b = endpoint(origin, tangent, mid, threshold);
    vec2 nearest = a.x < b.x ? a : b;
    float edge = (m - mid) * nearest.y < 0.0 ? 0.5 - nearest.x / (a.x + b.x) : 0.0;
    float mean = (2.0 * (n + s + e + w) + nw + ne + sw + se) / 12.0;
    float subpixel = smoothstep(0.0, 1.0, abs(mean - m) / contrast);
    float shift = max(edge, 0.5 * subpixel * subpixel);
    fragColor = vec4(texture(DiffuseSampler, texCoord + normal * shift).rgb, center.a);
}
