package io.github.dkruempe.kb.config;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Exclusive per-home lock that prevents two kb processes from opening the same
 * Derby database and Lucene index. The lock file itself is never deleted: the
 * OS releases the lock when the owning JVM exits, and deleting it would race
 * with a competing start.
 */
public final class KbInstanceLock implements AutoCloseable {

    static final String LOCK_FILE = ".kb.lock";

    private final Path home;
    private final FileChannel channel;
    private final FileLock lock;

    private KbInstanceLock(Path home, FileChannel channel, FileLock lock) {
        this.home = home;
        this.channel = channel;
        this.lock = lock;
    }

    /**
     * Tries to take the exclusive lock for {@code home}.
     *
     * @throws KbInstanceLockException if another process (or another lock in
     *         this JVM) already holds it
     */
    public static KbInstanceLock acquire(Path home) throws IOException {
        Path lockFile = home.resolve(LOCK_FILE);
        FileChannel channel = FileChannel.open(lockFile,
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        boolean acquired = false;
        try {
            FileLock lock = channel.tryLock();
            if (lock == null) {
                throw new KbInstanceLockException(home);
            }
            acquired = true;
            return new KbInstanceLock(home, channel, lock);
        } catch (OverlappingFileLockException e) {
            throw new KbInstanceLockException(home, e);
        } finally {
            if (!acquired) {
                closeQuietly(channel);
            }
        }
    }

    public Path home() {
        return home;
    }

    @Override
    public void close() throws IOException {
        try {
            lock.release();
        } finally {
            channel.close();
        }
    }

    private static void closeQuietly(FileChannel channel) {
        try {
            channel.close();
        } catch (IOException ignored) {
            // The lock attempt already failed; there is nothing useful to do.
        }
    }
}
