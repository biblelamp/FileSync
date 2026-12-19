package cz.fsync.ui;

import cz.fsync.settings.AppSettings;

import javax.swing.*;
import java.awt.*;
import java.io.File;

public class SettingsDialog extends JDialog {

    private final AppSettings appSettings;
    private final JTextField hostField = new JTextField();
    private final JSpinner portField = new JSpinner(
            new SpinnerNumberModel(22, 1, 65535, 1));
    private final JTextField usernameField = new JTextField();
    private final JPasswordField passwordField = new JPasswordField();
    private final JTextField privateKeyField = new JTextField();
    private final JTextField remoteDirectoryField = new JTextField("/");

    public SettingsDialog(Frame owner, AppSettings appSettings) {
        super(owner, "Server Settings", true);
        this.appSettings = appSettings;

        setIconImage(loadApplicationIcon());
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setResizable(false);
        setSize(520, 310);
        setLocationRelativeTo(owner);

        initUi();
        loadSettings();
    }

    private Image loadApplicationIcon() {
        java.net.URL iconUrl = getClass().getResource("/icons/filesync.png");
        return iconUrl == null ? null : new ImageIcon(iconUrl).getImage();
    }

    private void initUi() {
        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        GridBagConstraints labelConstraints = new GridBagConstraints();
        labelConstraints.gridx = 0;
        labelConstraints.anchor = GridBagConstraints.WEST;
        labelConstraints.insets = new Insets(4, 4, 4, 8);

        GridBagConstraints fieldConstraints = new GridBagConstraints();
        fieldConstraints.gridx = 1;
        fieldConstraints.weightx = 1;
        fieldConstraints.fill = GridBagConstraints.HORIZONTAL;
        fieldConstraints.insets = new Insets(4, 0, 4, 4);

        addField(form, labelConstraints, fieldConstraints, "Host:", hostField, 0);
        addField(form, labelConstraints, fieldConstraints, "Port:", portField, 1);
        addField(form, labelConstraints, fieldConstraints, "Username:", usernameField, 2);
        addPasswordField(form, labelConstraints, fieldConstraints, 3);
        addPrivateKeyField(form, labelConstraints, fieldConstraints, 4);
        addField(
                form,
                labelConstraints,
                fieldConstraints,
                "Remote directory:",
                remoteDirectoryField,
                5);

        JButton cancelButton = new JButton("Cancel");
        cancelButton.addActionListener(event -> dispose());

        JButton saveButton = new JButton("Save");
        saveButton.addActionListener(event -> saveSettings());

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.setBorder(BorderFactory.createEmptyBorder(0, 12, 12, 12));
        buttons.add(cancelButton);
        buttons.add(saveButton);

        JPanel footer = new JPanel(new BorderLayout());
        //footer.add(new JSeparator(SwingConstants.HORIZONTAL), BorderLayout.NORTH);
        footer.add(buttons, BorderLayout.SOUTH);

        getContentPane().setLayout(new BorderLayout());
        getContentPane().add(form, BorderLayout.CENTER);
        getContentPane().add(footer, BorderLayout.SOUTH);
        getRootPane().setDefaultButton(saveButton);
    }

    private void addField(
            JPanel form,
            GridBagConstraints labelConstraints,
            GridBagConstraints fieldConstraints,
            String label,
            JComponent field,
            int row) {
        labelConstraints.gridy = row;
        fieldConstraints.gridy = row;
        form.add(new JLabel(label), labelConstraints);
        form.add(field, fieldConstraints);
    }

    private void addPasswordField(
            JPanel form,
            GridBagConstraints labelConstraints,
            GridBagConstraints fieldConstraints,
            int row) {
        labelConstraints.gridy = row;
        fieldConstraints.gridy = row;
        form.add(new JLabel("Password:"), labelConstraints);
        form.add(passwordField, fieldConstraints);
    }

    private void addPrivateKeyField(
            JPanel form,
            GridBagConstraints labelConstraints,
            GridBagConstraints fieldConstraints,
            int row) {
        JButton browseButton = new JButton("Browse...");
        browseButton.addActionListener(event -> choosePrivateKey());

        JPanel privateKeyPanel = new JPanel(new BorderLayout(4, 0));
        privateKeyPanel.add(privateKeyField, BorderLayout.CENTER);
        privateKeyPanel.add(browseButton, BorderLayout.EAST);

        labelConstraints.gridy = row;
        fieldConstraints.gridy = row;
        form.add(new JLabel("Private key:"), labelConstraints);
        form.add(privateKeyPanel, fieldConstraints);
    }

    private void choosePrivateKey() {
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setDialogTitle("Select private key");
        fileChooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
        String currentPath = privateKeyField.getText().trim();
        if (!currentPath.isEmpty()) {
            fileChooser.setSelectedFile(new File(currentPath));
        }
        if (fileChooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            privateKeyField.setText(fileChooser.getSelectedFile().getAbsolutePath());
        }
    }

    private void loadSettings() {
        AppSettings.SshState state = appSettings.loadSshState();
        hostField.setText(state.host());
        portField.setValue(state.port());
        usernameField.setText(state.username());
        passwordField.setText(state.password());
        privateKeyField.setText(state.privateKeyPath());
        remoteDirectoryField.setText(state.remoteDirectory());
    }

    private void saveSettings() {
        String host = hostField.getText().trim();
        String username = usernameField.getText().trim();
        String privateKeyPath = privateKeyField.getText().trim();
        String remoteDirectory = remoteDirectoryField.getText().trim();

        if (host.isEmpty()) {
            JOptionPane.showMessageDialog(
                    this,
                    "Enter the SSH server host.",
                    "Invalid settings",
                    JOptionPane.WARNING_MESSAGE);
            hostField.requestFocusInWindow();
            return;
        }
        if (username.isEmpty()) {
            JOptionPane.showMessageDialog(
                    this,
                    "Enter the SSH username.",
                    "Invalid settings",
                    JOptionPane.WARNING_MESSAGE);
            usernameField.requestFocusInWindow();
            return;
        }

        int port = ((Number) portField.getValue()).intValue();
        if (remoteDirectory.isEmpty()) {
            remoteDirectory = "/";
        }

        appSettings.saveSshState(new AppSettings.SshState(
                host,
                port,
                username,
                new String(passwordField.getPassword()),
                privateKeyPath,
                remoteDirectory));
        dispose();
    }
}
