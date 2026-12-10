package cz.fsync.service;

import net.schmizz.sshj.sftp.FileMode;
import net.schmizz.sshj.sftp.RemoteResourceInfo;
import net.schmizz.sshj.sftp.RenameFlags;
import net.schmizz.sshj.sftp.SFTPClient;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

public class SyncService {

    public Comparison compare(
            Path localRoot,
            String remoteParent,
            String folderName,
            SFTPClient sftpClient
    ) throws IOException {
        List<LocalFile> localFiles = readLocalFiles(localRoot);
        String remoteRoot = findRemoteFolder(sftpClient, remoteParent, folderName);
        List<RemoteFile> remoteFiles = readRemoteFiles(sftpClient, remoteRoot);
        return new Comparison(compareFiles(localFiles, remoteFiles));
    }

    public Comparison synchronize(
            Path localRoot,
            String remoteParent,
            String folderName,
            List<String> relativePaths,
            SFTPClient sftpClient
    ) throws IOException {
        String remoteRoot = findRemoteFolder(sftpClient, remoteParent, folderName);
        if (remoteRoot == null) {
            remoteRoot = joinRemote(remoteParent, folderName);
            ensureRemoteDirectory(sftpClient, remoteRoot);
        }

        Path normalizedLocalRoot = localRoot.toAbsolutePath().normalize();
        for (String relativePath : relativePaths) {
            Path source = resolveLocalFile(normalizedLocalRoot, relativePath);
            String remotePath = resolveRemoteFile(remoteRoot, relativePath);
            String remoteDirectory = remotePath.substring(0, remotePath.lastIndexOf('/'));
            ensureRemoteDirectory(sftpClient, remoteDirectory);
            replaceRemoteFile(sftpClient, source, remotePath);
        }
        return compare(localRoot, remoteParent, folderName, sftpClient);
    }

    private static Path resolveLocalFile(Path root, String relativePath) throws IOException {
        if (relativePath == null || relativePath.isBlank()
                || relativePath.startsWith("/")
                || relativePath.contains("\\")) {
            throw new IOException("Invalid local relative path: " + relativePath);
        }
        Path source = root.resolve(relativePath).normalize();
        if (!source.startsWith(root) || !Files.isRegularFile(source)) {
            throw new IOException("Invalid local file: " + relativePath);
        }
        return source;
    }

    private static String resolveRemoteFile(String root, String relativePath)
            throws IOException {
        if (relativePath == null || relativePath.isBlank()
                || relativePath.startsWith("/")
                || relativePath.contains("\\")) {
            throw new IOException("Invalid remote relative path: " + relativePath);
        }
        String[] parts = relativePath.split("/");
        for (String part : parts) {
            if (part.isBlank() || ".".equals(part) || "..".equals(part)) {
                throw new IOException("Invalid remote relative path: " + relativePath);
            }
        }
        return joinRemote(root, relativePath);
    }

    private static void replaceRemoteFile(
            SFTPClient sftpClient,
            Path source,
            String remotePath
    ) throws IOException {
        String remoteParent = remotePath.substring(0, remotePath.lastIndexOf('/'));
        String temporaryPath = joinRemote(
                remoteParent,
                ".filesync-upload-" + UUID.randomUUID());
        try {
            sftpClient.put(source.toString(), temporaryPath);
            var existing = sftpClient.statExistence(remotePath);
            if (existing != null && existing.getType() == FileMode.Type.DIRECTORY) {
                throw new IOException("Remote destination is a directory: " + remotePath);
            }
            if (existing == null) {
                sftpClient.rename(temporaryPath, remotePath);
            } else {
                sftpClient.rename(
                        temporaryPath,
                        remotePath,
                        EnumSet.of(RenameFlags.OVERWRITE));
            }
        } catch (IOException e) {
            try {
                if (sftpClient.statExistence(temporaryPath) != null) {
                    sftpClient.rm(temporaryPath);
                }
            } catch (IOException cleanupError) {
                e.addSuppressed(cleanupError);
            }
            throw e;
        }
    }

