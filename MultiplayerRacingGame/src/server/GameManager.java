package server;

import model.Player;
import model.PlayerInput;
import model.TrackConfig;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Authoritative server-side game physics and track-boundary engine.
 *
 * <p>Computes car acceleration, braking/reversing, steering, friction,
 * and smooth wall-sliding collisions inside {@link TrackConfig} boundaries.
 * Clients send only keyboard inputs; the server computes all official positions.
 */
public class GameManager {

    // Car physics tuning (world units: pixels and seconds)
    public static final double ACCELERATION = 340.0;
    public static final double BRAKE_DECELERATION = 430.0;
    public static final double REVERSE_ACCELERATION = 190.0;
    public static final double COAST_FRICTION = 145.0;
    public static final double MAX_FORWARD_SPEED = 290.0;
    public static final double MAX_REVERSE_SPEED = -105.0;
    public static final double TURN_RATE_RAD_PER_SEC = 3.1;
    public static final double WALL_SPEED_DAMPING = 0.65;

    private static final double OUTER_CORNER_RADIUS = TrackConfig.OUTER_ARC / 2.0;
    private static final double INNER_CORNER_RADIUS = TrackConfig.INNER_ARC / 2.0;

    /**
     * Places all players on a staggered 2-wide starting grid behind the finish line,
     * facing right (counter-clockwise around the oval circuit).
     */
    public void placeCarsOnStartingGrid(List<Player> players) {
        for (int i = 0; i < players.size(); i++) {
            int col = i / 2;
            int row = i % 2;
            double startX = TrackConfig.FINISH_LINE_X - 45.0 - (col * 52.0);
            double startY = 485.0 + (row * 60.0);
            players.get(i).resetForRace(startX, startY, 0.0, i + 1);
        }
    }

    /**
     * Advances car movement, resolves track collisions, and evaluates sequential
     * checkpoints and finish-line lap crossings for all active players.
     */
    public void updateMovement(List<Player> players, double dtSeconds) {
        updateMovement(players, dtSeconds, 0L, TrackConfig.DEFAULT_TOTAL_LAPS);
    }

    /**
     * Full authoritative step: physics, collisions, checkpoints, and lap completion.
     */
    public void updateMovement(List<Player> players, double dtSeconds, long elapsedTimeMs, int totalLaps) {
        if (dtSeconds <= 0.0) {
            return;
        }
        for (Player player : players) {
            if (!player.isConnected() || player.isFinished()) {
                continue;
            }
            double prevX = player.getX();
            stepSingleCar(player, dtSeconds);
            updateCheckpointsAndLaps(player, prevX, elapsedTimeMs, totalLaps);
        }
        elapsedTimeMs = Math.max(0L, elapsedTimeMs);
        resolveCarCollisions(players);
        updateRankings(players);
    }

    /**
     * Computes live race rankings (1st, 2nd, ...) based on completion time
     * and continuous counter-clockwise track progress.
     *
     * @return the winning {@link Player} if at least one player has finished, else {@code null}
     */
    public Player updateRankings(List<Player> players) {
        List<Player> sorted = new ArrayList<>(players);
        sorted.sort(Comparator
                .comparing(Player::isFinished).reversed()
                .thenComparingLong(p -> p.isFinished() ? p.getFinishTimeMs() : Long.MAX_VALUE)
                .thenComparing(Comparator.comparingDouble(this::computeTrackProgress).reversed())
                .thenComparingInt(Player::getId));

        Player winner = null;
        for (int i = 0; i < sorted.size(); i++) {
            Player p = sorted.get(i);
            p.setRank(i + 1);
            if (i == 0 && p.isFinished()) {
                winner = p;
            }
        }
        return winner;
    }

    private double computeTrackProgress(Player p) {
        int lapIdx = Math.max(0, p.getLap() - 1);
        int cp = p.getNextCheckpoint();
        double x = p.getX();
        double y = p.getY();

        double subProgress;
        if (cp == 0 && x < TrackConfig.FINISH_LINE_X && y > TrackConfig.WORLD_HEIGHT / 2.0) {
            // Still behind the finish line on starting grid
            subProgress = (x - TrackConfig.FINISH_LINE_X) / 500.0;
        } else {
            double centerX = TrackConfig.WORLD_WIDTH / 2.0;
            double centerY = TrackConfig.WORLD_HEIGHT / 2.0;
            double theta = Math.atan2(y - centerY, x - centerX);
            double ccw = (Math.PI / 2.0) - theta;
            while (ccw < 0.0) {
                ccw += 2.0 * Math.PI;
            }
            while (ccw >= 2.0 * Math.PI) {
                ccw -= 2.0 * Math.PI;
            }
            subProgress = ccw / (2.0 * Math.PI);
        }
        return (lapIdx * 10.0) + (cp * 2.0) + subProgress;
    }

