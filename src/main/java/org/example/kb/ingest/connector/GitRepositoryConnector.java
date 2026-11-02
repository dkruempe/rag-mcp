package org.example.kb.ingest.connector;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.eclipse.jgit.api.CloneCommand;
import org.eclipse.jgit.api.FetchCommand;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.ResetCommand.ResetType;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.transport.TagOpt;
import org.example.kb.config.KbProperties;
import org.example.kb.domain.SourceKind;
import org.example.kb.domain.SourceRecord;
import org.example.kb.ingest.IngestCandidate;
import org.example.kb.ingest.RawDocument;
import org.example.kb.ingest.SourceConfig;
import org.example.kb.ingest.SourceConfigCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Connector for public Git repositories (GitHub, GitLab, self-hosted).
 *
 * <p>The repository is cloned once into {@code data/repos/<kind>-<name>} and
 * updated with fetch/reset/clean on later runs. The connector never commits,
 * pushes or modifies the remote. Public HTTPS repositories need no credentials.</p>
 */
@Component
public class GitRepositoryConnector implements SourceConnector {

    private static final Logger log = LoggerFactory.getLogger(GitRepositoryConnector.class);

    private static final Map<String, String> MIME_BY_EXTENSION = Map.of(
            ".adoc", "text/asciidoc",
            ".asciidoc", "text/asciidoc",
            ".ad", "text/asciidoc",
            ".md", "text/markdown",
            ".markdown", "text/markdown",
            ".html", "text/html",
            ".htm", "text/html",
            ".pdf", "application/pdf");

    private static final Set<String> SKIPPED_DIRECTORIES = Set.of(
            ".git", ".gradle", ".idea", "node_modules", "build", "target", "partials", "examples",
            "attachments", "assets");

    private static final List<String> NAV_FILE_NAMES = List.of(
            "nav.adoc", "_nav.adoc", "nav.html", "_nav.html");

    private static final Pattern NAV_TARGET =
            Pattern.compile("(?:xref|link):([^\\[\\]\\s]+)\\[");

    private final Path repositoriesRoot;
    private final SourceConfigCodec configCodec;

    public GitRepositoryConnector(KbProperties properties, SourceConfigCodec configCodec)
            throws IOException {
        this.repositoriesRoot = Path.of(properties.getHome()).toAbsolutePath().normalize()
                .resolve("repos");
        this.configCodec = configCodec;
        Files.createDirectories(repositoriesRoot);
    }

    @Override
    public SourceKind kind() {
        return SourceKind.GIT_REPO;
    }

