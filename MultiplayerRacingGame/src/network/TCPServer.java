package network;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.function.Consumer;

/**
 * Wraps Java's {@link ServerSocket} to accept incoming client TCP connections
 * on all network interfaces ({@code 0.0.0.0}) so both localhost and LAN clients can connect.
 */
public class TCPServer {

    private final int port;
    private final Consumer<Socket> onClientConnected;
    private ServerSocket serverSocket;
    private volatile boolean running;

    /**
     * Creates a TCP server listener bound to the specified port.
     *
     * @param port              TCP port to listen on
     * @param onClientConnected callback invoked on the accept thread for each newly accepted Socket
     */
    public TCPServer(int port, Consumer<Socket> onClientConnected) {
        this.port = port;
        this.onClientConnected = onClientConnected;
    }

    /**
     * Opens the {@link ServerSocket} and blocks in an accept loop until {@link #stop()} is called.
     *
     * @throws IOException if binding the listening port fails
     */
    public void start() throws IOException {
        serverSocket = new ServerSocket();
        // SO_REUSEADDR allows immediate restart on the same port after server shutdown
        serverSocket.setReuseAddress(true);
        // Bind to 0.0.0.0 (wildcard) so LAN machines can reach the server, not just 127.0.0.1
        serverSocket.bind(new InetSocketAddress("0.0.0.0", port));
        running = true;

        System.out.println("[TCPServer] Listening on 0.0.0.0:" + port);

        while (running) {
            try {
                // accept() blocks until a client completes the TCP 3-way handshake
                Socket clientSocket = serverSocket.accept();
                // Disable Nagle's algorithm so small game/control packets transmit immediately
                clientSocket.setTcpNoDelay(true);
                onClientConnected.accept(clientSocket);
            } catch (IOException e) {
                if (running) {
                    System.err.println("[TCPServer] Accept error: " + e.getMessage());
                }
            }
        }
    }

    /**
     * Stops the accept loop and closes the listening {@link ServerSocket}.
     */
    public void stop() {
        running = false;
        if (serverSocket != null && !serverSocket.isClosed()) {
            try {
                serverSocket.close();
            } catch (IOException e) {
                System.err.println("[TCPServer] Error closing ServerSocket: " + e.getMessage());
            }
        }
    }

    public boolean isRunning() {
        return running;
    }

    public int getPort() {
        return port;
    }
}
