package dev.riftlight.client;

import dev.riftlight.RiftKind;

/**
 * A low-resolution pixel canvas. Angles and depth are cached on resize. The same field keeps
 * flowing under the opening, wait and reveal masks, so there is no fixed-length loading movie.
 */
final class RiftField {
    private static final float TAU = 6.2831853f;
    private static final float[] SIN = new float[4096];
    private static final int[] BLUE = ramp(0x020520, 0x051562, 0x0a42c7, 0x107dfa, 0x35c4ff, 0xa3faff, 0xf5ffff);
    private static final int[] PURPLE = ramp(0x09031d, 0x270868, 0x6326cb, 0x9a4ff9, 0xde91ff, 0xffd8fe, 0xfffaff);
    private static final int[] DARK_BLUE = ramp(0x01010a, 0x030625, 0x091866, 0x124bca, 0x0aabff, 0x77edff, 0xeaffff);
    private static final int[] DARK_PURPLE = ramp(0x03010a, 0x110426, 0x42086d, 0x8420d4, 0xc462fe, 0xffb4f9, 0xfffaff);
    // Hand-shaped fracture running from top to bottom. Intermediate bends fracture again at pixel scale.
    private static final int[] RIDGE = {11, 1, -9, -4, 7, 2, -3, -13, -7, 1, 13, 4, -5, -2, -12, -3, 11};
    static {
        for (int i = 0; i < SIN.length; i++) SIN[i] = (float) Math.sin(i * TAU / SIN.length);
    }

    final int width, height;
    private final int[] pixels, left, right;
    private final float[] radius, angle, depth;
    private int[] ink;

    RiftField(int width, int height) {
        this.width = width;
        this.height = height;
        pixels = new int[width * height];
        left = new int[height];
        right = new int[height];
        radius = new float[pixels.length];
        angle = new float[pixels.length];
        depth = new float[pixels.length];
        for (int y = 0, i = 0; y < height; y++) {
            for (int x = 0; x < width; x++, i++) {
                double u = x + 0.5 - width * 0.5, v = y + 0.5 - height * 0.5;
                radius[i] = (float) (Math.hypot(u, v) * 2 / height);
                angle[i] = (float) Math.atan2(v, u) / TAU;
                depth[i] = (float) Math.log(0.09 + radius[i]);
            }
        }
    }

    /** NativeImage ABGR. Opening runs 0..1, cancellation reuses it backwards, reveal cuts out the centre. */
    int[] paint(RiftKind kind, float seconds, float progress, boolean reveal) {
        boolean hole = kind.pulls, random = kind.randomOffset;
        ink = hole ? (random ? DARK_PURPLE : DARK_BLUE) : (random ? PURPLE : BLUE);
        float reach = smooth(progress / (reveal ? 0.10f : 0.225f)) * 1.06f;
        float grow = smooth((progress - (reveal ? 0.045f : 0.205f)) / (reveal ? 0.955f : 0.795f));
        float bend = 1 - grow;
        float energy = smooth(progress * 10) * smooth((1 - progress) * 9);
        // The untouched world stays fully transparent. Only the local glow and arcs overlap it.
        for (int y = 0, i = 0; y < height; y++) {
            float v = (y + 0.5f) / height, fromCenter = Math.abs(2 * v - 1);
            float tip = clamp((reach - fromCenter) * 10);
            float s = v * (RIDGE.length - 1);
            int n = (int) s;
            float curve = RIDGE[n] + (RIDGE[n + 1] - RIDGE[n]) * (s - n);
            float jitter = noise(y, 13) * 1.5f + wave(v * 9 + seconds) * 2 + wave(23 * v - seconds * 2);
            float shift = random && noise(y / 3, (int) (seconds * 8)) > 0.91f ? 6 * noise(y, 92) : 0;
            float center = width * 0.5f + (curve + jitter + shift) * bend;
            float flare = (1 - fromCenter) * 0.19f + wave(5 * v - seconds) * 0.033f;
            float half = (width * 0.5f + 3) * grow * (1 + flare * bend) + (1 + 3 * grow) * tip;
            float split = (7 * wave(3 * v + seconds * 0.6f) + jitter) * grow * bend * 3;
            left[y] = (int) (center - half + split);
            right[y] = (int) (center + half - split);
            if (reach < fromCenter) {
                left[y] = width;
                right[y] = -1;
            }
            int lip = 1 + (int) (tip * (1.5f + wave(6 * v - seconds * 1.8f) * 0.75f));
            for (int x = 0; x < width; x++, i++) {
                int distance = Math.max(left[y] - x, x - right[y]);
                boolean inside = distance <= 0;
                int d = Math.abs(distance);
                if (tip > 0 && d < lip + 22 && energy > 0) {
                    float glow = clamp(1 - (d - lip) / 22f);
                    float hot = d < lip ? 1 : d < lip + 2 ? 0.78f : 0.35f + 0.22f * glow;
                    int base = inside != reveal ? tunnel(i, seconds, hole, random) : 0;
                    float intensity = (d < lip + 2 ? 1 : 0.83f * glow * glow) * tip * energy;
                    pixels[i] = over(base, color(hot), intensity);
                } else {
                    pixels[i] = inside != reveal ? tunnel(i, seconds, hole, random) : 0;
                }
            }
        }
        sparks(seconds, hole, random, reveal);
        if (energy > 0) fracture(seconds, energy, grow);
        return pixels;
    }

