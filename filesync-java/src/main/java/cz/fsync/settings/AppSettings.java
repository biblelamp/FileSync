package cz.fsync.settings;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import java.awt.Rectangle;

public class AppSettings {

    private static final Logger LOGGER = LoggerFactory.getLogger(AppSettings.class);

    private final WindowsCredentialManager credentialManager = new WindowsCredentialManager();
    private static final String LOCAL_DIRECTORY_KEY = "local.directory";
    private static final String LOCAL_SELECTED_ENTRY_KEY = "local.selectedEntry";
    private static final String WINDOW_X_KEY = "window.x";
    private static final String WINDOW_Y_KEY = "window.y";
    private static final String WINDOW_WIDTH_KEY = "window.width";
    private static final String WINDOW_HEIGHT_KEY = "window.height";
    private static final String WINDOW_EXTENDED_STATE_KEY = "window.extendedState";
    private static final String WINDOW_FULLSCREEN_KEY = "window.fullscreen";
    private static final String SSH_HOST_KEY = "ssh.host";
    private static final String SSH_PORT_KEY = "ssh.port";
    private static final String SSH_USERNAME_KEY = "ssh.username";
    private static final String SSH_PASSWORD_KEY = "ssh.password";
    private static final String SSH_PRIVATE_KEY_PATH_KEY = "ssh.privateKeyPath";
    private static final String SSH_REMOTE_DIRECTORY_KEY = "ssh.remoteDirectory";
    private static final String SETTINGS_DIRECTORY_NAME = ".filesync";
    private static final String SETTINGS_FILE_NAME = "settings.properties";

    public LocalState loadLocalState() {
        Path defaultDirectory = Path.of(System.getProperty("user.home"));
        Properties properties = loadProperties();
        Path directory = readPath(properties, LOCAL_DIRECTORY_KEY, defaultDirectory);
        if (!Files.isDirectory(directory)) {
            LOGGER.warn("Saved local directory does not exist: {}", directory);
            directory = defaultDirectory;
        }

        return new LocalState(directory, readPath(properties, LOCAL_SELECTED_ENTRY_KEY, null));
    }

    public void saveLocalState(Path directory, Path selectedEntry) {
        Properties properties = loadProperties();
        properties.setProperty(
                LOCAL_DIRECTORY_KEY,
                directory.toAbsolutePath().normalize().toString());
        if (selectedEntry == null) {
            properties.remove(LOCAL_SELECTED_ENTRY_KEY);
        } else {
            properties.setProperty(
                    LOCAL_SELECTED_ENTRY_KEY,
                    selectedEntry.toAbsolutePath().normalize().toString());
        }

        saveProperties(properties);
    }

    public WindowState loadWindowState() {
        Properties properties = loadProperties();
        Integer x = readInteger(properties, WINDOW_X_KEY);
        Integer y = readInteger(properties, WINDOW_Y_KEY);
        Integer width = readInteger(properties, WINDOW_WIDTH_KEY);
        Integer height = readInteger(properties, WINDOW_HEIGHT_KEY);
        Integer extendedState = readInteger(properties, WINDOW_EXTENDED_STATE_KEY);
        Boolean fullscreen = readBoolean(properties, WINDOW_FULLSCREEN_KEY);

        if (x == null || y == null || width == null || height == null
                || width <= 0 || height <= 0) {
            return null;
        }

        int resolvedExtendedState = extendedState == null ? 0 : extendedState;
        boolean resolvedFullscreen = fullscreen != null
                ? fullscreen
                : (resolvedExtendedState & java.awt.Frame.MAXIMIZED_BOTH) != 0;

        return new WindowState(
                new Rectangle(x, y, width, height),
                resolvedExtendedState,
                resolvedFullscreen);
    }

    public void saveWindowState(Rectangle bounds, int extendedState) {
        saveWindowState(bounds, extendedState,
                (extendedState & java.awt.Frame.MAXIMIZED_BOTH) != 0);
    }

    public void saveWindowState(Rectangle bounds, int extendedState, boolean fullscreen) {
        Properties properties = loadProperties();
        properties.setProperty(WINDOW_X_KEY, Integer.toString(bounds.x));
        properties.setProperty(WINDOW_Y_KEY, Integer.toString(bounds.y));
        properties.setProperty(WINDOW_WIDTH_KEY, Integer.toString(bounds.width));
        properties.setProperty(WINDOW_HEIGHT_KEY, Integer.toString(bounds.height));
        properties.setProperty(WINDOW_EXTENDED_STATE_KEY, Integer.toString(extendedState));
        properties.setProperty(WINDOW_FULLSCREEN_KEY, Boolean.toString(fullscreen));
        saveProperties(properties);
    }

