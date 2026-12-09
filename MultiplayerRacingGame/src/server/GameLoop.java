package server;

import model.GameState;
import model.Player;
import model.TrackConfig;
import network.MessageProtocol;
import network.UDPHandler;

import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Fixed-timestep authoritative server loop (~30 ticks/second).
 *
 * <p>Runs on a dedicated {@link ScheduledExecutorService} thread, stepping
 * {@link GameManager} physics and broadcasting {@code STATE} snapshots to all
 * connected clients.
 */
public class GameLoop {

    public static final int TICK_INTERVAL_MS = 33; // ~30 Hz authoritative tick
    public static final int COUNTDOWN_SECONDS = 3;

    private final PlayerRegistry playerRegistry;
    private final GameManager gameManager;
    private final UDPHandler udpHandler;
    private final AtomicLong stateSequence = new AtomicLong(1);

    private ScheduledExecutorService scheduler;
    private volatile String phase = GameState.PHASE_LOBBY;
    private volatile long countdownStartNanos;
    private volatile int lastCountdownSent;
    private volatile long raceStartNanos;
    private volatile long lastTickNanos;
    private volatile long elapsedTimeMs;
    private volatile String lastWinnerName = "";
    private volatile int totalLaps = Math.max(1, Math.min(10,
            Integer.getInteger("racing.laps", TrackConfig.DEFAULT_TOTAL_LAPS)));

    public GameLoop(PlayerRegistry playerRegistry, GameManager gameManager, UDPHandler udpHandler) {
        this.playerRegistry = playerRegistry;
        this.gameManager = gameManager;
        this.udpHandler = udpHandler;
    }

    /**
     * Starts the scheduled tick task.
     */
    public synchronized void start() {
        if (scheduler != null && !scheduler.isShutdown()) {
            return;
        }
        lastTickNanos = System.nanoTime();
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "server-game-loop");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleAtFixedRate(this::tickSafe, TICK_INTERVAL_MS, TICK_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    /**
     * Stops the scheduled tick task cleanly.
     */
    public synchronized void stop() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
    }

    /**
     * Places cars on the starting grid, enters countdown, and broadcasts initial messages.
     */
    public synchronized void startRace() {
        List<Player> players = playerRegistry.getPlayersSnapshot();
        gameManager.placeCarsOnStartingGrid(players);
        this.elapsedTimeMs = 0L;
        this.countdownStartNanos = System.nanoTime();
        this.lastTickNanos = this.countdownStartNanos;
        this.lastCountdownSent = COUNTDOWN_SECONDS;
        this.phase = GameState.PHASE_COUNTDOWN;

        playerRegistry.broadcast(MessageProtocol.encode(MessageProtocol.RACE_START, totalLaps));
        playerRegistry.broadcast(MessageProtocol.encode(MessageProtocol.COUNTDOWN, COUNTDOWN_SECONDS));
        broadcastStateSnapshot(players, true);
    }

    /**
     * Resets the session back to lobby state.
     */
    public synchronized void resetToLobby() {
        this.phase = GameState.PHASE_LOBBY;
        this.elapsedTimeMs = 0L;
        this.lastWinnerName = "";
        for (Player p : playerRegistry.getPlayersSnapshot()) {
            p.setReady(false);
            p.getInput().reset();
        }
    }

    /**
     * Re-broadcasts the final results table (e.g., if a player leaves on the Results screen
     * and another player is promoted to host).
     */
    public synchronized void broadcastFinalResults() {
        if (!GameState.PHASE_FINISHED.equals(phase)) {
            return;
        }
        List<Player> players = playerRegistry.getPlayersSnapshot();
        if (players.isEmpty()) {
            resetToLobby();
            return;
        }
        players.sort(Comparator.comparingInt(Player::getRank));
        String finishMsg = MessageProtocol.encodeRaceFinish(lastWinnerName, elapsedTimeMs, totalLaps, players);
        playerRegistry.broadcast(finishMsg);
    }

    public String getPhase() {
        return phase;
    }

    public int getTotalLaps() {
        return totalLaps;
    }

    private void tickSafe() {
        try {
            tick();
        } catch (Exception e) {
            System.err.println("[GameLoop] Error during tick: " + e.getMessage());
        }
    }

    private void tick() {
        long now = System.nanoTime();
        double dt = (now - lastTickNanos) / 1_000_000_000.0;
        lastTickNanos = now;
        // Clamp dt so a temporary OS pause never causes huge physics jumps
        dt = Math.min(dt, 0.1);

        if (GameState.PHASE_COUNTDOWN.equals(phase)) {
            List<Player> players = playerRegistry.getPlayersSnapshot();
            if (players.isEmpty()) {
                resetToLobby();
                return;
            }
            long countdownElapsedMs = (now - countdownStartNanos) / 1_000_000L;
            int remaining = COUNTDOWN_SECONDS - (int) (countdownElapsedMs / 1000L);
            if (remaining > 0) {
                if (remaining < lastCountdownSent) {
                    lastCountdownSent = remaining;
                    playerRegistry.broadcast(MessageProtocol.encode(MessageProtocol.COUNTDOWN, remaining));
                }
                broadcastStateSnapshot(players, false);
            } else {
                // Countdown reached 0 ("GO!"): unlock cars and start official race timer
                phase = GameState.PHASE_RACING;
                raceStartNanos = now;
                elapsedTimeMs = 0L;
                playerRegistry.broadcast(MessageProtocol.encode(MessageProtocol.COUNTDOWN, 0));
                broadcastStateSnapshot(players, true);
            }
            return;
        }

        if (!GameState.PHASE_RACING.equals(phase)) {
            return;
        }

        List<Player> players = playerRegistry.getPlayersSnapshot();
        if (players.isEmpty()) {
            resetToLobby();
            return;
        }

        elapsedTimeMs = (now - raceStartNanos) / 1_000_000L;
        gameManager.updateMovement(players, dt, elapsedTimeMs, totalLaps);
        Player winner = gameManager.updateRankings(players);
        if (winner != null) {
            finishRace(winner, players);
        } else {
            broadcastStateSnapshot(players, false);
        }
    }

    private void finishRace(Player winner, List<Player> players) {
        this.phase = GameState.PHASE_FINISHED;
        this.lastWinnerName = winner.getName();
        players.sort(Comparator.comparingInt(Player::getRank));
        broadcastStateSnapshot(players, true);

        String finishMsg = MessageProtocol.encodeRaceFinish(lastWinnerName, elapsedTimeMs, totalLaps, players);
        playerRegistry.broadcast(finishMsg);
        System.out.println("[GameLoop] Race finished! Winner: " + winner.getName()
                + " (" + winner.getFinishTimeMs() + " ms)");
    }

    private void broadcastStateSnapshot(List<Player> players, boolean forceTcp) {
        long seq = stateSequence.getAndIncrement();
        String stateMsg = MessageProtocol.encodeState(seq, phase, elapsedTimeMs, totalLaps, players);

        if (forceTcp || udpHandler == null || !udpHandler.isRunning()) {
            playerRegistry.broadcast(stateMsg);
            return;
        }

        // Send high-frequency snapshots via UDP for authenticated endpoints; fall back to TCP if unbound
        for (Player p : players) {
            if (p.getUdpAddress() != null && p.getUdpPort() > 0) {
                udpHandler.send(stateMsg, p.getUdpAddress(), p.getUdpPort());
            } else {
                ClientHandler handler = playerRegistry.getHandler(p.getId());
                if (handler != null) {
                    handler.send(stateMsg);
                }
            }
        }
    }
}
