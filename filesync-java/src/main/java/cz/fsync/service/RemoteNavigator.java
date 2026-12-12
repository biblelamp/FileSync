package cz.fsync.service;

import net.schmizz.sshj.sftp.RemoteResourceInfo;
import net.schmizz.sshj.sftp.SFTPClient;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public class RemoteNavigator {

    private static final DateTimeFormatter MODIFIED_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final SFTPClient sftpClient;
    private String currentDirectory;

    public RemoteNavigator(SFTPClient sftpClient, String currentDirectory) throws IOException {
        this.sftpClient = sftpClient;
        this.currentDirectory = normalizeDirectory(
                sftpClient.canonicalize(currentDirectory));
    }

    public String getCurrentDirectory() {
        return currentDirectory;
    }

    public void setCurrentDirectory(String directory) {
        currentDirectory = normalizeDirectory(directory);
    }

    public List<FileEntry> listCurrentDirectory() throws IOException {
        List<FileEntry> entries = new ArrayList<>();

        if (!isRoot(currentDirectory)) {
            entries.add(new FileEntry("..", "UP", "", true, false, true));
        }

        for (RemoteResourceInfo resource : sftpClient.ls(currentDirectory)) {
            String name = resource.getName();
            if (".".equals(name) || "..".equals(name)) {
                continue;
            }

            boolean directory = resource.isDirectory();
            long size = resource.getAttributes().getSize();
            long mtime = resource.getAttributes().getMtime();
            String modified = mtime > 0
                    ? MODIFIED_FORMAT.format(
                            Instant.ofEpochSecond(mtime).atZone(ZoneId.systemDefault()))
                    : "";

            entries.add(new FileEntry(
                    name,
                    directory ? "<DIR>" : Long.toString(size),
                    modified,
                    directory,
                    false,
                    false
            ));
        }

        entries.sort(Comparator
                .comparing(FileEntry::parentEntry).reversed()
                .thenComparing(Comparator.comparing(FileEntry::directory).reversed())
                .thenComparing(entry -> entry.name().toLowerCase(Locale.ROOT))
                .thenComparing(FileEntry::name));
        return entries;
    }

    public String resolveEntry(FileEntry entry) {
        if (entry == null) {
            return null;
        }
        if (entry.parentEntry()) {
            return getParent(currentDirectory);
        }
        return normalizeDirectory(
                currentDirectory.equals("/")
                        ? "/" + entry.name()
                        : currentDirectory + "/" + entry.name());
    }

    public String navigateTo(FileEntry entry) throws IOException {
        if (entry == null || !entry.directory()) {
            return null;
        }

        String destination = resolveEntry(entry);
        if (destination == null) {
            return null;
        }

        destination = normalizeDirectory(sftpClient.canonicalize(destination));
        currentDirectory = destination;
        return destination;
    }

    private static boolean isRoot(String directory) {
        return "/".equals(directory);
    }

    private static String getParent(String directory) {
        if (isRoot(directory)) {
            return "/";
        }
        int separator = directory.lastIndexOf('/');
        if (separator <= 0) {
            return "/";
        }
        return directory.substring(0, separator);
    }

    private static String normalizeDirectory(String directory) {
        if (directory == null || directory.isBlank()) {
            return "/";
        }

        List<String> parts = new ArrayList<>();
        for (String part : directory.split("/")) {
            if (part.isEmpty() || ".".equals(part)) {
                continue;
            }
            if ("..".equals(part)) {
                if (!parts.isEmpty()) {
                    parts.remove(parts.size() - 1);
                }
            } else {
                parts.add(part);
            }
        }
        return parts.isEmpty() ? "/" : "/" + String.join("/", parts);
    }
}
