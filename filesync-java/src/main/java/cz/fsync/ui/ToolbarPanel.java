package cz.fsync.ui;

import javax.swing.*;
import com.formdev.flatlaf.extras.FlatSVGIcon;
import java.awt.*;
import java.awt.event.ActionListener;

public class ToolbarPanel extends JPanel {

    private static final int ICON_SIZE = 48;
    private final JButton connectButton = createToolButton(
            "Connect", createSvgIcon("connect.svg"));
    private final JButton copyButton = createToolButton(
            "Copy", createSvgIcon("copy.svg"));
    private final JButton moveButton = createToolButton(
            "Move", createSvgIcon("move.svg"));
    private final JButton syncButton = createToolButton(
            "Sync", createSvgIcon("sync.svg"));

    public ToolbarPanel(ActionListener settingsAction) {
        this(settingsAction, null);
    }

    public ToolbarPanel(ActionListener settingsAction, ActionListener connectAction) {

        setLayout(new FlowLayout(FlowLayout.LEFT));
        setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));

        if (connectAction != null) {
            connectButton.addActionListener(connectAction);
        }
        add(connectButton);
        copyButton.setEnabled(false);
        moveButton.setEnabled(false);
        syncButton.setEnabled(false);
        add(copyButton);
        add(moveButton);
        add(syncButton);
        JButton settingsButton = createToolButton(
                "Settings", createSvgIcon("settings.svg"));
        settingsButton.addActionListener(settingsAction);
        add(settingsButton);
    }

    public void setConnected(boolean connected) {
        connectButton.setText(connected ? "Disconnect" : "Connect");
        connectButton.setIcon(createSvgIcon(
                connected ? "disconnect.svg" : "connect.svg"));
        copyButton.setEnabled(connected);
        moveButton.setEnabled(connected);
        syncButton.setEnabled(connected);
    }

    private static JButton createToolButton(String text, Icon icon) {
        JButton button = new JButton(text, icon);
        button.setVerticalTextPosition(SwingConstants.BOTTOM);
        button.setHorizontalTextPosition(SwingConstants.CENTER);
        button.setIconTextGap(2);
        button.setPreferredSize(new Dimension(92, 78));
        button.setMargin(new Insets(4, 8, 4, 8));
        button.setFocusable(false);
        return button;
    }

    private static Icon createSvgIcon(String fileName) {
        return new FlatSVGIcon(
                "icons/" + fileName,
                ICON_SIZE,
                ICON_SIZE,
                ToolbarPanel.class.getClassLoader());
    }
}