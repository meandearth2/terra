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

// rows of the ring strip: colour, (opacity, lit, backlit), unlit side, F ring
vec3 ring(float u, float row, float foot) {
    return textureLod(Sampler2, vec2(u, (row + 0.5) / 4.0), clamp(log2(max(foot * 2048.0 / 1.217, 1.0)), 0.0, 5.0)).rgb;
}

vec3 toLinear(vec3 c) { return pow(c, vec3(2.2)); }
vec3 toScreen(vec3 c) { return pow(clamp(c, 0.0, 1.0), vec3(1.0 / 2.2)); } // Blender "Standard" view

void main() {
    vec3 d = normalize(Fwd + ndc.x * Rgt + ndc.y * Upv);
    if (Flags.x < 0.5) { // black sky with faint stars fixed to directions
        vec3 g = d * 260.0, cell = floor(g);
        float h = hash(cell);
        float s = h > 0.985 ? smoothstep(0.3, 0.05, length(fract(g) - 0.5)) * (h - 0.985) * 55.0 : 0.0;
        fragColor = vec4(vec3(s), 1.0);
        return;
    }
    vec3 C = Center, S = SunDir;
    if (Flags.w > 0.5) { // Saturn: work in its own tilted, slightly squashed frame
        vec3 axis = vec3(0.0, 0.894, 0.448), side = vec3(1.0, 0.0, 0.0);
        mat3 M = transpose(mat3(side, axis / 0.902, cross(side, axis)));
        d = normalize(M * d);
        C = M * C;
        S = normalize(M * S);
    }
    float b = dot(d, C);
    vec3 off = d * b - C;       // from the middle to the closest point of the ray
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
        vec3 n = normalize(d * hitT - C);
        float mu = max(dot(n, -d), 0.0);
        float foot = PixelAngle * max(hitT, 0.0) / max(mu, 0.15);
        float lat = acos(clamp(n.y, -1.0, 1.0)) / PI;
        vec2 uv = vec2(fract(atan(n.x, n.z) / (2.0 * PI) + 0.5 + Spin), lat);
        col = map(Sampler0, uv, foot).rgb;

        float sun = dot(n, S);
        if (Flags.y > 0.0) { // relief (Flags.y is the Bump node Distance) from the height map
            vec3 east = normalize(vec3(n.z, 0.0, -n.x) + vec3(1e-5, 0.0, 0.0)), north = cross(n, east);
            float e = max(1.0 / float(textureSize(Sampler2, 0).x), foot / (2.0 * PI));
            // Blender reads the bump image as sRGB, so heights are converted to linear first
            float h = pow(map(Sampler2, uv, foot).r, 2.2);
            float hx = pow(map(Sampler2, uv + vec2(e, 0.0), foot).r, 2.2) - h;
            float hy = pow(map(Sampler2, uv - vec2(0.0, 2.0 * e), foot).r, 2.2) - h;
            vec3 bn = normalize(n - (east * hx + north * hy) * Flags.y / (e * 2.0 * PI));
            sun = dot(bn, S) * smoothstep(-0.1, 0.15, sun);
        }
        float light = daylight(sun);
        if (Flags.w > 0.5) { // shadow of the rings on the planet
            vec3 hp = d * hitT - C;
            float ts = -hp.y / S.y;
            float u = (length((hp + S * ts).xz) - 1.217) / 1.217;
            if (ts > 0.0 && u > 0.0 && u < 1.0) light *= 1.0 - 0.8 * ring(u, 1.0, foot).r;
        }
        if (Flags.w > 0.5) light = 1.12 * pow(clamp(sun, 0.0, 1.0), 0.65);
        if (Flags.w > 0.5) light = pow(clamp(sun, 0.0, 1.0), 0.65);
        if (AirOut.a == 0.0) { // bare rock: flat looking disc with a crisp terminator, like the rough metal in Blender
            light = pow(clamp(sun, 0.0, 1.0), 0.35) * smoothstep(-0.02, 0.1, dot(n, S));
            col *= 1.1;
        }
        float cloud = map(Sampler1, vec2(fract(uv.x + Spin * 0.15), lat), foot).r;
        col = mix(col, vec3(0.95, 0.96, 0.97), cloud);
        float edge = pow(1.0 - mu, 2.2);
        col = col * mix(Trans, Trans * 0.3, edge) * (0.012 + 0.988 * light) + scatter(edge, dot(n, S));
        if (Flags.w > 0.5) { // Saturn: Gas Giant Shader under the 5.0 Sun, limb factor mu^0.32
            float shade = 1.0;
            vec3 hp = d * hitT - C;
            float ts = -hp.y / S.y, u = (length((hp + S * ts).xz) - 1.217) / 1.217;
            if (ts > 0.0 && u > 0.0 && u < 1.0) shade = 1.0 - 0.8 * ring(u, 1.0, foot).r;
            vec3 map0 = toLinear(map(Sampler0, uv, foot).rgb);
            float amount = 1.6 * max(dot(n, S), 0.0) * pow(mu, 0.32) * shade;
            col = toScreen(map0 * amount + vec3(0.0008)) + AirOut.rgb * pow(1.0 - mu, 3.0) * AirOut.a * max(dot(n, S), 0.0);
        }
        if (Flags.z > 0.5) { // Earth: sun glint on water and aurora at night
            float sea = 1.0 - step(0.03, abs(map(Sampler2, uv, foot).r - 92.0 / 255.0));
            vec3 h = normalize(S - d);
            col += vec3(1.0, 0.93, 0.8) * pow(max(dot(n, h), 0.0), 40.0) * 0.12 * sea * (1.0 - cloud) * light;
            col += vec3(0.15, 0.9, 0.45) * map(Sampler3, uv, foot).r * (1.0 - smoothstep(-0.2, 0.1, sun)) * 0.3;
        }
        alpha = cover;
    }
    if (AirOut.a > 0.0 && b > 0.0 && r > 1.0 - px && r < 1.025) { // the air continues past the edge and fades out
        vec3 n = off / r;
        float lit = dot(n, S);
        float a = smoothstep(1.025, 1.0, r) * daylight(lit + 0.1) * (1.0 - alpha);
        if (a > 0.0) {
            col = (col * alpha + scatter(1.0, lit) * a) / (alpha + a);
            alpha += a;
        }
    }
    if (Flags.w > 0.5 && abs(d.y) > 1e-4) { // rings, with the sizes from the FBX model
        float t = C.y / d.y;
        vec3 p = d * t - C;
        float rr = length(p.xz), foot = PixelAngle * max(t, 0.0) / max(abs(d.y), 0.15);
        vec3 c = vec3(0.6);
        float a = 0.0;
        bool lit = (-d.y > 0.0) == (S.y > 0.0);
        float toSun = max(dot(d, S), 0.0), forward = smoothstep(0.2, 0.95, toSun);
        if (rr > 1.217 && rr < 2.40) { // main rings: the Rings BSDF inputs
            float u = (rr - 1.217) / 1.217;
            vec3 data = ring(u, 1.0, foot), colour = ring(u, 0.0, foot);
            // unlit side colour is (1, 0.69, 0.44) in linear light
            // Rings BSDF: hue and saturation from the colour map, brightness from the scatter maps
            vec3 tintc = toLinear(colour);
            if (!lit) tintc *= vec3(1.0, 0.69, 0.44);
            tintc /= max(max(tintc.r, tintc.g), max(tintc.b, 1e-4));
            float back = toLinear(vec3(data.g)).r, fwd = toLinear(vec3(data.b)).r;
            float value = lit ? 0.5 * fwd + 0.25 * back
                              : 0.5 * back * toLinear(ring(u, 2.0, foot)).r + 0.2 * back;
            value += fwd * 5.0 * pow(toSun, 5.0); // strong forward scattering toward the Sun
            c = toScreen(tintc * value * 1.59 * max(abs(S.y), 0.25));
            a = data.r;
        } else if (rr > 2.42 && rr < 2.44) { // F ring
            a = ring((rr - 2.42) / 0.02, 3.0, 0.0).r * (0.3 + 0.6 * forward);
            c = mix(vec3(0.55), vec3(0.75, 0.78, 1.0), forward);
        } else if (rr > 1.131 && rr < 1.217) { // D ring: thin faint lines
            a = 0.04 * (0.6 + 0.4 * sin(rr * 900.0));
        }
        if (a > 0.0 && t > 0.0 && t < hitT) {
            if (hitT < 1e19 && lit) c = mix(c, col * vec3(1.18, 0.82, 0.68), 0.35 * a); // warm glow over the planet
            if (hitT < 1e19 && lit) c = mix(c, col * vec3(1.18, 0.82, 0.68), 0.35 * a); // warm glow over the planet
            float along = dot(p, S);
            if (along < 0.0 && length(p - S * along) < 1.0) c *= 0.08; // planet's shadow
            float total = a + alpha * (1.0 - a);
            col = (c * a + col * alpha * (1.0 - a)) / total;
            alpha = total;
        }
    }
    if (Flags.w > 0.5 && abs(d.y) > 1e-4) {
        float t = C.y / d.y;
        vec2 p = (d * t - C).xz;
        float rr = length(p), toSun = max(dot(d, S), 0.0);
        if (t > 0.0 && t < hitT && rr > 2.45 && rr < 6.3) {
            float e = pow(textureLod(Sampler3, p * 0.0451 + 0.5, 1.0).r, 0.6);
            float broad = smoothstep(2.45, 3.4, rr) * (1.0 - smoothstep(3.8, 6.3, rr));
            float a = (broad * 0.22 + e * 0.6) * (0.04 + 1.2 * pow(toSun, 6.0) + 2.5 * pow(toSun, 80.0));
            a = min(a, 0.9);
            float total = a + alpha * (1.0 - a);
            col = (vec3(0.55, 0.64, 1.0) * a + col * alpha * (1.0 - a)) / max(total, 1e-5);
            alpha = total;
        }
    }
    if (Flags.w > 0.5 && abs(d.y) > 1e-4) {
        float t = C.y / d.y;
        vec2 p = (d * t - C).xz;
        float rr = length(p), toSun = max(dot(d, S), 0.0);
        if (t > 0.0 && t < hitT && rr > 2.45 && rr < 6.3) {
            float e = pow(textureLod(Sampler3, p * 0.0451 + 0.5, 1.0).r, 0.6);
            float broad = smoothstep(2.45, 3.4, rr) * (1.0 - smoothstep(3.8, 6.3, rr));
            float a = (broad * 0.12 + e * 0.35) * (0.04 + 0.6 * pow(toSun, 6.0) + 2.5 * pow(toSun, 80.0));
            a = min(a, 0.9);
            float total = a + alpha * (1.0 - a);
            col = (vec3(0.55, 0.64, 1.0) * a + col * alpha * (1.0 - a)) / max(total, 1e-5);
            alpha = total;
        }
    }
    fragColor = vec4(col, alpha);
}
