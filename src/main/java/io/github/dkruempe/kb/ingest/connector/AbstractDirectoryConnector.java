package io.github.dkruempe.kb.ingest.connector;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.SourceConfig;
import io.github.dkruempe.kb.ingest.SourceConfigCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Shared filesystem connector for internal HTML/PDF directories. Source-specific
 * subclasses only decide which extensions and MIME types they own.
 */
public abstract class AbstractDirectoryConnector implements SourceConnector {

    private static final Logger log = LoggerFactory.getLogger(AbstractDirectoryConnector.class);
    private static final ObjectMapper SIDECAR_MAPPER = new ObjectMapper();

    private final SourceConfigCodec configCodec;
    private final Set<Path> warnedSidecars = ConcurrentHashMap.newKeySet();

    protected AbstractDirectoryConnector(SourceConfigCodec configCodec) {
        this.configCodec = configCodec;
    }

    protected abstract Set<String> extensions();

    protected abstract String mimeType();

    /**
     * MIME type for one file. Connectors that own a single type keep returning
     * {@link #mimeType()}; mixed folders map by extension.
     */
    protected String mimeType(Path file) {
        return mimeType();
    }

    @Override
    public Discovery discover(SourceRecord source) {
        Path base = basePath(source);
        SourceConfig config = configCodec.parse(source.configJson());
        List<String> includeGlobs = config.includeGlobsOrDefault();
        List<String> excludeGlobs = config.excludeGlobsOrDefault();
        SourceGlobs.Compiled includes = SourceGlobs.compile(includeGlobs);
        SourceGlobs.Compiled excludes = SourceGlobs.compile(excludeGlobs);

        List<IngestCandidate> candidates = new ArrayList<>();
        int depth = config.recursiveEnabled() ? Integer.MAX_VALUE : 1;
        try (var stream = Files.walk(base, depth)) {
            stream.filter(Files::isRegularFile)
                    .filter(path -> !isHidden(base, path))
                    .filter(path -> hasExtension(path))
                    .filter(path -> includes.matches(path.getFileName().toString()))
                    .filter(path -> !excludes.matches(path.getFileName().toString()))
                    .sorted(Comparator.comparing(path -> base.relativize(path).toString()))
                    .forEach(path -> candidates.add(toCandidate(base, path, source, config)));
        } catch (IOException e) {
            throw new ConnectorException("Cannot discover documents below " + base + ": " + e.getMessage(), e);
        }
        if (candidates.isEmpty() && SourceGlobs.hasExplicitFilter(config)) {
            // A filter that matches nothing must not feed an empty id set into
            // the deletion sweep; report a partial discovery instead.
            log.warn("Source '{}': include/exclude filters selected no documents below {}; "
                    + "returning partial discovery without an id sweep", source.name(), base);
            return Discovery.partial(List.of(), null);
        }
        return Discovery.complete(candidates);
    }

    @Override
    public RawDocument fetch(SourceRecord source, IngestCandidate candidate) {
        Path base = basePath(source);
        String externalId = candidate.externalId();
        if (externalId == null || externalId.isBlank()) {
            throw new ConnectorException("Candidate without an external id in '"
                    + source.name() + "'");
        }
        Path file = base.resolve(externalId).normalize();
        if (!file.startsWith(base)) {
            throw new ConnectorException("Candidate '" + externalId
                    + "' resolves outside source root " + base);
        }
        try {
            // Re-check after resolving symlinks: a link inside the root must not
            // become an arbitrary file read outside it.
            Path realBase = base.toRealPath();
            Path realFile = file.toRealPath();
            if (!realFile.startsWith(realBase)) {
                throw new ConnectorException("Candidate '" + externalId
                        + "' resolves outside source root " + base);
            }
            return new RawDocument(Files.readAllBytes(realFile), candidate.mime(),
                    candidate.uri(), null, null, realFile, base);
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
        String version = config.version();
        String lang = config.lang();

        SidecarMetadata metadata = readSidecar(file);
        if (metadata != null) {
            title = override(metadata.title(), title);
            product = override(metadata.product(), product);
            version = override(metadata.version(), version);
            lang = override(metadata.lang(), lang);
        }

        return new IngestCandidate(
                externalId,
                file.toUri().toString(),
                title,
                product,
                version,
                lang,
                mimeType(file));
    }

    /**
     * Optional {@code <file>.meta.json} next to a document. Only these fields
     * are read; the file is never used for credentials or arbitrary paths.
     */
    private SidecarMetadata readSidecar(Path file) {
        Path sidecar = file.resolveSibling(file.getFileName() + ".meta.json");
        if (!Files.isRegularFile(sidecar)) {
            return null;
        }
        try {
            JsonNode node = SIDECAR_MAPPER.readTree(sidecar.toFile());
            if (node == null || !node.isObject()) {
                throw new IOException("expected a JSON object");
            }
            return new SidecarMetadata(text(node, "title"), text(node, "product"),
                    text(node, "version"), text(node, "lang"), text(node, "licenseTag"));
        } catch (IOException | RuntimeException e) {
            if (warnedSidecars.add(sidecar)) {
                log.warn("Ignoring invalid metadata sidecar {}: {}", sidecar, e.getMessage());
            }
            return null;
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        String text = value.asText().strip();
        return text.isEmpty() ? null : text;
    }

    private static String override(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private record SidecarMetadata(String title, String product, String version, String lang,
            String licenseTag) {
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
}
