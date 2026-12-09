package client;

import model.GameState;
import model.Player;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingConstants;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.util.List;

/**
 * SCREEN 2: Multiplayer Lobby.
 *
 * <p>Displays connected players, connection status, Ready toggle,
 * and server-authorized Start Race control for the lobby host.
 */
public class LobbyPanel extends JPanel {

    public interface LobbyActions {
        void onToggleReady();
        void onStartRace();
        void onDisconnect();
    }

    private final JLabel connectionStatusLabel;
    private final JLabel noticeLabel;
    private final DefaultTableModel tableModel;
    private final JButton readyButton;
    private final JButton startRaceButton;
    private final JButton leaveButton;

    public LobbyPanel(LobbyActions actions) {
        setLayout(new BorderLayout(16, 16));
        setBackground(new Color(18, 22, 30));
        setBorder(BorderFactory.createEmptyBorder(24, 32, 24, 32));

        // Top header
        JPanel headerPanel = new JPanel(new BorderLayout(8, 6));
        headerPanel.setOpaque(false);

        JLabel titleLabel = new JLabel("MULTIPLAYER RACE LOBBY");
        titleLabel.setFont(new Font("SansSerif", Font.BOLD, 24));
        titleLabel.setForeground(new Color(255, 204, 51));

        connectionStatusLabel = new JLabel("Status: Disconnected");
        connectionStatusLabel.setFont(new Font("SansSerif", Font.BOLD, 13));
        connectionStatusLabel.setForeground(new Color(120, 230, 150));

        headerPanel.add(titleLabel, BorderLayout.WEST);
        headerPanel.add(connectionStatusLabel, BorderLayout.EAST);
        add(headerPanel, BorderLayout.NORTH);

        // Center player roster table
        String[] columns = {"ID", "Player Name", "Car Color", "Role", "Status"};
        tableModel = new DefaultTableModel(columns, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        JTable playersTable = new JTable(tableModel);
        playersTable.setRowHeight(34);
        playersTable.setFont(new Font("SansSerif", Font.PLAIN, 14));
        playersTable.setBackground(new Color(28, 34, 46));
        playersTable.setForeground(Color.WHITE);
        playersTable.setGridColor(new Color(52, 62, 80));
        playersTable.setSelectionBackground(new Color(45, 65, 95));
        playersTable.getTableHeader().setFont(new Font("SansSerif", Font.BOLD, 13));
        playersTable.getTableHeader().setBackground(new Color(38, 46, 62));
        playersTable.getTableHeader().setForeground(new Color(220, 230, 245));

        DefaultTableCellRenderer centerRenderer = new DefaultTableCellRenderer();
        centerRenderer.setHorizontalAlignment(SwingConstants.CENTER);
        playersTable.getColumnModel().getColumn(0).setCellRenderer(centerRenderer);
        playersTable.getColumnModel().getColumn(3).setCellRenderer(centerRenderer);
        playersTable.getColumnModel().getColumn(4).setCellRenderer(new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                           boolean hasFocus, int row, int column) {
                Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                setHorizontalAlignment(SwingConstants.CENTER);
                String status = String.valueOf(value);
                if ("READY".equals(status)) {
                    c.setForeground(new Color(110, 240, 145));
                } else {
                    c.setForeground(new Color(245, 195, 90));
                }
                return c;
            }
        });

        JScrollPane scrollPane = new JScrollPane(playersTable);
        scrollPane.getViewport().setBackground(new Color(28, 34, 46));
        scrollPane.setBorder(BorderFactory.createLineBorder(new Color(65, 80, 105)));
        add(scrollPane, BorderLayout.CENTER);

        // Bottom controls & notices
        JPanel bottomPanel = new JPanel(new BorderLayout(12, 12));
        bottomPanel.setOpaque(false);

        noticeLabel = new JLabel("Waiting for players to mark READY...");
        noticeLabel.setFont(new Font("SansSerif", Font.PLAIN, 13));
        noticeLabel.setForeground(new Color(185, 198, 218));
        bottomPanel.add(noticeLabel, BorderLayout.NORTH);

        JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 0));
        buttonRow.setOpaque(false);

        leaveButton = createButton("Disconnect", new Color(170, 60, 60));
        readyButton = createButton("Ready", new Color(37, 99, 235));
        startRaceButton = createButton("Start Race (Host)", new Color(46, 160, 67));
        startRaceButton.setEnabled(false);

        leaveButton.addActionListener(e -> actions.onDisconnect());
        readyButton.addActionListener(e -> actions.onToggleReady());
        startRaceButton.addActionListener(e -> actions.onStartRace());

        buttonRow.add(leaveButton);
        buttonRow.add(readyButton);
        buttonRow.add(startRaceButton);
        bottomPanel.add(buttonRow, BorderLayout.SOUTH);

        add(bottomPanel, BorderLayout.SOUTH);
    }

    private JButton createButton(String text, Color bg) {
        JButton btn = new JButton(text);
        btn.setFont(new Font("SansSerif", Font.BOLD, 14));
        btn.setBackground(bg);
        btn.setForeground(Color.WHITE);
        btn.setFocusPainted(false);
        btn.setOpaque(true);
        btn.setBorder(BorderFactory.createEmptyBorder(10, 20, 10, 20));
        return btn;
    }

    /**
     * Refreshes the lobby table and control button states from the latest {@link GameState}.
     */
    public void updateLobby(GameClient client, GameState state) {
        connectionStatusLabel.setText(
                "Connected: " + client.getServerHost() + ":" + client.getServerTcpPort()
                        + " | You: " + client.getLocalPlayerName()
                        + (client.isHost() ? " (HOST)" : "")
        );
        connectionStatusLabel.setForeground(new Color(120, 230, 150));

        tableModel.setRowCount(0);
        List<Player> players = state.getPlayers();
        for (Player p : players) {
            String displayName = p.getId() == client.getLocalPlayerId()
                    ? p.getName() + " (YOU)"
                    : p.getName();
            String role = p.isHost() ? "HOST" : "RACER";
            String status = p.isReady() ? "READY" : "WAITING";
            tableModel.addRow(new Object[]{
                    "#" + p.getId(),
                    displayName,
                    p.getColorName(),
                    role,
                    status
            });
        }

        if (client.isReady()) {
            readyButton.setText("Unready");
            readyButton.setBackground(new Color(200, 130, 35));
        } else {
            readyButton.setText("Ready");
            readyButton.setBackground(new Color(37, 99, 235));
        }

        startRaceButton.setEnabled(client.isHost());
        startRaceButton.setToolTipText(client.isHost()
                ? "Start the race for all connected players"
                : "Only the lobby host can start the race");
    }

    public void setNotice(String text, boolean isError) {
        noticeLabel.setText(text);
        noticeLabel.setForeground(isError ? new Color(255, 115, 115) : new Color(185, 198, 218));
    }
}
