package dev.riftlight.client;

/** The Eclipse and Shard skins share their high-resolution contours with the chest mesh. */
public final class StalkerVoid {
    public static final int FRAMES = 24, COLUMNS = 4, ROWS = FRAMES / COLUMNS;
    public static final double TAU = Math.PI * 2;
    public static final double ECLIPSE_RADIUS = 2.72;
    public static final int WIDTH = 8, HEIGHT = 12, CENTER = HEIGHT / 2;

    // # is open, + is the luminous lip, : is the reflected light on neighbouring cells.
    private static final String[][] CHEST = {
        {
            "........",
            "........",
            "..::::..",
            ".:++++:.",
            ".+:##:+.",
            ".+####+.",
            ".+####+.",
            ".+:##:+.",
            ".:++++:.",
            "..::::..",
            "........",
            "........"
        }, {
            "........",
            "....+:..",
            "..:+#+:.",
            ".++###+.",
            ".+###++.",
            "..+###+.",
            ".+####+.",
            ".+###++.",
            ".++##+:.",
            "..+#+...",
            "..:+....",
            "........"
        }, {
            "........",
            "...::...",
            "..:++:..",
            ".:+##+:.",
            ":+####+:",
            "+######+",
            "+######+",
            ":+####+:",
            ".:+##+:.",
            "..:++:..",
            "...::...",
            "........"
        }
    };

    private StalkerVoid() {}

    public static char cell(int style, int x, int y) {
        if (x < 0 || y < 0 || x >= WIDTH || y >= HEIGHT) return '.';
        return CHEST[style - 1][y].charAt(x);
    }

    public static double shardRadius(double angle) {
        double x = Math.abs(Math.cos(angle)), y = Math.abs(Math.sin(angle));
        return (1 + .130 * Math.cos(5 * angle - .2) + .080 * Math.cos(8 * angle + 1)
                    + .052 * Math.sin(3 * angle + .7)) / Math.hypot(x / 2.4, y / 4.16);
    }

    public static String path(int style, boolean random) {
        return "textures/entity/singularity/" + (random ? "violet_" : "blue_") + style;
    }
}
