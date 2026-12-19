package cz.fsync.ui;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.AppenderBase;
import net.schmizz.sshj.SSHClient;
import net.schmizz.sshj.sftp.SFTPClient;
import net.schmizz.sshj.transport.verification.PromiscuousVerifier;
import cz.fsync.service.FileEntry;
import cz.fsync.service.FileTransferService;
import cz.fsync.service.SyncService;
import cz.fsync.settings.AppSettings;
import cz.fsync.ui.panel.LocalPanel;
import cz.fsync.ui.panel.RemotePanel;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutionException;

public class MainFrame extends JFrame {

    private final AppSettings appSettings = new AppSettings();
    private final FileTransferService fileTransferService = new FileTransferService();
    private final SyncService syncService = new SyncService();
    private Rectangle normalBounds;
    private StatusBar statusBar;
    private ToolbarPanel toolbar;
    private LocalPanel localPanel;
    private RemotePanel remotePanel;
    private SSHClient sshClient;
    private SFTPClient sftpClient;
    private SwingWorker<Void, String> connectWorker;
    private ConnectionProgressDialog connectionProgressDialog;
    private ch.qos.logback.classic.Logger connectionLogRoot;
    private Appender<ILoggingEvent> connectionLogAppender;
    private SwingWorker<Void, Void> transferWorker;
    private SwingWorker<Void, Void> syncWorker;

    public MainFrame() {

        setTitle("FileSync");
        ImageIcon imageIcon = new ImageIcon(getClass().getResource("/icons/filesync.png"));
        setIconImage(imageIcon.getImage());
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        restoreWindowState();

        initUi();
    }

    private void restoreWindowState() {
        AppSettings.WindowState windowState = appSettings.loadWindowState();
        if (windowState == null) {
            setSize(1024, 768);
            setLocationRelativeTo(null);
            normalBounds = getBounds();
            return;
        }

        Rectangle bounds = windowState.bounds();
        boolean visibleOnAnyScreen = false;
        for (GraphicsDevice device : GraphicsEnvironment
                .getLocalGraphicsEnvironment().getScreenDevices()) {
            if (device.getDefaultConfiguration().getBounds().intersects(bounds)) {
                visibleOnAnyScreen = true;
                break;
            }
        }

        if (!visibleOnAnyScreen) {
            setSize(1024, 768);
            setLocationRelativeTo(null);
            normalBounds = getBounds();
            return;
        }

        setBounds(bounds);
        normalBounds = new Rectangle(bounds);
        if (windowState.fullscreen()
                || (windowState.extendedState() & MAXIMIZED_BOTH) != 0) {
            setExtendedState(MAXIMIZED_BOTH);
        }
    }

    private void openSettings() {
        SettingsDialog dialog = new SettingsDialog(this, appSettings);
        dialog.setVisible(true);
    }

    private void initUi() {

        setLayout(new BorderLayout());

        toolbar = new ToolbarPanel(
                event -> openSettings(),
                event -> toggleConnection(),
                event -> transferSelected(false),
                event -> transferSelected(true),
                event -> openSyncComparison(),
                event -> deleteSelectedLocalItems());

        localPanel = new LocalPanel();
        remotePanel = new RemotePanel();
        localPanel.setSelectionChangeListener(this::localSelectionChanged);
        remotePanel.setSelectionChangeListener(this::remoteSelectionChanged);
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                if (getExtendedState() == NORMAL) {
                    normalBounds = getBounds();
                }
            }

