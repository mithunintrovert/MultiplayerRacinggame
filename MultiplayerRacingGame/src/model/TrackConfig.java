package model;

import java.awt.geom.RoundRectangle2D;

/**
 * Shared track geometry constants used by both the client renderer ({@code GamePanel})
 * and the authoritative server physics engine ({@code GameManager}).
 *
 * <p>Keeping track dimensions in one place guarantees that the visual road boundaries
 * and finish line match the server's collision and lap detection exactly.
 */
public final class TrackConfig {

    public static final int WORLD_WIDTH = 900;
    public static final int WORLD_HEIGHT = 650;

    // Outer road boundary
    public static final double OUTER_X = 60;
    public static final double OUTER_Y = 60;
    public static final double OUTER_W = 780;
    public static final double OUTER_H = 530;
    public static final double OUTER_ARC = 220;

    // Inner grass island boundary
    public static final double INNER_X = 220;
    public static final double INNER_Y = 210;
    public static final double INNER_W = 460;
    public static final double INNER_H = 230;
    public static final double INNER_ARC = 120;

    // Finish line located on the bottom straight (cars travel left-to-right at start)
    public static final double FINISH_LINE_X = 450;
    public static final double FINISH_LINE_TOP_Y = INNER_Y + INNER_H;     // 440
    public static final double FINISH_LINE_BOTTOM_Y = OUTER_Y + OUTER_H;  // 590

    // Car dimensions in world pixels
    public static final double CAR_LENGTH = 36;
    public static final double CAR_WIDTH = 20;
    public static final double CAR_RADIUS = 13;

    public static final int DEFAULT_TOTAL_LAPS = 3;

    private TrackConfig() {
    }

    public static RoundRectangle2D createOuterShape() {
        return new RoundRectangle2D.Double(OUTER_X, OUTER_Y, OUTER_W, OUTER_H, OUTER_ARC, OUTER_ARC);
    }

    public static RoundRectangle2D createInnerShape() {
        return new RoundRectangle2D.Double(INNER_X, INNER_Y, INNER_W, INNER_H, INNER_ARC, INNER_ARC);
    }
}
