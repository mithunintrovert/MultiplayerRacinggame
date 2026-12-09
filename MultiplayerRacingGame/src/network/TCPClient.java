package network;

import model.GameMessage;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Wraps Java's {@link Socket} for non-blocking client-side TCP communication.
 *
 * <p>Connecting and reading occur on a dedicated background thread so the caller
 * (and later the Swing Event Dispatch Thread) is never blocked by socket I/O.
 */
public class TCPClient {

    private final Consumer<GameMessage> onMessage;
    private final Consumer<String> onDisconnect;
    private final Object sendLock = new Object();
    private final AtomicBoolean connected = new AtomicBoolean(false);

    private Socket socket;
    private BufferedReader reader;
    private PrintWriter writer;
    private Thread readerThread;

    /**
     * Creates a TCP client with callbacks for incoming messages and disconnects.
     *
     * @param onMessage    invoked on the reader thread for each valid server message
     * @param onDisconnect invoked once if the TCP connection closes or drops
     */
    public TCPClient(Consumer<GameMessage> onMessage, Consumer<String> onDisconnect) {
        this.onMessage = onMessage;
        this.onDisconnect = onDisconnect;
    }

    /**
     * Opens a TCP connection to the server and starts the background reader thread.
     *
     * @param host      server IP address or hostname
     * @param port      server TCP port
     * @param timeoutMs connection timeout in milliseconds
     * @throws IOException if the server is unreachable or refuses the connection
     */
    public void connect(String host, int port, int timeoutMs) throws IOException {
        if (connected.get()) {
            return;
        }

        Socket newSocket = new Socket();
        // Connect with an explicit timeout so unreachable IPs fail predictably instead of hanging
        newSocket.connect(new InetSocketAddress(host, port), timeoutMs);
        // Disable Nagle's algorithm so small control messages transmit immediately
        newSocket.setTcpNoDelay(true);

        this.socket = newSocket;
        this.reader = new BufferedReader(new InputStreamReader(newSocket.getInputStream(), StandardCharsets.UTF_8));
        this.writer = new PrintWriter(new OutputStreamWriter(newSocket.getOutputStream(), StandardCharsets.UTF_8), true);
        this.connected.set(true);

        readerThread = new Thread(this::readLoop, "tcp-client-reader");
        readerThread.setDaemon(true);
        readerThread.start();
    }

    private void readLoop() {
        String disconnectReason = "Connection closed by server";
        try {
            String line;
            // Blocking read runs safely off the Swing UI thread
            while (connected.get() && (line = reader.readLine()) != null) {
                GameMessage message = MessageProtocol.parse(line);
                if (message != null) {
                    onMessage.accept(message);
                }
            }
        } catch (IOException e) {
            if (connected.get()) {
                disconnectReason = "Disconnected: " + e.getMessage();
            }
        } finally {
            boolean wasConnected = connected.getAndSet(false);
            closeSocketQuietly();
            if (wasConnected) {
                onDisconnect.accept(disconnectReason);
            }
        }
    }

    /**
     * Sends a protocol line over TCP in a thread-safe manner.
     *
     * @return {@code true} if queued/written without stream error
     */
    public boolean send(String message) {
        if (!connected.get() || message == null) {
            return false;
        }
        synchronized (sendLock) {
            if (writer != null && connected.get()) {
                writer.println(message);
                return !writer.checkError();
            }
        }
        return false;
    }

    /**
     * Intentionally closes the TCP connection without triggering an unexpected error message.
     */
    public void disconnect() {
        boolean wasConnected = connected.getAndSet(false);
        closeSocketQuietly();
        if (wasConnected) {
            onDisconnect.accept("Disconnected cleanly");
        }
    }

    public boolean isConnected() {
        return connected.get();
    }

    private void closeSocketQuietly() {
        if (socket != null && !socket.isClosed()) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }
}
