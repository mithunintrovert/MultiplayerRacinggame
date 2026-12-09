package network;

import model.GameMessage;
import model.Player;
import model.PlayerInput;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * Defines the text-based wire protocol shared between server and clients.
 *
 * <p>Messages are UTF-8 lines formatted as {@code TYPE|field1|field2|...}.
 * Using a strict delimiter and field sanitization prevents clients from
 * injecting fake commands via player names or corrupted payloads.
 */
public final class MessageProtocol {

    public static final int DEFAULT_TCP_PORT = 5000;
    public static final int DEFAULT_UDP_PORT = 5001;
    public static final int MAX_PLAYERS = 8;

    public static final String FIELD_DELIMITER = "|";
    public static final String LIST_DELIMITER = ";";
    public static final String SUBFIELD_DELIMITER = ",";

    // Client -> Server commands
    public static final String JOIN = "JOIN";
    public static final String READY = "READY";
    public static final String START_RACE = "START_RACE";
    public static final String UDP_HELLO = "UDP_HELLO";
    public static final String INPUT = "INPUT";
    public static final String RESTART_RACE = "RESTART_RACE";
    public static final String LEAVE = "LEAVE";
    public static final String PING = "PING";

    // Server -> Client commands
    public static final String WELCOME = "WELCOME";
    public static final String LOBBY_UPDATE = "LOBBY_UPDATE";
    public static final String RACE_START = "RACE_START";
    public static final String COUNTDOWN = "COUNTDOWN";
    public static final String STATE = "STATE";
    public static final String RACE_FINISH = "RACE_FINISH";
    public static final String PLAYER_LEFT = "PLAYER_LEFT";
    public static final String SERVER_SHUTDOWN = "SERVER_SHUTDOWN";
    public static final String PONG = "PONG";
    public static final String ERROR = "ERROR";

    private MessageProtocol() {
    }

    /**
     * Encodes a command type and payload fields into a single protocol line (without trailing newline).
     */
    public static String encode(String type, Object... fields) {
        StringBuilder sb = new StringBuilder(sanitize(type));
        for (Object field : fields) {
            sb.append(FIELD_DELIMITER);
            sb.append(sanitize(field == null ? "" : String.valueOf(field)));
        }
        return sb.toString();
    }

    /**
     * Parses a raw incoming line into a {@link GameMessage}, or {@code null} if invalid.
     */
    public static GameMessage parse(String rawLine) {
        if (rawLine == null) {
            return null;
        }
        String trimmed = rawLine.replace("\uFEFF", "").trim();
        if (trimmed.isEmpty() || trimmed.length() > 4096) {
            return null;
        }
        String[] parts = trimmed.split("\\|", -1);
        String type = parts[0].trim().toUpperCase();
        if (type.isEmpty()) {
            return null;
        }
        List<String> fields = new ArrayList<>(Math.max(0, parts.length - 1));
        for (int i = 1; i < parts.length; i++) {
            fields.add(parts[i]);
        }
        return new GameMessage(type, fields);
    }

    /**
     * Validates and normalizes a player display name so it cannot break protocol framing.
     *
     * @return sanitized name (1-16 chars), or {@code null} if invalid
     */
    public static String validatePlayerName(String rawName) {
        if (rawName == null) {
            return null;
        }
        // Keep only safe printable characters (letters, digits, spaces, underscore, hyphen)
        String cleaned = rawName.trim().replaceAll("[^a-zA-Z0-9_\\- ]", "");
        cleaned = cleaned.replaceAll("\\s+", " ").trim();
        if (cleaned.isEmpty()) {
            return null;
        }
        if (cleaned.length() > 16) {
            cleaned = cleaned.substring(0, 16).trim();
        }
        return cleaned.isEmpty() ? null : cleaned;
    }

    /**
     * Encodes the full lobby roster into a single {@code LOBBY_UPDATE} message:
     * {@code LOBBY_UPDATE|phase|id,name,colorIndex,ready,host;...}
     */
    public static String encodeLobbyUpdate(String phase, Collection<Player> players) {
        StringBuilder roster = new StringBuilder();
        boolean first = true;
        for (Player p : players) {
            if (!first) {
                roster.append(LIST_DELIMITER);
            }
            first = false;
            roster.append(p.getId()).append(SUBFIELD_DELIMITER)
                    .append(sanitizeSubfield(p.getName())).append(SUBFIELD_DELIMITER)
                    .append(p.getColorIndex()).append(SUBFIELD_DELIMITER)
                    .append(p.isReady()).append(SUBFIELD_DELIMITER)
                    .append(p.isHost());
        }
        return encode(LOBBY_UPDATE, phase, roster.toString());
    }