            @Override
            public void componentMoved(ComponentEvent event) {
                if (getExtendedState() == NORMAL) {
                    normalBounds = getBounds();
                }
            }
        });
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent event) {
                localPanel.requestTableFocus();
            }

            @Override
            public void windowClosing(WindowEvent event) {
                disconnect();
                localPanel.saveSettings();
                boolean fullscreen =
                        (getExtendedState() & MAXIMIZED_BOTH) != 0;
                Rectangle boundsToSave =
                        fullscreen && normalBounds != null ? normalBounds : getBounds();
                appSettings.saveWindowState(
                        boundsToSave,
                        getExtendedState(),
                        fullscreen);
            }
        });

        JSplitPane splitPane = new JSplitPane(
                JSplitPane.HORIZONTAL_SPLIT,
                localPanel,
                remotePanel
        );

        splitPane.setResizeWeight(0.5);

        add(toolbar, BorderLayout.NORTH);
        add(splitPane, BorderLayout.CENTER);
        statusBar = new StatusBar();
        add(statusBar, BorderLayout.SOUTH);
    }

    private void updateDeleteButton() {
        if (toolbar == null || localPanel == null || remotePanel == null) {
            return;
        }
        toolbar.setDeleteSelectionAvailable(
                !localPanel.getSelectedPaths().isEmpty()
                        && remotePanel.getSelectedEntries().isEmpty());
    }

    private void localSelectionChanged() {
        if (localPanel != null && !localPanel.getSelectedPaths().isEmpty()
                && remotePanel != null) {
            remotePanel.clearSelection();
        }
        updateDeleteButton();
    }

    private void remoteSelectionChanged() {
        if (remotePanel != null && !remotePanel.getSelectedEntries().isEmpty()
                && localPanel != null) {
            localPanel.clearSelection();
        }
        updateDeleteButton();
    }

    private void transferSelected(boolean move) {
        if (transferWorker != null && !transferWorker.isDone()) {
            return;
        }

        List<Path> localSources = localPanel.getSelectedPaths();
        List<FileEntry> remoteSources = remotePanel.getSelectedEntries();
        if (!localSources.isEmpty() && !remoteSources.isEmpty()) {
            JOptionPane.showMessageDialog(
                    this,
                    "Select items in only one panel.",
                    "Cannot transfer items",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (localSources.isEmpty() && remoteSources.isEmpty()) {
            JOptionPane.showMessageDialog(
                    this,
                    "Select one or more files or folders to transfer.",
                    "Nothing selected",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        boolean localToRemote = !localSources.isEmpty();
        String remoteDirectory = remotePanel.getCurrentDirectory();
        if (remoteDirectory == null || sftpClient == null) {
            JOptionPane.showMessageDialog(
                    this,
                    "The remote panel is not connected.",
                    "Cannot transfer items",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }

        Path localDirectory = localPanel.getCurrentDirectory();
        toolbar.setTransferInProgress(true);
        localPanel.setTransferBusy(true);
        remotePanel.setTransferBusy(true);
        statusBar.setStatus((move ? "Moving " : "Copying ") + "items...");

        transferWorker = new SwingWorker<>() {
            @Override
            protected Void doInBackground() throws IOException {
                if (localToRemote) {
                    if (move) {
                        fileTransferService.moveLocalToRemote(
                                localSources, remoteDirectory, sftpClient);
                    } else {
                        fileTransferService.copyLocalToRemote(
                                localSources, remoteDirectory, sftpClient);
                    }
                } else if (move) {
                    fileTransferService.moveRemoteToLocal(
                            remoteSources, remoteDirectory, localDirectory, sftpClient);
                } else {
                    fileTransferService.copyRemoteToLocal(
                            remoteSources, remoteDirectory, localDirectory, sftpClient);
                }
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                    statusBar.setStatus((move ? "Moved " : "Copied ")
                            + (localToRemote ? localSources.size() : remoteSources.size())
                            + " item(s)");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    statusBar.setStatus("Transfer interrupted");
                } catch (ExecutionException e) {
                    Throwable cause = e.getCause() == null ? e : e.getCause();
                    String message = cause.getMessage() == null
                            ? cause.getClass().getSimpleName()
                            : cause.getMessage();
                    if (cause.getSuppressed().length > 0) {
                        message += System.lineSeparator()
                                + "Cleanup was incomplete; some partial destination data may remain.";
                    }
                    String statusMessage = cause.getMessage() == null
                            ? cause.getClass().getSimpleName()
                            : cause.getMessage();
                    statusBar.setStatus("Transfer failed: " + statusMessage);
                    JOptionPane.showMessageDialog(
                            MainFrame.this,
                            message,
                            "Transfer failed",
                            JOptionPane.ERROR_MESSAGE);
                } finally {
                    localPanel.refresh();
                    remotePanel.refresh();
                    toolbar.setTransferInProgress(false);
                }
            }
        };
        transferWorker.execute();
    }

    private void openSyncComparison() {
        if (syncWorker != null && !syncWorker.isDone()) {
            return;
        }
        if (sftpClient == null || remotePanel.getCurrentDirectory() == null) {
            JOptionPane.showMessageDialog(
                    this,
                    "The remote panel is not connected.",
                    "Cannot compare folders",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }

        Path localDirectory = localPanel.getSelectedDirectory();
        if (localDirectory == null) {
            JOptionPane.showMessageDialog(
                    this,
                    "Select a folder in the left panel.",
                    "Cannot compare folders",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        String remoteDirectory = remotePanel.getCurrentDirectory();
        String folderName = localDirectory.getFileName().toString();
        SyncComparisonDialog dialog = new SyncComparisonDialog(
                this,
                folderName);
        dialog.setLoading();

        syncWorker = new SwingWorker<>() {
            private SyncService.Comparison comparison;

            @Override
            protected Void doInBackground() throws Exception {
                comparison = syncService.compare(
                        localDirectory,
                        remoteDirectory,
                        folderName,
                        sftpClient);
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                    dialog.setComparison(comparison.files());
                    dialog.setSyncAction(selectedPaths ->
                            syncSelectedFiles(
                                    dialog,
                                    localDirectory,
                                    remoteDirectory,
                                    folderName,
                                    selectedPaths));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    dialog.setError("Reading was interrupted.");
                } catch (ExecutionException e) {
                    Throwable cause = e.getCause() == null ? e : e.getCause();
                    String message = cause.getMessage();
                    dialog.setError(message == null
                            ? cause.getClass().getSimpleName()
                            : message);
                }
            }
        };
        syncWorker.execute();
    }

    private void deleteSelectedLocalItems() {
        List<Path> selectedPaths = localPanel.getSelectedPaths();
        if (selectedPaths.isEmpty()) {
            JOptionPane.showMessageDialog(
                    this,
                    "Select one or more files or folders in the left panel.",
                    "Nothing selected",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        String itemType = selectedPaths.stream()
                .map(path -> java.nio.file.Files.isDirectory(path) ? "folder" : "file")
                .distinct()
                .count() == 1
                ? (java.nio.file.Files.isDirectory(selectedPaths.get(0)) ? "folder" : "file")
                : "items";
        String itemDescription = selectedPaths.size() == 1
                ? "the selected " + itemType
                : selectedPaths.size() + " selected " + itemType;
        Object[] options = {"Yes", "No"};
        int answer = JOptionPane.showOptionDialog(
                this,
                "Do you really want to move " + itemDescription + " to the Recycle Bin?",
                "Confirm deletion",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE,
                null,
                options,
                options[1]);
        if (answer != JOptionPane.YES_OPTION) {
            return;
        }

        if (!java.awt.Desktop.isDesktopSupported()
                || !java.awt.Desktop.getDesktop()
                        .isSupported(java.awt.Desktop.Action.MOVE_TO_TRASH)) {
            JOptionPane.showMessageDialog(
                    this,
                    "Moving items to the Recycle Bin is not supported on this system.",
                    "Cannot delete items",
                    JOptionPane.ERROR_MESSAGE);
            return;
        }

        List<String> failures = new java.util.ArrayList<>();
        int movedCount = 0;
        for (Path path : selectedPaths) {
            try {
                if (java.awt.Desktop.getDesktop().moveToTrash(path.toFile())) {
                    movedCount++;
                } else {
                    failures.add(path + ": could not move to the Recycle Bin.");
                }
            } catch (UnsupportedOperationException e) {
                failures.add(path + ": "
                        + (e.getMessage() == null
                        ? e.getClass().getSimpleName()
                        : e.getMessage()));
            }
        }

        if (movedCount > 0) {
            localPanel.refresh();
            statusBar.setStatus("Moved " + movedCount + " item(s) to the Recycle Bin");
        }
        if (!failures.isEmpty()) {
            JOptionPane.showMessageDialog(
                    this,
                    String.join(System.lineSeparator(), failures),
                    movedCount == 0 ? "Could not delete items" : "Some items could not be deleted",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    private void syncSelectedFiles(
            SyncComparisonDialog dialog,
            Path localDirectory,
            String remoteDirectory,
            String folderName,
            java.util.List<String> relativePaths
    ) {
        if (syncWorker != null && !syncWorker.isDone()) {
            return;
        }
        dialog.setSyncInProgress(true);

        syncWorker = new SwingWorker<>() {
            private SyncService.Comparison comparison;

            @Override
            protected Void doInBackground() throws Exception {
                comparison = syncService.synchronize(
                        localDirectory,
                        remoteDirectory,
                        folderName,
                        relativePaths,
                        sftpClient);
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                    dialog.setComparison(comparison.files());
                    statusBar.setStatus("Synchronized " + relativePaths.size()
                            + " file(s)");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    dialog.setError("Synchronization was interrupted.");
                } catch (Exception e) {
                    Throwable cause = e instanceof ExecutionException
                            ? e.getCause()
                            : e;
                    if (cause == null) {
                        cause = e;
                    }
                    String message = cause.getMessage();
                    dialog.setError(message == null
                            ? cause.getClass().getSimpleName()
                            : message);
                } finally {
                    dialog.setSyncInProgress(false);
                    remotePanel.refresh();
                }
            }
        };
        syncWorker.execute();
    }

    private void toggleConnection() {
        if (sshClient != null && sshClient.isConnected()) {
            disconnect();
            return;
        }
        connect();
    }

    private void connect() {
        AppSettings.SshState state = appSettings.loadSshState();
        if (state.host().isBlank() || state.username().isBlank()) {
            statusBar.setStatus("SSH settings are incomplete");
            openSettings();
            return;
        }

        toolbar.setConnected(false);
        statusBar.setStatus("Connecting...");
        statusBar.setConnectionStatus(false);
        toolbar.setEnabled(false);
        connectionProgressDialog = new ConnectionProgressDialog(
                this,
                event -> cancelConnection());
        SwingUtilities.invokeLater(() -> connectionProgressDialog.setVisible(true));
        attachConnectionLogAppender();

        connectWorker = new SwingWorker<Void, String>() {
            @Override
            protected Void doInBackground() throws Exception {
                SSHClient client = new SSHClient();
                client.addHostKeyVerifier(new PromiscuousVerifier());
                publish("Connecting to " + state.host() + ":" + state.port());
                client.connect(state.host(), state.port());
                publish("Authenticating as " + state.username());
                if (state.privateKeyPath().isBlank()) {
                    client.authPassword(state.username(), state.password());
                } else {
                    client.authPublickey(
                            state.username(),
                            client.loadKeys(state.privateKeyPath()));
                }
                SFTPClient sftp = client.newSFTPClient();
                sshClient = client;
                sftpClient = sftp;
                publish("Opening remote directory " + state.remoteDirectory());
                sftp.ls(state.remoteDirectory());
                return null;
            }

            @Override
            protected void process(java.util.List<String> messages) {
                if (!messages.isEmpty() && connectionProgressDialog != null) {
                    connectionProgressDialog.setMessage(messages.get(messages.size() - 1));
                }
            }

            @Override
            protected void done() {
                toolbar.setEnabled(true);
                try {
                    get();
                    detachConnectionLogAppender();
                    if (connectionProgressDialog != null) {
                        connectionProgressDialog.dispose();
                        connectionProgressDialog = null;
                    }
                    toolbar.setConnected(true);
                    statusBar.setStatus("Connected");
                    statusBar.setConnectionStatus(true);
                    AppSettings.SshState connectedState = appSettings.loadSshState();
                    remotePanel.connect(
                            sftpClient,
                            connectedState.remoteDirectory(),
                            connectedState.host());
                } catch (Exception e) {
                    Throwable cause = e;
                    if (e instanceof ExecutionException && e.getCause() != null) {
                        cause = e.getCause();
                    }
                    disconnect();
                    detachConnectionLogAppender();
                    String message = cause.getMessage();
                    String errorMessage = message == null || message.isBlank()
                            ? cause.getClass().getSimpleName()
                            : message;
                    statusBar.setStatus("Connection failed: " + errorMessage);
                    if (connectionProgressDialog != null) {
                        connectionProgressDialog.setMessage(
                                "Connection failed after the stages above");
                        connectionProgressDialog.setFailure(cause);
                    }
                }
            }
        };
        connectWorker.execute();
    }

    private void attachConnectionLogAppender() {
        LoggerContext loggerContext =
                (LoggerContext) LoggerFactory.getILoggerFactory();
        connectionLogRoot = loggerContext.getLogger(
                org.slf4j.Logger.ROOT_LOGGER_NAME);
        AppenderBase<ILoggingEvent> appender = new AppenderBase<>() {
            @Override
            protected void append(ILoggingEvent event) {
                StringBuilder line = new StringBuilder()
                        .append(event.getLevel())
                        .append(" ")
                        .append(event.getLoggerName())
                        .append(" - ")
                        .append(event.getFormattedMessage());
                if (event.getThrowableProxy() != null) {
                    line.append(System.lineSeparator())
                            .append(ThrowableProxyUtil.asString(event.getThrowableProxy()));
                }

                String message = line.toString();
                SwingUtilities.invokeLater(() -> {
                    if (connectionProgressDialog != null
                            && connectionProgressDialog.isDisplayable()) {
                        connectionProgressDialog.setMessage(message);
                    }
                });
            }
        };
        appender.setContext(loggerContext);
        appender.setName("FileSyncConnectionLog");
        appender.start();
        connectionLogAppender = appender;
        connectionLogRoot.addAppender(appender);
    }

    private void detachConnectionLogAppender() {
        if (connectionLogRoot != null && connectionLogAppender != null) {
            connectionLogRoot.detachAppender(connectionLogAppender);
            connectionLogAppender.stop();
            connectionLogAppender = null;
            connectionLogRoot = null;
        }
    }

    private void cancelConnection() {
        detachConnectionLogAppender();
        if (connectionProgressDialog != null) {
            connectionProgressDialog.dispose();
            connectionProgressDialog = null;
        }
        if (connectWorker != null && !connectWorker.isDone()) {
            connectWorker.cancel(true);
        }
        if (remotePanel != null) {
            remotePanel.clear();
        }
        statusBar.setStatus("Connection cancelled");
        statusBar.setConnectionStatus(false);
        toolbar.setConnected(false);
        toolbar.setEnabled(true);
    }

    private void disconnect() {
        if (connectWorker != null && !connectWorker.isDone()) {
            connectWorker.cancel(true);
        }

        if (sftpClient != null) {
            try {
                sftpClient.close();
            } catch (Exception ignored) {
            }
            sftpClient = null;
        }
        if (remotePanel != null) {
            remotePanel.clear();
        }
        if (localPanel != null) {
            localPanel.restoreLastFocus();
        }
        if (sshClient != null) {
            try {
                sshClient.disconnect();
            } catch (Exception ignored) {
            }
            sshClient = null;
        }

        toolbar.setConnected(false);
        toolbar.setEnabled(true);
        statusBar.setStatus("Disconnected");
        statusBar.setConnectionStatus(false);
    }
}