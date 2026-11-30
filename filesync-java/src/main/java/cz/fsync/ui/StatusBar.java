package cz.fsync.ui;

import javax.swing.*;
import java.awt.*;

public class StatusBar extends JPanel {

    public StatusBar() {

        setLayout(new BorderLayout());

        JLabel statusLabel = new JLabel("Ready");
        JLabel connectionLabel = new JLabel("Offline");

        add(statusLabel, BorderLayout.WEST);
        add(connectionLabel, BorderLayout.EAST);
    }
}