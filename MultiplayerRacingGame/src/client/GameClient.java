package client;

import model.GameMessage;
import model.GameState;
import model.Player;
import model.PlayerInput;
import network.MessageProtocol;
import network.TCPClient;
import network.UDPHandler;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Client-side network coordinator and standalone TCP client entry point.
 *
 * <p>Manages the {@link TCPClient} connection, local player session identity,
 * and synchronized {@link GameState}, notifying registered {@link ClientListener}s
 * whenever lobby or connection state changes.
 */
public class GameClient {

    /**
     * Listener interface implemented by UI screens (or CLI tools) to react to server events.
     */
    public interface ClientListener {
        default void onWelcome(Player localPlayer) {}
        default void onLobbyUpdated(GameState state) {}
        default void onPhaseChanged(GameState state) {}
        default void onStateUpdated(GameState state) {}
        default void onPlayerLeft(int playerId, String playerName) {}
        default void onServerMessage(String info) {}
        default void onError(String errorMessage) {}
        default void onDisconnected(String reason) {}
    }

    private static final int CONNECT_TIMEOUT_MS = 5000;

    private final GameState gameState = new GameState();
    private final List<ClientListener> listeners = new CopyOnWriteArrayList<>();
    private final TCPClient tcpClient;
    private final Object stateLock = new Object();

    private volatile int localPlayerId = -1;
    private volatile String localPlayerName = "";
    private volatile int localColorIndex;
    private volatile String sessionToken = "";
    private volatile boolean host;
    private volatile boolean ready;
    private volatile String serverHost = "127.0.0.1";
    private volatile int serverTcpPort = MessageProtocol.DEFAULT_TCP_PORT;
    private volatile int serverUdpPort = MessageProtocol.DEFAULT_UDP_PORT;
    private volatile InetAddress serverInetAddress;
    private volatile boolean udpActive;
    private UDPHandler udpHandler;
    private ScheduledExecutorService inputScheduler;

    public GameClient() {
        this.tcpClient = new TCPClient(this::handleServerMessage, this::handleDisconnect);
    }

    public void addListener(ClientListener listener) {
        listeners.add(listener);
    }

    public void removeListener(ClientListener listener) {
        listeners.remove(listener);
    }

    /**
     * Connects to the server over TCP and sends the initial {@code JOIN} registration message.
     */
    public void connectAndJoin(String host, int port, String playerName) throws IOException {
        String validName = MessageProtocol.validatePlayerName(playerName);
        if (validName == null) {
            throw new IllegalArgumentException("Player name must contain 1-16 alphanumeric characters.");
        }

        this.serverHost = host;
        this.serverTcpPort = port;
        this.ready = false;
        this.localPlayerId = -1;

        tcpClient.connect(host, port, CONNECT_TIMEOUT_MS);
        tcpClient.send(MessageProtocol.encode(MessageProtocol.JOIN, validName));
    }

    public void sendReady(boolean isReady) {
        this.ready = isReady;
        tcpClient.send(MessageProtocol.encode(MessageProtocol.READY, isReady));
    }

    public void sendStartRace() {
        tcpClient.send(MessageProtocol.encode(MessageProtocol.START_RACE));
    }

    public void sendRestartRace() {
        tcpClient.send(MessageProtocol.encode(MessageProtocol.RESTART_RACE));
    }

    public void sendPing() {
        tcpClient.send(MessageProtocol.encode(MessageProtocol.PING));
    }

    public void sendInput(PlayerInput input) {
        if (!tcpClient.isConnected() || localPlayerId <= 0 || sessionToken.isEmpty()) {
            return;
        }
        String encoded = MessageProtocol.encodeInput(localPlayerId, sessionToken, input);
        if (udpHandler != null && udpHandler.isRunning() && serverInetAddress != null && serverUdpPort > 0) {
            udpHandler.send(encoded, serverInetAddress, serverUdpPort);
        } else {
            tcpClient.send(encoded);
        }
    }