    private static List<LocalFile> readLocalFiles(Path root) throws IOException {
        List<LocalFile> files = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : paths.filter(Files::isRegularFile).toList()) {
                String relativePath = root.relativize(path).toString().replace('\\', '/');
                files.add(new LocalFile(relativePath, Files.size(path)));
            }
        }
        files.sort(Comparator.comparing(LocalFile::relativePath,
                String.CASE_INSENSITIVE_ORDER).thenComparing(LocalFile::relativePath));
        return files;
    }

    private static String findRemoteFolder(
            SFTPClient sftpClient,
            String remoteParent,
            String folderName
    ) throws IOException {
        for (RemoteResourceInfo resource : sftpClient.ls(remoteParent)) {
            if (resource.isDirectory() && folderName.equals(resource.getName())) {
                return joinRemote(remoteParent, resource.getName());
            }
        }
        return null;
    }

    private static List<RemoteFile> readRemoteFiles(
            SFTPClient sftpClient,
            String root
    ) throws IOException {
        if (root == null) {
            return List.of();
        }
        List<RemoteFile> files = new ArrayList<>();
        readRemoteFilesRecursive(sftpClient, root, root, files);
        files.sort(Comparator.comparing(RemoteFile::relativePath,
                String.CASE_INSENSITIVE_ORDER).thenComparing(RemoteFile::relativePath));
        return files;
    }

    private static void readRemoteFilesRecursive(
            SFTPClient sftpClient,
            String root,
            String directory,
            List<RemoteFile> files
    ) throws IOException {
        for (RemoteResourceInfo resource : sftpClient.ls(directory)) {
            String name = resource.getName();
            if (".".equals(name) || "..".equals(name)) {
                continue;
            }
            String path = joinRemote(directory, name);
            if (resource.isDirectory()) {
                readRemoteFilesRecursive(sftpClient, root, path, files);
            } else {
                files.add(new RemoteFile(
                        relativeRemotePath(root, path),
                        resource.getAttributes().getSize()));
            }
        }
    }

    private static List<FileComparison> compareFiles(
            List<LocalFile> localFiles,
            List<RemoteFile> remoteFiles
    ) {
        Map<String, RemoteFile> remoteByRelativePath = new LinkedHashMap<>();
        Map<String, RemoteFile> remoteByName = new LinkedHashMap<>();
        for (RemoteFile remote : remoteFiles) {
            remoteByRelativePath.putIfAbsent(remote.relativePath(), remote);
            remoteByName.putIfAbsent(remote.name(), remote);
        }

        List<FileComparison> result = new ArrayList<>();
        for (LocalFile local : localFiles) {
            RemoteFile remote = remoteByRelativePath.get(local.relativePath());
            if (remote == null) {
                remote = remoteByName.get(local.name());
            }
            result.add(new FileComparison(
                    local.relativePath(),
                    local.size(),
                    remote == null ? "" : remote.relativePath(),
                    remote == null ? -1 : remote.size(),
                    remote == null
                            || !local.relativePath().equals(remote.relativePath())
                            || local.size() != remote.size()));
        }
        return List.copyOf(result);
    }

    private static String relativeRemotePath(String root, String path) {
        String normalizedRoot = normalizeRemote(root);
        String normalizedPath = normalizeRemote(path);
        if ("/".equals(normalizedRoot)) {
            return normalizedPath.substring(1);
        }
        return normalizedPath.substring(normalizedRoot.length() + 1);
    }

    private static void ensureRemoteDirectory(SFTPClient sftpClient, String directory)
            throws IOException {
        String normalized = normalizeRemote(directory);
        String current = "";
        for (String part : normalized.substring(1).split("/")) {
            if (part.isEmpty()) {
                continue;
            }
            current += "/" + part;
            var attributes = sftpClient.statExistence(current);
            if (attributes == null) {
                sftpClient.mkdir(current);
            } else if (attributes.getType() != FileMode.Type.DIRECTORY) {
                throw new IOException("Remote path is not a directory: " + current);
            }
        }
    }

    private static String joinRemote(String parent, String child) {
        String normalizedParent = normalizeRemote(parent);
        return normalizeRemote("/".equals(normalizedParent)
                ? "/" + child
                : normalizedParent + "/" + child);
    }

    private static String normalizeRemote(String path) {
        List<String> parts = new ArrayList<>();
        for (String part : path.split("/")) {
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

    private record LocalFile(String relativePath, long size) {
        String name() {
            return fileName(relativePath);
        }
    }

    private record RemoteFile(String relativePath, long size) {
        String name() {
            return fileName(relativePath);
        }
    }

    public record FileComparison(
            String localPath,
            long localSize,
            String remotePath,
            long remoteSize,
            boolean needsSync
    ) {
    }

    public record Comparison(List<FileComparison> files) {
        public Comparison {
            files = List.copyOf(files);
        }
    }

    private static String fileName(String relativePath) {
        int separator = relativePath.lastIndexOf('/');
        return separator >= 0
                ? relativePath.substring(separator + 1)
                : relativePath;
    }
}
