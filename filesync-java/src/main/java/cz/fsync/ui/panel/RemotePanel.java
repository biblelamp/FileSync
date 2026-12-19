package cz.fsync.ui.panel;

import com.formdev.flatlaf.extras.FlatSVGIcon;
import cz.fsync.service.FileEntry;
import cz.fsync.service.RemoteNavigator;
import cz.fsync.ui.table.FileTableModel;
import net.schmizz.sshj.sftp.SFTPClient;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;

public class RemotePanel extends JPanel {

    private final FileTableModel tableModel = new FileTableModel();
    private final JLabel headerLabel = new JLabel();
    private final JTable table = new JTable(tableModel);
    private String hostName;
    private RemoteNavigator navigator;
    private String selectedEntryToRestore;
    private boolean restoreTableFocusAfterLoad;
    private SwingWorker<List<FileEntry>, Void> loadingWorker;
    private Runnable selectionChangeListener = () -> { };

    public RemotePanel() {
        setLayout(new BorderLayout());
        headerLabel.setBorder(BorderFactory.createEmptyBorder(5, 5, 5, 5));

        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        table.setDefaultRenderer(Object.class, new FileEntryRenderer());
        table.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                selectionChangeListener.run();
            }
        });
        table.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent event) {
                if (event.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(event)) {
                    int row = table.rowAtPoint(event.getPoint());
                    if (row >= 0) {
                        table.setRowSelectionInterval(row, row);
                        openSelectedEntry();
                    }
                }
            }
        });
        table.getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke("ENTER"), "openSelectedEntry");
        table.getActionMap().put("openSelectedEntry", new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent event) {
                openSelectedEntry();
            }
        });

        JScrollPane scrollPane = new JScrollPane(table);
        scrollPane.getViewport().addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent event) {
                setColumnWidths(table, scrollPane.getViewport().getExtentSize().width);
            }
        });
        SwingUtilities.invokeLater(() ->
                setColumnWidths(table, scrollPane.getViewport().getExtentSize().width));

        add(headerLabel, BorderLayout.NORTH);
        add(scrollPane, BorderLayout.CENTER);
        clear();
    }

    public void connect(SFTPClient sftpClient, String remoteDirectory, String hostName) {
        this.hostName = hostName;
        headerLabel.setIcon(createServerIcon());
        selectedEntryToRestore = null;
        restoreTableFocusAfterLoad = false;
        try {
            navigator = new RemoteNavigator(sftpClient, remoteDirectory);
            loadDirectory(navigator.getCurrentDirectory());
        } catch (IOException e) {
            navigator = null;
            selectedEntryToRestore = null;
            restoreTableFocusAfterLoad = false;
            tableModel.setEntries(List.of());
            headerLabel.setText(hostName + " → Could not open directory: " + e.getMessage());
        }
    }

    public void clear() {
        if (loadingWorker != null) {
            loadingWorker.cancel(true);
            loadingWorker = null;
        }
        navigator = null;
        selectedEntryToRestore = null;
        restoreTableFocusAfterLoad = false;
        tableModel.setEntries(List.of());
        table.clearSelection();
        table.setEnabled(false);
        hostName = null;
        headerLabel.setIcon(null);
        headerLabel.setText("REMOTE");
        headerLabel.setToolTipText(null);
    }

    public List<FileEntry> getSelectedEntries() {
        int[] selectedRows = table.getSelectedRows();
        List<FileEntry> selectedEntries = new ArrayList<>(selectedRows.length);
        for (int selectedRow : selectedRows) {
            int modelRow = table.convertRowIndexToModel(selectedRow);
            FileEntry entry = tableModel.getEntryAt(modelRow);
            if (!entry.parentEntry()) {
                selectedEntries.add(entry);
            }
        }
        return List.copyOf(selectedEntries);
    }

    public void setSelectionChangeListener(Runnable listener) {
        selectionChangeListener = listener == null ? () -> { } : listener;
        selectionChangeListener.run();
    }

    public void clearSelection() {
        table.clearSelection();
    }

    public String getCurrentDirectory() {
        return navigator == null ? null : navigator.getCurrentDirectory();
    }

    public void refresh() {
        if (navigator != null) {
            loadDirectory(navigator.getCurrentDirectory());
        }
    }

    public void setTransferBusy(boolean busy) {
        table.setEnabled(!busy && navigator != null);
    }

    private void openSelectedEntry() {
        if (navigator == null) {
            return;
        }

        int selectedRow = table.getSelectedRow();
        if (selectedRow < 0) {
            return;
        }
        int modelRow = table.convertRowIndexToModel(selectedRow);
        FileEntry entry = tableModel.getEntryAt(modelRow);
        if (!entry.directory()) {
            return;
        }

        boolean tableHadFocus = table.isFocusOwner();
        String previousDirectory = navigator.getCurrentDirectory();
        String entryToRestore = entry.parentEntry()
                ? getDirectoryName(navigator.getCurrentDirectory())
                : "..";
        String attemptedEntryName = entry.name();
        table.clearSelection();
        selectionChangeListener.run();
        try {
            String destination = navigator.navigateTo(entry);
            if (destination != null) {
                selectedEntryToRestore = entryToRestore;
                restoreTableFocusAfterLoad = tableHadFocus;
                loadDirectory(destination, previousDirectory, attemptedEntryName);
            }
        } catch (IOException e) {
            selectedEntryToRestore = attemptedEntryName;
            restoreSelectedEntry();
            JOptionPane.showMessageDialog(
                    this,
                    "Could not open folder: " + getErrorMessage(e),
                    "Cannot open folder",
                    JOptionPane.ERROR_MESSAGE);
            if (tableHadFocus) {
                SwingUtilities.invokeLater(table::requestFocusInWindow);
            }
        }
    }

    private void loadDirectory(String directory) {
        loadDirectory(directory, null, null);
    }

    private void loadDirectory(
            String directory,
            String restoreDirectoryOnFailure,
            String attemptedEntryName
    ) {
        table.setEnabled(false);
        headerLabel.setText(hostName + " → Loading...");
        headerLabel.setToolTipText(directory);

        if (loadingWorker != null) {
            loadingWorker.cancel(true);
        }

        SwingWorker<List<FileEntry>, Void> worker = new SwingWorker<>() {
            @Override
            protected List<FileEntry> doInBackground() throws IOException {
                return navigator.listCurrentDirectory();
            }

            @Override
            protected void done() {
                if (loadingWorker != this) {
                    return;
                }
                try {
                    tableModel.setEntries(get());
                    restoreSelectedEntry();
                    headerLabel.setText(hostName + " → " + navigator.getCurrentDirectory());
                } catch (CancellationException e) {
                    return;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    tableModel.setEntries(List.of());
                    headerLabel.setText(hostName + " → Loading was interrupted.");
                } catch (ExecutionException e) {
                    Throwable cause = e.getCause();
                    if (restoreDirectoryOnFailure != null) {
                        navigator.setCurrentDirectory(restoreDirectoryOnFailure);
                        selectedEntryToRestore = attemptedEntryName;
                        JOptionPane.showMessageDialog(
                                RemotePanel.this,
                                "Could not open folder: " + getErrorMessage(cause),
                                "Cannot open folder",
                                JOptionPane.ERROR_MESSAGE);
                        loadDirectory(restoreDirectoryOnFailure);
                        return;
                    }
                    tableModel.setEntries(List.of());
                    String message = cause.getMessage();
                    headerLabel.setText(hostName + " → Could not read directory: "
                            + (message == null ? cause.getClass().getSimpleName() : message));
                } finally {
                    if (loadingWorker == this && navigator != null) {
                        table.setEnabled(true);
                        if (restoreTableFocusAfterLoad) {
                            restoreTableFocusAfterLoad = false;
                            SwingUtilities.invokeLater(table::requestFocusInWindow);
                        }
                    }
                }
            }
        };
        loadingWorker = worker;
        worker.execute();
    }

    private void restoreSelectedEntry() {
        if (selectedEntryToRestore == null) {
            return;
        }

        for (int row = 0; row < tableModel.getRowCount(); row++) {
            if (selectedEntryToRestore.equals(tableModel.getEntryAt(row).name())) {
                int viewRow = table.convertRowIndexToView(row);
                table.setRowSelectionInterval(viewRow, viewRow);
                table.scrollRectToVisible(table.getCellRect(viewRow, 0, true));
                selectedEntryToRestore = null;
                return;
            }
        }
        selectedEntryToRestore = null;
    }

    private static String getErrorMessage(Throwable cause) {
        String message = cause.getMessage();
        return message == null ? cause.getClass().getSimpleName() : message;
    }

    private static Icon createServerIcon() {
        return new FlatSVGIcon(
                "icons/server.svg",
                20,
                20,
                RemotePanel.class.getClassLoader());
    }

    private static String getDirectoryName(String directory) {
        int separator = directory.lastIndexOf('/');
        return directory.substring(separator + 1);
    }

    private static void setColumnWidths(JTable table, int availableWidth) {
        int nameWidth = availableWidth * 50 / 100;
        int sizeWidth = availableWidth * 20 / 100;
        int modifiedWidth = availableWidth - nameWidth - sizeWidth;

        table.getColumnModel().getColumn(0).setPreferredWidth(nameWidth);
        table.getColumnModel().getColumn(0).setWidth(nameWidth);
        table.getColumnModel().getColumn(1).setPreferredWidth(sizeWidth);
        table.getColumnModel().getColumn(1).setWidth(sizeWidth);
        table.getColumnModel().getColumn(2).setPreferredWidth(modifiedWidth);
        table.getColumnModel().getColumn(2).setWidth(modifiedWidth);
    }

    private static class FileEntryRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(
                JTable table,
                Object value,
                boolean selected,
                boolean focused,
                int row,
                int column
        ) {
            Component cell = super.getTableCellRendererComponent(
                    table, value, selected, focused, row, column);
            setHorizontalAlignment(column == 1 ? SwingConstants.RIGHT : SwingConstants.LEFT);
            setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));

            int modelRow = table.convertRowIndexToModel(row);
            FileEntry entry = ((FileTableModel) table.getModel()).getEntryAt(modelRow);
            setFont(table.getFont().deriveFont(
                    entry.directory() ? Font.BOLD : Font.PLAIN));

            if (!selected) {
                setBackground(table.getBackground());
                setForeground(table.getForeground());
            }
            return cell;
        }
    }
}