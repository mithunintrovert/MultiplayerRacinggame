package client;

import model.GameState;
import model.Player;
import model.TrackConfig;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Stroke;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * SCREEN 3: Game Screen.
 *
 * <p>Combines a Java 2D top-down racing track canvas with a live telemetry and
 * leaderboard sidebar. Rendering runs on the Swing Event Dispatch Thread via
 * a {@link Timer} and never performs blocking socket I/O.
 */
public class GamePanel extends JPanel {

    public interface GameActions {
        void onLeaveRace();
    }

    public static final Color[] CAR_COLORS = {
            new Color(230, 57, 70),   // Red
            new Color(59, 130, 246),  // Blue
            new Color(34, 197, 94),   // Green
            new Color(250, 204, 21),  // Yellow
            new Color(249, 115, 22),  // Orange
            new Color(6, 182, 212),   // Cyan
            new Color(217, 70, 239),  // Magenta
            new Color(241, 245, 249)  // White
    };

    private final TrackCanvas trackCanvas;
    private final InputHandler inputHandler;
    private final Timer renderTimer;
    private final Map<Integer, double[]> smoothedCars = new HashMap<>();

    // HUD components
    private final JLabel connectionLabel;
    private final JLabel lapLabel;
    private final JLabel timerLabel;
    private final JLabel positionLabel;
    private final JLabel speedLabel;
    private final JProgressBar speedBar;
    private final JTextArea leaderboardArea;
    private final JLabel statusBannerLabel;

    private volatile GameClient clientRef;
    private volatile GameState latestState = new GameState();

