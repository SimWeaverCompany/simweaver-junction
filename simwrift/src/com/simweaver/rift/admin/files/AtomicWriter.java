package com.simweaver.rift.admin.files;

import com.simweaver.common.config.SiteFolders;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;

/**
 * 0.14.7: writes a file so that a reader (a running server) sees the old or the new content, never half of it: a
 * temporary file next to it, then a move. The new file keeps the old one's permissions; a secret is
 * {@code rw-------}.
 */
public final class AtomicWriter {

    private AtomicWriter() {
    }

    public static void write(Path file, byte[] content, boolean secret) throws IOException {
        Path dir = file.toAbsolutePath().getParent();
        if (dir != null) {
            Files.createDirectories(dir);
        }
        boolean posix = FileSystems.getDefault().supportedFileAttributeViews().contains("posix");
        Set<PosixFilePermission> keep = posix && Files.exists(file) ? Files.getPosixFilePermissions(file) : null;
        Path tmp = file.resolveSibling(file.getFileName() + ".new-" + ProcessHandle.current().pid());
        try (OutputStream o = Files.newOutputStream(tmp)) {
            o.write(content);
        }
        try {
            if (posix) {
                Files.setPosixFilePermissions(tmp, secret ? PosixFilePermissions.fromString("rw-------")
                        : keep != null ? keep : PosixFilePermissions.fromString("rw-r--r--"));
            }
            try {
                SiteFolders.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                SiteFolders.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
