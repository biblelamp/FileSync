package cz.fsync.app;

import com.formdev.flatlaf.FlatDarkLaf;
import cz.fsync.ui.MainFrame;

import javax.swing.*;

public class FileSync {

    public static void main(String[] args) {

        SwingUtilities.invokeLater(() -> {

            FlatDarkLaf.setup();

            new MainFrame().setVisible(true);
        });
    }
}