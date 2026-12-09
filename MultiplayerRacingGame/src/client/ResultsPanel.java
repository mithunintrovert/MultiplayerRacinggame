package client;

import model.GameState;
import model.Player;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * SCREEN 4: Results Screen.
 *
 * <p>Displays the race winner, final standings, completion times, and
 * Play Again / Return to Menu actions.
 */
public class ResultsPanel extends JPanel {

    public interface ResultsActions {
        void onPlayAgain();
        void onReturnToMenu();
    }

    private final JLabel winnerLabel;
    private final JLabel subtitleLabel;
    private final DefaultTableModel rankingsModel;
    private final JButton playAgainButton;
    private final JButton menuButton;

    public ResultsPanel(ResultsActions actions) {
        setLayout(new BorderLayout(16, 16));
        setBackground(new Color(18, 22, 30));
        setBorder(BorderFactory.createEmptyBorder(28, 40, 28, 40));

        // Header winner banner
        JPanel topPanel = new JPanel();
        topPanel.setLayout(new BoxLayout(topPanel, BoxLayout.Y_AXIS));
        topPanel.setOpaque(false);

        JLabel title = new JLabel("RACE RESULTS");
        title.setFont(new Font("SansSerif", Font.BOLD, 16));
        title.setForeground(new Color(148, 163, 184));
        title.setAlignmentX(Component.CENTER_ALIGNMENT);

        winnerLabel = new JLabel("WINNER: -");
        winnerLabel.setFont(new Font("SansSerif", Font.BOLD, 32));
        winnerLabel.setForeground(new Color(255, 204, 51));
        winnerLabel.setAlignmentX(Component.CENTER_ALIGNMENT);

        subtitleLabel = new JLabel("Final Standings");
        subtitleLabel.setFont(new Font("SansSerif", Font.PLAIN, 14));
        subtitleLabel.setForeground(new Color(185, 198, 218));
        subtitleLabel.setAlignmentX(Component.CENTER_ALIGNMENT);

        topPanel.add(title);
        topPanel.add(Box.createVerticalStrut(6));
        topPanel.add(winnerLabel);
        topPanel.add(Box.createVerticalStrut(6));
        topPanel.add(subtitleLabel);
        add(topPanel, BorderLayout.NORTH);

        // Rankings table
        String[] cols = {"Rank", "Player Name", "Car Color", "Laps", "Completion Time"};
        rankingsModel = new DefaultTableModel(cols, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        JTable table = new JTable(rankingsModel);
        table.setRowHeight(36);
        table.setFont(new Font("SansSerif", Font.PLAIN, 14));
        table.setBackground(new Color(28, 34, 46));
        table.setForeground(Color.WHITE);
        table.setGridColor(new Color(52, 62, 80));
        table.getTableHeader().setFont(new Font("SansSerif", Font.BOLD, 13));
        table.getTableHeader().setBackground(new Color(38, 46, 62));
        table.getTableHeader().setForeground(new Color(220, 230, 245));

        DefaultTableCellRenderer center = new DefaultTableCellRenderer();
        center.setHorizontalAlignment(SwingConstants.CENTER);
        table.getColumnModel().getColumn(0).setCellRenderer(center);
        table.getColumnModel().getColumn(3).setCellRenderer(center);
        table.getColumnModel().getColumn(4).setCellRenderer(center);

        JScrollPane scrollPane = new JScrollPane(table);
        scrollPane.getViewport().setBackground(new Color(28, 34, 46));
        scrollPane.setBorder(BorderFactory.createLineBorder(new Color(65, 80, 105)));
        add(scrollPane, BorderLayout.CENTER);

        // Action buttons
        JPanel buttonBar = new JPanel(new FlowLayout(FlowLayout.CENTER, 16, 0));
        buttonBar.setOpaque(false);

        playAgainButton = createButton("Play Again", new Color(46, 160, 67));
        menuButton = createButton("Return to Menu", new Color(37, 99, 235));

        playAgainButton.addActionListener(e -> actions.onPlayAgain());
        menuButton.addActionListener(e -> actions.onReturnToMenu());

        buttonBar.add(playAgainButton);
        buttonBar.add(menuButton);
        add(buttonBar, BorderLayout.SOUTH);
    }

    private JButton createButton(String text, Color bg) {
        JButton btn = new JButton(text);
        btn.setFont(new Font("SansSerif", Font.BOLD, 14));
        btn.setBackground(bg);
        btn.setForeground(Color.WHITE);
        btn.setFocusPainted(false);
        btn.setOpaque(true);
        btn.setBorder(BorderFactory.createEmptyBorder(10, 24, 10, 24));
        return btn;
    }

    /**
     * Populates the winner banner and final rankings table from the completed {@link GameState}.
     */
    public void showResults(GameClient client, GameState state) {
        String winner = state.getWinnerName();
        winnerLabel.setText("WINNER: " + (winner == null || winner.isEmpty() ? "-" : winner));
        subtitleLabel.setText("Total Race Time: " + GamePanel.formatElapsed(state.getElapsedTimeMs()));

        rankingsModel.setRowCount(0);
        List<Player> sorted = new ArrayList<>(state.getPlayers());
        sorted.sort(Comparator.comparingInt(p -> p.getRank() > 0 ? p.getRank() : Integer.MAX_VALUE));

        int localId = client.getLocalPlayerId();
        int fallbackRank = 1;
        for (Player p : sorted) {
            int rank = p.getRank() > 0 ? p.getRank() : fallbackRank;
            String name = p.getId() == localId ? p.getName() + " (YOU)" : p.getName();
            String timeStr = p.isFinished() && p.getFinishTimeMs() > 0
                    ? GamePanel.formatElapsed(p.getFinishTimeMs())
                    : "DNF";
            int shownLap = Math.min(p.getLap(), state.getTotalLaps());
            rankingsModel.addRow(new Object[]{
                    GamePanel.formatOrdinal(rank),
                    name,
                    p.getColorName(),
                    shownLap + " / " + state.getTotalLaps(),
                    timeStr
            });
            fallbackRank++;
        }

        playAgainButton.setEnabled(client.isHost());
        playAgainButton.setToolTipText(client.isHost()
                ? "Restart race and return everyone to the lobby"
                : "Waiting for host to trigger Play Again");
    }
}
