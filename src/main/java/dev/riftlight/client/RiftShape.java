package dev.riftlight.client;

/** Pixel silhouettes shared by the texture baker and the in-game edge mesh.
 * Coordinates are relative to the horizontal centre, with y measured down from the tip. */
public final class RiftShape {
    public static final int HEIGHT = 80, WIDTH = 64, HALO = 128, COLUMNS = 8, FRAMES = 48;
    public static final int SCALE = 32; // image texels per block
    public static final String[] KINDS = {"blue", "violet", "abyss", "void"};

    private static final int[][][] POLYGONS = {
        { // Elbow
            {14,0, 9,10, 1,22, -3,30, 2,39, 4,39, 13,55, 6,64, -14,80, -10,68, -4,55,
                -2,49, -9,38, -15,31, -10,23, 0,9},
            {-14,24, -8,15, -7,16, -10,22},
            {6,67, 13,60, 11,65}
        },
        { // Broken spear
            {6,0, 4,16, 1,24, 11,19, 6,33, -2,45, 8,41, 3,55, -11,80,
                -8,63, -5,55, -15,60, -9,45, -4,36, -13,41, -9,27},
            {7,37, 12,25, 13,29, 11,34},
            {-14,67, -12,61, -9,60}
        },
        { // Reverse fork
            {-14,0, 1,10, 7,20, 16,15, 12,25, 3,39, 0,43, 8,56, 11,66, 12,80,
                4,71, -3,61, -5,68, -7,59, -15,47, -9,38, -2,30, -8,22, -6,21},
            {10,34, 16,26, 14,33},
            {-12,58, -9,63, -10,68}
        },
        { // Notched void
            {4,0, 14,9, 16,10, 24,19, 17,32, 16,37, 21,41, 20,43, 27,53, 21,62,
                8,76, 4,80, -1,62, -22,65, -19,51, -15,35, -23,19, -24,14, -11,10},
            {-25,44, -21,37, -23,50},
            {22,33, 26,25, 25,31}
        },
        { // Split crown
            {-10,0, 1,11, 14,5, 12,19, 24,44, 14,56, 17,66, 5,64,
                -6,80, -11,60, -26,44, -20,32, -23,25, -11,19},
            {20,57, 26,49, 23,57},
            {-23,21, -21,14, -17,17}
        },
        { // Crooked maw
            {12,0, 17,17, 27,27, 18,38, 21,46, 14,53, 23,67, 5,64, -11,80,
                -13,66, -22,59, -18,50, -26,46, -17,34, -21,27, -24,14, -9,20, -4,13},
            {-27,28, -23,30, -24,34},
            {20,53, 25,49, 24,58}
        }
    };

    private final boolean[][] stencil = new boolean[HEIGHT][WIDTH];
    private final int style;

    public RiftShape(int style) {
        this.style = style;
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                for (int[] poly : POLYGONS[style]) {
                    if (inside(poly, x + 0.5 - WIDTH / 2, y + 0.5)) {
                        stencil[y][x] = true;
                        break;
                    }
                }
            }
        }
        // Keep very narrow ends visible at the intended 2.5-block height.
        for (int y = 0; y < HEIGHT; y++) {
            int tip = y < HEIGHT / 2 ? 0 : HEIGHT;
            if (Math.abs(tip - y) > 3) continue;
            boolean empty = true;
            for (boolean cell : stencil[y]) empty &= !cell;
            if (empty) {
                int[] poly = POLYGONS[style][0];
                for (int i = 0; i < poly.length; i += 2)
                    if (poly[i + 1] == tip) stencil[y][WIDTH / 2 + poly[i]] = true;
            }
        }
    }

    private static boolean inside(int[] p, double x, double y) {
        boolean result = false;
        for (int i = 0, j = p.length - 2; i < p.length; j = i, i += 2) {
            if ((p[i+1] > y) != (p[j+1] > y) &&
                    x < p[i] + (y - p[i+1]) * (p[j] - p[i]) / (p[j+1] - p[i+1])) result = !result;
        }
        return result;
    }

    public boolean[][] mask(int frame) {
        boolean[][] rows = new boolean[HEIGHT][WIDTH];
        double t = frame * 2 * Math.PI / FRAMES + style * 1.7;
        for (int y = 0; y < HEIGHT; y++) {
            double wave = 0.84 * Math.sin(y * 0.14 - t) + 0.48 * Math.sin(y * 0.33 + 2 * t);
            int dx = (int) Math.round(wave);
            System.arraycopy(stencil[y], Math.max(-dx, 0), rows[y], Math.max(dx, 0), WIDTH - Math.abs(dx));
        }
        return rows;
    }

    public static int style(int kind, int variant) {
        return (kind >= 2 ? 3 : 0) + variant;
    }
}
