import client.GameClient;
import server.GameServer;

import java.util.Arrays;

/**
 * Unified entry point for the Multiplayer Racing Game project.
 *
 * <p>Delegates to either {@link server.GameServer} or {@link client.GameClient}
 * while keeping both components independently executable.
 */
public class Main {

    /**
     * Program entry point.
     *
     * @param args first argument {@code server} or {@code client}, followed by component arguments
     */
    public static void main(String[] args) {
        if (args.length == 0) {
            System.out.println("====================================================");
            System.out.println(" Real-Time Multiplayer Racing Game (Java Sockets)");
            System.out.println("====================================================");
            System.out.println("Usage:");
            System.out.println("  Start Server : java -cp out server.GameServer [port]");
            System.out.println("  Start Client : java -cp out client.GameClient [host] [port] [playerName]");
            System.out.println("  Or via Main  : java -cp out Main server [port]");
            System.out.println("                 java -cp out Main client [host] [port] [playerName]");
            return;
        }

        String mode = args[0].trim().toLowerCase();
        String[] subArgs = Arrays.copyOfRange(args, 1, args.length);
        switch (mode) {
            case "server" -> GameServer.main(subArgs);
            case "client" -> GameClient.main(subArgs);
            default -> System.err.println("Unknown mode '" + args[0] + "'. Use 'server' or 'client'.");
        }
    }
}
