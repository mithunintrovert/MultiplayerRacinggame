package client;

import network.MessageProtocol;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;

/**
 * SCREEN 1: Main Menu.
 *
 * <p>Provides server connection inputs (Server IP, Port, Player Name) and
 * Play / Join Multiplayer / Exit actions.
 */
public class MenuPanel extends JPanel {

    public interface MenuActions {
        void onQuickPlay(String playerName);
        void onJoinMultiplayer(String host, int port, String playerName);
        void onExit();
    }

    private final JTextField playerNameField;
    private final JTextField serverIpField;
    private final JTextField portField;
    private final JButton playButton;
    private final JButton joinButton;
    private final JButton exitButton;
    private final JLabel statusLabel;

    public MenuPanel(MenuActions actions) {
        setLayout(new GridBagLayout());
        setBackground(new Color(18, 22, 30));

        JPanel card = new JPanel();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBackground(new Color(28, 34, 46));
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(65, 80, 105), 2),
                BorderFactory.createEmptyBorder(28, 36, 28, 36)
        ));
        card.setPreferredSize(new Dimension(470, 470));

        JLabel titleLabel = new JLabel("SOCKET RACERS 2D", SwingConstants.CENTER);
        titleLabel.setFont(new Font("SansSerif", Font.BOLD, 30));
        titleLabel.setForeground(new Color(255, 204, 51));
        titleLabel.setAlignmentX(Component.CENTER_ALIGNMENT);

        JLabel subtitleLabel = new JLabel("Real-Time Multiplayer Racing (Java TCP/UDP Sockets)", SwingConstants.CENTER);
        subtitleLabel.setFont(new Font("SansSerif", Font.PLAIN, 13));
        subtitleLabel.setForeground(new Color(180, 192, 210));
        subtitleLabel.setAlignmentX(Component.CENTER_ALIGNMENT);

        card.add(titleLabel);
        card.add(Box.createVerticalStrut(6));
        card.add(subtitleLabel);
        card.add(Box.createVerticalStrut(24));

        JPanel formPanel = new JPanel(new GridBagLayout());
        formPanel.setOpaque(false);
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(6, 4, 6, 4);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        playerNameField = createInputField("Player");
        serverIpField = createInputField("127.0.0.1");
        portField = createInputField(String.valueOf(MessageProtocol.DEFAULT_TCP_PORT));

        addFormRow(formPanel, gbc, 0, "Player Name:", playerNameField);
        addFormRow(formPanel, gbc, 1, "Server IP:", serverIpField);
        addFormRow(formPanel, gbc, 2, "Server Port:", portField);

        card.add(formPanel);
        card.add(Box.createVerticalStrut(18));

        playButton = createActionButton("Play (Quick Connect Localhost)", new Color(46, 160, 67));
        joinButton = createActionButton("Join Multiplayer", new Color(37, 99, 235));
        exitButton = createActionButton("Exit", new Color(185, 55, 55));

        playButton.addActionListener(e -> actions.onQuickPlay(playerNameField.getText()));
        joinButton.addActionListener(e -> {
            int port = parsePort();
            if (port > 0) {
                actions.onJoinMultiplayer(serverIpField.getText().trim(), port, playerNameField.getText());
            }
        });
        exitButton.addActionListener(e -> actions.onExit());

        card.add(playButton);
        card.add(Box.createVerticalStrut(10));
        card.add(joinButton);
        card.add(Box.createVerticalStrut(10));
        card.add(exitButton);
        card.add(Box.createVerticalStrut(16));

        statusLabel = new JLabel("Enter your name and connect to a running GameServer.", SwingConstants.CENTER);
        statusLabel.setFont(new Font("SansSerif", Font.PLAIN, 12));
        statusLabel.setForeground(new Color(165, 180, 200));
        statusLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        card.add(statusLabel);

        add(card);
    }

    private JTextField createInputField(String initialValue) {
        JTextField field = new JTextField(initialValue, 18);
        field.setFont(new Font("SansSerif", Font.PLAIN, 14));
        field.setBackground(new Color(18, 22, 30));
        field.setForeground(Color.WHITE);
        field.setCaretColor(Color.WHITE);
        field.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(80, 95, 120)),
                BorderFactory.createEmptyBorder(6, 8, 6, 8)
        ));
        return field;
    }

    private void addFormRow(JPanel panel, GridBagConstraints gbc, int row, String labelText, JTextField field) {
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.weightx = 0.35;
        JLabel label = new JLabel(labelText);
        label.setFont(new Font("SansSerif", Font.BOLD, 13));
        label.setForeground(new Color(220, 228, 240));
        panel.add(label, gbc);

        gbc.gridx = 1;
        gbc.weightx = 0.65;
        panel.add(field, gbc);
    }

    private JButton createActionButton(String text, Color bgColor) {
        JButton button = new JButton(text);
        button.setFont(new Font("SansSerif", Font.BOLD, 14));
        button.setBackground(bgColor);
        button.setForeground(Color.WHITE);
        button.setFocusPainted(false);
        button.setOpaque(true);
        button.setBorder(BorderFactory.createEmptyBorder(10, 16, 10, 16));
        button.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        button.setAlignmentX(Component.CENTER_ALIGNMENT);
        return button;
    }

    private int parsePort() {
        try {
            int port = Integer.parseInt(portField.getText().trim());
            if (port < 1 || port > 65535) {
                throw new NumberFormatException();
            }
            return port;
        } catch (NumberFormatException ex) {
            setStatus("Invalid port number (must be 1 - 65535).", true);
            return -1;
        }
    }

    public void setConnecting(boolean connecting) {
        playButton.setEnabled(!connecting);
        joinButton.setEnabled(!connecting);
        playerNameField.setEnabled(!connecting);
        serverIpField.setEnabled(!connecting);
        portField.setEnabled(!connecting);
    }

    public void setStatus(String message, boolean isError) {
        statusLabel.setText(message);
        statusLabel.setForeground(isError ? new Color(255, 110, 110) : new Color(145, 220, 165));
    }
}