    public SshState loadSshState() {
        Properties properties = loadProperties();
        Integer port = readInteger(properties, SSH_PORT_KEY);
        String host = properties.getProperty(SSH_HOST_KEY, "");
        int resolvedPort = port == null || port <= 0 ? 22 : port;
        String username = properties.getProperty(SSH_USERNAME_KEY, "");

        String password = "";
        String legacyPassword = properties.getProperty(SSH_PASSWORD_KEY);
        if (credentialManager.isSupported()) {
            if (legacyPassword != null) {
                if (!legacyPassword.isBlank()) {
                    try {
                        credentialManager.save(
                                credentialTarget(host, resolvedPort, username),
                                legacyPassword);
                        password = legacyPassword;
                        properties.remove(SSH_PASSWORD_KEY);
                        saveProperties(properties);
                        LOGGER.info("Migrated the SSH password to Windows Credential Manager");
                    } catch (RuntimeException e) {
                        LOGGER.error("Could not migrate the SSH password", e);
                    }
                } else {
                    properties.remove(SSH_PASSWORD_KEY);
                    saveProperties(properties);
                }
            } else if (!host.isBlank() && !username.isBlank()) {
                try {
                    String storedPassword = credentialManager.load(
                            credentialTarget(host, resolvedPort, username));
                    password = storedPassword == null ? "" : storedPassword;
                } catch (RuntimeException e) {
                    LOGGER.error("Could not read the SSH password from Windows Credential Manager", e);
                }
            }
        } else if (legacyPassword != null) {
            properties.remove(SSH_PASSWORD_KEY);
            saveProperties(properties);
            LOGGER.warn("SSH passwords are not stored on unsupported platforms");
        }

        return new SshState(
                host,
                resolvedPort,
                username,
                password,
                properties.getProperty(SSH_PRIVATE_KEY_PATH_KEY, ""),
                properties.getProperty(SSH_REMOTE_DIRECTORY_KEY, "/"));
    }

    public void saveSshState(SshState state) {
        Properties properties = loadProperties();
        setOptionalProperty(properties, SSH_HOST_KEY, state.host());
        properties.setProperty(SSH_PORT_KEY, Integer.toString(state.port()));
        setOptionalProperty(properties, SSH_USERNAME_KEY, state.username());
        setOptionalProperty(properties, SSH_PRIVATE_KEY_PATH_KEY, state.privateKeyPath());
        setOptionalProperty(properties, SSH_REMOTE_DIRECTORY_KEY, state.remoteDirectory());
        properties.remove(SSH_PASSWORD_KEY);

        if (credentialManager.isSupported()) {
            try {
                credentialManager.save(
                        credentialTarget(state.host(), state.port(), state.username()),
                        state.password());
            } catch (RuntimeException e) {
                LOGGER.error("Could not save the SSH password in Windows Credential Manager", e);
            }
        } else if (state.password() != null && !state.password().isBlank()) {
            LOGGER.warn("SSH passwords are not stored on unsupported platforms");
        }
        saveProperties(properties);
    }

    private String credentialTarget(String host, int port, String username) {
        return "FileSync:SSH:"
                + host + ":" + port + ":"
                + username;
    }

    private void setOptionalProperty(Properties properties, String key, String value) {
        if (value == null || value.isBlank()) {
            properties.remove(key);
        } else {
            properties.setProperty(key, value);
        }
    }

    private Boolean readBoolean(Properties properties, String key) {
        String value = properties.getProperty(key);
        if (value == null) {
            return null;
        }
        if ("true".equalsIgnoreCase(value)) {
            return true;
        }
        if ("false".equalsIgnoreCase(value)) {
            return false;
        }
        LOGGER.warn("Ignoring invalid boolean in application setting '{}': {}", key, value);
        return null;
    }

    private Integer readInteger(Properties properties, String key) {
        String value = properties.getProperty(key);
        if (value == null) {
            return null;
        }
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException e) {
            LOGGER.warn("Ignoring invalid integer in application setting '{}': {}", key, value);
            return null;
        }
    }

    private Path readPath(Properties properties, String key, Path defaultValue) {
        String value = properties.getProperty(key);
        if (value == null) {
            return defaultValue;
        }
        try {
            return Path.of(value).toAbsolutePath().normalize();
        } catch (RuntimeException e) {
            LOGGER.warn("Ignoring invalid path in application setting '{}': {}", key, value, e);
            return defaultValue;
        }
    }

    private Properties loadProperties() {
        Properties properties = new Properties();
        Path settingsFile = getSettingsFile();
        if (!Files.isRegularFile(settingsFile)) {
            return properties;
        }

        try (Reader reader = Files.newBufferedReader(settingsFile, StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException e) {
            LOGGER.error("Could not load application settings from {}", settingsFile, e);
        }
        return properties;
    }

    private void saveProperties(Properties properties) {
        Path settingsFile = getSettingsFile();
        Path settingsDirectory = settingsFile.getParent();
        Path temporaryFile = null;

        try {
            Files.createDirectories(settingsDirectory);
            temporaryFile = Files.createTempFile(settingsDirectory, "settings-", ".tmp");
            try (Writer writer = Files.newBufferedWriter(
                    temporaryFile, StandardCharsets.UTF_8)) {
                properties.store(writer, "FileSync settings");
            }

            try {
                Files.move(
                        temporaryFile,
                        settingsFile,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException atomicMoveError) {
                Files.move(
                        temporaryFile,
                        settingsFile,
                        StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            LOGGER.error("Could not save application settings to {}", settingsFile, e);
        } finally {
            if (temporaryFile != null) {
                try {
                    Files.deleteIfExists(temporaryFile);
                } catch (IOException e) {
                    LOGGER.warn("Could not delete temporary settings file {}", temporaryFile, e);
                }
            }
        }
    }

    private Path getSettingsFile() {
        return Path.of(System.getProperty("user.home"))
                .resolve(SETTINGS_DIRECTORY_NAME)
                .resolve(SETTINGS_FILE_NAME);
    }

    public record LocalState(Path directory, Path selectedEntry) {
    }

    public record WindowState(Rectangle bounds, int extendedState, boolean fullscreen) {
    }

    public record SshState(
            String host,
            int port,
            String username,
            String password,
            String privateKeyPath,
            String remoteDirectory) {
    }
}
