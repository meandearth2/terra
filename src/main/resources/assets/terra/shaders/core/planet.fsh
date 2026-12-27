#version 150
uniform sampler2D Sampler0, Sampler1, Sampler2, Sampler3;
uniform vec3 Fwd, Rgt, Upv, Center, SunDir, Trans;
uniform vec4 AirIn, AirOut, Flags; // Flags: mode (0 sky, 1 planet, 2 star), bump, earth, rings
uniform float Spin, PixelAngle;
in vec2 ndc;
out vec4 fragColor;
const float PI = 3.14159265;

float hash(vec3 p) { return fract(sin(dot(p, vec3(127.1, 311.7, 74.7))) * 43758.5453); }

vec4 map(sampler2D s, vec2 uv, float foot) {
    float lod = log2(max(foot * float(textureSize(s, 0).x) / (2.0 * PI), 1.0));
    return textureLod(s, uv, lod);
}

// wide, soft day to night falloff
float daylight(float s) { return pow(clamp((s + 0.2) / 1.1, 0.0, 1.0), 0.9); }
// light scattered by the air: thicker and paler toward the edge, grey-green at dusk
vec3 scatter(float edge, float s) {
    vec3 c = mix(AirIn.rgb * AirIn.a, AirOut.rgb * AirOut.a, edge);
    float dusk = 1.0 - smoothstep(0.0, 0.55, s);
    c = mix(c, vec3(dot(c, vec3(0.3, 0.55, 0.15))) * vec3(0.95, 1.05, 1.0), dusk * 0.6);
    return c * daylight(s + 0.05);
}

void main() {
    vec3 d = normalize(Fwd + ndc.x * Rgt + ndc.y * Upv);
    if (Flags.x < 0.5) { // black sky with faint stars fixed to directions
        vec3 g = d * 260.0, cell = floor(g);
        float h = hash(cell);
        float s = h > 0.985 ? smoothstep(0.3, 0.05, length(fract(g) - 0.5)) * (h - 0.985) * 55.0 : 0.0;
        fragColor = vec4(vec3(s), 1.0);
        return;
    }
    float b = dot(d, Center);
    vec3 off = d * b - Center;       // from the middle to the closest point of the ray
    float r = length(off);
    float px = PixelAngle * max(b, 0.0); // one pixel, in planet radii

    if (Flags.x > 1.5) { // star
        float disc = b > 0.0 ? smoothstep(1.0 + px, 1.0 - px, r) : 0.0;
        float glow = b > 0.0 ? pow(max(0.0, 1.0 - (r - 1.0) / 3.0), 4.0) * 0.7 : 0.0;
        fragColor = vec4(mix(AirIn.rgb, vec3(1.0), disc * 0.7), max(disc, glow));
        return;
    }

    vec3 col = vec3(0.0);
    float alpha = 0.0, hitT = 1e20;
    float cover = b > 0.0 ? clamp((1.0 - r) / max(px, 1e-6) + 0.5, 0.0, 1.0) : 0.0;
    if (cover > 0.0) {
        hitT = b - sqrt(max(1.0 - r * r, 0.0));
        vec3 n = normalize(d * hitT - Center);
        float mu = max(dot(n, -d), 0.0);
        float foot = PixelAngle * max(hitT, 0.0) / max(mu, 0.15);
        float lat = acos(clamp(n.y, -1.0, 1.0)) / PI;
        vec2 uv = vec2(fract(atan(n.x, n.z) / (2.0 * PI) + 0.5 + Spin), lat);
        col = map(Sampler0, uv, foot).rgb;

        float sun = dot(n, SunDir);
        if (Flags.y > 0.0) { // relief (Flags.y is the Bump node Distance) from the height map
            vec3 east = normalize(vec3(n.z, 0.0, -n.x) + vec3(1e-5, 0.0, 0.0)), north = cross(n, east);
            float e = max(1.0 / float(textureSize(Sampler2, 0).x), foot / (2.0 * PI));
            // Blender reads the bump image as sRGB, so heights are converted to linear first
            float h = pow(map(Sampler2, uv, foot).r, 2.2);
            float hx = pow(map(Sampler2, uv + vec2(e, 0.0), foot).r, 2.2) - h;
            float hy = pow(map(Sampler2, uv - vec2(0.0, 2.0 * e), foot).r, 2.2) - h;
            vec3 bn = normalize(n - (east * hx + north * hy) * Flags.y / (e * 2.0 * PI));
            sun = dot(bn, SunDir) * smoothstep(-0.1, 0.15, sun);
        }
        float light = daylight(sun);
        if (AirOut.a == 0.0) { // bare rock: flat looking disc with a crisp terminator, like the rough metal in Blender
            light = pow(clamp(sun, 0.0, 1.0), 0.35) * smoothstep(-0.02, 0.1, dot(n, SunDir));
            col *= 1.1;
        }
        float cloud = map(Sampler1, vec2(fract(uv.x + Spin * 0.15), lat), foot).r;
        col = mix(col, vec3(0.95, 0.96, 0.97), cloud);
        float edge = pow(1.0 - mu, 2.2);
        col = col * mix(Trans, Trans * 0.3, edge) * (0.012 + 0.988 * light) + scatter(edge, dot(n, SunDir));
        if (Flags.z > 0.5) { // Earth: sun glint on water and aurora at night
            float sea = 1.0 - step(0.03, abs(map(Sampler2, uv, foot).r - 92.0 / 255.0));
            vec3 h = normalize(SunDir - d);
            col += vec3(1.0, 0.93, 0.8) * pow(max(dot(n, h), 0.0), 40.0) * 0.12 * sea * (1.0 - cloud) * light;
            col += vec3(0.15, 0.9, 0.45) * map(Sampler3, uv, foot).r * (1.0 - smoothstep(-0.2, 0.1, sun)) * 0.3;
        }
        alpha = cover;
    }
    if (AirOut.a > 0.0 && b > 0.0 && r > 1.0 - px && r < 1.025) { // the air continues past the edge and fades out
        vec3 n = off / r;
        float lit = dot(n, SunDir);
        float a = smoothstep(1.025, 1.0, r) * daylight(lit + 0.1) * (1.0 - alpha);
        if (a > 0.0) {
            col = (col * alpha + scatter(1.0, lit) * a) / (alpha + a);
            alpha += a;
        }
    }
    if (Flags.w > 0.5) { // rings, tilted 20 degrees
        vec3 axis = normalize(vec3(0.0, 0.94, 0.34));
        float den = dot(d, axis);
        if (abs(den) > 1e-4) {
            float t = dot(Center, axis) / den;
            vec3 p = d * t - Center;
            float rr = length(p);
            if (t > 0.0 && t < hitT && rr > 1.24 && rr < 2.27 && !(rr > 1.95 && rr < 2.02)) {
                float along = dot(p, SunDir);
                float shade = along < 0.0 && length(p - SunDir * along) < 1.0 ? 0.15 : 1.0;
                vec3 ring = mix(vec3(0.80, 0.72, 0.55), vec3(0.54, 0.48, 0.38), 0.5 + 0.5 * sin(rr * 70.0)) * shade;
                float a = 0.82;
                float total = a + alpha * (1.0 - a);
                col = (ring * a + col * alpha * (1.0 - a)) / total;
                alpha = total;
            }
        }
    }
    fragColor = vec4(col, alpha);
}
