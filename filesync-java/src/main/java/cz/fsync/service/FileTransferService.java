package cz.fsync.service;

import net.schmizz.sshj.sftp.FileAttributes;
import net.schmizz.sshj.sftp.FileMode;
import net.schmizz.sshj.sftp.RemoteResourceInfo;
import net.schmizz.sshj.sftp.SFTPClient;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class FileTransferService {

    public void copyLocalToRemote(
            List<Path> sources,
            String remoteDirectory,
            SFTPClient sftpClient
    ) throws IOException {
        transferLocalToRemote(sources, remoteDirectory, sftpClient, false);
    }

    private static IOException transferFailure(String message, IOException cause) {
        IOException failure = new IOException(message + ": " + message(cause), cause);
        for (Throwable suppressed : cause.getSuppressed()) {
            failure.addSuppressed(suppressed);
        }
        return failure;
    }

    public void moveLocalToRemote(
            List<Path> sources,
            String remoteDirectory,
            SFTPClient sftpClient
    ) throws IOException {
        transferLocalToRemote(sources, remoteDirectory, sftpClient, true);
    }

    public void copyRemoteToLocal(
            List<FileEntry> sources,
            String remoteDirectory,
            Path localDirectory,
            SFTPClient sftpClient
    ) throws IOException {
        transferRemoteToLocal(sources, remoteDirectory, localDirectory, sftpClient, false);
    }

    public void moveRemoteToLocal(
            List<FileEntry> sources,
            String remoteDirectory,
            Path localDirectory,
            SFTPClient sftpClient
    ) throws IOException {
        transferRemoteToLocal(sources, remoteDirectory, localDirectory, sftpClient, true);
    }

    private void transferLocalToRemote(
            List<Path> sources,
            String remoteDirectory,
            SFTPClient sftpClient,
            boolean move
    ) throws IOException {
        List<Path> normalizedSources = sources.stream()
                .map(path -> path.toAbsolutePath().normalize())
                .toList();
        ensureDistinctNames(normalizedSources.stream()
                .map(path -> path.getFileName().toString()).toList());
        List<String> targets = new ArrayList<>(normalizedSources.size());
        for (Path source : normalizedSources) {
            validateLocalTree(source);
            String target = remoteChild(remoteDirectory, source.getFileName().toString());
            if (sftpClient.statExistence(target) != null) {
                throw new IOException("Destination already exists: " + target);
            }
            targets.add(target);
        }

        List<String> createdTargets = new ArrayList<>();
        for (int i = 0; i < normalizedSources.size(); i++) {
            Path source = normalizedSources.get(i);
            String target = targets.get(i);
            try {
                copyLocalEntry(source, target, sftpClient);
            } catch (IOException e) {
                cleanupRemoteTargets(targets.subList(0, createdTargets.size() + 1), sftpClient, e);
                throw transferFailure("Could not copy " + source.getFileName(), e);
            }
            createdTargets.add(target);
        }

        if (move) {
            for (Path source : normalizedSources) {
                try {
                    deleteLocalEntry(source);
                } catch (IOException e) {
                    throw transferFailure(
                            "Move incomplete after copying; could not remove local source "
                                    + source,
                            e);
                }
            }
        }
    }

    private void transferRemoteToLocal(
            List<FileEntry> sources,
            String remoteDirectory,
            Path localDirectory,
            SFTPClient sftpClient,
            boolean move
    ) throws IOException {
        Path normalizedDirectory = localDirectory.toAbsolutePath().normalize();
        if (!Files.isDirectory(normalizedDirectory)) {
            throw new IOException("Local destination is not a directory: " + normalizedDirectory);
        }
        List<String> sourcePaths = new ArrayList<>(sources.size());
        ensureDistinctNames(sources.stream().map(FileEntry::name).toList());
        Set<Path> localTargets = new HashSet<>();
        for (FileEntry source : sources) {
            validateLocalName(source.name());
            String sourcePath = remoteChild(remoteDirectory, source.name());
            validateRemoteTree(sourcePath, sftpClient);
            Path target = normalizedDirectory.resolve(source.name());
            if (!localTargets.add(target)) {
                throw new IOException("Selected items resolve to the same local destination: " + target);
            }
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Destination already exists: " + target);
            }
            sourcePaths.add(sourcePath);
        }

        List<Path> createdTargets = new ArrayList<>();
        for (int i = 0; i < sources.size(); i++) {
            FileEntry source = sources.get(i);
            String sourcePath = sourcePaths.get(i);
            Path target = normalizedDirectory.resolve(source.name());
            try {
                copyRemoteEntry(sourcePath, target, sftpClient);
            } catch (IOException e) {
                cleanupLocalTargets(
                        sources.subList(0, createdTargets.size() + 1),
                        normalizedDirectory,
                        e);
                throw transferFailure("Could not copy " + source.name(), e);
            }
            createdTargets.add(target);
        }

        if (move) {
            for (String sourcePath : sourcePaths) {
                try {
                    deleteRemoteEntry(sourcePath, sftpClient);
                } catch (IOException e) {
                    throw transferFailure(
                            "Move incomplete after copying; could not remove remote source "
                                    + sourcePath,
                            e);
                }
            }
        }
    }

    private void copyLocalEntry(Path source, String target, SFTPClient sftpClient)
            throws IOException {
        BasicFileAttributes attributes = Files.readAttributes(
                source, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (attributes.isDirectory()) {
            sftpClient.mkdir(target);
            try (var children = Files.list(source)) {
                for (Path child : children.toList()) {
                    copyLocalEntry(
                            child,
                            remoteChild(target, child.getFileName().toString()),
                            sftpClient);
                }
            }
            return;
        }
        if (!attributes.isRegularFile()) {
            throw new IOException("Unsupported local file type: " + source);
        }
        sftpClient.put(source.toString(), target);
    }

    private void copyRemoteEntry(String source, Path target, SFTPClient sftpClient)
            throws IOException {
        FileAttributes attributes = sftpClient.lstat(source);
        FileMode.Type type = attributes.getType();
        if (type == FileMode.Type.DIRECTORY) {
            Files.createDirectory(target);
            for (RemoteResourceInfo child : sftpClient.ls(source)) {
                String name = child.getName();
                if (!".".equals(name) && !"..".equals(name)) {
                    copyRemoteEntry(
                            remoteChild(source, name),
                            target.resolve(name),
                            sftpClient);
                }
            }
            return;
        }
        if (type != FileMode.Type.REGULAR) {
            throw new IOException("Unsupported remote file type: " + source);
        }
        sftpClient.get(source, target.toString());
    }

    private void validateLocalTree(Path source) throws IOException {
        BasicFileAttributes attributes = Files.readAttributes(
                source, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (attributes.isSymbolicLink()) {
            throw new IOException("Symbolic links are not supported: " + source);
        }
        if (attributes.isRegularFile()) {
            return;
        }
        if (!attributes.isDirectory()) {
            throw new IOException("Unsupported local file type: " + source);
        }

        Files.walkFileTree(source, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes fileAttributes)
                    throws IOException {
                if (!fileAttributes.isRegularFile()) {
                    throw new IOException("Unsupported local file type: " + file);
                }
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private void validateRemoteTree(String source, SFTPClient sftpClient) throws IOException {
        FileMode.Type type = sftpClient.lstat(source).getType();
        if (type == FileMode.Type.REGULAR) {
            return;
        }
        if (type != FileMode.Type.DIRECTORY) {
            throw new IOException("Unsupported remote file type: " + source);
        }

        for (RemoteResourceInfo child : sftpClient.ls(source)) {
            String name = child.getName();
            if (!".".equals(name) && !"..".equals(name)) {
                validateLocalName(name);
                validateRemoteTree(remoteChild(source, name), sftpClient);
            }
        }
    }

    private void deleteLocalEntry(Path path) throws IOException {
        BasicFileAttributes attributes = Files.readAttributes(
                path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attributes.isDirectory()) {
            Files.delete(path);
            return;
        }

        Files.walkFileTree(path, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes fileAttributes)
                    throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path directory, IOException error)
                    throws IOException {
                if (error != null) {
                    throw error;
                }
                Files.delete(directory);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private void deleteRemoteEntry(String path, SFTPClient sftpClient) throws IOException {
        FileMode.Type type = sftpClient.lstat(path).getType();
        if (type == FileMode.Type.DIRECTORY) {
            for (RemoteResourceInfo child : sftpClient.ls(path)) {
                String name = child.getName();
                if (!".".equals(name) && !"..".equals(name)) {
                    deleteRemoteEntry(remoteChild(path, name), sftpClient);
                }
            }
            sftpClient.rmdir(path);
        } else if (type == FileMode.Type.REGULAR) {
            sftpClient.rm(path);
        } else {
            throw new IOException("Unsupported remote file type: " + path);
        }
    }

    private void cleanupRemoteTargets(
            List<String> targets,
            SFTPClient sftpClient,
            IOException failure
    ) {
        for (int i = targets.size() - 1; i >= 0; i--) {
            try {
                if (sftpClient.statExistence(targets.get(i)) != null) {
                    deleteRemoteEntry(targets.get(i), sftpClient);
                }
            } catch (IOException cleanupError) {
                failure.addSuppressed(cleanupError);
            }
        }
    }

    private void cleanupLocalTargets(
            List<FileEntry> sources,
            Path localDirectory,
            IOException failure
    ) {
        for (int i = sources.size() - 1; i >= 0; i--) {
            Path target = localDirectory.resolve(sources.get(i).name());
            try {
                if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                    deleteLocalEntry(target);
                }
            } catch (IOException cleanupError) {
                failure.addSuppressed(cleanupError);
            }
        }
    }

    private static String remoteChild(String directory, String name) {
        return directory.endsWith("/") ? directory + name : directory + "/" + name;
    }

    private static void ensureDistinctNames(List<String> names) throws IOException {
        if (names.stream().distinct().count() != names.size()) {
            throw new IOException("Selected items contain duplicate names");
        }
    }

    private static void validateLocalName(String name) throws IOException {
        if (name == null || name.isBlank()
                || ".".equals(name)
                || "..".equals(name)
                || name.contains("/")
                || name.contains("\\")
                || name.contains(":")
                || name.indexOf('\0') >= 0) {
            throw new IOException("Unsupported file name: " + name);
        }
    }

    private static String message(IOException error) {
        return error.getMessage() == null
                ? error.getClass().getSimpleName()
                : error.getMessage();
    }
}
