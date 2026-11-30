package cz.fsync.ui.panel;

import cz.fsync.ui.table.FileTableModel;

import javax.swing.*;
import java.awt.*;

public class RemotePanel extends JPanel {

    public RemotePanel() {

        setLayout(new BorderLayout());

        JLabel titleLabel = new JLabel("REMOTE");
        titleLabel.setBorder(BorderFactory.createEmptyBorder(5, 5, 5, 5));

        JTable table = new JTable(new FileTableModel());

        add(titleLabel, BorderLayout.NORTH);
        add(new JScrollPane(table), BorderLayout.CENTER);
    }
}