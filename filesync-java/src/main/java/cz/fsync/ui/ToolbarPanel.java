package cz.fsync.ui;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionListener;

public class ToolbarPanel extends JPanel {

    private final JButton connectButton = new JButton("Connect");

    public ToolbarPanel(ActionListener settingsAction) {
        this(settingsAction, null);
    }

    public ToolbarPanel(ActionListener settingsAction, ActionListener connectAction) {

        setLayout(new FlowLayout(FlowLayout.LEFT));

        if (connectAction != null) {
            connectButton.addActionListener(connectAction);
        }
        add(connectButton);
        add(new JButton("Copy"));
        add(new JButton("Move"));
        add(new JButton("Sync"));
        add(new JButton("Refresh"));
        JButton settingsButton = new JButton("Settings");
        settingsButton.addActionListener(settingsAction);
        add(settingsButton);
    }

    public void setConnected(boolean connected) {
        connectButton.setText(connected ? "Disconnect" : "Connect");
    }
}