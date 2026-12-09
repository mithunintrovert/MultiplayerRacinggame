package server;

import model.Player;
import network.MessageProtocol;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Thread-safe registry of all currently connected players and their TCP handlers.
 *
 * <p>Multiple {@link ClientHandler} threads and the server loop access this class
 * concurrently, so all lookups and mutations use {@link ConcurrentHashMap} and
 * explicit synchronization for multi-step operations like registration and host promotion.
 */
public class PlayerRegistry {

    private final ConcurrentHashMap<Integer, Player> players = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Integer, ClientHandler> handlers = new ConcurrentHashMap<>();
    private final AtomicInteger nextPlayerId = new AtomicInteger(1);
    private final SecureRandom random = new SecureRandom();

    /**
     * Registers a new player atomically, assigning a unique ID, unique color,
     * session token, and host status if no host currently exists.
     *
     * @param requestedName sanitized player name
     * @param handler       TCP handler associated with the client socket
     * @return the created {@link Player}, or {@code null} if the lobby is full
     */
    public synchronized Player registerPlayer(String requestedName, ClientHandler handler) {
        if (players.size() >= MessageProtocol.MAX_PLAYERS) {
            return null;
        }

        int id = nextPlayerId.getAndIncrement();
        String uniqueName = makeUniqueName(requestedName);
        int colorIndex = pickAvailableColorIndex();
        String sessionToken = generateSessionToken();

        Player player = new Player(id, uniqueName, colorIndex, sessionToken);
        if (players.isEmpty() || getHostPlayer() == null) {
            player.setHost(true);
        }

        players.put(id, player);
        handlers.put(id, handler);
        return player;
    }

    /**
     * Removes a disconnected player and promotes a new host if necessary.
     *
     * @return the removed {@link Player}, or {@code null} if not registered
     */
    public synchronized Player removePlayer(int playerId) {
        handlers.remove(playerId);
        Player removed = players.remove(playerId);
        if (removed == null) {
            return null;
        }

        removed.setConnected(false);
        if (removed.isHost() && !players.isEmpty()) {
            removed.setHost(false);
            Player nextHost = getPlayersSnapshot().get(0);
            nextHost.setHost(true);
        }
        return removed;
    }

    public Player getPlayer(int playerId) {
        return players.get(playerId);
    }

    public ClientHandler getHandler(int playerId) {
        return handlers.get(playerId);
    }

    public int getPlayerCount() {
        return players.size();
    }

    /**
     * Returns an ordered snapshot of connected players sorted by player ID.
     */
    public List<Player> getPlayersSnapshot() {
        List<Player> list = new ArrayList<>(players.values());
        list.sort(Comparator.comparingInt(Player::getId));
        return list;
    }

    /**
     * Returns the current lobby host player, or {@code null} if empty.
     */
    public Player getHostPlayer() {
        for (Player player : players.values()) {
            if (player.isHost()) {
                return player;
            }
        }
        return null;
    }

    /**
     * Sends a protocol line to every registered client.
     */
    public void broadcast(String message) {
        for (ClientHandler handler : handlers.values()) {
            handler.send(message);
        }
    }

    /**
     * Sends a protocol line to every registered client except one.
     */
    public void broadcastExcept(int excludedPlayerId, String message) {
        for (var entry : handlers.entrySet()) {
            if (entry.getKey() != excludedPlayerId) {
                entry.getValue().send(message);
            }
        }
    }

    /**
     * Notifies all clients of server shutdown and closes all client sockets.
     */
    public void closeAll() {
        String shutdownMsg = MessageProtocol.encode(MessageProtocol.SERVER_SHUTDOWN, "Server is shutting down");
        for (ClientHandler handler : handlers.values()) {
            handler.send(shutdownMsg);
            handler.close();
        }
        handlers.clear();
        players.clear();
    }

    private String makeUniqueName(String baseName) {
        Set<String> existing = new HashSet<>();
        for (Player p : players.values()) {
            existing.add(p.getName().toLowerCase());
        }
        if (!existing.contains(baseName.toLowerCase())) {
            return baseName;
        }
        int suffix = 2;
        while (true) {
            String suffixStr = "_" + suffix;
            int maxBaseLen = Math.max(1, 16 - suffixStr.length());
            String truncated = baseName.length() > maxBaseLen ? baseName.substring(0, maxBaseLen) : baseName;
            String candidate = truncated + suffixStr;
            if (!existing.contains(candidate.toLowerCase())) {
                return candidate;
            }
            suffix++;
        }
    }

    private int pickAvailableColorIndex() {
        Set<Integer> usedColors = new HashSet<>();
        for (Player p : players.values()) {
            usedColors.add(p.getColorIndex());
        }
        for (int i = 0; i < Player.CAR_COLOR_NAMES.length; i++) {
            if (!usedColors.contains(i)) {
                return i;
            }
        }
        return players.size() % Player.CAR_COLOR_NAMES.length;
    }

    private String generateSessionToken() {
        byte[] bytes = new byte[8];
        random.nextBytes(bytes);
        StringBuilder sb = new StringBuilder(16);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