    private int tunnel(int i, float time, boolean hole, boolean random) {
        float r = radius[i], a = angle[i], z = depth[i];
        float spin = random ? -1 : 1;
        float turn = a + spin * (time * (random ? 0.063f : 0.037f) + z * (hole ? 0.18f : 0.062f));
        float fog = wave(3 * turn + z * 0.43f) + 0.52f * wave(7 * turn - z * 0.72f - time * 0.11f)
                + 0.29f * wave(13 * turn + z + time * 0.17f);
        float flow = z + 0.072f * fog + (hole ? 0.43f : -0.56f) * time;
        float band = wave(2.1f * flow + 0.16f * wave(4 * turn)) + 0.55f * wave(5.3f * flow + turn * 4);
        float rays = wave(26 * turn + 0.12f * band) * wave(17 * turn) + 0.33f * wave(77 * turn);
        if (hole) {
            float edge = 0.209f + 0.013f * wave(5 * turn) + 0.006f * wave(9 * turn + time * 0.23f);
            float rim = Math.abs(r - edge);
            if (r < edge - 0.024f) return ink[0];
            float dust = clamp(0.40f + 0.22f * fog + 0.13f * rays + 0.077f * band);
            float arm = clamp(0.66f * wave(3 * turn + 0.26f * z) + 0.28f + 0.10f * band);
            float value = 0.038f + dust * (0.51f + 0.44f * arm) / (0.97f + r * 1.38f);
            value += 0.40f / (1 + 35 * rim);
            if (rim < 0.013f) value += 0.37f + 0.13f * fog;
            if (r < edge) value *= clamp(1 - (edge - r) * 42);
            return color(value);
        }
        float core = 1 / (1 + r * 2.8f);
        float light = 0.20f + 0.86f * core + 0.074f * fog + 0.055f * band + 0.05f * rays;
        float front = Math.abs(wave(flow * 1.34f + 0.10f * wave(turn * 3)));
        if (front < 0.07f && fog + rays > 0.25f) light += 0.16f;
        return color(light + 0.26f * clamp(1 - r * 3));
    }

    // Star trails follow the same polar flow as the clouds. A star wraps off-screen or behind the pupil.
    private void sparks(float t, boolean hole, boolean random, boolean reveal) {
        float far = (float) Math.hypot(width, height) / height + 0.1f;
        for (int n = 0; n < 510; n++) {
            float speed = 0.15f + 0.065f * noise(n, 18);
            float phase = noise(n, 73) + t * speed;
            float u = phase - (float) Math.floor(phase);
            if (hole) u = 1 - u;
            float r = (hole ? 0.187f : 0.018f) + u * u * far;
            float a = noise(n, 44) + (random ? 1 : -1) * (t * 0.038f + (hole ? 0.4f : 0.09f) * u);
            float brightness = (0.65f + 0.28f * noise(n, 8) + 0.10f * wave(phase * 9)) * clamp(u * 5);
            if (brightness < 0.2f) continue;
            int length = (n % 5 == 0) ? (int) (13 * u * u + 1) : 0;
            for (int k = 0; k <= length; k++) {
                float trail = k / (length + 1f);
                float dist = r * height * 0.5f + k * (hole ? 1 : -1);
                float dir = a + (hole ? 1 : -1) * (random ? 1 : -1) * k * (hole ? 0.0016f : 0.00042f);
                int x = Math.round(width * 0.5f + dist * wave(dir + 0.25f));
                int y = Math.round(height * 0.5f + dist * wave(dir));
                if (x < 0 || y < 0 || x >= width || y >= height || (x >= left[y] && x <= right[y]) == reveal) break;
                int i = y * width + x;
                float b = brightness - 0.31f * trail;
                int light = color(b + 0.19f);
                // Stars only add light. Don't punch dark dots into the white core.
                if ((light & 0xff00) > (pixels[i] & 0xff00))
                    pixels[i] = over(pixels[i], light, clamp((1 - trail) * 1.4f));
                if (k == 0 && n % 17 == 0 && b > 0.6f)
                    star(x, y, 2 + n % 3, b, reveal);
            }
        }
    }