    /**
     * Enforces ordered counter-clockwise checkpoints around the circuit so players
     * cannot trigger false laps by reversing across the finish line or cutting the track.
     *
     * <p>Checkpoint order:
     * <ul>
     *   <li>0 -> East side ({@code x >= 700})</li>
     *   <li>1 -> North straight ({@code y <= 200})</li>
     *   <li>2 -> West side ({@code x <= 200})</li>
     *   <li>3 -> Cross finish line ({@code x = 450}) left-to-right on bottom straight</li>
     * </ul>
     */
    public void updateCheckpointsAndLaps(Player player, double prevX, long elapsedTimeMs, int totalLaps) {
        double x = player.getX();
        double y = player.getY();
        int cp = player.getNextCheckpoint();

        if (cp == 0 && x >= 700.0) {
            player.setNextCheckpoint(1);
        } else if (cp == 1 && y <= 200.0) {
            player.setNextCheckpoint(2);
        } else if (cp == 2 && x <= 200.0) {
            player.setNextCheckpoint(3);
        } else if (cp == 3
                && y >= TrackConfig.FINISH_LINE_TOP_Y
                && prevX < TrackConfig.FINISH_LINE_X
                && x >= TrackConfig.FINISH_LINE_X) {
            player.setNextCheckpoint(0);
            if (player.getLap() >= totalLaps) {
                player.setFinished(true);
                player.setFinishTimeMs(elapsedTimeMs);
                player.setSpeed(0.0);
                player.getInput().reset();
            } else {
                player.setLap(player.getLap() + 1);
            }
        }
    }

    /**
     * Updates speed, heading angle, position, and track boundary constraints for one car.
     */
    public void stepSingleCar(Player player, double dt) {
        PlayerInput input = player.getInput();
        double speed = player.getSpeed();
        double angle = player.getAngle();

        // 1. Throttle, braking, reversing, and natural friction
        if (input.isUp() && !input.isDown()) {
            speed += ACCELERATION * dt;
        } else if (input.isDown() && !input.isUp()) {
            if (speed > 0.0) {
                speed = Math.max(0.0, speed - BRAKE_DECELERATION * dt);
            } else {
                speed -= REVERSE_ACCELERATION * dt;
            }
        } else {
            // Apply rolling resistance when coasting
            if (speed > 0.0) {
                speed = Math.max(0.0, speed - COAST_FRICTION * dt);
            } else if (speed < 0.0) {
                speed = Math.min(0.0, speed + COAST_FRICTION * dt);
            }
        }

        speed = clamp(speed, MAX_REVERSE_SPEED, MAX_FORWARD_SPEED);

        // 2. Steering (only turns when moving, flips turn direction when reversing)
        if (Math.abs(speed) > 4.0) {
            double speedFactor = Math.min(1.0, Math.abs(speed) / 90.0);
            double reverseSign = speed >= 0.0 ? 1.0 : -1.0;
            double turnDelta = TURN_RATE_RAD_PER_SEC * speedFactor * reverseSign * dt;

            if (input.isLeft() && !input.isRight()) {
                angle -= turnDelta;
            } else if (input.isRight() && !input.isLeft()) {
                angle += turnDelta;
            }
            angle = normalizeAngle(angle);
        }

        // 3. Integrate position
        double nextX = player.getX() + Math.cos(angle) * speed * dt;
        double nextY = player.getY() + Math.sin(angle) * speed * dt;

        // 4. Enforce outer and inner track boundaries with smooth wall sliding
        BoundaryResult constrained = constrainToTrack(nextX, nextY, speed);

        player.setX(constrained.x);
        player.setY(constrained.y);
        player.setAngle(angle);
        player.setSpeed(constrained.speed);
    }

    /**
     * Checks whether a point is within the asphalt road surface (inside outer boundary,
     * outside inner grass island) accounting for car collision radius.
     */
    public boolean isOnTrack(double x, double y) {
        double margin = TrackConfig.CAR_RADIUS;

        // Check outer rounded rectangle
        double outerCoreLeft = TrackConfig.OUTER_X + OUTER_CORNER_RADIUS;
        double outerCoreRight = TrackConfig.OUTER_X + TrackConfig.OUTER_W - OUTER_CORNER_RADIUS;
        double outerCoreTop = TrackConfig.OUTER_Y + OUTER_CORNER_RADIUS;
        double outerCoreBottom = TrackConfig.OUTER_Y + TrackConfig.OUTER_H - OUTER_CORNER_RADIUS;

        double ocx = clamp(x, outerCoreLeft, outerCoreRight);
        double ocy = clamp(y, outerCoreTop, outerCoreBottom);
        if (Math.hypot(x - ocx, y - ocy) > OUTER_CORNER_RADIUS - margin + 0.001) {
            return false;
        }

        // Check inner grass island rounded rectangle
        double innerCoreLeft = TrackConfig.INNER_X + INNER_CORNER_RADIUS;
        double innerCoreRight = TrackConfig.INNER_X + TrackConfig.INNER_W - INNER_CORNER_RADIUS;
        double innerCoreTop = TrackConfig.INNER_Y + INNER_CORNER_RADIUS;
        double innerCoreBottom = TrackConfig.INNER_Y + TrackConfig.INNER_H - INNER_CORNER_RADIUS;

        double icx = clamp(x, innerCoreLeft, innerCoreRight);
        double icy = clamp(y, innerCoreTop, innerCoreBottom);
        return Math.hypot(x - icx, y - icy) >= INNER_CORNER_RADIUS + margin - 0.001;
    }

