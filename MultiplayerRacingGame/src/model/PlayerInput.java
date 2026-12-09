package model;

/**
 * Represents a player's keyboard control inputs and packet sequence number.
 * Clients send inputs; the authoritative server applies them to physics.
 */
public class PlayerInput {

    private volatile boolean up;
    private volatile boolean down;
    private volatile boolean left;
    private volatile boolean right;
    private volatile long sequenceNumber;

    public PlayerInput() {
    }

    public PlayerInput(boolean up, boolean down, boolean left, boolean right, long sequenceNumber) {
        this.up = up;
        this.down = down;
        this.left = left;
        this.right = right;
        this.sequenceNumber = sequenceNumber;
    }

    public synchronized void update(boolean up, boolean down, boolean left, boolean right, long sequenceNumber) {
        if (sequenceNumber > this.sequenceNumber) {
            this.up = up;
            this.down = down;
            this.left = left;
            this.right = right;
            this.sequenceNumber = sequenceNumber;
        }
    }

    public synchronized void reset() {
        this.up = false;
        this.down = false;
        this.left = false;
        this.right = false;
    }

    public boolean isUp() {
        return up;
    }

    public boolean isDown() {
        return down;
    }

    public boolean isLeft() {
        return left;
    }

    public boolean isRight() {
        return right;
    }

    public long getSequenceNumber() {
        return sequenceNumber;
    }
}
