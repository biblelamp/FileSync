package cz.fsync.ui.table;

import javax.swing.table.DefaultTableModel;

public class FileTableModel extends DefaultTableModel {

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

    @Override
    public boolean isCellEditable(int row, int column) {
        return false;
    }
}