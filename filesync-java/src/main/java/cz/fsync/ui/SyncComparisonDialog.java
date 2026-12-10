package cz.fsync.ui;

import cz.fsync.service.SyncService;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellEditor;
import java.awt.*;
import javax.swing.table.TableCellRenderer;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public class SyncComparisonDialog extends JDialog {

    private final ComparisonTableModel tableModel = new ComparisonTableModel();
    private Consumer<List<String>> syncAction;
    private JTable table;
    private JButton syncButton;

    public SyncComparisonDialog(Window owner, String folderName) {
        super(owner, "Sync comparison: " + folderName, ModalityType.MODELESS);
        setSize(900, 600);
        setLocationRelativeTo(owner);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        java.net.URL iconUrl = getClass().getResource("/icons/filesync.png");
        setIconImage(iconUrl == null ? null : new ImageIcon(iconUrl).getImage());

        table = new JTable(tableModel);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_ALL_COLUMNS);
        table.setRowHeight(28);
        table.getTableHeader().setReorderingAllowed(false);
        table.getColumnModel().getColumn(0).setPreferredWidth(420);
        table.getColumnModel().getColumn(1).setPreferredWidth(96);
        table.getColumnModel().getColumn(2).setPreferredWidth(420);
        table.getColumnModel().getColumn(1).setMaxWidth(96);
        table.getColumnModel().getColumn(1).setMinWidth(96);
        table.getColumnModel().getColumn(1).setCellRenderer(
                new ActionCellRenderer());
        table.getColumnModel().getColumn(1).setCellEditor(
                new ActionCellEditor());

        JScrollPane scrollPane = new JScrollPane(table);
        JPanel tablePanel = new JPanel(new BorderLayout());
        tablePanel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        tablePanel.add(scrollPane, BorderLayout.CENTER);
        add(tablePanel, BorderLayout.CENTER);

        JPanel buttonPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttonPanel.setBorder(BorderFactory.createEmptyBorder(0, 12, 12, 12));
        JButton cancelButton = new JButton("Cancel");
        syncButton = new JButton("Sync");
        cancelButton.addActionListener(event -> dispose());
        syncButton.addActionListener(event -> {
            if (table.isEditing() && !table.getCellEditor().stopCellEditing()) {
                return;
            }
            List<String> selected = tableModel.getSelectedRelativePaths();
            if (!selected.isEmpty() && syncAction != null) {
                syncAction.accept(selected);
            }
        });
        buttonPanel.add(cancelButton);
        buttonPanel.add(syncButton);
        add(buttonPanel, BorderLayout.SOUTH);
        getRootPane().setDefaultButton(cancelButton);
        setVisible(true);
    }

    public void setSyncAction(Consumer<List<String>> syncAction) {
        this.syncAction = syncAction;
    }

    public void setSyncInProgress(boolean inProgress) {
        syncButton.setEnabled(!inProgress);
        table.setEnabled(!inProgress);
    }

    public void setLoading() {
        tableModel.setRows(List.of(new ComparisonRow("Loading...", false, "")));
    }

    public void setError(String message) {
        tableModel.setRows(List.of(new ComparisonRow("Could not read folders:", false, message)));
    }

    public void setComparison(List<SyncService.FileComparison> files) {
        List<ComparisonRow> rows = new ArrayList<>();
        for (SyncService.FileComparison file : files) {
            rows.add(new ComparisonRow(
                    file.localPath(),
                    file.needsSync(),
                    file.remotePath()));
        }
        tableModel.setRows(rows);
    }

    private record ComparisonRow(String localPath, Boolean selected, String remotePath) {
    }

    private static class ActionCellRenderer extends JPanel
            implements TableCellRenderer {
        private final JCheckBox checkBox = new JCheckBox();
        private final JLabel arrow = new JLabel("➜");

        ActionCellRenderer() {
            super(new FlowLayout(FlowLayout.CENTER, 2, 0));
            arrow.setFont(arrow.getFont().deriveFont(Font.BOLD, 20f));
            add(checkBox);
            add(arrow);
            setOpaque(true);
        }

        @Override
        public Component getTableCellRendererComponent(
                JTable table,
                Object value,
                boolean isSelected,
                boolean hasFocus,
                int row,
                int column
        ) {
            checkBox.setSelected(Boolean.TRUE.equals(value));
            checkBox.setEnabled(table.isCellEditable(row, column));
            setBackground(isSelected ? table.getSelectionBackground() : table.getBackground());
            arrow.setForeground(isSelected
                    ? table.getSelectionForeground()
                    : table.getForeground());
            return this;
        }
    }

    private static class ActionCellEditor extends AbstractCellEditor
            implements TableCellEditor {
        private final JPanel panel = new JPanel(new FlowLayout(FlowLayout.CENTER, 2, 0));
        private final JCheckBox checkBox = new JCheckBox();
        private final JLabel arrow = new JLabel("➜");

        ActionCellEditor() {
            arrow.setFont(arrow.getFont().deriveFont(Font.BOLD, 20f));
            panel.add(checkBox);
            panel.add(arrow);
            panel.setOpaque(true);
            checkBox.addActionListener(event -> fireEditingStopped());
            MouseAdapter toggleOnClick = new MouseAdapter() {
                @Override
                public void mouseReleased(MouseEvent event) {
                    if (event.getSource() != checkBox) {
                        checkBox.setSelected(!checkBox.isSelected());
                        fireEditingStopped();
                    }
                }
            };
            panel.addMouseListener(toggleOnClick);
            arrow.addMouseListener(toggleOnClick);
        }

        @Override
        public Component getTableCellEditorComponent(
                JTable table,
                Object value,
                boolean isSelected,
                int row,
                int column
        ) {
            checkBox.setSelected(Boolean.TRUE.equals(value));
            panel.setBackground(isSelected
                    ? table.getSelectionBackground()
                    : table.getBackground());
            arrow.setForeground(isSelected
                    ? table.getSelectionForeground()
                    : table.getForeground());
            return panel;
        }

        @Override
        public Object getCellEditorValue() {
            return checkBox.isSelected();
        }
    }

    private static class ComparisonTableModel extends AbstractTableModel {
        private final String[] columns = {"Local files", "Sync", "Remote files"};
        private List<ComparisonRow> rows = List.of();

        void setRows(List<ComparisonRow> rows) {
            this.rows = new ArrayList<>(rows);
            fireTableDataChanged();
        }

        List<String> getSelectedRelativePaths() {
            List<String> selected = new ArrayList<>();
            for (ComparisonRow row : rows) {
                if (Boolean.TRUE.equals(row.selected()) && !row.localPath().isBlank()) {
                    selected.add(row.localPath());
                }
            }
            return selected;
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(int column) {
            return columns[column];
        }

        @Override
        public Class<?> getColumnClass(int columnIndex) {
            return columnIndex == 1 ? Boolean.class : String.class;
        }

        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return columnIndex == 1 && !rows.get(rowIndex).localPath().isBlank();
        }

        @Override
        public void setValueAt(Object value, int rowIndex, int columnIndex) {
            if (columnIndex != 1) {
                return;
            }
            ComparisonRow row = rows.get(rowIndex);
            rows.set(rowIndex, new ComparisonRow(
                    row.localPath(),
                    Boolean.TRUE.equals(value),
                    row.remotePath()));
            fireTableCellUpdated(rowIndex, columnIndex);
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            ComparisonRow row = rows.get(rowIndex);
            if (columnIndex == 0) {
                return row.localPath();
            }
            if (columnIndex == 1) {
                return row.selected();
            }
            return row.remotePath();
        }
    }
}