    @Override
    public Discovery discover(SourceRecord source) {
        SourceConfig config = configCodec.parse(source.configJson());
        Path checkout = ensureCheckout(source, config);
        Path root = resolveRoot(checkout, config);
        if (!Files.isDirectory(root)) {
            throw new ConnectorException("Repository subdirectory does not exist: " + root);
        }

        PathMatcher include = glob(config.includeGlob());
        PathMatcher exclude = config.excludeGlob().isBlank() ? null : glob(config.excludeGlob());
        NavOrder nav = NavOrder.load(root);
        List<Path> files = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            walk.filter(Files::isRegularFile)
                    .filter(path -> !isHiddenOrSkipped(checkout, path))
                    .filter(path -> MIME_BY_EXTENSION.containsKey(extension(path)))
                    .filter(path -> matches(include, config.includeGlob(), checkout.relativize(path)))
                    .filter(path -> exclude == null
                            || !matches(exclude, config.excludeGlob(), checkout.relativize(path)))
                    .filter(path -> nav == null || !nav.file().equals(path))
                    .forEach(files::add);
        } catch (IOException e) {
            throw new ConnectorException("Cannot scan repository checkout " + root + ": " + e.getMessage(), e);
        }
        files.sort(nav == null
                ? Comparator.comparing(path -> checkout.relativize(path).toString())
                : nav.comparator(root));
        List<IngestCandidate> candidates = new ArrayList<>();
        files.forEach(path -> candidates.add(toCandidate(source, config, checkout, path)));
        if (nav == null) {
            log.info("Repository '{}' at ref '{}': {} documentation files, path order",
                    source.name(), config.ref(), candidates.size());
        } else {
            log.info("Repository '{}' at ref '{}': {} documentation files ordered by nav file {}",
                    source.name(), config.ref(), candidates.size(), checkout.relativize(nav.file()));
        }
        return Discovery.complete(candidates);
    }

    @Override
    public RawDocument fetch(SourceRecord source, IngestCandidate candidate) {
        Path file = checkoutPath(source).resolve(candidate.externalId()).normalize();
        try {
            return new RawDocument(Files.readAllBytes(file), candidate.mime(), candidate.uri(),
                    null, null, file, checkoutPath(source));
        } catch (IOException e) {
            throw new ConnectorException("Cannot read repository file " + file + ": " + e.getMessage(), e);
        }
    }

    private Path ensureCheckout(SourceRecord source, SourceConfig config) {
        String url = source.baseUri();
        if (url == null || url.isBlank()) {
            throw new ConnectorException("Git source '" + source.name() + "' has no baseUri (repository URL)");
        }
        Path directory = checkoutPath(source);
        synchronized (this) {
            try {
                if (Files.isDirectory(directory.resolve(".git"))) {
                    if (!config.updateEnabled()) {
                        return directory;
                    }
                    return updateCheckout(directory, url, config);
                }
                return cloneCheckout(directory, url, config);
            } catch (GitAPIException | IOException e) {
                throw new ConnectorException("Git repository '" + url + "' cannot be prepared: "
                        + e.getMessage(), e);
            }
        }
    }

    /**
     * Clones at {@code config.ref()}, which may be a branch or a tag. JGit's
     * {@link CloneCommand#setBranch(String)} resolves tag names too (lightweight
     * and annotated), including with {@code setDepth(1)}, and leaves the
     * checkout on a detached HEAD at the tagged commit. Tag refs therefore need
     * no separate checkout step; {@link #updateCheckout} keeps them pinned.
     */
    private Path cloneCheckout(Path directory, String url, SourceConfig config)
            throws GitAPIException, IOException {
        deleteRecursively(directory);
        Files.createDirectories(directory.getParent());
        log.info("Cloning {} (ref={}) into {}", url, config.ref(), directory);
        CloneCommand clone = Git.cloneRepository()
                .setURI(url)
                .setDirectory(directory.toFile())
                .setBranch(config.ref())
                .setTimeout(300);
        if (config.shallowEnabled() && isHttp(url)) {
            clone.setDepth(1);
        }
        try (Git git = clone.call()) {
            log.info("Cloned {} at {}", url, git.getRepository().getBranch());
        }
        return directory;
    }

    private Path updateCheckout(Path directory, String url, SourceConfig config)
            throws GitAPIException, IOException {
        String remoteUrl;
        try (Git git = Git.open(directory.toFile())) {
            remoteUrl = git.getRepository().getConfig().getString("remote", "origin", "url");
        }
        if (remoteUrl != null && !sameRemote(remoteUrl, url)) {
            log.info("Repository URL changed from {} to {}, re-cloning", remoteUrl, url);
            return cloneCheckout(directory, url, config);
        }

        try (Git git = Git.open(directory.toFile())) {
            Repository repository = git.getRepository();
            FetchCommand fetch = git.fetch()
                    .setRemote("origin")
                    .setTagOpt(TagOpt.FETCH_TAGS)
                    .setTimeout(300);
            if (config.shallowEnabled() && isHttp(url)) {
                fetch.setDepth(1);
            }
            // TagOpt.FETCH_TAGS only adds new tags; a pinned tag that was moved
            // upstream would keep the cached commit. Force-mirroring tags (and the
            // branch tips) makes "the tag stays" and "the tag changed" behave the
            // same: the remote wins. Exact refspecs are not usable here because
            // the remote may not advertise the same-named tag/branch.
            fetch.setRefSpecs(pinnedRefSpecs());
            fetch.call();
            ObjectId target = resolve(repository, config.ref());
            if (target == null) {
                throw new ConnectorException("Ref '" + config.ref() + "' not found in " + url);
            }
            git.reset().setMode(ResetType.HARD).setRef(target.name()).call();
            git.clean().setCleanDirectories(true).setIgnore(false).call();
            log.info("Updated {} to {}/{}", url, config.ref(), target.name());
        } catch (ConnectorException e) {
            throw e;
        } catch (GitAPIException | IOException e) {
            if (Files.isDirectory(directory.resolve(".git"))) {
                log.warn("Cannot update repository {}: {}. Using cached checkout.", url, e.getMessage());
                return directory;
            }
            throw e;
        }
        return directory;
    }

    private static ObjectId resolve(Repository repository, String ref) throws IOException {
        for (String candidate : List.of(
                "refs/remotes/origin/" + ref,
                "refs/tags/" + ref,
                "refs/heads/" + ref,
                ref)) {
            ObjectId id = repository.resolve(candidate);
            if (id != null) {
                return id;
            }
        }
        return null;
    }

    /**
     * Refspecs that make the pinned ref authoritative on an update. The branch
     * wildcard keeps the normal fetch behaviour; the tag wildcard force-updates
     * existing tags, so moving a release tag or changing {@code ref} in the
     * source config is reflected in the checkout.
     */
    private static List<RefSpec> pinnedRefSpecs() {
        return List.of(
                new RefSpec("+refs/heads/*:refs/remotes/origin/*"),
                new RefSpec("+refs/tags/*:refs/tags/*"));
    }

    private Path checkoutPath(SourceRecord source) {
        return repositoriesRoot.resolve(
                source.kind().name().toLowerCase(Locale.ROOT) + "-" + sanitize(source.name()));
    }

    private static Path resolveRoot(Path checkout, SourceConfig config) {
        if (config.subdir().isBlank()) {
            return checkout;
        }
        Path root = checkout.resolve(config.subdir()).normalize();
        if (!root.startsWith(checkout)) {
            throw new ConnectorException("Repository subdirectory escapes the checkout: " + config.subdir());
        }
        return root;
    }

    private IngestCandidate toCandidate(SourceRecord source, SourceConfig config, Path checkout, Path path) {
        String externalId = checkout.relativize(path).toString().replace('\\', '/');
        String filename = path.getFileName().toString();
        String title = filename;
        int dot = title.lastIndexOf('.');
        if (dot > 0) {
            title = title.substring(0, dot);
        }
        String product = config.product() == null || config.product().isBlank()
                ? source.name()
                : config.product();
        return new IngestCandidate(
                externalId,
                uriFor(source, config, checkout, path),
                title,
                product,
                config.version(),
                config.lang(),
                MIME_BY_EXTENSION.get(extension(path)));
    }

    private static String uriFor(SourceRecord source, SourceConfig config, Path checkout, Path file) {
        String base = source.baseUri();
        String relative = checkout.relativize(file).toString().replace('\\', '/');
        if (base.startsWith("http://") || base.startsWith("https://")) {
            String clean = base.endsWith(".git") ? base.substring(0, base.length() - 4) : base;
            if (clean.contains("github.com")) {
                return clean + "/blob/" + config.ref() + "/" + encodePath(relative);
            }
            if (clean.contains("gitlab")) {
                return clean + "/-/blob/" + config.ref() + "/" + encodePath(relative);
            }
            return base + "#" + config.ref() + "/" + relative;
        }
        return file.toUri().toString();
    }

    private static String encodePath(String path) {
        return path.replace(" ", "%20").replace("#", "%23");
    }

    private static String extension(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot);
    }

    private static boolean isHiddenOrSkipped(Path checkout, Path path) {
        Path relative = checkout.relativize(path);
        for (Path segment : relative) {
            String value = segment.toString();
            if (value.startsWith(".") || SKIPPED_DIRECTORIES.contains(value)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matches(PathMatcher matcher, String glob, Path relative) {
        Path candidate = glob.contains("/") ? relative : relative.getFileName();
        return matcher.matches(candidate);
    }

    private static PathMatcher glob(String glob) {
        return FileSystems.getDefault().getPathMatcher("glob:" + glob);
    }

    private static boolean isHttp(String url) {
        return url.startsWith("http://") || url.startsWith("https://");
    }

    private static boolean sameRemote(String left, String right) {
        return normalizeRemote(left).equals(normalizeRemote(right));
    }

    private static String normalizeRemote(String value) {
        String normalized = value.strip();
        if (normalized.endsWith(".git")) {
            normalized = normalized.substring(0, normalized.length() - 4);
        }
        if (normalized.startsWith("file:")) {
            try {
                normalized = Path.of(URI.create(normalized)).toAbsolutePath().normalize().toString();
            } catch (IllegalArgumentException ignored) {
                // keep original
            }
        }
        if (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    private static String sanitize(String name) {
        return name.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    private static String relativeKey(Path root, Path path) {
        return root.relativize(path).toString().replace('\\', '/');
    }

    /**
     * Candidate order taken from an Antora/AsciiDoc nav file. Targets that are
     * not mentioned keep their path order after the listed ones.
     */
    private record NavOrder(Path file, Map<String, Integer> ranks) {

        static NavOrder load(Path root) {
            for (Path directory : List.of(root, root.resolve("docs"))) {
                for (String name : NAV_FILE_NAMES) {
                    Path candidate = directory.resolve(name);
                    if (Files.isRegularFile(candidate)) {
                        NavOrder order = parse(root, candidate);
                        if (order != null) {
                            return order;
                        }
                    }
                }
            }
            return null;
        }

        private static NavOrder parse(Path root, Path file) {
            Map<String, Integer> ranks = new LinkedHashMap<>();
            try {
                Matcher matcher = NAV_TARGET.matcher(
                        Files.readString(file, StandardCharsets.UTF_8));
                while (matcher.find()) {
                    int rank = ranks.size();
                    for (String target : targets(matcher.group(1))) {
                        Path resolved = file.getParent().resolve(target).normalize();
                        if (!resolved.startsWith(root)) {
                            continue;
                        }
                        String key = relativeKey(root, resolved);
                        ranks.putIfAbsent(key, rank);
                        int dot = key.lastIndexOf('.');
                        if (dot > key.lastIndexOf('/')) {
                            ranks.putIfAbsent(key.substring(0, dot), rank);
                        }
                    }
                }
            } catch (IOException | RuntimeException e) {
                log.warn("Cannot parse nav file {}: {}", file, e.getMessage());
                return null;
            }
            if (ranks.isEmpty()) {
                log.warn("Nav file {} has no usable xref/link targets, using path order", file);
                return null;
            }
            return new NavOrder(file, ranks);
        }

        private static List<String> targets(String raw) {
            String target = raw;
            int colon = target.lastIndexOf(':');
            if (colon >= 0) {
                target = target.substring(colon + 1);
            }
            int hash = target.indexOf('#');
            if (hash >= 0) {
                target = target.substring(0, hash);
            }
            int query = target.indexOf('?');
            if (query >= 0) {
                target = target.substring(0, query);
            }
            if (target.isBlank() || target.startsWith("//")) {
                return List.of();
            }
            List<String> variants = new ArrayList<>();
            variants.add(target);
            if (target.lastIndexOf('.') <= target.lastIndexOf('/')) {
                variants.add(target + ".adoc");
                variants.add(target + ".html");
                variants.add(target + ".md");
            }
            return variants;
        }

        Comparator<Path> comparator(Path root) {
            return Comparator
                    .comparingInt((Path path) -> ranks.getOrDefault(
                            relativeKey(root, path), Integer.MAX_VALUE))
                    .thenComparing(path -> relativeKey(root, path));
        }
    }

    private static void deleteRecursively(Path path) throws IOException {
        if (!Files.exists(path)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(path)) {
            for (Path entry : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(entry);
            }
        }
    }
}
