package io.github.dkruempe.kb.ingest.present;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.dkruempe.kb.domain.DocumentAsset;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.fetch.BlobStore;
import io.github.dkruempe.kb.util.Hashes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Captures images referenced by a local text source. The browser only ever
 * sees the logical path; the bytes are stored content-addressed in the regular
 * blob store and matched back through {@code document_asset}.
 *
 * <p>Only local files inside the repository (or the source directory) are
 * accepted. Remote URLs, SVG and files above the size cap are deliberately
 * skipped.</p>
 */
@Service
public class SourceAssetService {

    private static final Logger log = LoggerFactory.getLogger(SourceAssetService.class);

    private static final Pattern BLOCK_IMAGE =
            Pattern.compile("(?m)^\\s*image::([^\\[]+?)\\[[^\\]]*]");
    private static final long MAX_BYTES = 10L * 1024 * 1024;
    private static final Map<String, String> MIME_BY_EXTENSION = Map.of(
            ".png", "image/png",
            ".jpg", "image/jpeg",
            ".jpeg", "image/jpeg",
            ".gif", "image/gif",
            ".webp", "image/webp");

    private final BlobStore blobs;

    public SourceAssetService(BlobStore blobs) {
        this.blobs = blobs;
    }

    /**
     * Scans the source text for block images and captures the resolvable ones.
     * The returned map is keyed by the exact logical path used in the source.
     */
    public Map<String, DocumentAsset> capture(long docId, RawDocument raw, String sourceText) {
        if (raw.sourcePath() == null || sourceText == null || sourceText.isBlank()) {
            return Map.of();
        }
        Map<String, DocumentAsset> assets = new LinkedHashMap<>();
        Matcher matcher = BLOCK_IMAGE.matcher(sourceText);
        while (matcher.find()) {
            String target = normalizeTarget(matcher.group(1));
            if (target == null || assets.containsKey(target)) {
                continue;
            }
            captureOne(docId, raw.sourcePath(), raw.assetRoot(), target)
                    .ifPresent(asset -> assets.put(target, asset));
        }
        return assets;
    }

    private Optional<DocumentAsset> captureOne(long docId, Path sourcePath, Path assetRoot,
            String logicalPath) {
        Optional<Path> resolved = resolve(sourcePath, assetRoot, logicalPath);
        if (resolved.isEmpty()) {
            return Optional.empty();
        }
        Path file = resolved.get();
        try {
            long size = Files.size(file);
            if (size <= 0 || size > MAX_BYTES) {
                return Optional.empty();
            }
            String mime = mime(file);
            if (mime == null) {
                return Optional.empty();
            }
            byte[] bytes;
            try (InputStream input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
                bytes = input.readAllBytes();
            }
            if (bytes.length == 0 || bytes.length > MAX_BYTES) {
                return Optional.empty();
            }
            String blobPath = blobs.store(bytes, Hashes.sha256Hex(bytes));
            return Optional.of(new DocumentAsset(docId, logicalPath, blobPath, mime, bytes.length));
        } catch (IOException e) {
            log.debug("Cannot capture source asset {}: {}", safeForLog(logicalPath),
                    e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /**
     * Tries the direct sibling path and the common Antora module locations
     * ({@code images/}, {@code assets/images/}) on the source file's ancestors.
     */
    private static Optional<Path> resolve(Path sourcePath, Path assetRoot, String logicalPath) {
        Path source = sourcePath.toAbsolutePath().normalize();
        if (!Files.isRegularFile(source)) {
            return Optional.empty();
        }
        Path root = assetRoot == null
                ? source.getParent()
                : assetRoot.toAbsolutePath().normalize();
        if (root == null) {
            return Optional.empty();
        }
        Path relative;
        try {
            relative = Path.of(logicalPath).normalize();
        } catch (RuntimeException e) {
            return Optional.empty();
        }
        if (relative.isAbsolute() || relative.startsWith("..")) {
            return Optional.empty();
        }

        List<Path> candidates = new ArrayList<>();
        Path directory = source.getParent();
        for (int depth = 0; directory != null && depth < 10; depth++) {
            candidates.add(directory.resolve(relative));
            candidates.add(directory.resolve("images").resolve(relative));
            candidates.add(directory.resolve("assets/images").resolve(relative));
            if (directory.equals(root) || directory.getParent() == null) {
                break;
            }
            directory = directory.getParent();
        }

        for (Path candidate : candidates) {
            Path normalized = candidate.normalize();
            if (!normalized.startsWith(root)) {
                continue;
            }
            try {
                Path real = normalized.toRealPath();
                if (real.startsWith(root.toRealPath()) && Files.isRegularFile(real)) {
                    return Optional.of(real);
                }
            } catch (IOException ignored) {
                // Try the next candidate.
            }
        }
        return Optional.empty();
    }

    private static String safeForLog(String value) {
        if (value == null) {
            return "";
        }
        String safe = value.replace('\r', ' ').replace('\n', ' ').strip();
        return safe.length() <= 200 ? safe : safe.substring(0, 200) + "...";
    }

    static String normalizeTarget(String raw) {
        String target = raw == null ? "" : raw.strip();
        if (target.length() >= 2 && target.startsWith("\"") && target.endsWith("\"")) {
            target = target.substring(1, target.length() - 1).strip();
        }
        if (target.isEmpty() || target.contains("{") || target.contains("}")
                || target.startsWith("http://") || target.startsWith("https://")
                || target.startsWith("//") || target.startsWith("data:")) {
            return null;
        }
        int query = target.indexOf('?');
        if (query >= 0) {
            target = target.substring(0, query);
        }
        int fragment = target.indexOf('#');
        if (fragment >= 0) {
            target = target.substring(0, fragment);
        }
        return target.isBlank() || target.length() > 1000 ? null : target;
    }

    private static String mime(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        return dot < 0 ? null : MIME_BY_EXTENSION.get(name.substring(dot));
    }
}