    public GamePanel(InputHandler inputHandler, GameActions actions) {
        this.inputHandler = inputHandler;
        setLayout(new BorderLayout(8, 8));
        setBackground(new Color(15, 19, 26));
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        trackCanvas = new TrackCanvas();
        add(trackCanvas, BorderLayout.CENTER);

        // Right-hand telemetry & leaderboard HUD
        JPanel hud = new JPanel();
        hud.setLayout(new BoxLayout(hud, BoxLayout.Y_AXIS));
        hud.setPreferredSize(new Dimension(265, TrackConfig.WORLD_HEIGHT));
        hud.setBackground(new Color(24, 30, 42));
        hud.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(55, 68, 90)),
                BorderFactory.createEmptyBorder(14, 14, 14, 14)
        ));

        JLabel hudTitle = new JLabel("RACE TELEMETRY");
        hudTitle.setFont(new Font("SansSerif", Font.BOLD, 16));
        hudTitle.setForeground(new Color(255, 204, 51));
        hudTitle.setAlignmentX(Component.LEFT_ALIGNMENT);

        connectionLabel = createHudValue("Connected (TCP)", new Color(110, 240, 145), 12);
        lapLabel = createHudValue("1 / 3", Color.WHITE, 20);
        timerLabel = createHudValue("00:00.0", Color.WHITE, 20);
        positionLabel = createHudValue("1st / 1", new Color(255, 215, 80), 20);
        speedLabel = createHudValue("0 km/h", new Color(125, 211, 252), 18);

        speedBar = new JProgressBar(0, 320);
        speedBar.setValue(0);
        speedBar.setForeground(new Color(56, 189, 248));
        speedBar.setBackground(new Color(15, 20, 28));
        speedBar.setBorderPainted(false);
        speedBar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 12));
        speedBar.setAlignmentX(Component.LEFT_ALIGNMENT);

        leaderboardArea = new JTextArea(8, 20);
        leaderboardArea.setEditable(false);
        leaderboardArea.setFocusable(false);
        leaderboardArea.setFont(new Font("Monospaced", Font.PLAIN, 12));
        leaderboardArea.setBackground(new Color(16, 20, 28));
        leaderboardArea.setForeground(new Color(226, 232, 240));
        leaderboardArea.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        JScrollPane lbScroll = new JScrollPane(leaderboardArea);
        lbScroll.setBorder(BorderFactory.createLineBorder(new Color(55, 68, 90)));
        lbScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
        lbScroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, 190));

        statusBannerLabel = createHudValue("Race ready", new Color(180, 195, 215), 12);

        JLabel controlsHint = new JLabel("<html><b>Controls:</b><br>UP / W : Accelerate<br>DOWN / S : Brake / Reverse<br>LEFT / A : Turn Left<br>RIGHT / D : Turn Right</html>");
        controlsHint.setFont(new Font("SansSerif", Font.PLAIN, 12));
        controlsHint.setForeground(new Color(170, 182, 202));
        controlsHint.setAlignmentX(Component.LEFT_ALIGNMENT);

        JButton leaveBtn = new JButton("Leave Race");
        leaveBtn.setFont(new Font("SansSerif", Font.BOLD, 13));
        leaveBtn.setBackground(new Color(180, 55, 55));
        leaveBtn.setForeground(Color.WHITE);
        leaveBtn.setFocusPainted(false);
        leaveBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
        leaveBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        leaveBtn.addActionListener(e -> actions.onLeaveRace());

        hud.add(hudTitle);
        hud.add(Box.createVerticalStrut(6));
        hud.add(connectionLabel);
        hud.add(Box.createVerticalStrut(14));
        hud.add(createHudCaption("LAP"));
        hud.add(lapLabel);
        hud.add(Box.createVerticalStrut(10));
        hud.add(createHudCaption("RACE TIME"));
        hud.add(timerLabel);
        hud.add(Box.createVerticalStrut(10));
        hud.add(createHudCaption("POSITION"));
        hud.add(positionLabel);
        hud.add(Box.createVerticalStrut(10));
        hud.add(createHudCaption("SPEED"));
        hud.add(speedLabel);
        hud.add(Box.createVerticalStrut(4));
        hud.add(speedBar);
        hud.add(Box.createVerticalStrut(14));
        hud.add(createHudCaption("LEADERBOARD"));
        hud.add(Box.createVerticalStrut(4));
        hud.add(lbScroll);
        hud.add(Box.createVerticalStrut(10));
        hud.add(statusBannerLabel);
        hud.add(Box.createVerticalGlue());
        hud.add(controlsHint);
        hud.add(Box.createVerticalStrut(10));
        hud.add(leaveBtn);

        add(hud, BorderLayout.EAST);

        this.inputHandler.attachTo(this);

        // ~60 FPS rendering timer on Swing EDT
        this.renderTimer = new Timer(16, e -> {
            refreshHud();
            trackCanvas.repaint();
        });
    }

    private JLabel createHudCaption(String text) {
        JLabel label = new JLabel(text);
        label.setFont(new Font("SansSerif", Font.BOLD, 11));
        label.setForeground(new Color(148, 163, 184));
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        return label;
    }

    private JLabel createHudValue(String text, Color color, int size) {
        JLabel label = new JLabel(text);
        label.setFont(new Font("SansSerif", Font.BOLD, size));
        label.setForeground(color);
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        return label;
    }

    public void startRendering(GameClient client) {
        this.clientRef = client;
        this.latestState = client.getGameState();
        this.smoothedCars.clear();
        this.statusBannerLabel.setText("Race ready");
        if (!renderTimer.isRunning()) {
            renderTimer.start();
        }
    }

    public void stopRendering() {
        if (renderTimer.isRunning()) {
            renderTimer.stop();
        }
        smoothedCars.clear();
        inputHandler.reset();
    }

    public void updateState(GameClient client, GameState state) {
        this.clientRef = client;
        this.latestState = state;
    }

    public void setConnectionStatus(String text, boolean ok) {
        connectionLabel.setText(text);
        connectionLabel.setForeground(ok ? new Color(110, 240, 145) : new Color(255, 115, 115));
    }

    public void setStatusBanner(String text) {
        statusBannerLabel.setText(text);
    }

    private void refreshHud() {
        GameState state = this.latestState;
        GameClient client = this.clientRef;
        if (state == null) {
            return;
        }

        if (client != null && client.isConnected()) {
            connectionLabel.setText(client.isUdpActive() ? "Connected (TCP + UDP)" : "Connected (TCP)");
            connectionLabel.setForeground(new Color(110, 240, 145));
        }
        timerLabel.setText(formatElapsed(state.getElapsedTimeMs()));

        List<Player> players = new ArrayList<>(state.getPlayers());
        players.sort(Comparator.comparingInt(p -> p.getRank() > 0 ? p.getRank() : Integer.MAX_VALUE));

        int localId = client != null ? client.getLocalPlayerId() : -1;
        Player local = state.findPlayerById(localId);
        if (local != null) {
            int shownLap = Math.min(local.getLap(), state.getTotalLaps());
            lapLabel.setText(Math.max(1, shownLap) + " / " + state.getTotalLaps());

            int rank = local.getRank() > 0 ? local.getRank() : 1;
            positionLabel.setText(formatOrdinal(rank) + " / " + Math.max(1, players.size()));

            int kmh = (int) Math.round(Math.abs(local.getSpeed()) * 0.9);
            speedLabel.setText(kmh + " km/h");
            speedBar.setValue(Math.min(speedBar.getMaximum(), kmh));
        }

        StringBuilder lb = new StringBuilder();
        int idx = 1;
        for (Player p : players) {
            int displayRank = p.getRank() > 0 ? p.getRank() : idx;
            String you = p.getId() == localId ? "*" : " ";
            String suffix = p.isFinished() ? "FIN" : ("L" + Math.max(1, p.getLap()));
            lb.append(String.format("%d.%s %-13s %s%n", displayRank, you, truncate(p.getName(), 13), suffix));
            idx++;
        }
        leaderboardArea.setText(lb.toString());
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    public static String formatElapsed(long ms) {
        long tenths = (ms / 100) % 10;
        long totalSeconds = ms / 1000;
        long seconds = totalSeconds % 60;
        long minutes = totalSeconds / 60;
        return String.format("%02d:%02d.%d", minutes, seconds, tenths);
    }

    public static String formatOrdinal(int rank) {
        return switch (rank) {
            case 1 -> "1st";
            case 2 -> "2nd";
            case 3 -> "3rd";
            default -> rank + "th";
        };
    }

    /**
     * Java 2D canvas that draws the circuit track, finish line, cars, and countdown overlay.
     */
    private class TrackCanvas extends JPanel {

        TrackCanvas() {
            setPreferredSize(new Dimension(TrackConfig.WORLD_WIDTH, TrackConfig.WORLD_HEIGHT));
            setBackground(new Color(26, 78, 42));
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

            // Scale logical 900x650 world proportionally to current canvas size
            double scaleX = getWidth() / (double) TrackConfig.WORLD_WIDTH;
            double scaleY = getHeight() / (double) TrackConfig.WORLD_HEIGHT;
            double scale = Math.min(scaleX, scaleY);
            double offsetX = (getWidth() - TrackConfig.WORLD_WIDTH * scale) / 2.0;
            double offsetY = (getHeight() - TrackConfig.WORLD_HEIGHT * scale) / 2.0;

            g2.translate(offsetX, offsetY);
            g2.scale(scale, scale);

            drawTrack(g2);
            drawCars(g2);
            drawCountdownOverlay(g2);

            g2.dispose();
        }

        private void drawTrack(Graphics2D g2) {
            // Outer grass field
            g2.setColor(new Color(34, 96, 52));
            g2.fillRect(0, 0, TrackConfig.WORLD_WIDTH, TrackConfig.WORLD_HEIGHT);

            RoundRectangle2D outer = TrackConfig.createOuterShape();
            RoundRectangle2D inner = TrackConfig.createInnerShape();

            // Outer curb (red/white border)
            g2.setStroke(new BasicStroke(14f));
            g2.setColor(new Color(220, 48, 48));
            g2.draw(outer);
            g2.setStroke(new BasicStroke(14f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{24f, 24f}, 0f));
            g2.setColor(Color.WHITE);
            g2.draw(outer);

            // Asphalt road surface (outer minus inner)
            Area roadArea = new Area(outer);
            roadArea.subtract(new Area(inner));
            g2.setColor(new Color(55, 60, 70));
            g2.fill(roadArea);

            // Inner curb
            g2.setStroke(new BasicStroke(10f));
            g2.setColor(new Color(220, 48, 48));
            g2.draw(inner);
            g2.setStroke(new BasicStroke(10f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{20f, 20f}, 0f));
            g2.setColor(Color.WHITE);
            g2.draw(inner);

            // Center dashed lane guide
            double centerX = (TrackConfig.OUTER_X + TrackConfig.INNER_X) / 2.0;
            double centerY = (TrackConfig.OUTER_Y + TrackConfig.INNER_Y) / 2.0;
            double centerW = TrackConfig.WORLD_WIDTH - 2 * centerX;
            double centerH = TrackConfig.WORLD_HEIGHT - 2 * centerY;
            RoundRectangle2D centerLine = new RoundRectangle2D.Double(centerX, centerY, centerW, centerH, 170, 170);
            Stroke oldStroke = g2.getStroke();
            g2.setStroke(new BasicStroke(3f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{18f, 18f}, 0f));
            g2.setColor(new Color(200, 208, 220, 130));
            g2.draw(centerLine);
            g2.setStroke(oldStroke);

            // Checkered Start / Finish line on bottom straight
            int fx = (int) TrackConfig.FINISH_LINE_X - 10;
            int topY = (int) TrackConfig.FINISH_LINE_TOP_Y;
            int bottomY = (int) TrackConfig.FINISH_LINE_BOTTOM_Y;
            int squareSize = 10;
            for (int y = topY; y < bottomY; y += squareSize) {
                int rowIdx = (y - topY) / squareSize;
                for (int col = 0; col < 2; col++) {
                    boolean white = (rowIdx + col) % 2 == 0;
                    g2.setColor(white ? Color.WHITE : Color.BLACK);
                    g2.fillRect(fx + col * squareSize, y, squareSize, Math.min(squareSize, bottomY - y));
                }
            }

            // Center infield title & direction hint
            g2.setColor(new Color(255, 255, 255, 65));
            g2.setFont(new Font("SansSerif", Font.BOLD, 22));
            String banner = "SOCKET RACERS CIRCUIT";
            int textW = g2.getFontMetrics().stringWidth(banner);
            g2.drawString(banner, (TrackConfig.WORLD_WIDTH - textW) / 2, TrackConfig.WORLD_HEIGHT / 2);

            g2.setFont(new Font("SansSerif", Font.PLAIN, 13));
            String dirHint = "Direction: Counter-Clockwise  >>>";
            int dirW = g2.getFontMetrics().stringWidth(dirHint);
            g2.drawString(dirHint, (TrackConfig.WORLD_WIDTH - dirW) / 2, TrackConfig.WORLD_HEIGHT / 2 + 24);
        }

        private void drawCars(Graphics2D g2) {
            GameState state = latestState;
            if (state == null) {
                return;
            }
            int localId = clientRef != null ? clientRef.getLocalPlayerId() : -1;
            Set<Integer> activeIds = new HashSet<>();

            for (Player player : state.getPlayers()) {
                activeIds.add(player.getId());
                double[] pose = interpolatePose(player);
                drawSingleCar(g2, player, pose[0], pose[1], pose[2], player.getId() == localId);
            }
            smoothedCars.keySet().retainAll(activeIds);
        }

        private double[] interpolatePose(Player player) {
            double targetX = player.getX();
            double targetY = player.getY();
            double targetAngle = player.getAngle();
            double[] current = smoothedCars.get(player.getId());
            if (current == null || Math.hypot(targetX - current[0], targetY - current[1]) > 120.0) {
                current = new double[]{targetX, targetY, targetAngle};
                smoothedCars.put(player.getId(), current);
                return current;
            }
            // Smooth visual interpolation between 30 Hz server snapshots at 60 FPS
            double alpha = 0.45;
            current[0] += (targetX - current[0]) * alpha;
            current[1] += (targetY - current[1]) * alpha;
            double diff = targetAngle - current[2];
            while (diff > Math.PI) diff -= 2.0 * Math.PI;
            while (diff < -Math.PI) diff += 2.0 * Math.PI;
            current[2] += diff * alpha;
            return current;
        }

        private void drawSingleCar(Graphics2D g2, Player player, double x, double y, double angle, boolean isLocal) {
            Color bodyColor = CAR_COLORS[Math.floorMod(player.getColorIndex(), CAR_COLORS.length)];
            double len = TrackConfig.CAR_LENGTH;
            double wid = TrackConfig.CAR_WIDTH;

            AffineTransform saved = g2.getTransform();
            g2.translate(x, y);
            g2.rotate(angle);

            // Wheels
            g2.setColor(new Color(20, 20, 22));
            g2.fillRoundRect((int) (-len / 2 + 4), (int) (-wid / 2 - 2), 10, 4, 2, 2);
            g2.fillRoundRect((int) (len / 2 - 14), (int) (-wid / 2 - 2), 10, 4, 2, 2);
            g2.fillRoundRect((int) (-len / 2 + 4), (int) (wid / 2 - 2), 10, 4, 2, 2);
            g2.fillRoundRect((int) (len / 2 - 14), (int) (wid / 2 - 2), 10, 4, 2, 2);

            // Car body
            g2.setColor(bodyColor);
            g2.fillRoundRect((int) (-len / 2), (int) (-wid / 2), (int) len, (int) wid, 8, 8);
            g2.setColor(isLocal ? new Color(255, 225, 80) : new Color(15, 18, 24));
            g2.setStroke(new BasicStroke(isLocal ? 2.2f : 1.4f));
            g2.drawRoundRect((int) (-len / 2), (int) (-wid / 2), (int) len, (int) wid, 8, 8);

            // Windshield & roof cockpit
            g2.setColor(new Color(30, 41, 59));
            g2.fillRoundRect(-3, (int) (-wid / 2 + 3), 12, (int) (wid - 6), 4, 4);

            // Headlights (front = +X direction)
            g2.setColor(new Color(255, 250, 175));
            g2.fillRect((int) (len / 2 - 3), (int) (-wid / 2 + 3), 3, 4);
            g2.fillRect((int) (len / 2 - 3), (int) (wid / 2 - 7), 3, 4);

            g2.setTransform(saved);

            // Player name tag above car (unrotated)
            g2.setFont(new Font("SansSerif", Font.BOLD, 11));
            String tag = isLocal ? player.getName() + " (YOU)" : player.getName();
            int tagW = g2.getFontMetrics().stringWidth(tag);
            int tagX = (int) (x - tagW / 2.0);
            int tagY = (int) (y - 18);

            g2.setColor(new Color(0, 0, 0, 165));
            g2.fillRoundRect(tagX - 4, tagY - 11, tagW + 8, 14, 6, 6);
            g2.setColor(isLocal ? new Color(255, 215, 70) : Color.WHITE);
            g2.drawString(tag, tagX, tagY);
        }

        private void drawCountdownOverlay(Graphics2D g2) {
            GameState state = latestState;
            if (state == null) {
                return;
            }
            boolean inCountdown = GameState.PHASE_COUNTDOWN.equals(state.getPhase());
            boolean justStarted = GameState.PHASE_RACING.equals(state.getPhase()) && state.getElapsedTimeMs() < 750;
            if (!inCountdown && !justStarted) {
                return;
            }
            int sec = inCountdown ? state.getCountdownSeconds() : 0;
            String text = sec > 0 ? String.valueOf(sec) : "GO!";

            g2.setColor(new Color(0, 0, 0, 120));
            g2.fillRoundRect(TrackConfig.WORLD_WIDTH / 2 - 110, TrackConfig.WORLD_HEIGHT / 2 - 65, 220, 130, 24, 24);

            g2.setFont(new Font("SansSerif", Font.BOLD, 64));
            g2.setColor(sec > 0 ? new Color(255, 204, 51) : new Color(74, 222, 128));
            int w = g2.getFontMetrics().stringWidth(text);
            g2.drawString(text, (TrackConfig.WORLD_WIDTH - w) / 2, TrackConfig.WORLD_HEIGHT / 2 + 22);
        }
    }
}
