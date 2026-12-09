package model;

import java.net.InetAddress;

/**
 * Represents a connected racing player, holding lobby metadata,
 * network session identity, and authoritative race state.
 */
public class Player {

    public static final String[] CAR_COLOR_NAMES = {
            "Red", "Blue", "Green", "Yellow", "Orange", "Cyan", "Magenta", "White"
    };

    private final int id;
    private final String name;
    private final int colorIndex;
    private final String sessionToken;
    private final PlayerInput input = new PlayerInput();

    // Lobby & connection state
    private volatile boolean ready;
    private volatile boolean connected;
    private volatile boolean host;

    // Optional UDP endpoint bound after authenticating via TCP sessionToken (Phase 11)
    private volatile InetAddress udpAddress;
    private volatile int udpPort = -1;

    // Authoritative race state (updated by server GameManager)
    private volatile double x;
    private volatile double y;
    private volatile double angle;
    private volatile double speed;
    private volatile int lap;
    private volatile int nextCheckpoint;
    private volatile boolean finished;
    private volatile long finishTimeMs;
    private volatile int rank;

    public Player(int id, String name, int colorIndex, String sessionToken) {
        this.id = id;
        this.name = name;
        this.colorIndex = Math.floorMod(colorIndex, CAR_COLOR_NAMES.length);
        this.sessionToken = sessionToken;
        this.connected = true;
    }

    public int getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public int getColorIndex() {
        return colorIndex;
    }

    public String getColorName() {
        return CAR_COLOR_NAMES[colorIndex];
    }

    public String getSessionToken() {
        return sessionToken;
    }

    public PlayerInput getInput() {
        return input;
    }

    public boolean isReady() {
        return ready;
    }

    public void setReady(boolean ready) {
        this.ready = ready;
    }

    public boolean isConnected() {
        return connected;
    }

    public void setConnected(boolean connected) {
        this.connected = connected;
    }

    public boolean isHost() {
        return host;
    }

    public void setHost(boolean host) {
        this.host = host;
    }

    public synchronized void setUdpEndpoint(InetAddress address, int port) {
        this.udpAddress = address;
        this.udpPort = port;
    }

    public InetAddress getUdpAddress() {
        return udpAddress;
    }

    public int getUdpPort() {
        return udpPort;
    }

    public synchronized void resetForRace(double startX, double startY, double startAngle, int initialRank) {
        this.x = startX;
        this.y = startY;
        this.angle = startAngle;
        this.speed = 0.0;
        this.lap = 1;
        this.nextCheckpoint = 0;
        this.finished = false;
        this.finishTimeMs = 0L;
        this.rank = initialRank;
        this.input.reset();
    }

    public double getX() {
        return x;
    }

    public void setX(double x) {
        this.x = x;
    }

    public double getY() {
        return y;
    }

    public void setY(double y) {
        this.y = y;
    }

    public double getAngle() {
        return angle;
    }

    public void setAngle(double angle) {
        this.angle = angle;
    }

    public double getSpeed() {
        return speed;
    }

    public void setSpeed(double speed) {
        this.speed = speed;
    }

    public int getLap() {
        return lap;
    }

    public void setLap(int lap) {
        this.lap = lap;
    }

    public int getNextCheckpoint() {
        return nextCheckpoint;
    }

    public void setNextCheckpoint(int nextCheckpoint) {
        this.nextCheckpoint = nextCheckpoint;
    }

    public boolean isFinished() {
        return finished;
    }

    public void setFinished(boolean finished) {
        this.finished = finished;
    }

    public long getFinishTimeMs() {
        return finishTimeMs;
    }

    public void setFinishTimeMs(long finishTimeMs) {
        this.finishTimeMs = finishTimeMs;
    }

    public int getRank() {
        return rank;
    }

    public void setRank(int rank) {
        this.rank = rank;
    }
}