    private BoundaryResult constrainToTrack(double x, double y, double speed) {
        double margin = TrackConfig.CAR_RADIUS;
        boolean hitWall = false;

        // Keep car INSIDE outer rounded rectangle
        double outerCoreLeft = TrackConfig.OUTER_X + OUTER_CORNER_RADIUS;
        double outerCoreRight = TrackConfig.OUTER_X + TrackConfig.OUTER_W - OUTER_CORNER_RADIUS;
        double outerCoreTop = TrackConfig.OUTER_Y + OUTER_CORNER_RADIUS;
        double outerCoreBottom = TrackConfig.OUTER_Y + TrackConfig.OUTER_H - OUTER_CORNER_RADIUS;

        double ocx = clamp(x, outerCoreLeft, outerCoreRight);
        double ocy = clamp(y, outerCoreTop, outerCoreBottom);
        double odx = x - ocx;
        double ody = y - ocy;
        double oDist = Math.hypot(odx, ody);
        double maxAllowedOuter = OUTER_CORNER_RADIUS - margin;

        if (oDist > maxAllowedOuter && oDist > 1e-6) {
            double scale = maxAllowedOuter / oDist;
            x = ocx + odx * scale;
            y = ocy + ody * scale;
            hitWall = true;
        }

        // Keep car OUTSIDE inner grass island rounded rectangle
        double innerCoreLeft = TrackConfig.INNER_X + INNER_CORNER_RADIUS;
        double innerCoreRight = TrackConfig.INNER_X + TrackConfig.INNER_W - INNER_CORNER_RADIUS;
        double innerCoreTop = TrackConfig.INNER_Y + INNER_CORNER_RADIUS;
        double innerCoreBottom = TrackConfig.INNER_Y + TrackConfig.INNER_H - INNER_CORNER_RADIUS;

        double icx = clamp(x, innerCoreLeft, innerCoreRight);
        double icy = clamp(y, innerCoreTop, innerCoreBottom);
        double idx = x - icx;
        double idy = y - icy;
        double iDist = Math.hypot(idx, idy);
        double minAllowedInner = INNER_CORNER_RADIUS + margin;

        if (iDist < minAllowedInner) {
            if (iDist > 1e-6) {
                double scale = minAllowedInner / iDist;
                x = icx + idx * scale;
                y = icy + idy * scale;
            } else {
                // Fallback if point landed directly inside the inner core rectangle
                double distTop = Math.abs(y - TrackConfig.INNER_Y);
                double distBottom = Math.abs((TrackConfig.INNER_Y + TrackConfig.INNER_H) - y);
                if (distTop < distBottom) {
                    y = TrackConfig.INNER_Y - margin;
                } else {
                    y = TrackConfig.INNER_Y + TrackConfig.INNER_H + margin;
                }
            }
            hitWall = true;
        }

        if (hitWall) {
            speed *= WALL_SPEED_DAMPING;
        }
        return new BoundaryResult(x, y, speed);
    }

    /**
     * Gently separates overlapping cars so players bump instead of overlapping completely.
     */
    private void resolveCarCollisions(List<Player> players) {
        double minDist = TrackConfig.CAR_RADIUS * 1.9;
        int n = players.size();
        for (int i = 0; i < n; i++) {
            Player a = players.get(i);
            if (!a.isConnected() || a.isFinished()) {
                continue;
            }
            for (int j = i + 1; j < n; j++) {
                Player b = players.get(j);
                if (!b.isConnected() || b.isFinished()) {
                    continue;
                }
                double dx = b.getX() - a.getX();
                double dy = b.getY() - a.getY();
                double dist = Math.hypot(dx, dy);
                if (dist < minDist) {
                    double nx = dist > 1e-4 ? dx / dist : 1.0;
                    double ny = dist > 1e-4 ? dy / dist : 0.0;
                    double overlap = (minDist - dist) * 0.5;

                    BoundaryResult resA = constrainToTrack(a.getX() - nx * overlap, a.getY() - ny * overlap, a.getSpeed() * 0.92);
                    BoundaryResult resB = constrainToTrack(b.getX() + nx * overlap, b.getY() + ny * overlap, b.getSpeed() * 0.92);

                    a.setX(resA.x);
                    a.setY(resA.y);
                    a.setSpeed(resA.speed);
                    b.setX(resB.x);
                    b.setY(resB.y);
                    b.setSpeed(resB.speed);
                }
            }
        }
    }

    private static double clamp(double val, double min, double max) {
        return Math.max(min, Math.min(max, val));
    }

    private static double normalizeAngle(double angle) {
        while (angle > Math.PI) {
            angle -= 2.0 * Math.PI;
        }
        while (angle < -Math.PI) {
            angle += 2.0 * Math.PI;
        }
        return angle;
    }

    private record BoundaryResult(double x, double y, double speed) {
    }
}
