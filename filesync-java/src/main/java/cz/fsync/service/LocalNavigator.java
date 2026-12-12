package cz.fsync.service;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

public class LocalNavigator {

    private final FileService fileService;
    private Path currentDirectory;
    private Path selectedEntry;

    public LocalNavigator(Path currentDirectory, Path selectedEntry) {
        this(new FileService(), currentDirectory, selectedEntry);
    }

    LocalNavigator(FileService fileService, Path currentDirectory, Path selectedEntry) {
        this.fileService = fileService;
        this.currentDirectory = normalize(currentDirectory);
        this.selectedEntry = normalizeSelectedEntry(selectedEntry);
    }

    public Path getCurrentDirectory() {
        return currentDirectory;
    }

    public Path getSelectedEntry() {
        return selectedEntry;
    }

    public List<FileEntry> listCurrentDirectory() throws IOException {
        return fileService.listDirectory(currentDirectory);
    }

    public List<FileEntry> listDirectory(Path directory) throws IOException {
        return fileService.listDirectory(normalize(directory));
    }

    public void selectEntry(FileEntry entry) {
        selectedEntry = entry == null
                ? null
                : normalize(resolveEntry(entry));
    }

    public void clearSelectedEntry() {
        selectedEntry = null;
    }

    public Path resolveEntry(FileEntry entry) {
        if (entry == null) {
            return null;
        }
        return fileService.resolveDirectoryEntry(currentDirectory, entry);
    }

    public Path navigateTo(FileEntry entry) {
        if (entry == null || !entry.directory()) {
            return null;
        }

        Path destination = resolveEntry(entry);
        if (destination == null) {
            return null;
        }
        selectedEntry = currentDirectory;
        setCurrentDirectory(destination);
        return destination;
    }

    public void setCurrentDirectory(Path directory) {
        currentDirectory = normalize(directory);
    }

    private static Path normalize(Path path) {
        return path == null ? null : path.toAbsolutePath().normalize();
    }

    private static Path normalizeSelectedEntry(Path path) {
        return normalize(path);
    }
}
