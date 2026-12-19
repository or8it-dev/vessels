// One small full-screen shader shared by every Vessels effect.
// Mode 0: tinted, pulsing vignette   (Blood Hunt)
// Mode 1: heat haze + warm glow       (Flame breath)
// Mode 2: radial chromatic burst      (Space blink, Oceans dash)
// Mode 3: soft white-gold bloom flash (Divine Light)
// Intensity is driven from Kotlin (0 = off); Tint is the effect colour.

uniform sampler2D DiffuseSampler0;
uniform float VeilRenderTime;
uniform float Intensity;
uniform vec3 Tint;
uniform int Mode;

in vec2 texCoord;
out vec4 fragColor;

void main() {
    vec2 uv = texCoord;
    vec2 d = uv - vec2(0.5);
    float r = length(d);
    float k = clamp(Intensity, 0.0, 1.0);

    if (Mode == 1) {
        // vertical ripple that grows towards the screen edges
        float edge = smoothstep(0.15, 0.85, r);
        uv.x += sin(uv.y * 38.0 + VeilRenderTime * 9.0) * 0.006 * k * (0.35 + edge);
        uv.y += cos(uv.x * 30.0 + VeilRenderTime * 7.0) * 0.004 * k * edge;
    } else if (Mode == 2) {
        uv = vec2(0.5) + d * (1.0 - 0.03 * k * smoothstep(0.0, 0.7, r));
    } else if (Mode == 5) {
        // underwater-style wobble
        uv.x += sin(uv.y * 24.0 + VeilRenderTime * 4.0) * 0.005 * k;
        uv.y += cos(uv.x * 20.0 + VeilRenderTime * 3.0) * 0.005 * k;
    } else if (Mode == 6) {
        // shake
        uv += vec2(sin(VeilRenderTime * 70.0), cos(VeilRenderTime * 61.0)) * 0.006 * k;
    } else if (Mode == 7) {
        // swirl towards the centre
        float ang = k * 0.22 * (1.0 - smoothstep(0.0, 0.7, r));
        float cs = cos(ang); float sn = sin(ang);
        uv = vec2(0.5) + mat2(cs, -sn, sn, cs) * d * (1.0 - 0.05 * k * (1.0 - r));
    }

    vec3 col;
    if (Mode == 2) {
        float shift = 0.012 * k * smoothstep(0.05, 0.75, r);
        col = vec3(
            texture(DiffuseSampler0, uv + normalize(d + 1e-5) * shift).r,
            texture(DiffuseSampler0, uv).g,
            texture(DiffuseSampler0, uv - normalize(d + 1e-5) * shift).b);
    } else {
        col = texture(DiffuseSampler0, uv).rgb;
    }

    if (Mode == 0) {
        float pulse = 0.82 + 0.18 * sin(VeilRenderTime * 5.0);
        float vig = smoothstep(0.25, 0.95, r) * pulse;
        float lum = dot(col, vec3(0.299, 0.587, 0.114));
        col = mix(col, mix(vec3(lum), col, 0.65), k);            // slight desaturation
        col = mix(col, Tint, vig * 0.75 * k);
        col += Tint * 0.06 * k;
    } else if (Mode == 1) {
        float vig = smoothstep(0.35, 1.0, r);
        col = mix(col, col * (vec3(1.0) + Tint * 0.45) + Tint * 0.05, k);
        col += Tint * vig * 0.35 * k;
    } else if (Mode == 3) {
        float lum = dot(col, vec3(0.299, 0.587, 0.114));
        float bloom = smoothstep(0.55, 1.0, lum);
        col += Tint * (0.25 + bloom * 0.8) * k;
        col = mix(col, vec3(1.0), 0.35 * k * (1.0 - smoothstep(0.0, 0.8, r)));
    }

    if (Mode == 4) {
        // Sanctuary: rotating golden rays that fade in towards the edges, and a gentle bloom.
        float angle = atan(d.y, d.x);
        float rays = 0.5 + 0.5 * sin(angle * 9.0 + VeilRenderTime * 0.7);
        float rays2 = 0.5 + 0.5 * sin(angle * 5.0 - VeilRenderTime * 0.45);
        float edge = smoothstep(0.15, 0.95, r);
        float lum = dot(col, vec3(0.299, 0.587, 0.114));
        col += Tint * k * (0.06 + 0.30 * rays * rays2 * edge);
        col += Tint * smoothstep(0.6, 1.0, lum) * 0.25 * k;
        col = mix(col, vec3(1.0, 0.96, 0.82), 0.10 * k * (1.0 - r));
    } else if (Mode == 5) {
        float c1 = sin((uv.x + uv.y) * 40.0 + VeilRenderTime * 3.0);
        float c2 = sin((uv.x - uv.y) * 34.0 - VeilRenderTime * 2.3);
        float caustic = pow(clamp(0.5 + 0.5 * c1 * c2, 0.0, 1.0), 4.0);
        col = mix(col, col * vec3(0.7, 0.9, 1.1) + Tint * 0.12, 0.6 * k);
        col += Tint * caustic * 0.35 * k;
    } else if (Mode == 6) {
        float lum = dot(col, vec3(0.299, 0.587, 0.114));
        col = mix(col, vec3(lum) * 0.8 + Tint * 0.1, 0.35 * k);
        col *= 1.0 - 0.35 * k * smoothstep(0.3, 1.0, r);
    } else if (Mode == 7) {
        float vig = smoothstep(0.2, 0.95, r);
        col = mix(col, vec3(1.0) - col, 0.22 * k * (1.0 - vig));
        col = mix(col, Tint * 0.7, vig * 0.55 * k);
    }

    fragColor = vec4(col, 1.0);
}
