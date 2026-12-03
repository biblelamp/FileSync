package cz.fsync.ui.table;

import cz.fsync.service.FileEntry;

import javax.swing.table.DefaultTableModel;
import java.util.List;

public class FileTableModel extends DefaultTableModel {

    private List<FileEntry> entries = List.of();

    public FileTableModel() {

        super(
                new Object[][] {},
                new String[] {
                        "Name",
                        "Size",
                        "Modified"
                }
        );
    }

    public void setEntries(List<FileEntry> entries) {
        setRowCount(0);
        this.entries = List.copyOf(entries);
        for (FileEntry entry : entries) {
            addRow(new Object[]{entry.name(), entry.size(), entry.modified()});
        }
    }

    public FileEntry getEntryAt(int row) {
        return entries.get(row);
    }

    @Override
    public boolean isCellEditable(int row, int column) {
        return false;
    }
}