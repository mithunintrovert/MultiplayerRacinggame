package server;

import model.GameMessage;
import model.Player;
import network.MessageProtocol;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Handles TCP communication for a single connected client on its own worker thread.
 *
 * <p>Reads incoming newline-delimited messages from the client's {@link Socket},
 * parses and validates them, and delegates handling to {@link GameServer}.
 */
public class ClientHandler implements Runnable {

    private final Socket socket;
    private final GameServer server;
    private final Object sendLock = new Object();
    private final AtomicBoolean closed = new AtomicBoolean(false);

    private BufferedReader reader;
    private PrintWriter writer;
    private volatile Player player;

    public ClientHandler(Socket socket, GameServer server) {
        this.socket = socket;
        this.server = server;
    }

    @Override
    public void run() {
        String remoteAddress = socket.getRemoteSocketAddress().toString();
        System.out.println("[ClientHandler] Client TCP connected from " + remoteAddress);

        try {
            // Wrap raw byte streams with UTF-8 character readers/writers for line-based protocol
            reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            writer = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);

            String line;
            // readLine() blocks until a full line arrives or returns null on graceful client disconnect (EOF)
            while (!closed.get() && (line = reader.readLine()) != null) {
                GameMessage message = MessageProtocol.parse(line);
                if (message == null) {
                    send(MessageProtocol.encode(MessageProtocol.ERROR, "Malformed message"));
                    continue;
                }
                server.handleClientMessage(this, message);
            }
        } catch (IOException e) {
            if (!closed.get() && server.isRunning()) {
                System.out.println("[ClientHandler] Connection lost for " + getClientLabel() + ": " + e.getMessage());
            }
        } finally {
            close();
            server.handleClientDisconnect(this);
        }
    }

    /**
     * Thread-safe write of a single protocol line to this client's TCP socket.
     *
     * <p>Synchronized on {@code sendLock} so simultaneous broadcasts from other threads
     * never interleave characters mid-line.
     */
    public void send(String message) {
        if (closed.get() || message == null) {
            return;
        }
        synchronized (sendLock) {
            if (writer != null && !closed.get()) {
                writer.println(message);
                if (writer.checkError()) {
                    close();
                }
            }
        }
    }

    /**
     * Closes the underlying TCP socket and I/O streams cleanly.
     */
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        try {
            if (!socket.isClosed()) {
                socket.close();
            }
        } catch (IOException e) {
            System.err.println("[ClientHandler] Error closing socket for " + getClientLabel() + ": " + e.getMessage());
        }
    }

    public Player getPlayer() {
        return player;
    }

    public void setPlayer(Player player) {
        this.player = player;
    }

    public String getRemoteAddress() {
        return socket.getInetAddress().getHostAddress();
    }

    public String getClientLabel() {
        Player p = this.player;
        if (p != null) {
            return p.getName() + " (#" + p.getId() + ")";
        }
        return socket.getRemoteSocketAddress().toString();
    }
}
