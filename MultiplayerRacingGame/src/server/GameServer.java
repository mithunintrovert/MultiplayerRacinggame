package server;

import model.GameMessage;
import model.GameState;
import model.Player;
import network.MessageProtocol;
import network.TCPServer;
import network.UDPHandler;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.DatagramPacket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.SocketException;
import java.util.Enumeration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Central authoritative game server entry point.
 *
 * <p>Manages the {@link TCPServer}, worker thread pool for {@link ClientHandler}s,
 * the thread-safe {@link PlayerRegistry}, and server lifecycle/shutdown.
 */
public class GameServer {

    private final int tcpPort;
    private final int udpPort;
    private final PlayerRegistry playerRegistry;
    private final GameManager gameManager;
    private final GameLoop gameLoop;
    private final ExecutorService clientExecutor;
    private final TCPServer tcpServer;
    private final UDPHandler udpHandler;
    private final AtomicBoolean running = new AtomicBoolean(false);

    private Thread acceptThread;

    public GameServer(int tcpPort) {
        this(tcpPort, tcpPort + 1);
    }

    public GameServer(int tcpPort, int udpPort) {
        this.tcpPort = tcpPort;
        this.udpPort = udpPort;
        this.playerRegistry = new PlayerRegistry();
        this.gameManager = new GameManager();
        this.udpHandler = new UDPHandler(udpPort, this::handleUdpPacket);
        this.gameLoop = new GameLoop(playerRegistry, gameManager, udpHandler);
        this.clientExecutor = Executors.newCachedThreadPool();
        this.tcpServer = new TCPServer(tcpPort, this::onClientSocketAccepted);
    }