    private void star(int x, int y, int radius, float b, boolean reveal) {
        for (int d = -radius; d <= radius; d++) {
            float alpha = 1 - Math.abs(d) / (radius + 1f);
            for (int axis = 0; axis < 2; axis++) {
                int sx = axis == 0 ? x : x + d, sy = axis == 0 ? y + d : y;
                if (sx < 0 || sy < 0 || sx >= width || sy >= height || (sx >= left[sy] && sx <= right[sy]) == reveal) continue;
                int i = sy * width + sx;
                int light = color(b + 0.20f * alpha);
                if ((light & 0xff00) > (pixels[i] & 0xff00)) pixels[i] = over(pixels[i], light, alpha);
            }
        }
    }

    private void fracture(float t, float energy, float grow) {
        for (int n = 0; n < 42; n++) {
            int y = (n * 71 + 53) % height;
            if (left[y] > right[y]) continue;
            int side = n % 2 == 0 ? -1 : 1;
            int x = side < 0 ? left[y] : right[y];
            float drift = t * (1.7f + noise(n, 31)) + noise(n, 64);
            float f = drift - (float) Math.floor(drift);
            int len = (int) ((18 + 14 * noise(n, 83)) * (1 - 0.73f * grow));
            for (int k = 1; k < len; k++) {
                int px = x + side * k;
                int py = y + Math.round(noise(n, 23) * k + 2 * wave(k * 0.065f + n * 0.31f) + noise(k / 2, n));
                if (px < 0 || py < 0 || px >= width || py >= height) break;
                int i = py * width + px;
                if (n % 3 == 0) {
                    float b = 1 - k / (float) len;
                    pixels[i] = over(pixels[i], color(0.61f + 0.36f * b), energy * b);
                } else if (Math.abs(k - len * f) < 2) {
                    pixels[i] = over(pixels[i], color(0.95f), energy * (1 - f));
                }
            }
        }
    }

    private int color(float v) { return ink[(int) (255 * clamp(v))]; }
    private static float wave(float turns) { return SIN[(int) (turns * SIN.length) & (SIN.length - 1)]; }
    private static float clamp(float v) { return Math.min(1, Math.max(0, v)); }
    private static float smooth(float v) { v = clamp(v); return v * v * (3 - 2 * v); }

    private static float noise(int index, int seed) {
        int k = index * 0x59247bf + seed * 0x76ab923;
        k = (k ^ (k >>> 16)) * 0x45d9f3b;
        return ((k ^ (k >>> 16)) & 65535) / 32768f - 1;
    }

    private static int[] ramp(int... rgb) {
        int[] palette = new int[256];
        for (int i = 0; i < palette.length; i++) {
            float p = i * (rgb.length - 1) / 255f;
            int n = Math.min((int) p, rgb.length - 2);
            palette[i] = Integer.reverseBytes((mix(rgb[n], rgb[n + 1], p - n) << 8) | 255);
        }
        return palette;
    }

    private static int mix(int a, int b, float t) {
        int f = Math.round(t * 256);
        int rb = ((a & 0xff00ff) * (256 - f) + (b & 0xff00ff) * f) >>> 8;
        int g = ((a & 0xff00) * (256 - f) + (b & 0xff00) * f) >>> 8;
        return (rb & 0xff00ff) | (g & 0xff00);
    }

    private static int over(int base, int light, float opacity) {
        float a = (base >>> 24) * (1 - opacity) + opacity * 255;
        if (a < 1) return 0;
        return ((int) a << 24) | mix(base, light, opacity * 255 / a);
    }
}
