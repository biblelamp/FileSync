package cz.fsync.ui;

import javax.swing.*;
import java.awt.*;

public class ToolbarPanel extends JPanel {

    public ToolbarPanel() {

        setLayout(new FlowLayout(FlowLayout.LEFT));

        add(new JButton("Connect"));
        add(new JButton("Copy"));
        add(new JButton("Move"));
        add(new JButton("Sync"));
        add(new JButton("Refresh"));
        add(new JButton("Settings"));
    }
}