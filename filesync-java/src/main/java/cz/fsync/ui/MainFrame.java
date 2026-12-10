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
                event -> transferSelected(true));

        localPanel = new LocalPanel();
        remotePanel = new RemotePanel();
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
                client.authPassword(state.username(), state.password());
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