package cz.fsync.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.DosFileAttributes;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public class FileService {

    private static final DateTimeFormatter MODIFIED_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    public List<FileEntry> listDirectory(Path directory) throws IOException {
        List<FileEntry> entries = new ArrayList<>();

        if (directory.getParent() != null) {
            entries.add(new FileEntry("..", "UP", "", true, false, true));
        }

        try (var paths = Files.list(directory)) {
            for (Path path : paths.toList()) {
                BasicFileAttributes attributes =
                        Files.readAttributes(path, BasicFileAttributes.class);
                String size = attributes.isDirectory()
                        ? "<DIR>"
                        : Long.toString(attributes.size());
                String modified = MODIFIED_FORMAT.format(
                        attributes.lastModifiedTime().toInstant()
                                .atZone(ZoneId.systemDefault()));

                entries.add(new FileEntry(
                        path.getFileName().toString(),
                        size,
                        modified,
                        attributes.isDirectory(),
                        isHidden(path),
                        false
                ));
            }
        }

        entries.sort(Comparator
                .comparing(FileEntry::parentEntry).reversed()
                .thenComparing(Comparator.comparing(FileEntry::directory).reversed())
                .thenComparing(entry -> entry.name().toLowerCase(Locale.ROOT))
                .thenComparing(FileEntry::name));
        return entries;
    }

    private boolean isHidden(Path path) throws IOException {
        if (path.getFileSystem().supportedFileAttributeViews().contains("dos")) {
            DosFileAttributes attributes = Files.readAttributes(
                    path, DosFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return attributes.isHidden() || attributes.isSystem();
        }
        return Files.isHidden(path);
    }

    public Path resolveDirectoryEntry(Path currentDirectory, FileEntry entry) {
        return entry.parentEntry()
                ? currentDirectory.getParent()
                : currentDirectory.resolve(entry.name());
    }
}
