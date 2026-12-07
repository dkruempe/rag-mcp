package io.github.dkruempe.kb.ops;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import io.github.dkruempe.kb.config.KbInstanceLock;
import io.github.dkruempe.kb.config.KbInstanceLockException;

/**
 * Pre-Spring {@code restore} and {@code verify-backup} modes.
 *
 * <p>A restore never overwrites live data without a pre-restore copy. The database
 * and the raw originals are swapped together; the derived Lucene index is deleted and
 * rebuilt by the caller. A failed swap rolls back to the pre-restore copy.</p>
 */
public final class BackupRestoreCli {

    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss").withZone(ZoneOffset.UTC);
    private static final long MAX_UNCOMPRESSED_BYTES = 64L * 1024 * 1024 * 1024;
    private static final int MAX_ENTRIES = 500_000;

    private BackupRestoreCli() {
    }

    public static boolean isOfflineMode(String mode) {
        return "restore".equals(mode) || "verify-backup".equals(mode);
    }

    public static int run(String mode, Path requestedHome, Path source, boolean deep,
            PrintStream out) {
        if (source == null) {
            out.println(mode + ": missing backup path (--kb.restore-from=<dir|zip>)");
            return 2;
        }
        Path home = requestedHome.toAbsolutePath().normalize();
        Path bundle = source.toAbsolutePath().normalize();
        Path work = null;
        try {
            if (Files.isRegularFile(bundle) && bundle.getFileName().toString().endsWith(".zip")) {
                work = Files.createTempDirectory("kb-restore-bundle-");
                extract(bundle, work);
                bundle = work;
            }
            if (!Files.isDirectory(bundle)) {
                out.println(mode + ": backup not found: " + source);
                return 2;
            }
            BackupBundle.Verification verification = BackupBundle.verify(bundle, deep);
            if (!verification.ok()) {
                out.println(mode + ": backup is not usable:");
                verification.findings().forEach(finding -> out.println("  - " + finding));
                return 1;
            }
            printSummary(mode, verification.manifest(), out);
            if ("verify-backup".equals(mode)) {
                out.println(mode + ": OK");
                return 0;
            }
            try (KbInstanceLock lock = KbInstanceLock.acquire(home)) {
                return restoreLocked(home, bundle, verification.manifest(), out);
            }
        } catch (KbInstanceLockException e) {
            out.println(mode + ": another kb process is running for " + home);
            out.println(mode + ": stop it first (rag-mcp stop, or --kb.mode=status)");
            return 2;
        } catch (Exception e) {
            out.println(mode + ": failed: " + message(e));
            return 1;
        } finally {
            if (work != null) {
                try {
                    BackupBundle.deleteRecursively(work);
                } catch (IOException ignored) {
                    // Temporary extraction; the OS cleans it up eventually.
                }
            }
        }
    }

    private static void printSummary(String mode, BackupBundle.Manifest manifest,
            PrintStream out) {
        out.println(mode + ": format=" + manifest.format() + " version="
                + manifest.appVersion() + " schema=" + manifest.schemaVersion()
                + " database=" + manifest.dbProduct()
                + " documents=" + manifest.counts().getOrDefault("documents", 0L)
                + " rawFiles=" + manifest.rawFiles());
    }