    /**
     * Starts a background 30 Hz input sender off the Swing Event Dispatch Thread.
     */
    public synchronized void startInputLoop(Supplier<PlayerInput> inputSupplier) {
        stopInputLoop();
        sendUdpHello();
        inputScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "client-input-sender");
            t.setDaemon(true);
            return t;
        });
        inputScheduler.scheduleAtFixedRate(() -> {
            try {
                if (tcpClient.isConnected()) {
                    sendInput(inputSupplier.get());
                }
            } catch (Exception ignored) {
            }
        }, 0, 33, TimeUnit.MILLISECONDS);
    }

    public synchronized void stopInputLoop() {
        if (inputScheduler != null) {
            inputScheduler.shutdownNow();
            inputScheduler = null;
        }
    }

    public void disconnect() {
        stopInputLoop();
        stopUdp();
        if (tcpClient.isConnected()) {
            tcpClient.send(MessageProtocol.encode(MessageProtocol.LEAVE));
            tcpClient.disconnect();
        }
        resetSession();
    }

    private void handleServerMessage(GameMessage message) {
        switch (message.getType()) {
            case MessageProtocol.WELCOME -> handleWelcome(message);
            case MessageProtocol.LOBBY_UPDATE -> handleLobbyUpdate(message);
            case MessageProtocol.RACE_START -> handleRaceStart(message);
            case MessageProtocol.COUNTDOWN -> handleCountdown(message);
            case MessageProtocol.STATE -> handleStateUpdate(message);
            case MessageProtocol.RACE_FINISH -> handleRaceFinish(message);
            case MessageProtocol.PLAYER_LEFT -> handlePlayerLeft(message);
            case MessageProtocol.SERVER_SHUTDOWN -> {
                String reason = message.getField(0) != null ? message.getField(0) : "Server shutting down";
                for (ClientListener l : listeners) {
                    l.onServerMessage("Server notice: " + reason);
                }
            }
            case MessageProtocol.PONG -> {
                for (ClientListener l : listeners) {
                    l.onServerMessage("PONG received from server");
                }
            }
            case MessageProtocol.ERROR -> {
                String err = message.getField(0) != null ? message.getField(0) : "Unknown server error";
                for (ClientListener l : listeners) {
                    l.onError(err);
                }
            }
            default -> {
                for (ClientListener l : listeners) {
                    l.onServerMessage("Received " + message.getType());
                }
            }
        }
    }

    private void handleWelcome(GameMessage message) {
        try {
            this.localPlayerId = Integer.parseInt(message.getField(0));
            this.localPlayerName = message.getField(1);
            this.localColorIndex = Integer.parseInt(message.getField(2));
            this.sessionToken = message.getField(3);
            this.host = Boolean.parseBoolean(message.getField(4));
            if (message.getFieldCount() >= 6) {
                this.serverUdpPort = Integer.parseInt(message.getField(5));
            } else {
                this.serverUdpPort = this.serverTcpPort + 1;
            }

            startUdpAndGreet();

            Player local = new Player(localPlayerId, localPlayerName, localColorIndex, sessionToken);
            local.setHost(host);
            for (ClientListener l : listeners) {
                l.onWelcome(local);
            }
        } catch (NumberFormatException e) {
            for (ClientListener l : listeners) {
                l.onError("Invalid WELCOME payload from server");
            }
        }
    }

    private synchronized void startUdpAndGreet() {
        stopUdp();
        try {
            this.serverInetAddress = InetAddress.getByName(serverHost);
            this.udpHandler = new UDPHandler(0, this::handleUdpPacket);
            this.udpHandler.start();
            sendUdpHello();
        } catch (UnknownHostException | SocketException e) {
            this.udpActive = false;
            System.err.println("[GameClient] UDP init failed; continuing on TCP fallback: " + e.getMessage());
        }
    }

    private void sendUdpHello() {
        if (udpHandler != null && udpHandler.isRunning() && serverInetAddress != null
                && localPlayerId > 0 && !sessionToken.isEmpty()) {
            udpHandler.send(MessageProtocol.encode(MessageProtocol.UDP_HELLO, localPlayerId, sessionToken),
                    serverInetAddress, serverUdpPort);
        }
    }

    private synchronized void stopUdp() {
        udpActive = false;
        if (udpHandler != null) {
            udpHandler.stop();
            udpHandler = null;
        }
    }

    private void handleUdpPacket(String payload, DatagramPacket packet) {
        if (serverInetAddress != null && !packet.getAddress().equals(serverInetAddress)) {
            if (!(packet.getAddress().isLoopbackAddress() && serverInetAddress.isLoopbackAddress())) {
                return;
            }
        }
        GameMessage message = MessageProtocol.parse(payload);
        if (message == null) {
            return;
        }
        if (MessageProtocol.STATE.equals(message.getType())) {
            udpActive = true;
            handleStateUpdate(message);
        }
    }

    private void handleLobbyUpdate(GameMessage message) {
        String phase = message.getField(0) != null ? message.getField(0) : GameState.PHASE_LOBBY;
        String rosterRaw = message.getField(1);

        List<Player> parsedPlayers = new ArrayList<>();
        if (rosterRaw != null && !rosterRaw.isEmpty()) {
            String[] entries = rosterRaw.split(MessageProtocol.LIST_DELIMITER);
            for (String entry : entries) {
                if (entry.isEmpty()) {
                    continue;
                }
                String[] parts = entry.split(MessageProtocol.SUBFIELD_DELIMITER, -1);
                if (parts.length < 5) {
                    continue;
                }
                try {
                    int id = Integer.parseInt(parts[0]);
                    String name = parts[1];
                    int colorIndex = Integer.parseInt(parts[2]);
                    boolean isReady = Boolean.parseBoolean(parts[3]);
                    boolean isHost = Boolean.parseBoolean(parts[4]);

                    Player p = new Player(id, name, colorIndex, "");
                    p.setReady(isReady);
                    p.setHost(isHost);
                    if (id == localPlayerId) {
                        this.host = isHost;
                        this.ready = isReady;
                    }
                    parsedPlayers.add(p);
                } catch (NumberFormatException ignored) {
                }
            }
        }

        if (GameState.PHASE_LOBBY.equals(phase)) {
            gameState.setLastSequenceNumber(0L);
            gameState.setPhase(phase);
            gameState.setPlayers(parsedPlayers);
            for (ClientListener l : listeners) {
                l.onLobbyUpdated(gameState);
            }
        }
    }

    private void handleRaceStart(GameMessage message) {
        int laps = gameState.getTotalLaps();
        if (message.getFieldCount() >= 1) {
            try {
                laps = Integer.parseInt(message.getField(0));
            } catch (NumberFormatException ignored) {
            }
        }
        gameState.setTotalLaps(laps);
        gameState.setLastSequenceNumber(0L);
        gameState.setElapsedTimeMs(0L);
        gameState.setCountdownSeconds(3);
        gameState.setWinnerName("");
        gameState.setPhase(GameState.PHASE_COUNTDOWN);
        for (ClientListener l : listeners) {
            l.onPhaseChanged(gameState);
        }
    }

    private void handleCountdown(GameMessage message) {
        if (message.getFieldCount() < 1) {
            return;
        }
        try {
            int sec = Integer.parseInt(message.getField(0));
            gameState.setCountdownSeconds(sec);
            if (sec > 0) {
                gameState.setPhase(GameState.PHASE_COUNTDOWN);
            } else {
                gameState.setPhase(GameState.PHASE_RACING);
            }
            for (ClientListener l : listeners) {
                l.onPhaseChanged(gameState);
            }
        } catch (NumberFormatException ignored) {
        }
    }

    private void handleStateUpdate(GameMessage message) {
        if (message.getFieldCount() < 5) {
            return;
        }
        try {
            long seq = Long.parseLong(message.getField(0));
            String phase = message.getField(1);
            long elapsedMs = Long.parseLong(message.getField(2));
            int totalLaps = Integer.parseInt(message.getField(3));
            String playersRaw = message.getField(4);

            List<Player> updated = new ArrayList<>();
            if (playersRaw != null && !playersRaw.isEmpty()) {
                String[] entries = playersRaw.split(MessageProtocol.LIST_DELIMITER);
                for (String entry : entries) {
                    if (entry.isEmpty()) {
                        continue;
                    }
                    String[] parts = entry.split(MessageProtocol.SUBFIELD_DELIMITER, -1);
                    if (parts.length < 11) {
                        continue;
                    }
                    int id = Integer.parseInt(parts[0]);
                    String name = parts[1];
                    int colorIndex = Integer.parseInt(parts[2]);
                    double x = Double.parseDouble(parts[3]);
                    double y = Double.parseDouble(parts[4]);
                    double angle = Double.parseDouble(parts[5]);
                    double speed = Double.parseDouble(parts[6]);
                    int lap = Integer.parseInt(parts[7]);
                    int rank = Integer.parseInt(parts[8]);
                    boolean finished = "1".equals(parts[9]) || Boolean.parseBoolean(parts[9]);
                    long finishTimeMs = Long.parseLong(parts[10]);
                    boolean isHost = parts.length >= 12 && ("1".equals(parts[11]) || Boolean.parseBoolean(parts[11]));

                    Player p = new Player(id, name, colorIndex, "");
                    p.setX(x);
                    p.setY(y);
                    p.setAngle(angle);
                    p.setSpeed(speed);
                    p.setLap(lap);
                    p.setRank(rank);
                    p.setFinished(finished);
                    p.setFinishTimeMs(finishTimeMs);
                    p.setHost(isHost);
                    if (id == localPlayerId) {
                        this.host = isHost;
                    }
                    updated.add(p);
                }
            }

            boolean phaseChanged;
            synchronized (stateLock) {
                if (seq <= gameState.getLastSequenceNumber()) {
                    return;
                }
                String prevPhase = gameState.getPhase();
                gameState.setLastSequenceNumber(seq);
                gameState.setPhase(phase);
                gameState.setElapsedTimeMs(elapsedMs);
                gameState.setTotalLaps(totalLaps);
                gameState.setPlayers(updated);
                phaseChanged = !phase.equals(prevPhase);
            }

            if (phaseChanged) {
                for (ClientListener l : listeners) {
                    l.onPhaseChanged(gameState);
                }
            }
            for (ClientListener l : listeners) {
                l.onStateUpdated(gameState);
            }
        } catch (NumberFormatException ignored) {
        }
    }

    private void handleRaceFinish(GameMessage message) {
        if (message.getFieldCount() < 4) {
            return;
        }
        try {
            String winnerName = message.getField(0);
            long elapsedMs = Long.parseLong(message.getField(1));
            int totalLaps = Integer.parseInt(message.getField(2));
            String rankingsRaw = message.getField(3);

            List<Player> ranked = new ArrayList<>();
            if (rankingsRaw != null && !rankingsRaw.isEmpty()) {
                String[] entries = rankingsRaw.split(MessageProtocol.LIST_DELIMITER);
                for (String entry : entries) {
                    if (entry.isEmpty()) {
                        continue;
                    }
                    String[] parts = entry.split(MessageProtocol.SUBFIELD_DELIMITER, -1);
                    if (parts.length < 7) {
                        continue;
                    }
                    int id = Integer.parseInt(parts[0]);
                    String name = parts[1];
                    int colorIndex = Integer.parseInt(parts[2]);
                    int lap = Integer.parseInt(parts[3]);
                    int rank = Integer.parseInt(parts[4]);
                    boolean finished = "1".equals(parts[5]) || Boolean.parseBoolean(parts[5]);
                    long finishTimeMs = Long.parseLong(parts[6]);
                    boolean isHost = parts.length >= 8 && ("1".equals(parts[7]) || Boolean.parseBoolean(parts[7]));

                    Player p = new Player(id, name, colorIndex, "");
                    p.setLap(lap);
                    p.setRank(rank);
                    p.setFinished(finished);
                    p.setFinishTimeMs(finishTimeMs);
                    p.setHost(isHost);
                    if (id == localPlayerId) {
                        this.host = isHost;
                    }
                    ranked.add(p);
                }
            }

            gameState.setWinnerName(winnerName);
            gameState.setElapsedTimeMs(elapsedMs);
            gameState.setTotalLaps(totalLaps);
            gameState.setPlayers(ranked);
            gameState.setPhase(GameState.PHASE_FINISHED);

            for (ClientListener l : listeners) {
                l.onPhaseChanged(gameState);
            }
        } catch (NumberFormatException ignored) {
        }
    }

    private void handlePlayerLeft(GameMessage message) {
        try {
            int leftId = Integer.parseInt(message.getField(0));
            String leftName = message.getField(1) != null ? message.getField(1) : "Player";
            for (ClientListener l : listeners) {
                l.onPlayerLeft(leftId, leftName);
            }
        } catch (NumberFormatException ignored) {
        }
    }

    private void handleDisconnect(String reason) {
        stopInputLoop();
        stopUdp();
        resetSession();
        for (ClientListener l : listeners) {
            l.onDisconnected(reason);
        }
    }

    private void resetSession() {
        this.localPlayerId = -1;
        this.sessionToken = "";
        this.host = false;
        this.ready = false;
        this.udpActive = false;
        this.serverInetAddress = null;
        this.gameState.setLastSequenceNumber(0L);
    }

    public boolean isConnected() {
        return tcpClient.isConnected();
    }

    public boolean isUdpActive() {
        return udpActive;
    }

    public GameState getGameState() {
        return gameState;
    }

    public int getLocalPlayerId() {
        return localPlayerId;
    }

    public String getLocalPlayerName() {
        return localPlayerName;
    }

    public int getLocalColorIndex() {
        return localColorIndex;
    }

    public String getSessionToken() {
        return sessionToken;
    }

    public boolean isHost() {
        return host;
    }

    public boolean isReady() {
        return ready;
    }

    public String getServerHost() {
        return serverHost;
    }

    public int getServerTcpPort() {
        return serverTcpPort;
    }

    /**
     * Launches the Swing GUI client by default, or CLI mode when {@code --cli} is passed.
     *
     * <p>GUI usage: {@code java -cp out client.GameClient}
     * <p>CLI usage: {@code java -cp out client.GameClient --cli [host] [port] [playerName]}
     */
    public static void main(String[] args) {
        if (args.length > 0 && "--cli".equalsIgnoreCase(args[0])) {
            String[] cliArgs = new String[Math.max(0, args.length - 1)];
            System.arraycopy(args, 1, cliArgs, 0, cliArgs.length);
            runCli(cliArgs);
            return;
        }

        javax.swing.SwingUtilities.invokeLater(() -> {
            GameClient client = new GameClient();
            GameWindow window = new GameWindow(client);
            window.setVisible(true);
        });
    }

    private static void runCli(String[] args) {
        String host = args.length >= 1 ? args[0] : "127.0.0.1";
        int port = MessageProtocol.DEFAULT_TCP_PORT;
        if (args.length >= 2) {
            try {
                port = Integer.parseInt(args[1]);
            } catch (NumberFormatException e) {
                System.err.println("Invalid port '" + args[1] + "'. Using default " + port);
            }
        }
        String name = args.length >= 3 ? args[2] : "Player1";

        GameClient client = new GameClient();
        client.addListener(new ClientListener() {
            @Override
            public void onWelcome(Player localPlayer) {
                System.out.println("[Client] Registered as #" + localPlayer.getId()
                        + " '" + localPlayer.getName() + "' (" + localPlayer.getColorName() + ")"
                        + (localPlayer.isHost() ? " [HOST]" : ""));
            }

            @Override
            public void onLobbyUpdated(GameState state) {
                System.out.println("[Lobby] Phase=" + state.getPhase() + ", Players=" + state.getPlayers().size());
                for (Player p : state.getPlayers()) {
                    String youTag = p.getId() == client.getLocalPlayerId() ? " (YOU)" : "";
                    String hostTag = p.isHost() ? " [HOST]" : "";
                    String readyTag = p.isReady() ? " [READY]" : " [WAITING]";
                    System.out.println("  - #" + p.getId() + " " + p.getName()
                            + " [" + p.getColorName() + "]" + youTag + hostTag + readyTag);
                }
            }

            @Override
            public void onPlayerLeft(int playerId, String playerName) {
                System.out.println("[Notice] " + playerName + " (#" + playerId + ") left the session.");
            }

            @Override
            public void onServerMessage(String info) {
                System.out.println("[Server] " + info);
            }

            @Override
            public void onError(String errorMessage) {
                System.err.println("[Error] " + errorMessage);
            }

            @Override
            public void onDisconnected(String reason) {
                System.out.println("[Disconnected] " + reason);
            }
        });

        System.out.println("Connecting to " + host + ":" + port + " as '" + name + "'...");
        try {
            client.connectAndJoin(host, port, name);
        } catch (IOException | IllegalArgumentException e) {
            System.err.println("Failed to connect: " + e.getMessage());
            return;
        }

        System.out.println("Commands: 'ready', 'unready', 'ping', 'players', 'quit'");
        try (BufferedReader console = new BufferedReader(new InputStreamReader(System.in))) {
            String line;
            while (client.isConnected() && (line = console.readLine()) != null) {
                String cmd = line.trim().toLowerCase();
                switch (cmd) {
                    case "ready" -> client.sendReady(true);
                    case "unready" -> client.sendReady(false);
                    case "ping" -> client.sendPing();
                    case "players" -> {
                        for (Player p : client.getGameState().getPlayers()) {
                            System.out.println("  #" + p.getId() + " " + p.getName()
                                    + " [" + p.getColorName() + "]"
                                    + (p.isHost() ? " [HOST]" : "")
                                    + (p.isReady() ? " [READY]" : " [WAITING]"));
                        }
                    }
                    case "quit", "exit" -> {
                        client.disconnect();
                        return;
                    }
                    default -> {
                        if (!cmd.isEmpty()) {
                            System.out.println("Unknown command. Try: ready, unready, ping, players, quit");
                        }
                    }
                }
            }
        } catch (IOException ignored) {
        } finally {
            client.disconnect();
        }
    }
}
