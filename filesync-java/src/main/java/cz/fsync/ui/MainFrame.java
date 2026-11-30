package cz.fsync.ui;

import cz.fsync.ui.panel.LocalPanel;
import cz.fsync.ui.panel.RemotePanel;

import javax.swing.*;
import java.awt.*;

public class MainFrame extends JFrame {

    public MainFrame() {

        setTitle("FileSync");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(1400, 900);
        setLocationRelativeTo(null);

        initUi();
    }

    private void initUi() {

        setLayout(new BorderLayout());

        ToolbarPanel toolbar = new ToolbarPanel();

        LocalPanel localPanel = new LocalPanel();
        RemotePanel remotePanel = new RemotePanel();

        JSplitPane splitPane = new JSplitPane(
                JSplitPane.HORIZONTAL_SPLIT,
                localPanel,
                remotePanel
        );

        splitPane.setResizeWeight(0.5);

        add(toolbar, BorderLayout.NORTH);
        add(splitPane, BorderLayout.CENTER);
        add(new StatusBar(), BorderLayout.SOUTH);
    }
}