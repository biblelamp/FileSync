package cz.fsync.ui;

import javax.swing.*;
import java.awt.*;

public class StatusBar extends JPanel {

    private final JLabel statusLabel = new JLabel("Ready");
    private final JLabel connectionLabel = new JLabel();

    public StatusBar() {

        setLayout(new BorderLayout());
        setConnectionStatus(false);
        add(statusLabel, BorderLayout.WEST);
        add(connectionLabel, BorderLayout.EAST);
    }

    public void setStatus(String status) {
        statusLabel.setText(status);
    }

    public void setConnectionStatus(boolean connected) {
        connectionLabel.setText(
                connected ? "\u25CF  Connected" : "\u25CF  Offline");
        connectionLabel.setForeground(
                connected ? new Color(46, 160, 67) : new Color(150, 150, 150));
        connectionLabel.setFont(
                connectionLabel.getFont().deriveFont(Font.BOLD, 13f));
    }
}