    private static int restoreLocked(Path home, Path bundle, BackupBundle.Manifest manifest,
            PrintStream out) throws IOException {
        Path preRestore = home.resolve("backup").resolve("pre-restore-" + STAMP.format(
                Instant.now()));
        while (Files.exists(preRestore)) {
            preRestore = preRestore.resolveSibling(preRestore.getFileName() + "-1");
        }
        Files.createDirectories(preRestore);
        BackupBundle.restrictToOwner(preRestore);

        // Stage copies before touching anything live. A failing copy (disk full,
        // symlink, NFS) must leave the current database untouched, so this phase
        // is deliberately outside the rollback block.
        boolean derbyStaged = stageIfPresent(home.resolve("derby").resolve("kb"),
                preRestore.resolve("database").resolve("kb"));
        boolean h2Staged = stageIfPresent(home.resolve("h2"), preRestore.resolve("h2"));
        boolean rawStaged = stageIfPresent(home.resolve("raw"), preRestore.resolve("raw"));
        boolean rawBundled = Files.isDirectory(bundle.resolve(BackupBundle.RAW));
        try {
            // Remove the old backends only after the pre-restore copies exist.
            // A bundle may intentionally switch Derby/H2; leaving the other
            // backend in place would make the configuration ambiguous.
            BackupBundle.deleteRecursively(home.resolve("derby").resolve("kb"));
            BackupBundle.deleteRecursively(home.resolve("h2"));
            if ("h2".equals(manifest.dbProduct())) {
                BackupBundle.extractH2(bundle.resolve(manifest.dbPath()), home);
            } else {
                Path payload = bundle.resolve(manifest.dbPath());
                Path target = home.resolve("derby").resolve("kb");
                Files.createDirectories(target.getParent());
                BackupBundle.copyTree(payload, target);
                Files.deleteIfExists(target.resolve("db.lck"));
            }
            if (rawBundled) {
                BackupBundle.deleteRecursively(home.resolve("raw"));
                BackupBundle.copyTree(bundle.resolve(BackupBundle.RAW), home.resolve("raw"));
            }
            // The index references the old database pages and chunk ids; rebuilding is
            // the only safe next step.
            BackupBundle.deleteRecursively(home.resolve("lucene"));
            if ("h2".equals(manifest.dbProduct())) {
                out.println("restore: this bundle uses H2; set KB_DB_URL to "
                        + "jdbc:h2:file:" + home + "/h2/kb;AUTO_SERVER=TRUE");
            }
            out.println("restore: database restored"
                    + (rawBundled ? " with raw originals" : " (bundle had no raw originals)")
                    + "; previous state: " + preRestore);
            out.println("restore: next steps:");
            out.println("  java -jar kb.jar --kb.home=" + home + " --kb.mode=rebuild-index");
            out.println("  java -jar kb.jar --kb.home=" + home + " --kb.mode=doctor");
            return 0;
        } catch (IOException | RuntimeException e) {
            rollback(home, preRestore, derbyStaged, h2Staged, rawStaged, out);
            throw e;
        }
    }

    private static boolean stageIfPresent(Path from, Path to) throws IOException {
        if (!Files.exists(from)) {
            return false;
        }
        Files.createDirectories(to.getParent());
        BackupBundle.copyTree(from, to);
        return true;
    }

    private static void rollback(Path home, Path preRestore, boolean derbyStaged,
            boolean h2Staged, boolean rawStaged, PrintStream out) {
        try {
            BackupBundle.deleteRecursively(home.resolve("derby").resolve("kb"));
            BackupBundle.deleteRecursively(home.resolve("h2"));
            BackupBundle.deleteRecursively(home.resolve("raw"));
            if (derbyStaged) {
                Files.createDirectories(home.resolve("derby"));
                BackupBundle.copyTree(preRestore.resolve("database").resolve("kb"),
                        home.resolve("derby").resolve("kb"));
            }
            if (h2Staged) {
                BackupBundle.copyTree(preRestore.resolve("h2"), home.resolve("h2"));
            }
            if (rawStaged) {
                BackupBundle.copyTree(preRestore.resolve("raw"), home.resolve("raw"));
            }
            out.println("restore: rolled back to the previous state");
        } catch (IOException rollbackError) {
            out.println("restore: ROLLBACK FAILED: " + message(rollbackError));
            out.println("restore: the previous state is preserved under " + preRestore);
        }
    }

    private static void extract(Path archive, Path target) throws IOException {
        long total = 0;
        int entries = 0;
        byte[] buffer = new byte[64 * 1024];
        try (InputStream file = Files.newInputStream(archive);
                ZipInputStream zip = new ZipInputStream(file)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                entries++;
                if (entries > MAX_ENTRIES) {
                    throw new IOException("archive has too many entries");
                }
                Path output = target.resolve(entry.getName()).normalize();
                if (!output.startsWith(target)) {
                    throw new IOException("archive entry escapes target: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(output);
                    continue;
                }
                Files.createDirectories(output.getParent());
                try (OutputStream out = Files.newOutputStream(output)) {
                    int read;
                    while ((read = zip.read(buffer)) >= 0) {
                        total += read;
                        if (total > MAX_UNCOMPRESSED_BYTES) {
                            throw new IOException("archive is too large when expanded");
                        }
                        out.write(buffer, 0, read);
                    }
                }
            }
        }
    }

    private static String message(Exception e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
    }

    /** Kept for tests: DB payload files in a bundle, sorted for a stable report. */
    static List<String> databaseEntries(Path bundle, BackupBundle.Manifest manifest)
            throws IOException {
        Path database = bundle.resolve(manifest.dbPath());
        List<String> entries = new ArrayList<>();
        if (Files.isDirectory(database)) {
            try (var walk = Files.walk(database)) {
                walk.filter(Files::isRegularFile).forEach(path -> entries.add(
                        bundle.relativize(path).toString().replace('\\', '/')));
            }
        } else if (Files.isRegularFile(database)) {
            entries.add(bundle.relativize(database).toString().replace('\\', '/'));
        }
        entries.sort(Comparator.naturalOrder());
        return entries;
    }
}
