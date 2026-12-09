package client;

import model.GameState;
import model.Player;
import network.MessageProtocol;

import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;

/**
 * Main Swing {@link JFrame} hosting all 4 UI screens via {@link CardLayout}:
 * Menu -> Lobby -> Game -> Results.
 *
 * <p>All socket operations run off the Swing Event Dispatch Thread (EDT), and all
 * UI updates triggered by network threads are marshaled onto the EDT via
 * {@link SwingUtilities#invokeLater(Runnable)}.
 */
public class GameWindow extends JFrame implements GameClient.ClientListener {

    private static final String CARD_MENU = "MENU";
    private static final String CARD_LOBBY = "LOBBY";
    private static final String CARD_GAME = "GAME";
    private static final String CARD_RESULTS = "RESULTS";

    private final GameClient client;
    private final InputHandler inputHandler;
    private final CardLayout cardLayout;
    private final JPanel cardContainer;

    private final MenuPanel menuPanel;
    private final LobbyPanel lobbyPanel;
    private final GamePanel gamePanel;
    private final ResultsPanel resultsPanel;

    private volatile String activeCard = CARD_MENU;

    public GameWindow(GameClient client) {
        super("Socket Racers 2D - Multiplayer Racing");
        this.client = client;
        this.inputHandler = new InputHandler();
        this.cardLayout = new CardLayout();
        this.cardContainer = new JPanel(cardLayout);

        this.menuPanel = new MenuPanel(new MenuPanel.MenuActions() {
            @Override
            public void onQuickPlay(String playerName) {
                connectAsync("127.0.0.1", MessageProtocol.DEFAULT_TCP_PORT, playerName);
            }

            @Override
            public void onJoinMultiplayer(String host, int port, String playerName) {
                connectAsync(host, port, playerName);
            }

            @Override
            public void onExit() {
                shutdownAndExit();
            }
        });

        this.lobbyPanel = new LobbyPanel(new LobbyPanel.LobbyActions() {
            @Override
            public void onToggleReady() {
                client.sendReady(!client.isReady());
            }

            @Override
            public void onStartRace() {
                client.sendStartRace();
            }

            @Override
            public void onDisconnect() {
                client.disconnect();
                showCard(CARD_MENU);
                menuPanel.setStatus("Disconnected from server.", false);
            }
        });

        this.gamePanel = new GamePanel(inputHandler, () -> {
            client.disconnect();
            showCard(CARD_MENU);
            menuPanel.setStatus("Left the race.", false);
        });

        this.resultsPanel = new ResultsPanel(new ResultsPanel.ResultsActions() {
            @Override
            public void onPlayAgain() {
                client.sendRestartRace();
            }

            @Override
            public void onReturnToMenu() {
                client.disconnect();
                showCard(CARD_MENU);
                menuPanel.setStatus("Returned to main menu.", false);
            }
        });

        cardContainer.add(menuPanel, CARD_MENU);
        cardContainer.add(lobbyPanel, CARD_LOBBY);
        cardContainer.add(gamePanel, CARD_GAME);
        cardContainer.add(resultsPanel, CARD_RESULTS);

        setContentPane(cardContainer);
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                shutdownAndExit();
            }
        });

        setMinimumSize(new Dimension(1040, 680));
        setSize(1180, 720);
        setLocationRelativeTo(null);

        client.addListener(this);
        showCard(CARD_MENU);
    }

    /**
     * Connects to the server on a background worker thread so the Swing UI never freezes.
     */
    private void connectAsync(String host, int port, String playerName) {
        if (host == null || host.isBlank()) {
            menuPanel.setStatus("Please enter a valid Server IP.", true);
            return;
        }
        menuPanel.setConnecting(true);
        menuPanel.setStatus("Connecting to " + host + ":" + port + "...", false);

        Thread connector = new Thread(() -> {
            try {
                client.connectAndJoin(host.trim(), port, playerName);
            } catch (IllegalArgumentException | IOException ex) {
                SwingUtilities.invokeLater(() -> {
                    menuPanel.setConnecting(false);
                    menuPanel.setStatus("Connection failed: " + ex.getMessage(), true);
                });
            }
        }, "client-connect-worker");
        connector.setDaemon(true);
        connector.start();
    }

    private void showCard(String cardName) {
        this.activeCard = cardName;
        cardLayout.show(cardContainer, cardName);
        if (CARD_GAME.equals(cardName)) {
            gamePanel.startRendering(client);
            client.startInputLoop(inputHandler::snapshot);
            gamePanel.requestFocusInWindow();
        } else {
            client.stopInputLoop();
            gamePanel.stopRendering();
        }
        if (CARD_MENU.equals(cardName)) {
            menuPanel.setConnecting(false);
        }
    }

    private void shutdownAndExit() {
        gamePanel.stopRendering();
        client.disconnect();
        dispose();
        System.exit(0);
    }

    public InputHandler getInputHandler() {
        return inputHandler;
    }

    // ---- GameClient.ClientListener callbacks (marshaled safely to Swing EDT) ----

    @Override
    public void onWelcome(Player localPlayer) {
        SwingUtilities.invokeLater(() -> {
            menuPanel.setConnecting(false);
            lobbyPanel.setNotice("Joined as " + localPlayer.getName() + " (" + localPlayer.getColorName() + ").", false);
            showCard(CARD_LOBBY);
        });
    }

    @Override
    public void onLobbyUpdated(GameState state) {
        SwingUtilities.invokeLater(() -> {
            lobbyPanel.updateLobby(client, state);
            if (!CARD_LOBBY.equals(activeCard) && GameState.PHASE_LOBBY.equals(state.getPhase())) {
                showCard(CARD_LOBBY);
            }
        });
    }

    @Override
    public void onPhaseChanged(GameState state) {
        SwingUtilities.invokeLater(() -> {
            switch (state.getPhase()) {
                case GameState.PHASE_COUNTDOWN, GameState.PHASE_RACING -> {
                    gamePanel.updateState(client, state);
                    if (!CARD_GAME.equals(activeCard)) {
                        showCard(CARD_GAME);
                    }
                }
                case GameState.PHASE_FINISHED -> {
                    resultsPanel.showResults(client, state);
                    showCard(CARD_RESULTS);
                }
                case GameState.PHASE_LOBBY -> {
                    lobbyPanel.updateLobby(client, state);
                    showCard(CARD_LOBBY);
                }
            }
        });
    }

    @Override
    public void onStateUpdated(GameState state) {
        SwingUtilities.invokeLater(() -> gamePanel.updateState(client, state));
    }

    @Override
    public void onPlayerLeft(int playerId, String playerName) {
        SwingUtilities.invokeLater(() -> {
            String notice = playerName + " (#" + playerId + ") disconnected.";
            lobbyPanel.setNotice(notice, false);
            gamePanel.setStatusBanner(notice);
        });
    }

    @Override
    public void onServerMessage(String info) {
        SwingUtilities.invokeLater(() -> lobbyPanel.setNotice(info, false));
    }

    @Override
    public void onError(String errorMessage) {
        SwingUtilities.invokeLater(() -> {
            if (CARD_MENU.equals(activeCard)) {
                menuPanel.setConnecting(false);
                menuPanel.setStatus(errorMessage, true);
            } else if (CARD_LOBBY.equals(activeCard)) {
                lobbyPanel.setNotice(errorMessage, true);
            } else {
                gamePanel.setStatusBanner(errorMessage);
            }
        });
    }

    @Override
    public void onDisconnected(String reason) {
        SwingUtilities.invokeLater(() -> {
            boolean wasInGameOrLobby = !CARD_MENU.equals(activeCard);
            showCard(CARD_MENU);
            menuPanel.setStatus(reason, true);
            if (wasInGameOrLobby && !"Disconnected cleanly".equals(reason)) {
                JOptionPane.showMessageDialog(this, reason, "Disconnected", JOptionPane.WARNING_MESSAGE);
            }
        });
    }
}
