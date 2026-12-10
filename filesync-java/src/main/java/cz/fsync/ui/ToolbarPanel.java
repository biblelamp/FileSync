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
    private final JButton deleteButton = createToolButton(
            "Delete", createSvgIcon("delete.svg"));
    private final JButton syncButton = createToolButton(
            "Sync", createSvgIcon("sync.svg"));
    private boolean connected;
    private boolean transferInProgress;
    private boolean deleteSelectionAvailable;

    public ToolbarPanel(ActionListener settingsAction) {
        this(settingsAction, null);
    }

    public ToolbarPanel(ActionListener settingsAction, ActionListener connectAction) {
        this(settingsAction, connectAction, null, null);
    }

    public ToolbarPanel(
            ActionListener settingsAction,
            ActionListener connectAction,
            ActionListener copyAction,
            ActionListener moveAction
    ) {
        this(settingsAction, connectAction, copyAction, moveAction, null);
    }

    public ToolbarPanel(
            ActionListener settingsAction,
            ActionListener connectAction,
            ActionListener copyAction,
            ActionListener moveAction,
            ActionListener syncAction
    ) {
        this(settingsAction, connectAction, copyAction, moveAction, syncAction, null);
    }

    public ToolbarPanel(
            ActionListener settingsAction,
            ActionListener connectAction,
            ActionListener copyAction,
            ActionListener moveAction,
            ActionListener syncAction,
            ActionListener deleteAction
    ) {

        setLayout(new FlowLayout(FlowLayout.LEFT));
        setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));

        if (connectAction != null) {
            connectButton.addActionListener(connectAction);
        }
        add(connectButton);
        copyButton.setEnabled(false);
        moveButton.setEnabled(false);
        syncButton.setEnabled(false);
        if (copyAction != null) {
            copyButton.addActionListener(copyAction);
        }
        if (moveAction != null) {
            moveButton.addActionListener(moveAction);
        }
        if (deleteAction != null) {
            deleteButton.addActionListener(deleteAction);
        }
        if (syncAction != null) {
            syncButton.addActionListener(syncAction);
        }
        add(copyButton);
        add(moveButton);
        add(deleteButton);
        add(syncButton);
        JButton settingsButton = createToolButton(
                "Settings", createSvgIcon("settings.svg"));
        settingsButton.addActionListener(settingsAction);
        add(settingsButton);
    }

    public void setConnected(boolean connected) {
        this.connected = connected;
        connectButton.setText(connected ? "Disconnect" : "Connect");
        connectButton.setIcon(createSvgIcon(
                connected ? "disconnect.svg" : "connect.svg"));
        updateTransferButtons();
        syncButton.setEnabled(connected && !transferInProgress);
    }

    public void setTransferInProgress(boolean inProgress) {
        transferInProgress = inProgress;
        connectButton.setEnabled(!inProgress);
        updateTransferButtons();
        updateDeleteButton();
    }

    public void setDeleteSelectionAvailable(boolean available) {
        deleteSelectionAvailable = available;
        updateDeleteButton();
    }

    private void updateTransferButtons() {
        copyButton.setEnabled(connected && !transferInProgress);
        moveButton.setEnabled(connected && !transferInProgress);
        syncButton.setEnabled(connected && !transferInProgress);
    }

    private void updateDeleteButton() {
        deleteButton.setEnabled(deleteSelectionAvailable && !transferInProgress);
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