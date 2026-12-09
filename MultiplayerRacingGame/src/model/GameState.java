package model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Holds a snapshot of the authoritative game state received from the server
 * (or maintained on the server for broadcasting).
 */
public class GameState {

    public static final String PHASE_LOBBY = "LOBBY";
    public static final String PHASE_COUNTDOWN = "COUNTDOWN";
    public static final String PHASE_RACING = "RACING";
    public static final String PHASE_FINISHED = "FINISHED";

    private volatile String phase = PHASE_LOBBY;
    private volatile int countdownSeconds;
    private volatile long elapsedTimeMs;
    private volatile int totalLaps = 3;
    private volatile String winnerName = "";
    private volatile long lastSequenceNumber;
    private volatile List<Player> players = Collections.emptyList();

    public String getPhase() {
        return phase;
    }

    public void setPhase(String phase) {
        this.phase = phase;
    }

    public int getCountdownSeconds() {
        return countdownSeconds;
    }

    public void setCountdownSeconds(int countdownSeconds) {
        this.countdownSeconds = countdownSeconds;
    }

    public long getElapsedTimeMs() {
        return elapsedTimeMs;
    }

    public void setElapsedTimeMs(long elapsedTimeMs) {
        this.elapsedTimeMs = elapsedTimeMs;
    }

    public int getTotalLaps() {
        return totalLaps;
    }

    public void setTotalLaps(int totalLaps) {
        this.totalLaps = totalLaps;
    }

    public String getWinnerName() {
        return winnerName;
    }

    public void setWinnerName(String winnerName) {
        this.winnerName = winnerName;
    }

    public long getLastSequenceNumber() {
        return lastSequenceNumber;
    }

    public void setLastSequenceNumber(long lastSequenceNumber) {
        this.lastSequenceNumber = lastSequenceNumber;
    }

    public List<Player> getPlayers() {
        return players;
    }

    public void setPlayers(List<Player> updatedPlayers) {
        this.players = Collections.unmodifiableList(new ArrayList<>(updatedPlayers));
    }

    /**
     * Finds a player by ID in the current state snapshot, or {@code null} if absent.
     */
    public Player findPlayerById(int playerId) {
        for (Player p : players) {
            if (p.getId() == playerId) {
                return p;
            }
        }
        return null;
    }
}
