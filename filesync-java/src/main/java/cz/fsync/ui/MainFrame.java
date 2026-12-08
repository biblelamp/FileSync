package cz.fsync.ui;

import cz.fsync.settings.AppSettings;
import cz.fsync.ui.panel.LocalPanel;
import cz.fsync.ui.panel.RemotePanel;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

public class MainFrame extends JFrame {

    private final AppSettings appSettings = new AppSettings();
    private Rectangle normalBounds;

    public MainFrame() {

        setTitle("FileSync");
        ImageIcon imageIcon = new ImageIcon(getClass().getResource("/icons/filesync.png"));
        setIconImage(imageIcon.getImage());
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        restoreWindowState();

        initUi();
    }

    private void restoreWindowState() {
        AppSettings.WindowState windowState = appSettings.loadWindowState();
        if (windowState == null) {
            setSize(1024, 768);
            setLocationRelativeTo(null);
            normalBounds = getBounds();
            return;
        }

        Rectangle bounds = windowState.bounds();
        boolean visibleOnAnyScreen = false;
        for (GraphicsDevice device : GraphicsEnvironment
                .getLocalGraphicsEnvironment().getScreenDevices()) {
            if (device.getDefaultConfiguration().getBounds().intersects(bounds)) {
                visibleOnAnyScreen = true;
                break;
            }
        }

        if (!visibleOnAnyScreen) {
            setSize(1024, 768);
            setLocationRelativeTo(null);
            normalBounds = getBounds();
            return;
        }

        setBounds(bounds);
        normalBounds = new Rectangle(bounds);
        if (windowState.fullscreen()
                || (windowState.extendedState() & MAXIMIZED_BOTH) != 0) {
            setExtendedState(MAXIMIZED_BOTH);
        }
    }

    private void initUi() {

        setLayout(new BorderLayout());

        ToolbarPanel toolbar = new ToolbarPanel();

        LocalPanel localPanel = new LocalPanel();
        RemotePanel remotePanel = new RemotePanel();
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                if (getExtendedState() == NORMAL) {
                    normalBounds = getBounds();
                }
            }

            @Override
            public void componentMoved(ComponentEvent event) {
                if (getExtendedState() == NORMAL) {
                    normalBounds = getBounds();
                }
            }
        });
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent event) {
                localPanel.requestTableFocus();
            }

            @Override
            public void windowClosing(WindowEvent event) {
                localPanel.saveSettings();
                boolean fullscreen =
                        (getExtendedState() & MAXIMIZED_BOTH) != 0;
                Rectangle boundsToSave =
                        fullscreen && normalBounds != null ? normalBounds : getBounds();
                appSettings.saveWindowState(
                        boundsToSave,
                        getExtendedState(),
                        fullscreen);
            }
        });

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