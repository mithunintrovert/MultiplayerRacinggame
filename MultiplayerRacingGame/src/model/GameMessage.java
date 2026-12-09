package model;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Immutable representation of a parsed protocol message exchanged between
 * client and server over TCP or UDP.
 */
public class GameMessage {

    private final String type;
    private final List<String> fields;

    /**
     * Creates a message with a command type and ordered payload fields.
     *
     * @param type   message type identifier (e.g. {@code JOIN}, {@code WELCOME})
     * @param fields payload arguments following the type
     */
    public GameMessage(String type, List<String> fields) {
        this.type = type;
        this.fields = Collections.unmodifiableList(fields);
    }

    /**
     * Convenience constructor accepting varargs fields.
     *
     * @param type   message type identifier
     * @param fields payload arguments
     */
    public GameMessage(String type, String... fields) {
        this(type, Arrays.asList(fields));
    }

    public String getType() {
        return type;
    }

    public List<String> getFields() {
        return fields;
    }

    public int getFieldCount() {
        return fields.size();
    }

    /**
     * Safely retrieves a field at the given index, or {@code null} if out of bounds.
     */
    public String getField(int index) {
        if (index < 0 || index >= fields.size()) {
            return null;
        }
        return fields.get(index);
    }

    @Override
    public String toString() {
        return "GameMessage{type='" + type + "', fields=" + fields + "}";
    }
}