    /**
     * Encodes player keyboard controls:
     * {@code INPUT|playerId|sessionToken|seq|up(1/0)|down(1/0)|left(1/0)|right(1/0)}
     */
    public static String encodeInput(int playerId, String sessionToken, PlayerInput input) {
        return encode(
                INPUT,
                playerId,
                sessionToken,
                input.getSequenceNumber(),
                input.isUp() ? 1 : 0,
                input.isDown() ? 1 : 0,
                input.isLeft() ? 1 : 0,
                input.isRight() ? 1 : 0
        );
    }

    /**
     * Encodes the full authoritative race snapshot:
     * {@code STATE|seq|phase|elapsedMs|totalLaps|id,name,colorIndex,x,y,angle,speed,lap,rank,finished,finishTimeMs;...}
     */
    public static String encodeState(long seq, String phase, long elapsedMs, int totalLaps, Collection<Player> players) {
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (Player p : players) {
            if (!first) {
                sb.append(LIST_DELIMITER);
            }
            first = false;
            sb.append(p.getId()).append(SUBFIELD_DELIMITER)
                    .append(sanitizeSubfield(p.getName())).append(SUBFIELD_DELIMITER)
                    .append(p.getColorIndex()).append(SUBFIELD_DELIMITER)
                    .append(String.format(Locale.US, "%.2f", p.getX())).append(SUBFIELD_DELIMITER)
                    .append(String.format(Locale.US, "%.2f", p.getY())).append(SUBFIELD_DELIMITER)
                    .append(String.format(Locale.US, "%.4f", p.getAngle())).append(SUBFIELD_DELIMITER)
                    .append(String.format(Locale.US, "%.2f", p.getSpeed())).append(SUBFIELD_DELIMITER)
                    .append(p.getLap()).append(SUBFIELD_DELIMITER)
                    .append(p.getRank()).append(SUBFIELD_DELIMITER)
                    .append(p.isFinished() ? 1 : 0).append(SUBFIELD_DELIMITER)
                    .append(p.getFinishTimeMs()).append(SUBFIELD_DELIMITER)
                    .append(p.isHost() ? 1 : 0);
        }
        return encode(STATE, seq, phase, elapsedMs, totalLaps, sb.toString());
    }

    /**
     * Encodes the final authoritative race results sent reliably over TCP:
     * {@code RACE_FINISH|winnerName|elapsedMs|totalLaps|id,name,colorIndex,lap,rank,finished,finishTimeMs,host;...}
     */
    public static String encodeRaceFinish(String winnerName, long elapsedMs, int totalLaps, Collection<Player> rankedPlayers) {
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (Player p : rankedPlayers) {
            if (!first) {
                sb.append(LIST_DELIMITER);
            }
            first = false;
            sb.append(p.getId()).append(SUBFIELD_DELIMITER)
                    .append(sanitizeSubfield(p.getName())).append(SUBFIELD_DELIMITER)
                    .append(p.getColorIndex()).append(SUBFIELD_DELIMITER)
                    .append(p.getLap()).append(SUBFIELD_DELIMITER)
                    .append(p.getRank()).append(SUBFIELD_DELIMITER)
                    .append(p.isFinished() ? 1 : 0).append(SUBFIELD_DELIMITER)
                    .append(p.getFinishTimeMs()).append(SUBFIELD_DELIMITER)
                    .append(p.isHost() ? 1 : 0);
        }
        return encode(RACE_FINISH, winnerName, elapsedMs, totalLaps, sb.toString());
    }

    /**
     * Strips protocol delimiters and line breaks from outgoing text fields.
     */
    public static String sanitize(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\r", "")
                .replace("\n", "")
                .replace(FIELD_DELIMITER, "/");
    }

    private static String sanitizeSubfield(String value) {
        return sanitize(value)
                .replace(LIST_DELIMITER, " ")
                .replace(SUBFIELD_DELIMITER, " ");
    }
}
