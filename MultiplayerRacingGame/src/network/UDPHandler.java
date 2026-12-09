package network;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;

/**
 * Wraps Java's {@link DatagramSocket} and {@link DatagramPacket} for low-latency
 * UDP communication of high-frequency player inputs and game-state snapshots.
 *
 * <p>Unlike TCP, UDP is connectionless and unreliable: individual packets may be
 * lost or arrive out of order, so callers pair this class with sequence numbers
 * and TCP session tokens.
 */
public class UDPHandler {

    private static final int MAX_PACKET_BYTES = 4096;

    private final int bindPort;
    private final BiConsumer<String, DatagramPacket> onPacketReceived;
    private final AtomicBoolean running = new AtomicBoolean(false);

    private DatagramSocket socket;
    private Thread receiverThread;

    /**
     * Creates a UDP handler.
     *
     * @param bindPort         port to bind ({@code 0} lets the OS pick an ephemeral client port)
     * @param onPacketReceived callback receiving the decoded UTF-8 message and source packet metadata
     */
    public UDPHandler(int bindPort, BiConsumer<String, DatagramPacket> onPacketReceived) {
        this.bindPort = bindPort;
        this.onPacketReceived = onPacketReceived;
    }

    /**
     * Opens the {@link DatagramSocket} and starts a background receiver thread.
     */
    public void start() throws SocketException {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        if (bindPort > 0) {
            // Bind to 0.0.0.0 so LAN clients can send UDP datagrams to the server
            socket = new DatagramSocket(new InetSocketAddress("0.0.0.0", bindPort));
        } else {
            // Ephemeral port for client-side UDP sending & receiving
            socket = new DatagramSocket();
        }

        receiverThread = new Thread(this::receiveLoop, "udp-receiver-" + socket.getLocalPort());
        receiverThread.setDaemon(true);
        receiverThread.start();
    }

    private void receiveLoop() {
        byte[] buffer = new byte[MAX_PACKET_BYTES];
        while (running.get() && socket != null && !socket.isClosed()) {
            DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
            try {
                // Blocks until a single UDP datagram arrives
                socket.receive(packet);
                String payload = new String(packet.getData(), packet.getOffset(), packet.getLength(), StandardCharsets.UTF_8);
                onPacketReceived.accept(payload, packet);
            } catch (IOException e) {
                if (running.get()) {
                    System.err.println("[UDPHandler] Receive error: " + e.getMessage());
                }
            }
        }
    }

    /**
     * Sends a single UTF-8 UDP datagram to the specified remote address and port.
     */
    public void send(String message, InetAddress targetAddress, int targetPort) {
        if (!running.get() || socket == null || socket.isClosed() || message == null || targetAddress == null || targetPort <= 0) {
            return;
        }
        try {
            byte[] data = message.getBytes(StandardCharsets.UTF_8);
            DatagramPacket packet = new DatagramPacket(data, data.length, targetAddress, targetPort);
            socket.send(packet);
        } catch (IOException e) {
            if (running.get()) {
                System.err.println("[UDPHandler] Send error: " + e.getMessage());
            }
        }
    }

    /**
     * Stops the receiver loop and closes the {@link DatagramSocket}.
     */
    public void stop() {
        running.set(false);
        if (socket != null && !socket.isClosed()) {
            socket.close();
        }
    }

    public boolean isRunning() {
        return running.get();
    }

    public int getLocalPort() {
        return socket != null ? socket.getLocalPort() : bindPort;
    }
}
