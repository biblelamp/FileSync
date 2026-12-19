package cz.fsync.ui.panel;

import com.formdev.flatlaf.extras.FlatSVGIcon;
import cz.fsync.service.FileEntry;
import cz.fsync.service.LocalNavigator;
import cz.fsync.settings.AppSettings;
import cz.fsync.ui.table.FileTableModel;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;

public class LocalPanel extends JPanel {

    private final FileTableModel tableModel = new FileTableModel();
    private final AppSettings appSettings = new AppSettings();
    private final JLabel headerLabel = new JLabel();
    private final JLabel computerIcon = new JLabel(createSvgIcon("computer.svg", 20));
    private final JButton browseButton = createBrowseButton();
    private final JPanel headerPanel = new JPanel(new BorderLayout());
    private LocalNavigator navigator;
    private Path lastFocusedEntry;
    private JTable table;
    private SwingWorker<List<FileEntry>, Void> loadingWorker;
    private Runnable selectionChangeListener = () -> { };

    public LocalPanel() {

        setLayout(new BorderLayout());

        computerIcon.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 4));
        headerLabel.setBorder(BorderFactory.createEmptyBorder(5, 4, 5, 4));
        headerPanel.add(computerIcon, BorderLayout.WEST);
        headerPanel.add(headerLabel, BorderLayout.CENTER);
        headerPanel.add(browseButton, BorderLayout.EAST);
        browseButton.addActionListener(event -> chooseDirectory());

        table = new JTable(tableModel);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        table.setDefaultRenderer(Object.class, new FileEntryRenderer());
        table.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                updateSelectedEntry(table);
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
                        openSelectedEntry(table);
                    }
                }
            }
        });
        table.getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke("ENTER"), "openSelectedEntry");
        table.getActionMap().put("openSelectedEntry", new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent event) {
                openSelectedEntry(table);
            }
        });

        add(headerPanel, BorderLayout.NORTH);
        JScrollPane scrollPane = new JScrollPane(table);
        scrollPane.getViewport().addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent event) {
                setColumnWidths(table, scrollPane.getViewport().getExtentSize().width);
            }
        });
        add(scrollPane, BorderLayout.CENTER);
        SwingUtilities.invokeLater(() ->
                setColumnWidths(table, scrollPane.getViewport().getExtentSize().width));

        AppSettings.LocalState savedState = appSettings.loadLocalState();
        navigator = new LocalNavigator(savedState.directory(), savedState.selectedEntry());
        lastFocusedEntry = navigator.getSelectedEntry();
        loadDirectory(navigator.getCurrentDirectory());
    }

    public void saveSettings() {
        Path selectedEntry = navigator.getSelectedEntry();
        appSettings.saveLocalState(
                navigator.getCurrentDirectory(),
                selectedEntry == null ? lastFocusedEntry : selectedEntry);
    }

    public void requestTableFocus() {
        table.requestFocusInWindow();
    }

    public void restoreLastFocus() {
        if (lastFocusedEntry != null) {
            restoreSelectedEntry(table, lastFocusedEntry);
        }
        requestTableFocus();
    }

    public void clearSelection() {
        if (navigator.getSelectedEntry() != null) {
            lastFocusedEntry = navigator.getSelectedEntry();
        }
        table.clearSelection();
    }

    public void setSelectionChangeListener(Runnable listener) {
        selectionChangeListener = listener == null ? () -> { } : listener;
        selectionChangeListener.run();
    }

    public List<Path> getSelectedPaths() {
        int[] selectedRows = table.getSelectedRows();
        List<Path> selectedPaths = new ArrayList<>(selectedRows.length);
        for (int selectedRow : selectedRows) {
            int modelRow = table.convertRowIndexToModel(selectedRow);
            FileEntry entry = tableModel.getEntryAt(modelRow);
            if (!entry.parentEntry()) {
                selectedPaths.add(navigator.resolveEntry(entry));
            }
        }
        return List.copyOf(selectedPaths);
    }

    public Path getCurrentDirectory() {
        return navigator.getCurrentDirectory();
    }

    public Path getSelectedDirectory() {
        int selectedRow = table.getSelectedRow();
        if (selectedRow < 0) {
            return null;
        }

        int modelRow = table.convertRowIndexToModel(selectedRow);
        FileEntry entry = tableModel.getEntryAt(modelRow);
        if (!entry.directory() || entry.parentEntry()) {
            return null;
        }
        return navigator.resolveEntry(entry);
    }

    public void refresh() {
        navigator.clearSelectedEntry();
        loadDirectory(navigator.getCurrentDirectory());
    }

    public void setTransferBusy(boolean busy) {
        table.setEnabled(!busy);
        browseButton.setEnabled(!busy);
    }

    private void chooseDirectory() {
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setDialogTitle("Choose local folder");
        fileChooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        fileChooser.setAcceptAllFileFilterUsed(false);

        Path currentDirectory = navigator.getCurrentDirectory();
        if (currentDirectory != null) {
            fileChooser.setCurrentDirectory(currentDirectory.toFile());
        }

        if (fileChooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            File selectedDirectory = fileChooser.getSelectedFile();
            if (selectedDirectory != null) {
                navigator.clearSelectedEntry();
                lastFocusedEntry = null;
                table.clearSelection();
                loadDirectory(selectedDirectory.toPath());
            }
        }
    }

    private JButton createBrowseButton() {
        JButton button = new JButton(createSvgIcon("folder.svg", 18));
        button.setToolTipText("Choose local folder");
        button.setFocusable(false);
        button.setMargin(new Insets(2, 8, 2, 8));
        button.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 8));
        return button;
    }

    private static FlatSVGIcon createSvgIcon(String fileName, int size) {
        return new FlatSVGIcon(
                "icons/" + fileName,
                size,
                size,
                LocalPanel.class.getClassLoader());
    }

    private void updateSelectedEntry(JTable table) {
        int selectedRow = table.getSelectedRow();
        if (selectedRow < 0) {
            navigator.clearSelectedEntry();
            return;
        }

        int modelRow = table.convertRowIndexToModel(selectedRow);
        FileEntry entry = tableModel.getEntryAt(modelRow);
        navigator.selectEntry(entry);
        lastFocusedEntry = navigator.getSelectedEntry();
    }

    private void restoreSelectedEntry(JTable table, Path entryPath) {
        if (entryPath == null) {
            return;
        }

        for (int row = 0; row < tableModel.getRowCount(); row++) {
            FileEntry entry = tableModel.getEntryAt(row);
            Path candidate = navigator.resolveEntry(entry);
            if (candidate == null) {
                continue;
            }
            candidate = candidate.toAbsolutePath().normalize();
            if (candidate.equals(entryPath)) {
                int viewRow = table.convertRowIndexToView(row);
                table.setRowSelectionInterval(viewRow, viewRow);
                table.scrollRectToVisible(table.getCellRect(viewRow, 0, true));
                return;
            }
        }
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

    private void openSelectedEntry(JTable table) {
        int selectedRow = table.getSelectedRow();
        if (selectedRow < 0) {
            return;
        }

        int modelRow = table.convertRowIndexToModel(selectedRow);
        FileEntry entry = tableModel.getEntryAt(modelRow);
        if (!entry.directory()) {
            return;
        }

        Path previousDirectory = navigator.getCurrentDirectory();
        table.clearSelection();
        Path destination = navigator.navigateTo(entry);
        if (destination != null) {
            loadDirectory(destination, previousDirectory, entry);
        }
    }

    private void loadDirectory(Path directory) {
        loadDirectory(directory, null, null);
    }

    private void loadDirectory(
            Path directory,
            Path restoreDirectoryOnFailure,
            FileEntry attemptedEntry
    ) {
        navigator.setCurrentDirectory(directory);
        Path normalizedDirectory = navigator.getCurrentDirectory();
        table.setEnabled(false);
        headerLabel.setText("Loading...");
        headerLabel.setToolTipText(normalizedDirectory.toString());

        if (loadingWorker != null) {
            loadingWorker.cancel(true);
        }

        SwingWorker<List<FileEntry>, Void> worker =
                new SwingWorker<>() {
            @Override
            protected List<FileEntry> doInBackground() throws IOException {
                return navigator.listDirectory(normalizedDirectory);
            }

            @Override
            protected void done() {
                if (loadingWorker != this) {
                    return;
                }
                try {
                    Path entryToRestore = navigator.getSelectedEntry();
                    tableModel.setEntries(get());
                    restoreSelectedEntry(table, entryToRestore);
                    headerLabel.setText(normalizedDirectory.toString());
                } catch (CancellationException e) {
                    return;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    headerLabel.setText(normalizedDirectory + " — Loading was interrupted.");
                    tableModel.setEntries(List.of());
                } catch (ExecutionException e) {
                    Throwable cause = e.getCause();
                    String message = cause.getMessage();
                    if (restoreDirectoryOnFailure != null) {
                        navigator.setCurrentDirectory(restoreDirectoryOnFailure);
                        navigator.selectEntry(attemptedEntry);
                        JOptionPane.showMessageDialog(
                                LocalPanel.this,
                                "Could not open folder: "
                                        + (message == null
                                        ? cause.getClass().getSimpleName()
                                        : message),
                                "Cannot open folder",
                                JOptionPane.ERROR_MESSAGE);
                        loadDirectory(restoreDirectoryOnFailure);
                        return;
                    }
                    tableModel.setEntries(List.of());
                    headerLabel.setText(normalizedDirectory + " — Could not read directory: "
                            + (message == null ? cause.getClass().getSimpleName() : message));
                } finally {
                    if (loadingWorker == this) {
                        table.setEnabled(true);
                    }
                }
            }
        };
        loadingWorker = worker;
        worker.execute();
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
                if (entry.hidden()) {
                    setForeground(blend(table.getForeground(), table.getBackground(), 0.55));
                } else {
                    setForeground(table.getForeground());
                }
            }
            return cell;
        }

        private static Color blend(Color foreground, Color background, double backgroundWeight) {
            double foregroundWeight = 1 - backgroundWeight;
            return new Color(
                    (int) (foreground.getRed() * foregroundWeight
                            + background.getRed() * backgroundWeight),
                    (int) (foreground.getGreen() * foregroundWeight
                            + background.getGreen() * backgroundWeight),
                    (int) (foreground.getBlue() * foregroundWeight
                            + background.getBlue() * backgroundWeight)
            );
        }
    }
}