    /**
     * Starts the TCP server and registers a clean JVM shutdown hook.
     */
    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }

        printBanner();
        try {
            udpHandler.start();
            System.out.println("[UDPHandler] Listening on 0.0.0.0:" + udpPort);
        } catch (SocketException e) {
            System.err.println("[GameServer] Failed to start UDP socket on port " + udpPort + ": " + e.getMessage());
            stop();
            return;
        }
        gameLoop.start();

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (running.get()) {
                System.out.println("\n[GameServer] Shutdown signal received...");
                stop();
            }
        }, "server-shutdown-hook"));

        acceptThread = new Thread(() -> {
            try {
                tcpServer.start();
            } catch (IOException e) {
                System.err.println("[GameServer] Failed to start TCP server on port " + tcpPort + ": " + e.getMessage());
                stop();
            }
        }, "tcp-accept-thread");
        acceptThread.start();
    }

    /**
     * Called by {@link TCPServer} whenever a new client TCP connection arrives.
     */
    private void onClientSocketAccepted(Socket clientSocket) {
        if (!running.get()) {
            try {
                clientSocket.close();
            } catch (IOException ignored) {
            }
            return;
        }
        ClientHandler handler = new ClientHandler(clientSocket, this);
        clientExecutor.submit(handler);
    }

    /**
     * Routes a validated {@link GameMessage} from a client's {@link ClientHandler}.
     */
    public void handleClientMessage(ClientHandler handler, GameMessage message) {
        String type = message.getType();

        switch (type) {
            case MessageProtocol.JOIN -> handleJoin(handler, message);
            case MessageProtocol.PING -> handler.send(MessageProtocol.encode(MessageProtocol.PONG));
            case MessageProtocol.READY -> handleReady(handler, message);
            case MessageProtocol.INPUT -> handleInput(handler, message);
            case MessageProtocol.RESTART_RACE -> handleRestartRace(handler);
            case MessageProtocol.LEAVE -> handler.close();
            case MessageProtocol.START_RACE -> handleStartRaceRequest(handler);
            default -> {
                if (handler.getPlayer() == null) {
                    handler.send(MessageProtocol.encode(MessageProtocol.ERROR, "Must JOIN before sending " + type));
                } else {
                    handler.send(MessageProtocol.encode(MessageProtocol.ERROR, "Unsupported command in current phase: " + type));
                }
            }
        }
    }

    private void handleJoin(ClientHandler handler, GameMessage message) {
        if (handler.getPlayer() != null) {
            handler.send(MessageProtocol.encode(MessageProtocol.ERROR, "Already joined"));
            return;
        }

        String validName = MessageProtocol.validatePlayerName(message.getField(0));
        if (validName == null) {
            handler.send(MessageProtocol.encode(MessageProtocol.ERROR, "Invalid player name (use 1-16 alphanumeric characters)"));
            return;
        }

        if (!GameState.PHASE_LOBBY.equals(gameLoop.getPhase())) {
            handler.send(MessageProtocol.encode(MessageProtocol.ERROR, "Race already in progress; try again in lobby"));
            return;
        }

        Player registered = playerRegistry.registerPlayer(validName, handler);
        if (registered == null) {
            handler.send(MessageProtocol.encode(MessageProtocol.ERROR, "Server lobby is full (max " + MessageProtocol.MAX_PLAYERS + ")"));
            handler.close();
            return;
        }

        handler.setPlayer(registered);
        System.out.println("[GameServer] Player joined: " + registered.getName()
                + " (id=" + registered.getId()
                + ", color=" + registered.getColorName()
                + ", host=" + registered.isHost()
                + ", ip=" + handler.getRemoteAddress() + ")");

        // WELCOME|playerId|assignedName|colorIndex|sessionToken|hostFlag|udpPort
        handler.send(MessageProtocol.encode(
                MessageProtocol.WELCOME,
                registered.getId(),
                registered.getName(),
                registered.getColorIndex(),
                registered.getSessionToken(),
                registered.isHost(),
                udpPort
        ));

        broadcastLobbyState();
    }

    private void handleReady(ClientHandler handler, GameMessage message) {
        Player player = handler.getPlayer();
        if (player == null) {
            handler.send(MessageProtocol.encode(MessageProtocol.ERROR, "Must JOIN first"));
            return;
        }
        boolean ready = Boolean.parseBoolean(message.getField(0));
        player.setReady(ready);
        System.out.println("[GameServer] " + player.getName() + " ready=" + ready);
        broadcastLobbyState();
    }

    private void handleStartRaceRequest(ClientHandler handler) {
        Player player = handler.getPlayer();
        if (player == null) {
            handler.send(MessageProtocol.encode(MessageProtocol.ERROR, "Must JOIN first"));
            return;
        }
        if (!player.isHost()) {
            handler.send(MessageProtocol.encode(MessageProtocol.ERROR, "Only the lobby host can start the race"));
            return;
        }
        if (!GameState.PHASE_LOBBY.equals(gameLoop.getPhase())) {
            handler.send(MessageProtocol.encode(MessageProtocol.ERROR, "Race is already running"));
            return;
        }
        System.out.println("[GameServer] Race started by host " + player.getName());
        gameLoop.startRace();
    }

    private void handleRestartRace(ClientHandler handler) {
        Player player = handler.getPlayer();
        if (player == null) {
            handler.send(MessageProtocol.encode(MessageProtocol.ERROR, "Must JOIN first"));
            return;
        }
        if (!player.isHost()) {
            handler.send(MessageProtocol.encode(MessageProtocol.ERROR, "Only the lobby host can restart the race"));
            return;
        }
        if (!GameState.PHASE_FINISHED.equals(gameLoop.getPhase())) {
            handler.send(MessageProtocol.encode(MessageProtocol.ERROR, "Race can only be restarted after finishing"));
            return;
        }
        System.out.println("[GameServer] Race reset to lobby by host " + player.getName());
        gameLoop.resetToLobby();
        broadcastLobbyState();
    }

    private void handleInput(ClientHandler handler, GameMessage message) {
        Player player = handler.getPlayer();
        if (player == null || message.getFieldCount() < 7) {
            return;
        }
        if (!GameState.PHASE_RACING.equals(gameLoop.getPhase())) {
            player.getInput().reset();
            return;
        }
        try {
            int msgPlayerId = Integer.parseInt(message.getField(0));
            String token = message.getField(1);
            if (msgPlayerId != player.getId() || !player.getSessionToken().equals(token)) {
                return;
            }
            applyPlayerInput(player, message, 2);
        } catch (NumberFormatException ignored) {
        }
    }

    /**
     * Validates incoming UDP datagrams against the player's TCP-authenticated session token
     * and binds their UDP endpoint for real-time {@code STATE} broadcasts.
     */
    private void handleUdpPacket(String payload, DatagramPacket packet) {
        GameMessage message = MessageProtocol.parse(payload);
        if (message == null || message.getFieldCount() < 2) {
            return;
        }
        String type = message.getType();
        if (!MessageProtocol.UDP_HELLO.equals(type) && !MessageProtocol.INPUT.equals(type)) {
            return;
        }

        try {
            int playerId = Integer.parseInt(message.getField(0));
            String token = message.getField(1);
            Player player = playerRegistry.getPlayer(playerId);
            ClientHandler tcpHandler = playerRegistry.getHandler(playerId);
            if (player == null || tcpHandler == null || !player.isConnected()) {
                return;
            }
            if (!player.getSessionToken().equals(token)) {
                return;
            }
            if (!isSameHostOrBothLoopback(tcpHandler.getRemoteAddress(), packet.getAddress())) {
                return;
            }

            // Bind/refresh client's UDP endpoint once authenticated
            player.setUdpEndpoint(packet.getAddress(), packet.getPort());

            if (MessageProtocol.INPUT.equals(type) && message.getFieldCount() >= 7) {
                if (!GameState.PHASE_RACING.equals(gameLoop.getPhase())) {
                    player.getInput().reset();
                    return;
                }
                applyPlayerInput(player, message, 2);
            }
        } catch (NumberFormatException ignored) {
        }
    }

    private void applyPlayerInput(Player player, GameMessage message, int startIndex) {
        long seq = Long.parseLong(message.getField(startIndex));
        boolean up = "1".equals(message.getField(startIndex + 1)) || Boolean.parseBoolean(message.getField(startIndex + 1));
        boolean down = "1".equals(message.getField(startIndex + 2)) || Boolean.parseBoolean(message.getField(startIndex + 2));
        boolean left = "1".equals(message.getField(startIndex + 3)) || Boolean.parseBoolean(message.getField(startIndex + 3));
        boolean right = "1".equals(message.getField(startIndex + 4)) || Boolean.parseBoolean(message.getField(startIndex + 4));
        player.getInput().update(up, down, left, right, seq);
    }

    private static boolean isSameHostOrBothLoopback(String tcpIp, InetAddress udpAddr) {
        if (udpAddr == null || tcpIp == null) {
            return false;
        }
        if (tcpIp.equals(udpAddr.getHostAddress())) {
            return true;
        }
        try {
            return udpAddr.isLoopbackAddress() && InetAddress.getByName(tcpIp).isLoopbackAddress();
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Cleans up when a client disconnects and informs remaining players.
     */
    public void handleClientDisconnect(ClientHandler handler) {
        Player player = handler.getPlayer();
        if (player == null) {
            return;
        }
        Player removed = playerRegistry.removePlayer(player.getId());
        if (removed != null && running.get()) {
            System.out.println("[GameServer] Player disconnected: " + removed.getName()
                    + " (id=" + removed.getId() + "). Active players: " + playerRegistry.getPlayerCount());
            playerRegistry.broadcast(MessageProtocol.encode(
                    MessageProtocol.PLAYER_LEFT,
                    removed.getId(),
                    removed.getName()
            ));
            if (playerRegistry.getPlayerCount() == 0) {
                gameLoop.resetToLobby();
            } else if (GameState.PHASE_LOBBY.equals(gameLoop.getPhase())) {
                broadcastLobbyState();
            } else if (GameState.PHASE_FINISHED.equals(gameLoop.getPhase())) {
                gameLoop.broadcastFinalResults();
            }
        }
    }

    private void broadcastLobbyState() {
        String lobbyMsg = MessageProtocol.encodeLobbyUpdate(gameLoop.getPhase(), playerRegistry.getPlayersSnapshot());
        playerRegistry.broadcast(lobbyMsg);
    }

    /**
     * Gracefully shuts down the server, notifies all connected clients, and terminates thread pools.
     */
    public void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        System.out.println("[GameServer] Stopping server...");
        gameLoop.stop();
        udpHandler.stop();
        playerRegistry.closeAll();
        tcpServer.stop();

        clientExecutor.shutdownNow();
        try {
            clientExecutor.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        System.out.println("[GameServer] Server stopped cleanly.");
    }

    public boolean isRunning() {
        return running.get();
    }

    public PlayerRegistry getPlayerRegistry() {
        return playerRegistry;
    }

    private void printBanner() {
        System.out.println("====================================================");
        System.out.println(" Multiplayer Racing Game - Authoritative Server");
        System.out.println("====================================================");
        System.out.println("TCP Port     : " + tcpPort + " (Connections, Lobby, Results)");
        System.out.println("UDP Port     : " + udpPort + " (Real-time Movement & State)");
        System.out.println("Localhost IP : 127.0.0.1");
        printLanAddresses();
        System.out.println("Commands     : 'players' (list), 'quit' (shutdown)");
        System.out.println("====================================================");
    }

    private void printLanAddresses() {
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) {
                    continue;
                }
                Enumeration<InetAddress> addresses = ni.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress addr = addresses.nextElement();
                    if (addr instanceof Inet4Address) {
                        System.out.println("LAN IP       : " + addr.getHostAddress() + " (" + ni.getDisplayName() + ")");
                    }
                }
            }
        } catch (SocketException e) {
            System.out.println("LAN IP       : (unable to enumerate network interfaces)");
        }
    }

    private void runConsoleLoop() {
        try (BufferedReader console = new BufferedReader(new InputStreamReader(System.in))) {
            String cmd;
            while (running.get() && (cmd = console.readLine()) != null) {
                String normalized = cmd.trim().toLowerCase();
                if ("quit".equals(normalized) || "exit".equals(normalized)) {
                    stop();
                    break;
                } else if ("players".equals(normalized) || "status".equals(normalized)) {
                    var list = playerRegistry.getPlayersSnapshot();
                    System.out.println("[Server Status] Phase=" + gameLoop.getPhase() + ", Connected=" + list.size());
                    for (Player p : list) {
                        System.out.println("  - #" + p.getId() + " " + p.getName()
                                + " [" + p.getColorName() + "]"
                                + (p.isHost() ? " (HOST)" : "")
                                + (p.isReady() ? " [READY]" : " [NOT READY]"));
                    }
                } else if (!normalized.isEmpty()) {
                    System.out.println("Unknown command. Try 'players' or 'quit'.");
                }
            }
        } catch (IOException ignored) {
        }
    }

    /**
     * Starts the standalone server process.
     *
     * @param args optional first argument specifying TCP port (defaults to {@code 5000})
     */
    public static void main(String[] args) {
        int port = MessageProtocol.DEFAULT_TCP_PORT;
        if (args.length >= 1) {
            try {
                port = Integer.parseInt(args[0]);
                if (port < 1 || port > 65535) {
                    throw new IllegalArgumentException("Port out of range");
                }
            } catch (IllegalArgumentException e) {
                System.err.println("Invalid port '" + args[0] + "'. Using default port " + MessageProtocol.DEFAULT_TCP_PORT);
                port = MessageProtocol.DEFAULT_TCP_PORT;
            }
        }

        GameServer server = new GameServer(port);
        server.start();
        server.runConsoleLoop();
    }
}
