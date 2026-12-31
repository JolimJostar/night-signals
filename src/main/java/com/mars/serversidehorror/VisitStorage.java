package com.mars.serversidehorror;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.LevelStorageSource.LevelStorageAccess;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.EnumSet;

/** Storage for one fresh visit. Never discover, reopen or remove a previous visit by name. */
final class VisitStorage {
    private final Path path;
    private final Path marker;
    private final LevelStorageAccess access;
    private final EnumSet<BackroomsLevel> open = EnumSet.noneOf(BackroomsLevel.class);

    VisitStorage(MinecraftServer server) throws IOException {
        var root = server.getWorldPath(LevelResource.ROOT).toRealPath().resolve("night-signals-visits");
        Files.createDirectories(root);
        checkDirectory(root);
        path = Files.createTempDirectory(root, "visit-");
        checkDirectory(path);
        // A path comparison alone will also match a replacement directory. Some file systems
        // provide no fileKey, so retain an exclusive marker created inside this visit.
        marker = Files.createTempFile(path, ".night-signals-", ".owner");
        access = LevelStorageSource.createDefault(root).createAccess(path.getFileName().toString());
        try {
            verifyOwner();
        } catch (IOException e) {
            access.safeClose();
            throw e;
        }
    }

    // Vanilla can log a failed level close and still finish server shutdown. Track every
    // acquisition, including a level whose constructor or close method did not finish.
    LevelStorageAccess acquire(BackroomsLevel area) {
        if (!open.add(area)) throw new IllegalStateException("Duplicate temporary level " + area);
        return access;
    }

    void closed(BackroomsLevel area) { open.remove(area); }

    private static void checkDirectory(Path dir) throws IOException {
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS) || !dir.equals(dir.toRealPath()))
            throw new IOException("Redirected visit directory " + dir);
    }

    private void verifyOwner() throws IOException {
        checkDirectory(path);
        if (!path.equals(access.getLevelPath(LevelResource.ROOT).toRealPath())
                || !Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Cannot verify visit ownership");
    }

    // Run only after all six levels have closed. Refuse the whole cleanup on any unexpected link
    // or junction, including one nested in a region directory. Never follow it into another save.
    void discard() {
        try {
            if (!open.isEmpty()) throw new IOException("Unclosed temporary levels " + open);
            verifyOwner();
            Files.walkFileTree(path, new SimpleFileVisitor<>() {
                @Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                    checkDirectory(dir);
                    return FileVisitResult.CONTINUE;
                }

                @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    if (!attrs.isRegularFile()) throw new IOException("Unexpected visit entry " + file);
                    return FileVisitResult.CONTINUE;
                }
            });
            verifyOwner();
            access.deleteLevel();
        } catch (IOException e) {
            Constants.LOG.warn("Could not safely discard temporary Backrooms visit {}", path, e);
        } finally {
            access.safeClose();
        }
    }
}
