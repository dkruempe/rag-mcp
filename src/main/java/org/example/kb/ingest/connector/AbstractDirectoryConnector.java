package org.example.kb.ingest.connector;

import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.example.kb.domain.SourceRecord;
import org.example.kb.ingest.IngestCandidate;
import org.example.kb.ingest.RawDocument;
import org.example.kb.ingest.SourceConfig;
import org.example.kb.ingest.SourceConfigCodec;

/**
 * Shared filesystem connector for internal HTML/PDF directories. Source-specific
 * subclasses only decide which extensions and MIME types they own.
 */
public abstract class AbstractDirectoryConnector implements SourceConnector {

    private final SourceConfigCodec configCodec;

    protected AbstractDirectoryConnector(SourceConfigCodec configCodec) {
        this.configCodec = configCodec;
    }

    protected abstract Set<String> extensions();

    protected abstract String mimeType();

    @Override
    public Discovery discover(SourceRecord source) {
        Path base = basePath(source);
        SourceConfig config = configCodec.parse(source.configJson());
        PathMatcher include = glob(config.includeGlob());
        PathMatcher exclude = config.excludeGlob().isBlank() ? path -> false : glob(config.excludeGlob());

        List<IngestCandidate> candidates = new ArrayList<>();
        int depth = config.recursiveEnabled() ? Integer.MAX_VALUE : 1;
        try (var stream = Files.walk(base, depth)) {
            stream.filter(Files::isRegularFile)
                    .filter(path -> !isHidden(base, path))
                    .filter(path -> hasExtension(path))
                    .filter(path -> include.matches(path.getFileName()))
                    .filter(path -> !exclude.matches(path.getFileName()))
                    .sorted(Comparator.comparing(path -> base.relativize(path).toString()))
                    .forEach(path -> candidates.add(toCandidate(base, path, source, config)));
        } catch (IOException e) {
            throw new ConnectorException("Cannot discover documents below " + base + ": " + e.getMessage(), e);
        }
        return Discovery.complete(candidates);
    }

    @Override
    public RawDocument fetch(SourceRecord source, IngestCandidate candidate) {
        Path file = basePath(source).resolve(candidate.externalId());
        try {
            return new RawDocument(Files.readAllBytes(file), candidate.mime(), candidate.uri());
        } catch (IOException e) {
            throw new ConnectorException("Cannot read " + file + ": " + e.getMessage(), e);
        }
    }

    protected Path basePath(SourceRecord source) {
        String baseUri = source.baseUri();
        if (baseUri == null || baseUri.isBlank()) {
            throw new ConnectorException("Source '" + source.name() + "' has no baseUri");
        }
        Path path;
        if (baseUri.startsWith("file:")) {
            path = Path.of(URI.create(baseUri));
        } else {
            path = Path.of(baseUri);
        }
        path = path.toAbsolutePath().normalize();
        if (!Files.isDirectory(path)) {
            throw new ConnectorException("Source directory does not exist: " + path);
        }
        return path;
    }

    private IngestCandidate toCandidate(Path base, Path file, SourceRecord source, SourceConfig config) {
        String externalId = base.relativize(file).toString().replace('\\', '/');
        String title = file.getFileName().toString();
        int dot = title.lastIndexOf('.');
        if (dot > 0) {
            title = title.substring(0, dot);
        }
        String product = config.product() == null || config.product().isBlank()
                ? source.name()
                : config.product();
        return new IngestCandidate(
                externalId,
                file.toUri().toString(),
                title,
                product,
                config.version(),
                config.lang(),
                mimeType());
    }

    private boolean hasExtension(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return extensions().stream().anyMatch(name::endsWith);
    }

    private static boolean isHidden(Path base, Path path) {
        Path relative = base.relativize(path);
        for (Path part : relative) {
            if (part.toString().startsWith(".")) {
                return true;
            }
        }
        return false;
    }

    private static PathMatcher glob(String glob) {
        return FileSystems.getDefault().getPathMatcher("glob:" + glob);
    }
}
