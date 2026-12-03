package cz.fsync.service;

public record FileEntry(
        String name,
        String size,
        String modified,
        boolean directory,
        boolean hidden,
        boolean parentEntry
) {
}
